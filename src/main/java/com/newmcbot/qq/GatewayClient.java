package com.newmcbot.qq;

import com.google.gson.JsonArray;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.newmcbot.NewMCBotPlugin;
import com.newmcbot.config.PluginConfig;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;

import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Level;

/**
 * QQ 官方机器人 WebSocket 网关：鉴权、心跳、断线重连、会话恢复。
 */
public final class GatewayClient {

    private static final String OS_NAME = System.getProperty("os.name", "linux");

    private final NewMCBotPlugin plugin;
    private final PluginConfig config;
    private final AccessTokenManager tokens;
    private final QqApi api;
    private final QqEventHandler handler;
    private final OkHttpClient http;

    private final ScheduledExecutorService scheduler;
    private final ExecutorService dispatcher;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicBoolean reconnectScheduled = new AtomicBoolean(false);
    private final AtomicBoolean connecting = new AtomicBoolean(false);

    private volatile WebSocket socket;
    private volatile boolean ready;
    private volatile String sessionId;
    private volatile long seq = -1L;
    private volatile ScheduledFuture<?> heartbeatTask;
    private volatile ScheduledFuture<?> watchdog;
    private volatile int reconnectAttempts;
    private volatile boolean fatal;
    private volatile boolean tokenRefreshed;
    private volatile boolean memberEventsEnabled;
    private volatile String state = "STOPPED";
    private volatile long readyAt;
    private volatile String botName;
    private volatile String lastError;

    public GatewayClient(NewMCBotPlugin plugin, PluginConfig config, AccessTokenManager tokens,
                         QqApi api, QqEventHandler handler, OkHttpClient http) {
        this.plugin = plugin;
        this.config = config;
        this.tokens = tokens;
        this.api = api;
        this.handler = handler;
        this.http = http;
        this.scheduler = Executors.newScheduledThreadPool(2, namedFactory("NewMCBot-Gateway"));
        this.dispatcher = Executors.newSingleThreadExecutor(namedFactory("NewMCBot-Event"));
        this.memberEventsEnabled = (config.intents() & (1L << 24)) != 0;
    }

    public void start() {
        if (!running.compareAndSet(false, true)) {
            return;
        }
        fatal = false;
        reconnectAttempts = 0;
        setState("CONNECTING");
        connect();
    }

    public void stop() {
        running.set(false);
        cancel(heartbeatTask);
        cancel(watchdog);
        ready = false;
        closeSocket();
        setState("STOPPED");
    }

    public void shutdown() {
        stop();
        scheduler.shutdownNow();
        dispatcher.shutdownNow();
    }

    public boolean isReady() {
        return ready;
    }

    public String state() {
        return state;
    }

    public String lastError() {
        return lastError;
    }

    public String sessionId() {
        return sessionId;
    }

    public long readyAt() {
        return readyAt;
    }

    public String botName() {
        return botName;
    }

    public int reconnectAttempts() {
        return reconnectAttempts;
    }

    public boolean memberEventsEnabled() {
        return memberEventsEnabled;
    }

    // ------------------------------------------------------------------
    // 连接
    // ------------------------------------------------------------------

    private void connect() {
        if (!running.get() || fatal) {
            return;
        }
        if (!connecting.compareAndSet(false, true)) {
            return;
        }
        try {
            String url = api.getGatewayUrl();
            setState(sessionId != null ? "RESUMING" : "CONNECTING");
            Request request = new Request.Builder().url(url).build();
            socket = http.newWebSocket(request, new Listener());
            startWatchdog();
        } catch (Exception e) {
            lastError = e.getMessage();
            api.invalidateGateway();
            plugin.getLogger().warning("[QQ] 获取网关失败: " + e.getMessage());
            scheduleReconnect(-1);
        } finally {
            connecting.set(false);
        }
    }

    private void startWatchdog() {
        cancel(watchdog);
        watchdog = scheduler.schedule(() -> {
            if (running.get() && !ready && !fatal) {
                plugin.getLogger().warning("[QQ] 鉴权超时，重连");
                closeSocket();
                scheduleReconnect(0);
            }
        }, 20, TimeUnit.SECONDS);
    }

    private void scheduleReconnect() {
        scheduleReconnect(-1);
    }

    private void scheduleReconnect(long delayMs) {
        if (!running.get() || fatal) {
            return;
        }
        if (!reconnectScheduled.compareAndSet(false, true)) {
            return;
        }
        ready = false;
        setState("RECONNECTING");
        long delay;
        if (delayMs >= 0) {
            delay = delayMs;
        } else {
            int attempt = Math.min(reconnectAttempts++, 6);
            delay = Math.min(1000L << attempt, 60_000L)
                    + ThreadLocalRandom.current().nextLong(0, 500L);
        }
        scheduler.schedule(() -> {
            reconnectScheduled.set(false);
            connect();
        }, delay, TimeUnit.MILLISECONDS);
    }

    private void reconnectNow() {
        ready = false;
        closeSocket();
        if (!running.get() || fatal) {
            return;
        }
        scheduler.execute(this::connect);
    }

    private void closeSocket() {
        WebSocket current = socket;
        socket = null;
        if (current != null) {
            try {
                current.close(1000, "client");
            } catch (Exception ignored) {
                // ignore
            }
        }
    }

    private void setState(String newState) {
        if (!newState.equals(state)) {
            state = newState;
            plugin.getLogger().info("[QQ] 状态: " + newState);
        }
    }

    // ------------------------------------------------------------------
    // 下行处理
    // ------------------------------------------------------------------

    private final class Listener extends WebSocketListener {

        @Override
        public void onOpen(WebSocket webSocket, Response response) {
            plugin.getLogger().info("[QQ] WebSocket 已连接，等待 Hello");
        }

        @Override
        public void onMessage(WebSocket webSocket, String text) {
            try {
                JsonObject payload = JsonParser.parseString(text).getAsJsonObject();
                handlePayload(payload);
            } catch (Exception e) {
                plugin.getLogger().log(Level.WARNING, "[QQ] 解析下行消息失败", e);
            }
        }

        @Override
        public void onClosing(WebSocket webSocket, int code, String reason) {
            plugin.getLogger().info("[QQ] WebSocket 关闭中 code=" + code + " reason=" + reason);
        }

        @Override
        public void onClosed(WebSocket webSocket, int code, String reason) {
            plugin.getLogger().info("[QQ] WebSocket 已关闭 code=" + code + " reason=" + reason);
            if (webSocket == socket) {
                socket = null;
            }
            ready = false;
            if (!running.get()) {
                return;
            }
            if (code == 4004) {
                handleTokenInvalid();
                return;
            }
            if (code == 4013) {
                fatal("intents 值非法（close=4013），请检查 bot.intents");
                return;
            }
            if (code == 4014) {
                if (memberEventsEnabled) {
                    memberEventsEnabled = false;
                    sessionId = null;
                    seq = -1L;
                    plugin.getLogger().severe("[QQ] 未获 GROUP_MEMBER_EVENT(1<<24) 权限，已降级为仅群消息；"
                            + "退群自动解绑不可用，其余绑定功能正常");
                    scheduleReconnect(1000);
                    return;
                }
                fatal("intents 未授权（close=4014），请确认开放平台已开通对应事件权限");
                return;
            }
            if (code == 4914 || code == 4915) {
                fatal("分片参数被服务端拒绝（close=" + code + "）");
                return;
            }
            scheduleReconnect();
        }

        @Override
        public void onFailure(WebSocket webSocket, Throwable throwable, Response response) {
            if (webSocket == socket) {
                socket = null;
            }
            ready = false;
            if (!running.get()) {
                return;
            }
            lastError = throwable.getMessage();
            plugin.getLogger().warning("[QQ] WebSocket 异常: "
                    + throwable.getClass().getSimpleName() + " " + throwable.getMessage());
            scheduleReconnect();
        }
    }

    private void handlePayload(JsonObject payload) {
        int op = Json.intValue(payload, "op", -1);
        switch (op) {
            case 10 -> handleHello(payload.getAsJsonObject("d"));
            case 11 -> {
                // heartbeat ack
            }
            case 0 -> handleDispatch(payload);
            case 7 -> {
                plugin.getLogger().info("[QQ] 服务端要求重连");
                reconnectNow();
            }
            case 9 -> {
                plugin.getLogger().info("[QQ] 会话失效，重新鉴权");
                sessionId = null;
                seq = -1L;
                reconnectNow();
            }
            default -> {
                // ignore
            }
        }
    }

    private void handleHello(JsonObject data) {
        int interval = Json.intValue(data, "heartbeat_interval", 30000);
        startHeartbeat(Math.max(5000, interval));
        if (sessionId != null && seq >= 0) {
            sendResume();
        } else {
            sendIdentify();
        }
    }

    private void startHeartbeat(int intervalMs) {
        cancel(heartbeatTask);
        heartbeatTask = scheduler.scheduleAtFixedRate(() -> {
            WebSocket current = socket;
            if (current == null || !running.get()) {
                return;
            }
            JsonObject payload = new JsonObject();
            payload.addProperty("op", 1);
            if (seq >= 0) {
                payload.addProperty("d", seq);
            } else {
                payload.add("d", JsonNull.INSTANCE);
            }
            current.send(payload.toString());
        }, intervalMs, intervalMs, TimeUnit.MILLISECONDS);
    }

    private void sendIdentify() {
        String token;
        try {
            token = tokens.getToken();
        } catch (IOException e) {
            lastError = e.getMessage();
            plugin.getLogger().warning("[QQ] 获取 access_token 失败: " + e.getMessage());
            scheduleReconnect();
            return;
        }

        JsonObject d = new JsonObject();
        d.addProperty("token", "QQBot " + token);
        long intents = memberEventsEnabled ? config.intents() : config.intents() & ~(1L << 24);
        d.addProperty("intents", intents);
        JsonArray shard = new JsonArray();
        shard.add(0);
        shard.add(1);
        d.add("shard", shard);

        JsonObject properties = new JsonObject();
        properties.addProperty("$os", OS_NAME);
        properties.addProperty("$browser", "newmcbot");
        properties.addProperty("$device", "newmcbot");
        d.add("properties", properties);

        JsonObject payload = new JsonObject();
        payload.addProperty("op", 2);
        payload.add("d", d);
        send(payload);
    }

    private void sendResume() {
        String token;
        try {
            token = tokens.getToken();
        } catch (IOException e) {
            lastError = e.getMessage();
            plugin.getLogger().warning("[QQ] 获取 access_token 失败: " + e.getMessage());
            scheduleReconnect();
            return;
        }

        JsonObject d = new JsonObject();
        d.addProperty("token", "QQBot " + token);
        d.addProperty("session_id", sessionId);
        d.addProperty("seq", seq);

        JsonObject payload = new JsonObject();
        payload.addProperty("op", 6);
        payload.add("d", d);
        send(payload);
    }

    private void send(JsonObject payload) {
        WebSocket current = socket;
        if (current == null) {
            plugin.getLogger().warning("[QQ] 发送失败：WebSocket 未连接");
            return;
        }
        current.send(payload.toString());
    }

    private void handleDispatch(JsonObject payload) {
        long s = Json.longValue(payload, "s", -1L);
        if (s >= 0) {
            seq = s;
        }
        String type = Json.str(payload, "t");
        if (type == null) {
            return;
        }
        JsonObject d = payload.has("d") && payload.get("d").isJsonObject()
                ? payload.getAsJsonObject("d") : new JsonObject();

        if ("READY".equals(type)) {
            handleReady(d);
            return;
        }
        if ("RESUMED".equals(type)) {
            handleResumed();
            return;
        }
        if (!ready) {
            return;
        }
        dispatchEvent(type, d);
    }

    private void handleReady(JsonObject d) {
        sessionId = Json.str(d, "session_id");
        JsonObject user = d.has("user") && d.get("user").isJsonObject()
                ? d.getAsJsonObject("user") : null;
        String name = user == null ? null : Json.str(user, "username");
        if (name != null && !name.isBlank()) {
            botName = name;
        }
        ready = true;
        readyAt = System.currentTimeMillis();
        reconnectAttempts = 0;
        tokenRefreshed = false;
        cancel(watchdog);
        setState("READY");
        plugin.getLogger().info("[QQ] 已就绪，机器人: " + (botName == null ? "未知" : botName));
        safeHandler(() -> handler.onReady(botName));
    }

    private void handleResumed() {
        ready = true;
        readyAt = System.currentTimeMillis();
        reconnectAttempts = 0;
        tokenRefreshed = false;
        cancel(watchdog);
        setState("READY");
        plugin.getLogger().info("[QQ] 会话已恢复");
        safeHandler(() -> handler.onReady(botName));
    }

    private void dispatchEvent(String type, JsonObject d) {
        dispatcher.execute(() -> {
            try {
                switch (type) {
                    case "GROUP_AT_MESSAGE_CREATE" -> {
                        String id = Json.str(d, "id");
                        String group = Json.str(d, "group_openid");
                        String content = Json.str(d, "content");
                        JsonObject author = d.has("author") && d.get("author").isJsonObject()
                                ? d.getAsJsonObject("author") : null;
                        String member = author == null ? null
                                : firstNonBlank(Json.str(author, "member_openid"), Json.str(author, "id"));
                        String nickname = author == null ? null : Json.str(author, "member_nickname");
                        handler.onGroupAtMessage(group, member, content, id, nickname);
                    }
                    case "GROUP_MEMBER_REMOVE" -> handler.onGroupMemberRemove(
                            Json.str(d, "group_openid"), Json.str(d, "member_openid"));
                    case "GROUP_ADD_ROBOT" -> handler.onGroupAddRobot(
                            Json.str(d, "group_openid"), Json.str(d, "op_member_openid"));
                    case "GROUP_DEL_ROBOT" -> handler.onGroupDelRobot(Json.str(d, "group_openid"));
                    default -> {
                        // 不关心的事件
                    }
                }
            } catch (Exception e) {
                plugin.getLogger().log(Level.WARNING, "[QQ] 事件处理失败: " + type, e);
            }
        });
    }

    private void handleTokenInvalid() {
        if (!tokenRefreshed) {
            tokenRefreshed = true;
            tokens.invalidate();
            api.invalidateGateway();
            plugin.getLogger().warning("[QQ] access_token 失效，刷新后重连");
            scheduleReconnect(1000);
            return;
        }
        fatal("access_token 无效，请检查 bot.app-id / bot.app-secret");
    }

    private void fatal(String reason) {
        fatal = true;
        ready = false;
        lastError = reason;
        setState("FATAL");
        plugin.getLogger().severe("[QQ] " + reason);
        safeHandler(() -> handler.onFatal(reason));
        closeSocket();
    }

    private void safeHandler(Runnable runnable) {
        try {
            runnable.run();
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "[QQ] 回调异常", e);
        }
    }

    private void cancel(ScheduledFuture<?> future) {
        if (future != null) {
            future.cancel(false);
        }
    }

    private static String firstNonBlank(String first, String second) {
        if (first != null && !first.isBlank()) {
            return first;
        }
        return second;
    }

    private static ThreadFactory namedFactory(String prefix) {
        AtomicInteger counter = new AtomicInteger();
        return runnable -> {
            Thread thread = new Thread(runnable, prefix + "-" + counter.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        };
    }
}

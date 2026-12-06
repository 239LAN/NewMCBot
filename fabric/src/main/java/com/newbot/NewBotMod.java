package com.newbot;

import com.newbot.binding.AttemptGuard;
import com.newbot.binding.BindingService;
import com.newbot.binding.CodeService;
import com.newbot.binding.RateLimiter;
import com.newbot.command.NewBotCommand;
import com.newbot.config.PluginConfig;
import com.newbot.qq.AccessTokenManager;
import com.newbot.qq.BotEventHandler;
import com.newbot.qq.GatewayClient;
import com.newbot.qq.QqApi;
import com.newbot.storage.SqlStorage;
import com.newbot.storage.Storage;
import com.newbot.util.Scheduler;
import com.newbot.util.Text;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import okhttp3.OkHttpClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

public final class NewBotMod implements ModInitializer {

    public static final Logger LOGGER = LoggerFactory.getLogger("NewBot");

    private static volatile NewBotMod instance;
    private static volatile MinecraftServer server;

    private volatile PluginConfig config;
    private Storage storage;
    private BindingService bindingService;
    private CodeService codeService;
    private RateLimiter rateLimiter;
    private AttemptGuard attemptGuard;

    private OkHttpClient http;
    private AccessTokenManager tokens;
    private volatile QqApi api;
    private volatile GatewayClient gateway;

    private String instanceId;
    private volatile boolean leaseHeld;
    private volatile boolean leaseBlocked;
    private volatile boolean storageFailed;
    private volatile boolean started;
    private volatile String botName;

    private final Map<String, Long> recentGroups = new ConcurrentHashMap<>();
    private final Set<String> failOpenPlayers = ConcurrentHashMap.newKeySet();
    private final Map<String, AtomicInteger> msgSeq = new ConcurrentHashMap<>();

    public static NewBotMod get() {
        return instance;
    }

    public static MinecraftServer server() {
        return server;
    }

    @Override
    public void onInitialize() {
        instance = this;
        instanceId = UUID.randomUUID().toString();
        loadConfig();

        http = new OkHttpClient.Builder()
                .connectTimeout(10, TimeUnit.SECONDS)
                .writeTimeout(10, TimeUnit.SECONDS)
                .readTimeout(0, TimeUnit.SECONDS)
                .pingInterval(30, TimeUnit.SECONDS)
                .retryOnConnectionFailure(true)
                .build();

        CommandRegistrationCallback.EVENT.register(
                (dispatcher, buildContext, selection) -> NewBotCommand.register(dispatcher, this));

        ServerLifecycleEvents.SERVER_STARTING.register(this::onServerStarting);
        ServerLifecycleEvents.SERVER_STARTED.register(this::onServerStarted);
        ServerLifecycleEvents.SERVER_STOPPING.register(this::onServerStopping);
    }

    private void loadConfig() {
        try {
            config = PluginConfig.load(configFile());
        } catch (Exception e) {
            LOGGER.error("配置加载失败，使用默认配置", e);
            config = PluginConfig.defaults();
        }
    }

    private Path configDir() {
        return FabricLoader.getInstance().getConfigDir().resolve("NewBot");
    }

    private Path configFile() {
        return configDir().resolve("config.yml");
    }

    private void onServerStarting(MinecraftServer minecraftServer) {
        server = minecraftServer;
        try {
            storage = createStorage();
            storage.init();
        } catch (Exception e) {
            storageFailed = true;
            LOGGER.error("存储初始化失败，绑定门禁将拒绝所有未绑定玩家", e);
            return;
        }
        bindingService = new BindingService(this, storage);
        bindingService.load();
        codeService = new CodeService(config);
        rateLimiter = new RateLimiter(config.rateLimitPerMinute());
        attemptGuard = new AttemptGuard(config.codeMaxAttempts(), 600_000L);
    }

    private void onServerStarted(MinecraftServer minecraftServer) {
        server = minecraftServer;
        started = true;
        if (storageFailed) {
            LOGGER.error("存储不可用，QQ 功能未启动");
        } else {
            startBot();
            scheduleTasks();
        }
        LOGGER.info("已启用 | 群={} | 存储={} | fail-mode={}",
                config.groupOpenid().isEmpty() ? "未配置" : config.groupOpenid(),
                config.describeStorage(), config.failMode());
    }

    private void onServerStopping(MinecraftServer minecraftServer) {
        started = false;
        GatewayClient current = gateway;
        gateway = null;
        if (current != null) {
            current.shutdown();
        }
        if (leaseHeld && storage != null && config != null) {
            storage.releaseLease(config.appId(), instanceId);
            leaseHeld = false;
        }
        if (storage != null) {
            storage.close();
            storage = null;
        }
        Scheduler.shutdown();
        LOGGER.info("已关闭");
    }

    private Storage createStorage() throws IOException {
        PluginConfig cfg = config;
        if (cfg.storageType() == PluginConfig.StorageType.MYSQL) {
            String url = "jdbc:mysql://" + cfg.mysqlHost() + ":" + cfg.mysqlPort() + "/"
                    + cfg.mysqlDatabase()
                    + "?useSSL=false&useUnicode=true&characterEncoding=utf8&serverTimezone=UTC"
                    + "&allowPublicKeyRetrieval=true";
            return new SqlStorage(LOGGER, url, cfg.mysqlUsername(), cfg.mysqlPassword(),
                    true, cfg.tablePrefix());
        }
        Path dir = configDir();
        Files.createDirectories(dir);
        File file = new File(dir.toFile(), "bindings.db");
        return new SqlStorage(LOGGER, "jdbc:sqlite:" + file.getAbsolutePath(),
                null, null, false, "");
    }

    private void startBot() {
        PluginConfig cfg = config;
        if (cfg.appId().isEmpty() || cfg.appSecret().isEmpty()) {
            LOGGER.warn("未配置 bot.app-id / bot.app-secret，QQ 功能未启动");
            return;
        }
        if (storage == null) {
            LOGGER.error("存储不可用，无法获取租约，QQ 功能未启动");
            return;
        }
        if (cfg.leaseEnabled()) {
            boolean acquired = storage.acquireLease(cfg.appId(), cfg.serverId(), instanceId,
                    cfg.leaseTtlSeconds() * 1000L);
            if (!acquired) {
                leaseBlocked = true;
                LOGGER.error("租约被占用：AppID {} 已在其他实例运行（{}），本实例不连接 QQ",
                        mask(cfg.appId()), storage.leaseStatus(cfg.appId()));
                return;
            }
            leaseHeld = true;
        }

        tokens = new AccessTokenManager(http, cfg.appId(), cfg.appSecret());
        api = new QqApi(http, tokens, cfg.sandbox());
        gateway = new GatewayClient(this, cfg, tokens, api, new BotEventHandler(this), http);
        gateway.start();
    }

    private void scheduleTasks() {
        Scheduler.asyncTimer(() -> {
            if (codeService != null) {
                codeService.cleanup();
            }
            if (rateLimiter != null) {
                rateLimiter.cleanup();
            }
            if (attemptGuard != null) {
                attemptGuard.cleanup();
            }
        }, 60_000L, 60_000L);

        PluginConfig cfg = config;
        long renewMillis = Math.max(10_000L, cfg.leaseRenewSeconds() * 1000L);
        Scheduler.asyncTimer(() -> {
            PluginConfig currentConfig = config;
            GatewayClient currentGateway = gateway;
            if (!leaseHeld || currentConfig == null || currentGateway == null || storage == null) {
                return;
            }
            boolean renewed = storage.renewLease(currentConfig.appId(), instanceId,
                    currentConfig.leaseTtlSeconds() * 1000L);
            if (!renewed) {
                LOGGER.error("租约续期失败，停止 QQ 连接（可能被其他实例抢占）");
                currentGateway.stop();
                leaseHeld = false;
            }
        }, renewMillis, renewMillis);
    }

    public void reloadAll(CommandSourceStack source) {
        PluginConfig old = config;
        loadConfig();
        PluginConfig fresh = config;
        if (!old.describeStorage().equals(fresh.describeStorage())) {
            source.sendSuccess(() -> net.minecraft.network.chat.Component.literal(
                    "storage 配置变更需要重启服务器才生效"), false);
        }

        GatewayClient current = gateway;
        gateway = null;
        if (current != null) {
            current.shutdown();
        }
        if (leaseHeld && storage != null) {
            storage.releaseLease(old.appId(), instanceId);
            leaseHeld = false;
        }
        leaseBlocked = false;
        api = null;
        tokens = null;

        codeService = new CodeService(fresh);
        rateLimiter = new RateLimiter(fresh.rateLimitPerMinute());
        attemptGuard = new AttemptGuard(fresh.codeMaxAttempts(), 600_000L);

        startBot();
        source.sendSuccess(() -> net.minecraft.network.chat.Component.literal("§a配置已重载"), false);
    }

    public void replyToGroup(String groupOpenid, String messageId, String content) {
        QqApi currentApi = api;
        if (currentApi == null || messageId == null || messageId.isBlank()
                || content == null || content.isBlank()) {
            return;
        }
        AtomicInteger counter = msgSeq.computeIfAbsent(messageId, key -> new AtomicInteger());
        int seq = counter.incrementAndGet();
        String text = Text.trimTo(content, 500);
        Scheduler.async(() -> {
            if (!currentApi.sendGroupMessage(groupOpenid, text, messageId, seq)) {
                LOGGER.warn("[QQ] 被动回复失败 msg_id={} seq={}", messageId, seq);
            }
        });
        if (msgSeq.size() > 800) {
            msgSeq.clear();
        }
    }

    public boolean isBotReady() {
        GatewayClient current = gateway;
        return current != null && current.isReady();
    }

    public boolean memberEventsEnabled() {
        GatewayClient current = gateway;
        if (current != null) {
            return current.memberEventsEnabled();
        }
        return (config.intents() & (1L << 24)) != 0;
    }

    public String botState() {
        PluginConfig cfg = config;
        if (cfg.appId().isEmpty()) {
            return "DISABLED（未配置 AppID）";
        }
        if (storageFailed) {
            return "STORAGE_FAILED（存储不可用）";
        }
        if (leaseBlocked) {
            return "LEASE_BLOCKED（被其他实例占用）";
        }
        GatewayClient current = gateway;
        if (current == null) {
            return "STOPPED";
        }
        return current.state();
    }

    public String lastBotError() {
        GatewayClient current = gateway;
        return current == null ? null : current.lastError();
    }

    public String botDisplayName() {
        if (!config.botName().isEmpty()) {
            return config.botName();
        }
        String fromGateway = botName;
        if (fromGateway != null && !fromGateway.isBlank()) {
            return fromGateway;
        }
        return "机器人";
    }

    public String leaseStatus() {
        if (storage == null || config == null || config.appId().isEmpty()) {
            return "n/a";
        }
        String status = storage.leaseStatus(config.appId());
        if (leaseHeld) {
            return status + "（本实例持有）";
        }
        if (leaseBlocked) {
            return status + "（被其他实例占用）";
        }
        return status;
    }

    public void onBotReady(String name) {
        if (name != null && !name.isBlank()) {
            botName = name;
        }
    }

    public void recordFailOpen(String playerName) {
        if (failOpenPlayers.add(playerName)) {
            LOGGER.warn("[fail-open] 放行未绑定玩家 {}（机器人未就绪）", playerName);
            if (storage != null) {
                storage.log("FAIL_OPEN", "", playerName, "system", "bot not ready");
            }
        }
    }

    public void rememberGroup(String groupOpenid) {
        if (groupOpenid == null || groupOpenid.isBlank()) {
            return;
        }
        Long previous = recentGroups.put(groupOpenid, System.currentTimeMillis());
        if (previous == null) {
            String hint = config.groupOpenid().isEmpty()
                    ? "（如为目标群，请填入 config.yml 的 group.openid）" : "";
            LOGGER.info("[QQ] 发现群 group_openid={}{}", groupOpenid, hint);
        }
    }

    public Map<String, Long> recentGroups() {
        List<Map.Entry<String, Long>> entries = new ArrayList<>(recentGroups.entrySet());
        entries.sort((a, b) -> Long.compare(b.getValue(), a.getValue()));
        Map<String, Long> result = new LinkedHashMap<>();
        for (int i = 0; i < Math.min(10, entries.size()); i++) {
            Map.Entry<String, Long> entry = entries.get(i);
            result.put(entry.getKey(), entry.getValue());
        }
        return result;
    }

    public PluginConfig config() {
        return config;
    }

    public BindingService bindingService() {
        return bindingService;
    }

    public CodeService codeService() {
        return codeService;
    }

    public RateLimiter rateLimiter() {
        return rateLimiter;
    }

    public AttemptGuard attemptGuard() {
        return attemptGuard;
    }

    public String instanceId() {
        return instanceId;
    }

    public boolean storageFailed() {
        return storageFailed;
    }

    public boolean started() {
        return started;
    }

    private String mask(String value) {
        if (value == null || value.length() <= 4) {
            return "****";
        }
        return value.substring(0, 4) + "****" + value.substring(value.length() - 2);
    }
}

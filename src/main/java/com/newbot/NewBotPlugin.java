package com.newbot;

import com.newbot.binding.AttemptGuard;
import com.newbot.binding.BindingService;
import com.newbot.binding.CodeService;
import com.newbot.binding.RateLimiter;
import com.newbot.command.NewBotCommand;
import com.newbot.config.PluginConfig;
import com.newbot.gate.LoginListener;
import com.newbot.qq.AccessTokenManager;
import com.newbot.qq.BotEventHandler;
import com.newbot.qq.GatewayClient;
import com.newbot.qq.QqApi;
import com.newbot.storage.SqlStorage;
import com.newbot.storage.Storage;
import com.newbot.util.Scheduler;
import com.newbot.util.Text;
import okhttp3.OkHttpClient;
import org.bukkit.ChatColor;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Level;

public final class NewBotPlugin extends JavaPlugin {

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
    private volatile String botName;

    private final Map<String, Long> recentGroups = new ConcurrentHashMap<>();
    private final Set<String> failOpenPlayers = ConcurrentHashMap.newKeySet();
    private final Map<String, AtomicInteger> msgSeq = new ConcurrentHashMap<>();

    @Override
    public void onEnable() {
        instanceId = UUID.randomUUID().toString();
        if (Scheduler.isFolia()) {
            getLogger().info("检测到 Folia，已启用区域调度器适配");
        }
        saveDefaultConfig();
        config = PluginConfig.load(getConfig());

        http = new OkHttpClient.Builder()
                .connectTimeout(10, TimeUnit.SECONDS)
                .writeTimeout(10, TimeUnit.SECONDS)
                .readTimeout(0, TimeUnit.SECONDS)
                .pingInterval(30, TimeUnit.SECONDS)
                .retryOnConnectionFailure(true)
                .build();

        try {
            storage = createStorage();
            storage.init();
        } catch (Exception e) {
            getLogger().log(Level.SEVERE, "存储初始化失败，插件将禁用", e);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        bindingService = new BindingService(this, storage);
        bindingService.load();
        codeService = new CodeService(config);
        rateLimiter = new RateLimiter(config.rateLimitPerMinute());
        attemptGuard = new AttemptGuard(config.codeMaxAttempts(), 600_000L);

        getServer().getPluginManager().registerEvents(new LoginListener(this), this);
        NewBotCommand command = new NewBotCommand(this);
        if (getCommand("newbot") != null) {
            getCommand("newbot").setExecutor(command);
            getCommand("newbot").setTabCompleter(command);
        }

        startBot();
        scheduleTasks();

        getLogger().info("已启用 | 群="
                + (config.groupOpenid().isEmpty() ? "未配置" : config.groupOpenid())
                + " | 存储=" + config.describeStorage()
                + " | fail-mode=" + config.failMode());
    }

    @Override
    public void onDisable() {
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
        getLogger().info("已关闭");
    }

    private Storage createStorage() {
        PluginConfig cfg = config;
        if (cfg.storageType() == PluginConfig.StorageType.MYSQL) {
            String url = "jdbc:mysql://" + cfg.mysqlHost() + ":" + cfg.mysqlPort() + "/"
                    + cfg.mysqlDatabase()
                    + "?useSSL=false&useUnicode=true&characterEncoding=utf8&serverTimezone=UTC"
                    + "&allowPublicKeyRetrieval=true";
            return new SqlStorage(getLogger(), url, cfg.mysqlUsername(), cfg.mysqlPassword(),
                    true, cfg.tablePrefix());
        }
        File file = new File(getDataFolder(), "bindings.db");
        return new SqlStorage(getLogger(), "jdbc:sqlite:" + file.getAbsolutePath(),
                null, null, false, "");
    }

    private void startBot() {
        PluginConfig cfg = config;
        if (cfg.appId().isEmpty() || cfg.appSecret().isEmpty()) {
            getLogger().warning("未配置 bot.app-id / bot.app-secret，QQ 功能未启动");
            return;
        }
        if (cfg.leaseEnabled()) {
            boolean acquired = storage.acquireLease(cfg.appId(), cfg.serverId(), instanceId,
                    cfg.leaseTtlSeconds() * 1000L);
            if (!acquired) {
                leaseBlocked = true;
                getLogger().severe("租约被占用：AppID " + mask(cfg.appId())
                        + " 已在其他实例运行（" + storage.leaseStatus(cfg.appId())
                        + "），本实例不连接 QQ");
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
        Scheduler.asyncTimer(this, () -> {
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

        long renewMillis = Math.max(10_000L, config.leaseRenewSeconds() * 1000L);
        Scheduler.asyncTimer(this, () -> {
            PluginConfig cfg = config;
            GatewayClient current = gateway;
            if (!leaseHeld || cfg == null || current == null) {
                return;
            }
            boolean renewed = storage.renewLease(cfg.appId(), instanceId, cfg.leaseTtlSeconds() * 1000L);
            if (!renewed) {
                getLogger().severe("租约续期失败，停止 QQ 连接（可能被其他实例抢占）");
                current.stop();
                leaseHeld = false;
            }
        }, renewMillis, renewMillis);
    }

    public void reloadAll(CommandSender sender) {
        PluginConfig old = config;
        reloadConfig();
        PluginConfig fresh = PluginConfig.load(getConfig());
        if (!old.describeStorage().equals(fresh.describeStorage())) {
            sender.sendMessage(ChatColor.RED + "storage 配置变更需要重启服务器才生效");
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

        config = fresh;
        codeService = new CodeService(fresh);
        rateLimiter = new RateLimiter(fresh.rateLimitPerMinute());
        attemptGuard = new AttemptGuard(fresh.codeMaxAttempts(), 600_000L);

        startBot();
        sender.sendMessage(ChatColor.GREEN + "配置已重载");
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
        Scheduler.async(this, () -> {
            if (!currentApi.sendGroupMessage(groupOpenid, text, messageId, seq)) {
                getLogger().warning("[QQ] 被动回复失败 msg_id=" + messageId + " seq=" + seq);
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
            getLogger().warning("[fail-open] 放行未绑定玩家 " + playerName + "（机器人未就绪）");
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
            getLogger().info("[QQ] 发现群 group_openid=" + groupOpenid + hint);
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

    private String mask(String value) {
        if (value == null || value.length() <= 4) {
            return "****";
        }
        return value.substring(0, 4) + "****" + value.substring(value.length() - 2);
    }
}

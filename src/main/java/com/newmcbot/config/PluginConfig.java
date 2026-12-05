package com.newmcbot.config;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * 配置快照。reload 时整体替换，运行期只读。
 */
public final class PluginConfig {

    public enum FailMode {
        OPEN, CLOSED
    }

    public enum StorageType {
        SQLITE, MYSQL
    }

    private final String serverId;
    private final String appId;
    private final String appSecret;
    private final boolean sandbox;
    private final String botName;
    private final long intents;

    private final String groupOpenid;
    private final String groupNumber;

    private final int maxAccounts;
    private final int codeLength;
    private final long codeTtlSeconds;
    private final int codeMaxAttempts;
    private final int rateLimitPerMinute;

    private final String bypassPermission;
    private final boolean exemptOps;
    private final FailMode failMode;
    private final boolean kickOnUnbind;
    private final String kickMessageTemplate;
    private final String serviceUnavailableTemplate;

    private final StorageType storageType;
    private final String mysqlHost;
    private final int mysqlPort;
    private final String mysqlDatabase;
    private final String mysqlUsername;
    private final String mysqlPassword;
    private final String tablePrefix;

    private final boolean leaseEnabled;
    private final long leaseTtlSeconds;
    private final long leaseRenewSeconds;

    private final Map<String, String> messages;

    private PluginConfig(FileConfiguration c) {
        this.serverId = c.getString("server-id", "mc-1").trim();
        this.appId = c.getString("bot.app-id", "").trim();
        this.appSecret = resolveSecret(c.getString("bot.app-secret", ""));
        this.sandbox = c.getBoolean("bot.sandbox", false);
        this.botName = c.getString("bot.name", "").trim();
        this.intents = c.getLong("bot.intents", 50331648L);

        this.groupOpenid = c.getString("group.openid", "").trim();
        this.groupNumber = c.getString("group.number", "").trim();

        this.maxAccounts = Math.max(1, c.getInt("binding.max-accounts", 2));
        this.codeLength = Math.max(4, Math.min(16, c.getInt("binding.code-length", 8)));
        this.codeTtlSeconds = Math.max(30, c.getLong("binding.code-ttl-seconds", 600));
        this.codeMaxAttempts = Math.max(1, c.getInt("binding.code-max-attempts", 5));
        this.rateLimitPerMinute = Math.max(1, c.getInt("binding.rate-limit-per-minute", 5));

        this.bypassPermission = c.getString("gate.bypass-permission", "newmcbot.bypass");
        this.exemptOps = c.getBoolean("gate.exempt-ops", true);
        this.failMode = "open".equalsIgnoreCase(c.getString("gate.fail-mode", "closed"))
                ? FailMode.OPEN : FailMode.CLOSED;
        this.kickOnUnbind = c.getBoolean("gate.kick-on-unbind", false);
        this.kickMessageTemplate = c.getString("gate.kick-message",
                "你还未绑定QQ\n请加入QQ群{group}\n发送@{bot} 绑定 {code}");
        this.serviceUnavailableTemplate = c.getString("gate.service-unavailable-message",
                "绑定服务暂不可用\n请联系管理员");

        this.storageType = "mysql".equalsIgnoreCase(c.getString("storage.type", "sqlite"))
                ? StorageType.MYSQL : StorageType.SQLITE;
        this.mysqlHost = c.getString("storage.mysql.host", "127.0.0.1").trim();
        this.mysqlPort = c.getInt("storage.mysql.port", 3306);
        this.mysqlDatabase = c.getString("storage.mysql.database", "newmcbot").trim();
        this.mysqlUsername = c.getString("storage.mysql.username", "root").trim();
        this.mysqlPassword = c.getString("storage.mysql.password", "");
        String prefix = c.getString("storage.mysql.table-prefix", "newmcbot_");
        this.tablePrefix = prefix == null ? "newmcbot_" : prefix.replaceAll("[^A-Za-z0-9_]", "");

        this.leaseEnabled = c.getBoolean("lease.enabled", true);
        this.leaseTtlSeconds = Math.max(30, c.getLong("lease.ttl-seconds", 90));
        this.leaseRenewSeconds = Math.max(10, c.getLong("lease.renew-seconds", 30));

        Map<String, String> msg = new HashMap<>(DEFAULT_MESSAGES);
        ConfigurationSection section = c.getConfigurationSection("messages");
        if (section != null) {
            for (String key : section.getKeys(false)) {
                String value = section.getString(key);
                if (value != null) {
                    msg.put(key, value);
                }
            }
        }
        this.messages = Map.copyOf(msg);
    }

    public static PluginConfig load(FileConfiguration configuration) {
        return new PluginConfig(configuration);
    }

    /**
     * 支持 ${ENV_NAME} 形式从环境变量/系统属性读取，避免密钥落盘。
     */
    private static String resolveSecret(String raw) {
        if (raw == null) {
            return "";
        }
        String value = raw.trim();
        if (value.startsWith("${") && value.endsWith("}")) {
            String key = value.substring(2, value.length() - 1).trim();
            String env = System.getenv(key);
            if (env == null) {
                env = System.getProperty(key);
            }
            return env == null ? "" : env.trim();
        }
        return value;
    }

    public String serverId() {
        return serverId;
    }

    public String appId() {
        return appId;
    }

    public String appSecret() {
        return appSecret;
    }

    public boolean sandbox() {
        return sandbox;
    }

    public String botName() {
        return botName;
    }

    public long intents() {
        return intents;
    }

    public String groupOpenid() {
        return groupOpenid;
    }

    public String groupNumber() {
        return groupNumber;
    }

    public int maxAccounts() {
        return maxAccounts;
    }

    public int codeLength() {
        return codeLength;
    }

    public long codeTtlSeconds() {
        return codeTtlSeconds;
    }

    public int codeMaxAttempts() {
        return codeMaxAttempts;
    }

    public int rateLimitPerMinute() {
        return rateLimitPerMinute;
    }

    public String bypassPermission() {
        return bypassPermission;
    }

    public boolean exemptOps() {
        return exemptOps;
    }

    public FailMode failMode() {
        return failMode;
    }

    public boolean kickOnUnbind() {
        return kickOnUnbind;
    }

    public String kickMessageTemplate() {
        return kickMessageTemplate;
    }

    public StorageType storageType() {
        return storageType;
    }

    public String mysqlHost() {
        return mysqlHost;
    }

    public int mysqlPort() {
        return mysqlPort;
    }

    public String mysqlDatabase() {
        return mysqlDatabase;
    }

    public String mysqlUsername() {
        return mysqlUsername;
    }

    public String mysqlPassword() {
        return mysqlPassword;
    }

    public String tablePrefix() {
        return tablePrefix;
    }

    public boolean leaseEnabled() {
        return leaseEnabled;
    }

    public long leaseTtlSeconds() {
        return leaseTtlSeconds;
    }

    public long leaseRenewSeconds() {
        return leaseRenewSeconds;
    }

    public String message(String key) {
        return messages.getOrDefault(key, key);
    }

    public String format(String key, Map<String, String> variables) {
        return fill(message(key), variables);
    }

    public String kickMessage(String code, String botName) {
        Map<String, String> vars = new HashMap<>();
        vars.put("group", groupNumber.isEmpty() ? groupOpenid : groupNumber);
        vars.put("bot", botName == null || botName.isBlank() ? "机器人" : botName);
        vars.put("code", code);
        return fill(kickMessageTemplate, vars);
    }

    public String serviceUnavailableMessage() {
        return serviceUnavailableTemplate;
    }

    private static String fill(String template, Map<String, String> variables) {
        String result = template == null ? "" : template;
        for (Map.Entry<String, String> entry : variables.entrySet()) {
            result = result.replace("{" + entry.getKey() + "}", entry.getValue() == null ? "" : entry.getValue());
        }
        return result;
    }

    public String describeStorage() {
        if (storageType == StorageType.MYSQL) {
            return "mysql://" + mysqlHost + ":" + mysqlPort + "/" + mysqlDatabase + " (" + tablePrefix + "*)";
        }
        return "sqlite";
    }

    public String describeIntents() {
        return intents + " (1<<25=" + (intents & (1L << 25)) + ", 1<<24=" + (intents & (1L << 24)) + ")";
    }

    private static final Map<String, String> DEFAULT_MESSAGES;

    static {
        Map<String, String> m = new HashMap<>();
        m.put("bind-success", "绑定成功：{player}（{count}/{max}），请重新进入服务器");
        m.put("bind-already", "你已经绑定过 {player}（{count}/{max}）");
        m.put("bind-limit", "绑定失败：最多绑定 {max} 个账号，请先发送「解绑 游戏名」");
        m.put("bind-taken", "绑定失败：该游戏名已被其他QQ绑定，请联系管理员");
        m.put("bind-invalid-code", "验证码无效或已过期，请重新进入服务器获取");
        m.put("bind-usage", "用法：@机器人 绑定 验证码");
        m.put("bind-invalid-name", "绑定失败：游戏名格式不正确");
        m.put("unbind-success", "解绑成功：{player}");
        m.put("unbind-not-found", "解绑失败：你没有绑定该游戏名");
        m.put("unbind-usage", "用法：@机器人 解绑 游戏名");
        m.put("my-bindings", "你当前绑定：{list}（{count}/{max}）");
        m.put("my-bindings-empty", "你还没有绑定任何游戏名");
        m.put("help", "可用指令：绑定 验证码 / 解绑 游戏名 / 我的绑定");
        m.put("rate-limited", "操作太频繁，请稍后再试");
        DEFAULT_MESSAGES = Map.copyOf(m);
    }

    @Override
    public String toString() {
        return "PluginConfig{serverId='" + serverId + "', appId='" + appId + "', group='" + groupOpenid
                + "', maxAccounts=" + maxAccounts + ", failMode=" + failMode + ", storage=" + describeStorage() + '}';
    }

    public String normalizedServerId() {
        return serverId.toLowerCase(Locale.ROOT);
    }
}

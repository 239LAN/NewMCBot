package com.newbot.config;

import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 配置快照。reload 时整体替换，运行期只读。
 * Fabric 版使用 SnakeYAML 读取与 Paper 版相同的 config.yml 结构。
 */
public final class PluginConfig {

    public enum FailMode {
        OPEN, CLOSED
    }

    public enum StorageType {
        SQLITE, MYSQL
    }

    private final Map<String, Object> root;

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

    private final List<String> bypassPlayers;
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

    private PluginConfig(Map<String, Object> root) {
        this.root = root == null ? Map.of() : root;

        this.serverId = str("server-id", "mc-1");
        this.appId = str("bot.app-id", "");
        this.appSecret = resolveSecret(str("bot.app-secret", ""));
        this.sandbox = bool("bot.sandbox", false);
        this.botName = str("bot.name", "");
        this.intents = num("bot.intents", 50331648L);

        this.groupOpenid = str("group.openid", "");
        this.groupNumber = str("group.number", "");

        this.maxAccounts = Math.max(1, (int) num("binding.max-accounts", 2));
        this.codeLength = Math.max(4, Math.min(16, (int) num("binding.code-length", 8)));
        this.codeTtlSeconds = Math.max(30, num("binding.code-ttl-seconds", 600));
        this.codeMaxAttempts = Math.max(1, (int) num("binding.code-max-attempts", 5));
        this.rateLimitPerMinute = Math.max(1, (int) num("binding.rate-limit-per-minute", 5));

        List<String> bypass = new ArrayList<>();
        Object bypassRaw = raw("gate.bypass-players");
        if (bypassRaw instanceof List<?> list) {
            for (Object item : list) {
                if (item != null) {
                    bypass.add(String.valueOf(item).trim().toLowerCase(Locale.ROOT));
                }
            }
        }
        this.bypassPlayers = List.copyOf(bypass);
        this.exemptOps = bool("gate.exempt-ops", true);
        this.failMode = "open".equalsIgnoreCase(str("gate.fail-mode", "closed"))
                ? FailMode.OPEN : FailMode.CLOSED;
        this.kickOnUnbind = bool("gate.kick-on-unbind", false);
        this.kickMessageTemplate = str("gate.kick-message",
                "你还未绑定QQ\n请加入QQ群{group}\n发送@{bot} 绑定 {code}");
        this.serviceUnavailableTemplate = str("gate.service-unavailable-message",
                "绑定服务暂不可用\n请联系管理员");

        this.storageType = "mysql".equalsIgnoreCase(str("storage.type", "sqlite"))
                ? StorageType.MYSQL : StorageType.SQLITE;
        this.mysqlHost = str("storage.mysql.host", "127.0.0.1");
        this.mysqlPort = (int) num("storage.mysql.port", 3306);
        this.mysqlDatabase = str("storage.mysql.database", "newbot");
        this.mysqlUsername = str("storage.mysql.username", "root");
        this.mysqlPassword = str("storage.mysql.password", "");
        String prefix = str("storage.mysql.table-prefix", "newbot_");
        this.tablePrefix = prefix == null ? "newbot_" : prefix.replaceAll("[^A-Za-z0-9_]", "");

        this.leaseEnabled = bool("lease.enabled", true);
        this.leaseTtlSeconds = Math.max(30, num("lease.ttl-seconds", 90));
        this.leaseRenewSeconds = Math.max(10, num("lease.renew-seconds", 30));

        Map<String, String> msg = new HashMap<>(DEFAULT_MESSAGES);
        Object messagesRaw = raw("messages");
        if (messagesRaw instanceof Map<?, ?> section) {
            for (Map.Entry<?, ?> entry : section.entrySet()) {
                if (entry.getKey() != null && entry.getValue() != null) {
                    msg.put(String.valueOf(entry.getKey()), String.valueOf(entry.getValue()));
                }
            }
        }
        this.messages = Map.copyOf(msg);
    }

    public static PluginConfig defaults() {
        return new PluginConfig(Map.of());
    }

    public static PluginConfig load(Path file) throws IOException {
        if (!Files.exists(file)) {
            Files.createDirectories(file.getParent());
            try (InputStream in = PluginConfig.class.getResourceAsStream("/config.yml")) {
                if (in != null) {
                    Files.copy(in, file);
                } else {
                    Files.writeString(file, "server-id: \"mc-1\"\n", StandardCharsets.UTF_8);
                }
            }
        }
        LoaderOptions options = new LoaderOptions();
        options.setAllowDuplicateKeys(false);
        Yaml yaml = new Yaml(new SafeConstructor(options));
        try (Reader reader = new InputStreamReader(
                Files.newInputStream(file), StandardCharsets.UTF_8)) {
            Object loaded = yaml.load(reader);
            if (loaded instanceof Map<?, ?> map) {
                Map<String, Object> typed = new HashMap<>();
                for (Map.Entry<?, ?> entry : map.entrySet()) {
                    if (entry.getKey() != null) {
                        typed.put(String.valueOf(entry.getKey()), entry.getValue());
                    }
                }
                return new PluginConfig(typed);
            }
            return new PluginConfig(Map.of());
        }
    }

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

    @SuppressWarnings("unchecked")
    private Object raw(String path) {
        Object current = root;
        for (String part : path.split("\\.")) {
            if (!(current instanceof Map<?, ?> map)) {
                return null;
            }
            current = map.get(part);
        }
        return current;
    }

    private String str(String path, String def) {
        Object value = raw(path);
        return value == null ? def : String.valueOf(value).trim();
    }

    private boolean bool(String path, boolean def) {
        Object value = raw(path);
        if (value instanceof Boolean b) {
            return b;
        }
        if (value == null) {
            return def;
        }
        return Boolean.parseBoolean(String.valueOf(value));
    }

    private long num(String path, long def) {
        Object value = raw(path);
        if (value instanceof Number n) {
            return n.longValue();
        }
        if (value == null) {
            return def;
        }
        try {
            return Long.parseLong(String.valueOf(value).trim());
        } catch (NumberFormatException e) {
            return def;
        }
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

    public List<String> bypassPlayers() {
        return bypassPlayers;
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
            result = result.replace("{" + entry.getKey() + "}",
                    entry.getValue() == null ? "" : entry.getValue());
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
}

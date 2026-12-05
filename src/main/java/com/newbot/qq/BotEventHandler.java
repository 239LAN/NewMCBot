package com.newbot.qq;

import com.newbot.NewBotPlugin;
import com.newbot.binding.BindStatus;
import com.newbot.config.PluginConfig;
import com.newbot.model.Binding;
import com.newbot.model.VerificationCode;
import com.newbot.util.Scheduler;
import com.newbot.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * QQ 事件 -> 绑定业务。全部在 GatewayClient 的单线程 dispatcher 上执行。
 */
public final class BotEventHandler implements QqEventHandler {

    private final NewBotPlugin plugin;

    public BotEventHandler(NewBotPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public void onReady(String botName) {
        plugin.onBotReady(botName);
    }

    @Override
    public void onGroupAtMessage(String groupOpenid, String memberOpenid, String content,
                                 String messageId, String nickname) {
        if (groupOpenid == null || memberOpenid == null || memberOpenid.isBlank()) {
            return;
        }
        PluginConfig config = plugin.config();
        plugin.rememberGroup(groupOpenid);

        if (!groupOpenid.equals(config.groupOpenid())) {
            if (config.groupOpenid().isEmpty()) {
                plugin.getLogger().warning("[QQ] 未配置 group.openid，忽略来自 " + groupOpenid + " 的消息");
            }
            return;
        }

        String text = Text.cleanCommand(content);
        if (text.isEmpty()) {
            return;
        }

        if (!plugin.rateLimiter().allow(memberOpenid)) {
            reply(groupOpenid, messageId, config.message("rate-limited"));
            return;
        }

        if (text.equals("帮助") || text.equalsIgnoreCase("help")) {
            reply(groupOpenid, messageId, config.message("help"));
            return;
        }
        if (text.equals("我的绑定") || text.equalsIgnoreCase("mybind")) {
            replyMyBindings(groupOpenid, messageId, memberOpenid);
            return;
        }
        if (text.startsWith("绑定")) {
            handleBind(groupOpenid, messageId, memberOpenid, text.substring(2).trim());
            return;
        }
        if (text.toLowerCase(Locale.ROOT).startsWith("bind")) {
            handleBind(groupOpenid, messageId, memberOpenid, text.substring(4).trim());
            return;
        }
        if (text.startsWith("解绑")) {
            handleUnbind(groupOpenid, messageId, memberOpenid, text.substring(2).trim());
            return;
        }
        if (text.toLowerCase(Locale.ROOT).startsWith("unbind")) {
            handleUnbind(groupOpenid, messageId, memberOpenid, text.substring(6).trim());
        }
    }

    private void handleBind(String groupOpenid, String messageId, String memberOpenid, String arg) {
        PluginConfig config = plugin.config();
        if (arg.isEmpty()) {
            reply(groupOpenid, messageId, config.message("bind-usage"));
            return;
        }
        if (plugin.attemptGuard().isBlocked(memberOpenid)) {
            reply(groupOpenid, messageId, config.message("rate-limited"));
            return;
        }

        String codeText = arg.replace(" ", "").toUpperCase(Locale.ROOT);
        VerificationCode code = plugin.codeService().find(codeText);
        if (code == null) {
            plugin.attemptGuard().recordFailure(memberOpenid);
            reply(groupOpenid, messageId, config.message("bind-invalid-code"));
            return;
        }

        BindStatus status = plugin.bindingService().bind(memberOpenid, code.playerName(), groupOpenid);
        switch (status) {
            case OK -> {
                plugin.attemptGuard().reset(memberOpenid);
                plugin.codeService().invalidate(code);
                int count = plugin.bindingService().findByOpenid(memberOpenid).size();
                reply(groupOpenid, messageId, config.format("bind-success", Map.of(
                        "player", code.playerName(),
                        "count", String.valueOf(count),
                        "max", String.valueOf(config.maxAccounts())
                )));
            }
            case ALREADY -> {
                plugin.codeService().invalidate(code);
                int count = plugin.bindingService().findByOpenid(memberOpenid).size();
                reply(groupOpenid, messageId, config.format("bind-already", Map.of(
                        "player", code.playerName(),
                        "count", String.valueOf(count),
                        "max", String.valueOf(config.maxAccounts())
                )));
            }
            case LIMIT -> reply(groupOpenid, messageId, config.format("bind-limit",
                    Map.of("max", String.valueOf(config.maxAccounts()))));
            case TAKEN -> reply(groupOpenid, messageId, config.message("bind-taken"));
            case INVALID_NAME -> reply(groupOpenid, messageId, config.message("bind-invalid-name"));
        }
    }

    private void handleUnbind(String groupOpenid, String messageId, String memberOpenid, String arg) {
        PluginConfig config = plugin.config();
        String playerName = arg.trim();
        if (playerName.isEmpty()) {
            reply(groupOpenid, messageId, config.message("unbind-usage"));
            return;
        }
        boolean removed = plugin.bindingService().unbind(memberOpenid, playerName);
        if (removed) {
            reply(groupOpenid, messageId, config.format("unbind-success", Map.of("player", playerName)));
        } else {
            reply(groupOpenid, messageId, config.message("unbind-not-found"));
        }
    }

    private void replyMyBindings(String groupOpenid, String messageId, String memberOpenid) {
        PluginConfig config = plugin.config();
        List<Binding> bindings = plugin.bindingService().findByOpenid(memberOpenid);
        if (bindings.isEmpty()) {
            reply(groupOpenid, messageId, config.message("my-bindings-empty"));
            return;
        }
        String list = bindings.stream()
                .map(Binding::playerName)
                .sorted(String.CASE_INSENSITIVE_ORDER)
                .collect(Collectors.joining("、"));
        reply(groupOpenid, messageId, config.format("my-bindings", Map.of(
                "list", list,
                "count", String.valueOf(bindings.size()),
                "max", String.valueOf(config.maxAccounts())
        )));
    }

    @Override
    public void onGroupMemberRemove(String groupOpenid, String memberOpenid) {
        PluginConfig config = plugin.config();
        if (groupOpenid == null || memberOpenid == null || !groupOpenid.equals(config.groupOpenid())) {
            return;
        }
        List<Binding> affected = plugin.bindingService().findByOpenid(memberOpenid);
        if (affected.isEmpty()) {
            return;
        }
        plugin.bindingService().unbindAll(memberOpenid);

        if (config.kickOnUnbind()) {
            Scheduler.global(plugin, () -> {
                for (Binding binding : affected) {
                    Player player = Bukkit.getPlayerExact(binding.playerName());
                    if (player != null && player.isOnline()) {
                        Scheduler.forPlayer(plugin, player,
                                () -> player.kickPlayer("QQ 已退群，绑定已解除"));
                    }
                }
            });
        }
    }

    @Override
    public void onGroupAddRobot(String groupOpenid, String operatorOpenid) {
        plugin.rememberGroup(groupOpenid);
        PluginConfig config = plugin.config();
        String hint = groupOpenid != null && groupOpenid.equals(config.groupOpenid())
                ? "（已是指定群）" : "（如为目标群，请填入 config.yml 的 group.openid）";
        plugin.getLogger().info("[QQ] 机器人被加入群 group_openid=" + groupOpenid + hint
                + "，操作人=" + Text.shortOpenid(operatorOpenid));
    }

    @Override
    public void onGroupDelRobot(String groupOpenid) {
        if (groupOpenid != null && groupOpenid.equals(plugin.config().groupOpenid())) {
            plugin.getLogger().severe("[QQ] 机器人已被移出指定群 " + groupOpenid + "，绑定服务不可用");
        } else {
            plugin.getLogger().warning("[QQ] 机器人被移出群 " + groupOpenid);
        }
    }

    @Override
    public void onFatal(String reason) {
        plugin.getLogger().severe("[QQ] 机器人停止: " + reason);
    }

    private void reply(String groupOpenid, String messageId, String content) {
        plugin.replyToGroup(groupOpenid, messageId, content);
    }
}

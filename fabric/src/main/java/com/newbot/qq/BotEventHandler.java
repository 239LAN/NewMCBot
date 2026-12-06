package com.newbot.qq;

import com.newbot.NewBotMod;
import com.newbot.binding.BindStatus;
import com.newbot.config.PluginConfig;
import com.newbot.model.Binding;
import com.newbot.model.VerificationCode;
import com.newbot.util.Scheduler;
import com.newbot.util.Text;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * QQ 事件 -> 绑定业务。全部在 GatewayClient 的单线程 dispatcher 上执行。
 */
public final class BotEventHandler implements QqEventHandler {

    private final NewBotMod mod;

    public BotEventHandler(NewBotMod mod) {
        this.mod = mod;
    }

    @Override
    public void onReady(String botName) {
        mod.onBotReady(botName);
    }

    @Override
    public void onGroupAtMessage(String groupOpenid, String memberOpenid, String content,
                                 String messageId, String nickname) {
        if (groupOpenid == null || memberOpenid == null || memberOpenid.isBlank()) {
            return;
        }
        PluginConfig config = mod.config();
        mod.rememberGroup(groupOpenid);

        if (!groupOpenid.equals(config.groupOpenid())) {
            if (config.groupOpenid().isEmpty()) {
                NewBotMod.LOGGER.warn("[QQ] 未配置 group.openid，忽略来自 {} 的消息", groupOpenid);
            }
            return;
        }

        String text = Text.cleanCommand(content);
        if (text.isEmpty()) {
            return;
        }

        if (!mod.rateLimiter().allow(memberOpenid)) {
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
        PluginConfig config = mod.config();
        if (arg.isEmpty()) {
            reply(groupOpenid, messageId, config.message("bind-usage"));
            return;
        }
        if (mod.attemptGuard().isBlocked(memberOpenid)) {
            reply(groupOpenid, messageId, config.message("rate-limited"));
            return;
        }

        String codeText = arg.replace(" ", "").toUpperCase(Locale.ROOT);
        VerificationCode code = mod.codeService().find(codeText);
        if (code == null) {
            mod.attemptGuard().recordFailure(memberOpenid);
            reply(groupOpenid, messageId, config.message("bind-invalid-code"));
            return;
        }

        BindStatus status = mod.bindingService().bind(memberOpenid, code.playerName(), groupOpenid);
        switch (status) {
            case OK -> {
                mod.attemptGuard().reset(memberOpenid);
                mod.codeService().invalidate(code);
                int count = mod.bindingService().findByOpenid(memberOpenid).size();
                reply(groupOpenid, messageId, config.format("bind-success", Map.of(
                        "player", code.playerName(),
                        "count", String.valueOf(count),
                        "max", String.valueOf(config.maxAccounts())
                )));
            }
            case ALREADY -> {
                mod.codeService().invalidate(code);
                int count = mod.bindingService().findByOpenid(memberOpenid).size();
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
        PluginConfig config = mod.config();
        String playerName = arg.trim();
        if (playerName.isEmpty()) {
            reply(groupOpenid, messageId, config.message("unbind-usage"));
            return;
        }
        boolean removed = mod.bindingService().unbind(memberOpenid, playerName);
        if (removed) {
            reply(groupOpenid, messageId, config.format("unbind-success", Map.of("player", playerName)));
        } else {
            reply(groupOpenid, messageId, config.message("unbind-not-found"));
        }
    }

    private void replyMyBindings(String groupOpenid, String messageId, String memberOpenid) {
        PluginConfig config = mod.config();
        List<Binding> bindings = mod.bindingService().findByOpenid(memberOpenid);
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
        PluginConfig config = mod.config();
        if (groupOpenid == null || memberOpenid == null || !groupOpenid.equals(config.groupOpenid())) {
            return;
        }
        List<Binding> affected = mod.bindingService().findByOpenid(memberOpenid);
        if (affected.isEmpty()) {
            return;
        }
        mod.bindingService().unbindAll(memberOpenid);

        if (config.kickOnUnbind()) {
            Scheduler.sync(() -> {
                MinecraftServer server = NewBotMod.server();
                if (server == null) {
                    return;
                }
                for (Binding binding : affected) {
                    ServerPlayer player = server.getPlayerList().getPlayer(binding.playerName());
                    if (player != null) {
                        player.connection.disconnect(Component.literal("QQ 已退群，绑定已解除"));
                    }
                }
            });
        }
    }

    @Override
    public void onGroupAddRobot(String groupOpenid, String operatorOpenid) {
        mod.rememberGroup(groupOpenid);
        PluginConfig config = mod.config();
        String hint = groupOpenid != null && groupOpenid.equals(config.groupOpenid())
                ? "（已是指定群）" : "（如为目标群，请填入 config.yml 的 group.openid）";
        NewBotMod.LOGGER.info("[QQ] 机器人被加入群 group_openid={}{}，操作人={}",
                groupOpenid, hint, Text.shortOpenid(operatorOpenid));
    }

    @Override
    public void onGroupDelRobot(String groupOpenid) {
        if (groupOpenid != null && groupOpenid.equals(mod.config().groupOpenid())) {
            NewBotMod.LOGGER.error("[QQ] 机器人已被移出指定群 {}，绑定服务不可用", groupOpenid);
        } else {
            NewBotMod.LOGGER.warn("[QQ] 机器人被移出群 {}", groupOpenid);
        }
    }

    @Override
    public void onFatal(String reason) {
        NewBotMod.LOGGER.error("[QQ] 机器人停止: {}", reason);
    }

    private void reply(String groupOpenid, String messageId, String content) {
        mod.replyToGroup(groupOpenid, messageId, content);
    }
}

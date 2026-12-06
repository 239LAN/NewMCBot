package com.newbot.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.newbot.NewBotMod;
import com.newbot.binding.BindStatus;
import com.newbot.config.PluginConfig;
import com.newbot.model.Binding;
import com.newbot.model.VerificationCode;
import com.newbot.util.BuildInfo;
import com.newbot.util.Msg;
import com.newbot.util.Text;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.NameAndId;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Map;

public final class NewBotCommand {

    private NewBotCommand() {
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher, NewBotMod mod) {
        LiteralArgumentBuilder<CommandSourceStack> root = Commands.literal("newbot")
                .then(Commands.literal("about").executes(ctx -> about(ctx.getSource())))
                .then(Commands.literal("version").executes(ctx -> version(ctx.getSource())))
                .then(Commands.literal("help").executes(ctx -> help(ctx.getSource())))
                .then(Commands.literal("status").executes(ctx -> status(ctx, mod)))
                .then(Commands.literal("reload").executes(ctx -> reload(ctx, mod)))
                .then(Commands.literal("group").executes(ctx -> group(ctx, mod)))
                .then(Commands.literal("list")
                        .executes(ctx -> list(ctx, mod, 1))
                        .then(Commands.argument("page", IntegerArgumentType.integer(1))
                                .executes(ctx -> list(ctx, mod,
                                        IntegerArgumentType.getInteger(ctx, "page")))))
                .then(Commands.literal("bind")
                        .then(Commands.argument("player", StringArgumentType.word())
                                .then(Commands.argument("openid", StringArgumentType.word())
                                        .executes(ctx -> bind(ctx, mod,
                                                StringArgumentType.getString(ctx, "player"),
                                                StringArgumentType.getString(ctx, "openid"))))))
                .then(Commands.literal("unbind")
                        .then(Commands.argument("player", StringArgumentType.word())
                                .suggests((ctx, builder) -> {
                                    for (String name : ctx.getSource().getServer()
                                            .getPlayerList().getPlayerNamesArray()) {
                                        builder.suggest(name);
                                    }
                                    return builder.buildFuture();
                                })
                                .executes(ctx -> unbind(ctx, mod,
                                        StringArgumentType.getString(ctx, "player")))))
                .then(Commands.literal("code")
                        .then(Commands.argument("player", StringArgumentType.word())
                                .suggests((ctx, builder) -> {
                                    for (String name : ctx.getSource().getServer()
                                            .getPlayerList().getPlayerNamesArray()) {
                                        builder.suggest(name);
                                    }
                                    return builder.buildFuture();
                                })
                                .executes(ctx -> code(ctx, mod,
                                        StringArgumentType.getString(ctx, "player")))));

        dispatcher.register(root);
    }

    private static boolean isAdmin(CommandSourceStack source) {
        ServerPlayer player = source.getPlayer();
        if (player == null) {
            return true;
        }
        return source.getServer().getPlayerList().isOp(new NameAndId(player.getGameProfile()));
    }

    private static int deny(CommandSourceStack source) {
        Msg.send(source, "§c[NewBot] 你没有权限，可用：/newbot about、/newbot version");
        return 0;
    }

    private static int about(CommandSourceStack source) {
        Msg.send(source, "§6===== NewBot =====");
        Msg.send(source, "§fQQ 官方机器人绑定门禁");
        Msg.send(source, "§7未绑定 QQ 的玩家无法进入服务器，绑定在指定群内完成。");
        Msg.send(source, "§e作者: §f" + BuildInfo.author());
        Msg.send(source, "§e仓库: §f" + BuildInfo.repo());
        Msg.send(source, "§e许可: §fGNU AGPL v3.0（" + BuildInfo.license() + "）");
        Msg.send(source, "§7AS IS，无任何担保；修改后分发需同样以 AGPL 开源。");
        return 1;
    }

    private static int version(CommandSourceStack source) {
        Msg.send(source, "§6NewBot §fv" + BuildInfo.version());
        Msg.send(source, "§e构建: §f" + BuildInfo.buildStamp() + "§7 (" + BuildInfo.commitShort() + ")");
        Msg.send(source, "§e适配: §fFabric 26.3 · Java 25");
        Msg.send(source, "§e许可: §f" + BuildInfo.license() + "§7 · " + BuildInfo.repo());
        return 1;
    }

    private static int help(CommandSourceStack source) {
        Msg.send(source, "§6===== NewBot =====");
        Msg.send(source, "§e/newbot about§7 插件与作者信息");
        Msg.send(source, "§e/newbot version§7 版本与构建信息");
        if (!isAdmin(source)) {
            Msg.send(source, "§7管理命令需要 OP 权限");
            return 1;
        }
        Msg.send(source, "§e/newbot status§7 运行状态");
        Msg.send(source, "§e/newbot reload§7 重载配置");
        Msg.send(source, "§e/newbot list [页]§7 绑定列表");
        Msg.send(source, "§e/newbot bind <游戏名> <openid>§7 手动绑定");
        Msg.send(source, "§e/newbot unbind <游戏名>§7 强制解绑");
        Msg.send(source, "§e/newbot code <游戏名>§7 查看验证码");
        Msg.send(source, "§e/newbot group§7 群配置与最近活跃群");
        return 1;
    }

    private static int status(CommandContext<CommandSourceStack> ctx, NewBotMod mod) {
        CommandSourceStack source = ctx.getSource();
        if (!isAdmin(source)) {
            return deny(source);
        }
        PluginConfig config = mod.config();
        Msg.send(source, "§6===== NewBot =====");
        Msg.send(source, "§eQQ 状态: §f" + mod.botState());
        Msg.send(source, "§e机器人: §f" + mod.botDisplayName());
        Msg.send(source, "§e群: §f" + (config.groupOpenid().isEmpty() ? "未配置"
                : config.groupOpenid() + "（群号 " + config.groupNumber() + "）"));
        Msg.send(source, "§e绑定: §f" + (mod.bindingService() == null ? 0
                : mod.bindingService().count()) + " 条");
        Msg.send(source, "§e存储: §f" + config.describeStorage());
        Msg.send(source, "§e租约: §f" + mod.leaseStatus());
        Msg.send(source, "§eintents: §f" + config.intents()
                + "（1<<25=" + (config.intents() & (1L << 25))
                + "，1<<24=" + (config.intents() & (1L << 24)) + "）");
        Msg.send(source, "§e退群解绑: §f" + (mod.memberEventsEnabled()
                ? "可用" : "不可用（未订阅或未获 1<<24 权限）"));
        if (!config.appId().isEmpty()) {
            Msg.send(source, "§eAppID: §f" + mask(config.appId()));
        }
        String error = mod.lastBotError();
        if (error != null && !error.isBlank()) {
            Msg.send(source, "§c最近错误: " + error);
        }
        return 1;
    }

    private static int reload(CommandContext<CommandSourceStack> ctx, NewBotMod mod) {
        CommandSourceStack source = ctx.getSource();
        if (!isAdmin(source)) {
            return deny(source);
        }
        mod.reloadAll(source);
        return 1;
    }

    private static int list(CommandContext<CommandSourceStack> ctx, NewBotMod mod, int requestedPage) {
        CommandSourceStack source = ctx.getSource();
        if (!isAdmin(source)) {
            return deny(source);
        }
        if (mod.bindingService() == null) {
            Msg.send(source, "§c绑定服务未就绪");
            return 0;
        }
        List<Binding> all = mod.bindingService().all();
        int pageSize = 10;
        int pages = Math.max(1, (all.size() + pageSize - 1) / pageSize);
        int page = Math.min(Math.max(1, requestedPage), pages);
        Msg.send(source, "§6绑定列表 " + page + "/" + pages + "，共 " + all.size() + " 条");
        int start = (page - 1) * pageSize;
        int end = Math.min(all.size(), start + pageSize);
        for (int i = start; i < end; i++) {
            Binding binding = all.get(i);
            Msg.send(source, "§7- §f" + binding.playerName()
                    + "§8  " + Text.shortOpenid(binding.memberOpenid()));
        }
        return 1;
    }

    private static int unbind(CommandContext<CommandSourceStack> ctx, NewBotMod mod, String playerName) {
        CommandSourceStack source = ctx.getSource();
        if (!isAdmin(source)) {
            return deny(source);
        }
        if (mod.bindingService() == null) {
            Msg.send(source, "§c绑定服务未就绪");
            return 0;
        }
        boolean removed = mod.bindingService().adminUnbind(playerName);
        Msg.send(source, removed
                ? "§a[NewBot] 已解绑 " + playerName
                : "§c[NewBot] 未找到绑定: " + playerName);
        return removed ? 1 : 0;
    }

    private static int bind(CommandContext<CommandSourceStack> ctx, NewBotMod mod,
                            String playerName, String openid) {
        CommandSourceStack source = ctx.getSource();
        if (!isAdmin(source)) {
            return deny(source);
        }
        if (mod.bindingService() == null) {
            Msg.send(source, "§c绑定服务未就绪");
            return 0;
        }
        BindStatus status = mod.bindingService().adminBind(openid, playerName);
        String message = switch (status) {
            case OK -> "§a[NewBot] 已手动绑定 " + playerName;
            case ALREADY -> "§e[NewBot] 该 openid 已绑定此游戏名";
            case LIMIT -> "§c[NewBot] 该 openid 已达到绑定上限";
            case TAKEN -> "§c[NewBot] 该游戏名已被其他 openid 绑定";
            case INVALID_NAME -> "§c[NewBot] 游戏名格式不正确";
        };
        Msg.send(source, message);
        return status == BindStatus.OK ? 1 : 0;
    }

    private static int code(CommandContext<CommandSourceStack> ctx, NewBotMod mod, String playerName) {
        CommandSourceStack source = ctx.getSource();
        if (!isAdmin(source)) {
            return deny(source);
        }
        VerificationCode code = mod.codeService() == null
                ? null : mod.codeService().findByPlayer(playerName);
        if (code == null) {
            Msg.send(source, "§e[NewBot] 没有有效验证码，请让玩家先尝试登录一次");
            return 0;
        }
        long remain = Math.max(0, (code.expiresAt() - System.currentTimeMillis()) / 1000L);
        Msg.send(source, "§a[NewBot] " + code.playerName()
                + " 的验证码: §6" + code.code() + "§7（剩余 " + remain + " 秒）");
        return 1;
    }

    private static int group(CommandContext<CommandSourceStack> ctx, NewBotMod mod) {
        CommandSourceStack source = ctx.getSource();
        if (!isAdmin(source)) {
            return deny(source);
        }
        PluginConfig config = mod.config();
        Msg.send(source, "§6指定群: §f" + (config.groupOpenid().isEmpty() ? "未配置"
                : config.groupOpenid() + "（群号 " + config.groupNumber() + "）"));
        Map<String, Long> recent = mod.recentGroups();
        if (recent.isEmpty()) {
            Msg.send(source, "§7尚无群事件。把机器人拉进群，控制台会打印 group_openid。");
            return 1;
        }
        SimpleDateFormat format = new SimpleDateFormat("MM-dd HH:mm:ss");
        Msg.send(source, "§6最近活跃的群:");
        recent.forEach((openid, timestamp) -> Msg.send(source,
                "§7- §f" + openid + "§8  " + format.format(new Date(timestamp))));
        return 1;
    }

    private static String mask(String value) {
        if (value == null || value.length() <= 4) {
            return "****";
        }
        return value.substring(0, 4) + "****" + value.substring(value.length() - 2);
    }
}

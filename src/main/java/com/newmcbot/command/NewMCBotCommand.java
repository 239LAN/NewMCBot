package com.newmcbot.command;

import com.newmcbot.NewMCBotPlugin;
import com.newmcbot.binding.BindStatus;
import com.newmcbot.config.PluginConfig;
import com.newmcbot.model.Binding;
import com.newmcbot.model.VerificationCode;
import com.newmcbot.util.BuildInfo;
import com.newmcbot.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class NewMCBotCommand implements CommandExecutor, TabCompleter {

    private final NewMCBotPlugin plugin;

    public NewMCBotCommand(NewMCBotPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String sub = args.length == 0 ? "help" : args[0].toLowerCase(Locale.ROOT);

        // about / version / help 对所有玩家开放
        switch (sub) {
            case "about" -> {
                about(sender);
                return true;
            }
            case "version" -> {
                version(sender);
                return true;
            }
            case "help" -> {
                help(sender);
                return true;
            }
            default -> {
                // 其余命令需要管理权限
            }
        }

        if (!sender.hasPermission("newmcbot.admin")) {
            sender.sendMessage(ChatColor.RED + "[NewMCBot] 你没有权限，可用：/newmcbot about、/newmcbot version");
            return true;
        }

        switch (sub) {
            case "reload" -> plugin.reloadAll(sender);
            case "status" -> status(sender);
            case "list" -> list(sender, args.length > 1 ? intArg(args[1], 1) : 1);
            case "unbind" -> unbind(sender, args);
            case "bind" -> bind(sender, args);
            case "code" -> code(sender, args);
            case "group" -> group(sender);
            default -> help(sender);
        }
        return true;
    }

    private void about(CommandSender sender) {
        sender.sendMessage(ChatColor.GOLD + "===== NewMCBot =====");
        sender.sendMessage(ChatColor.WHITE + "QQ 官方机器人绑定门禁");
        sender.sendMessage(ChatColor.GRAY + "未绑定 QQ 的玩家无法进入服务器，绑定在指定群内完成。");
        sender.sendMessage(ChatColor.YELLOW + "作者: " + ChatColor.WHITE + BuildInfo.author());
        sender.sendMessage(ChatColor.YELLOW + "仓库: " + ChatColor.WHITE + BuildInfo.repo());
        sender.sendMessage(ChatColor.YELLOW + "许可: " + ChatColor.WHITE
                + "GNU AGPL v3.0（" + BuildInfo.license() + "）");
        sender.sendMessage(ChatColor.GRAY + "AS IS，无任何担保；修改后分发需同样以 AGPL 开源。");
    }

    private void version(CommandSender sender) {
        sender.sendMessage(ChatColor.GOLD + "NewMCBot " + ChatColor.WHITE + "v" + BuildInfo.version());
        sender.sendMessage(ChatColor.YELLOW + "构建: " + ChatColor.WHITE + BuildInfo.buildStamp()
                + ChatColor.GRAY + " (" + BuildInfo.commitShort() + ")");
        sender.sendMessage(ChatColor.YELLOW + "适配: " + ChatColor.WHITE + "Paper/Spigot 1.20.1+ · Java 17+");
        sender.sendMessage(ChatColor.YELLOW + "许可: " + ChatColor.WHITE + BuildInfo.license()
                + ChatColor.GRAY + " · " + BuildInfo.repo());
    }

    private void help(CommandSender sender) {
        sender.sendMessage(ChatColor.GOLD + "===== NewMCBot =====");
        sender.sendMessage(ChatColor.YELLOW + "/newmcbot about" + ChatColor.GRAY + " 插件与作者信息");
        sender.sendMessage(ChatColor.YELLOW + "/newmcbot version" + ChatColor.GRAY + " 版本与构建信息");
        if (!sender.hasPermission("newmcbot.admin")) {
            sender.sendMessage(ChatColor.GRAY + "管理命令需要 newmcbot.admin 权限");
            return;
        }
        sender.sendMessage(ChatColor.YELLOW + "/newmcbot status" + ChatColor.GRAY + " 运行状态");
        sender.sendMessage(ChatColor.YELLOW + "/newmcbot reload" + ChatColor.GRAY + " 重载配置");
        sender.sendMessage(ChatColor.YELLOW + "/newmcbot list [页]" + ChatColor.GRAY + " 绑定列表");
        sender.sendMessage(ChatColor.YELLOW + "/newmcbot bind <游戏名> <openid>" + ChatColor.GRAY + " 手动绑定");
        sender.sendMessage(ChatColor.YELLOW + "/newmcbot unbind <游戏名>" + ChatColor.GRAY + " 强制解绑");
        sender.sendMessage(ChatColor.YELLOW + "/newmcbot code <游戏名>" + ChatColor.GRAY + " 查看验证码");
        sender.sendMessage(ChatColor.YELLOW + "/newmcbot group" + ChatColor.GRAY + " 群配置与最近活跃群");
    }

    private void status(CommandSender sender) {
        PluginConfig config = plugin.config();
        sender.sendMessage(ChatColor.GOLD + "===== NewMCBot =====");
        sender.sendMessage(ChatColor.YELLOW + "QQ 状态: " + ChatColor.WHITE + plugin.botState());
        sender.sendMessage(ChatColor.YELLOW + "机器人: " + ChatColor.WHITE + plugin.botDisplayName());
        sender.sendMessage(ChatColor.YELLOW + "群: " + ChatColor.WHITE
                + (config.groupOpenid().isEmpty() ? "未配置"
                : config.groupOpenid() + "（群号 " + config.groupNumber() + "）"));
        sender.sendMessage(ChatColor.YELLOW + "绑定: " + ChatColor.WHITE + plugin.bindingService().count() + " 条");
        sender.sendMessage(ChatColor.YELLOW + "存储: " + ChatColor.WHITE + config.describeStorage());
        sender.sendMessage(ChatColor.YELLOW + "租约: " + ChatColor.WHITE + plugin.leaseStatus());
        sender.sendMessage(ChatColor.YELLOW + "intents: " + ChatColor.WHITE + config.intents()
                + "（1<<25=" + (config.intents() & (1L << 25)) + "，1<<24=" + (config.intents() & (1L << 24)) + "）");
        sender.sendMessage(ChatColor.YELLOW + "退群解绑: " + ChatColor.WHITE
                + (plugin.memberEventsEnabled() ? "可用" : "不可用（未订阅或未获 1<<24 权限）"));
        if (!config.appId().isEmpty()) {
            sender.sendMessage(ChatColor.YELLOW + "AppID: " + ChatColor.WHITE + mask(config.appId()));
        }
        String error = plugin.lastBotError();
        if (error != null && !error.isBlank()) {
            sender.sendMessage(ChatColor.RED + "最近错误: " + error);
        }
    }

    private void list(CommandSender sender, int requestedPage) {
        List<Binding> all = plugin.bindingService().all();
        int pageSize = 10;
        int pages = Math.max(1, (all.size() + pageSize - 1) / pageSize);
        int page = Math.min(Math.max(1, requestedPage), pages);
        sender.sendMessage(ChatColor.GOLD + "绑定列表 " + page + "/" + pages + "，共 " + all.size() + " 条");
        int start = (page - 1) * pageSize;
        int end = Math.min(all.size(), start + pageSize);
        for (int i = start; i < end; i++) {
            Binding binding = all.get(i);
            sender.sendMessage(ChatColor.GRAY + "- " + ChatColor.WHITE + binding.playerName()
                    + ChatColor.DARK_GRAY + "  " + Text.shortOpenid(binding.memberOpenid()));
        }
    }

    private void unbind(CommandSender sender, String[] args) {
        if (args.length < 2) {
            sender.sendMessage(ChatColor.RED + "用法: /newmcbot unbind <游戏名>");
            return;
        }
        boolean removed = plugin.bindingService().adminUnbind(args[1]);
        sender.sendMessage(removed
                ? ChatColor.GREEN + "[NewMCBot] 已解绑 " + args[1]
                : ChatColor.RED + "[NewMCBot] 未找到绑定: " + args[1]);
    }

    private void bind(CommandSender sender, String[] args) {
        if (args.length < 3) {
            sender.sendMessage(ChatColor.RED + "用法: /newmcbot bind <游戏名> <openid>");
            return;
        }
        BindStatus status = plugin.bindingService().adminBind(args[2], args[1]);
        String message = switch (status) {
            case OK -> ChatColor.GREEN + "[NewMCBot] 已手动绑定 " + args[1];
            case ALREADY -> ChatColor.YELLOW + "[NewMCBot] 该 openid 已绑定此游戏名";
            case LIMIT -> ChatColor.RED + "[NewMCBot] 该 openid 已达到绑定上限";
            case TAKEN -> ChatColor.RED + "[NewMCBot] 该游戏名已被其他 openid 绑定";
            case INVALID_NAME -> ChatColor.RED + "[NewMCBot] 游戏名格式不正确";
        };
        sender.sendMessage(message);
    }

    private void code(CommandSender sender, String[] args) {
        if (args.length < 2) {
            sender.sendMessage(ChatColor.RED + "用法: /newmcbot code <游戏名>");
            return;
        }
        VerificationCode code = plugin.codeService().findByPlayer(args[1]);
        if (code == null) {
            sender.sendMessage(ChatColor.YELLOW + "[NewMCBot] 没有有效验证码，请让玩家先尝试登录一次");
            return;
        }
        long remain = Math.max(0, (code.expiresAt() - System.currentTimeMillis()) / 1000L);
        sender.sendMessage(ChatColor.GREEN + "[NewMCBot] " + code.playerName()
                + " 的验证码: " + ChatColor.GOLD + code.code()
                + ChatColor.GRAY + "（剩余 " + remain + " 秒）");
    }

    private void group(CommandSender sender) {
        PluginConfig config = plugin.config();
        sender.sendMessage(ChatColor.GOLD + "指定群: " + ChatColor.WHITE
                + (config.groupOpenid().isEmpty() ? "未配置" : config.groupOpenid()
                + "（群号 " + config.groupNumber() + "）"));
        Map<String, Long> recent = plugin.recentGroups();
        if (recent.isEmpty()) {
            sender.sendMessage(ChatColor.GRAY + "尚无群事件。把机器人拉进群，控制台会打印 group_openid。");
            return;
        }
        SimpleDateFormat format = new SimpleDateFormat("MM-dd HH:mm:ss");
        sender.sendMessage(ChatColor.GOLD + "最近活跃的群:");
        recent.forEach((openid, timestamp) -> sender.sendMessage(ChatColor.GRAY + "- "
                + ChatColor.WHITE + openid + ChatColor.DARK_GRAY + "  " + format.format(new Date(timestamp))));
    }

    private int intArg(String raw, int def) {
        try {
            return Integer.parseInt(raw);
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private String mask(String value) {
        if (value == null || value.length() <= 4) {
            return "****";
        }
        return value.substring(0, 4) + "****" + value.substring(value.length() - 2);
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        boolean admin = sender.hasPermission("newmcbot.admin");
        if (args.length == 1) {
            List<String> base = new ArrayList<>(List.of("about", "version", "help"));
            if (admin) {
                base.addAll(List.of("status", "reload", "list", "bind", "unbind", "code", "group"));
            }
            return filter(base, args[0]);
        }
        if (!admin) {
            return List.of();
        }
        if (args.length == 2) {
            String sub = args[0].toLowerCase(Locale.ROOT);
            if (sub.equals("unbind") || sub.equals("code") || sub.equals("bind")) {
                List<String> names = new ArrayList<>();
                for (Player player : Bukkit.getOnlinePlayers()) {
                    names.add(player.getName());
                }
                return filter(names, args[1]);
            }
        }
        return List.of();
    }

    private List<String> filter(List<String> candidates, String prefix) {
        String lower = prefix == null ? "" : prefix.toLowerCase(Locale.ROOT);
        List<String> result = new ArrayList<>();
        for (String candidate : candidates) {
            if (candidate.toLowerCase(Locale.ROOT).startsWith(lower)) {
                result.add(candidate);
            }
        }
        return result;
    }
}

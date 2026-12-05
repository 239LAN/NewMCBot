package com.newmcbot.gate;

import com.newmcbot.NewMCBotPlugin;
import com.newmcbot.config.PluginConfig;
import com.newmcbot.model.Binding;
import com.newmcbot.model.VerificationCode;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerLoginEvent;

/**
 * 登录门禁：未绑定 QQ 的玩家在进入服务器前被踢出。
 * 只读内存缓存，不占主线程 IO。
 */
public final class LoginListener implements Listener {

    private final NewMCBotPlugin plugin;

    public LoginListener(NewMCBotPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onLogin(PlayerLoginEvent event) {
        Player player = event.getPlayer();
        PluginConfig config = plugin.config();

        if (player.hasPermission(config.bypassPermission())) {
            return;
        }
        if (config.exemptOps() && player.isOp()) {
            return;
        }

        Binding binding = plugin.bindingService().findByPlayer(player.getName());
        if (binding != null) {
            plugin.bindingService().touchUuid(binding, player.getUniqueId());
            return;
        }

        if (!plugin.isBotReady()) {
            if (config.failMode() == PluginConfig.FailMode.OPEN) {
                plugin.recordFailOpen(player.getName());
                return;
            }
            event.disallow(PlayerLoginEvent.Result.KICK_OTHER, config.serviceUnavailableMessage());
            return;
        }

        String address = player.getAddress() == null ? "" : player.getAddress().getHostString();
        VerificationCode code = plugin.codeService().getOrCreate(
                player.getName(), player.getUniqueId(), address);
        event.disallow(PlayerLoginEvent.Result.KICK_OTHER,
                config.kickMessage(code.code(), plugin.botDisplayName()));
    }
}

package com.newbot.gate;

import com.mojang.authlib.GameProfile;
import com.newbot.NewBotMod;
import com.newbot.config.PluginConfig;
import com.newbot.model.Binding;
import com.newbot.model.VerificationCode;
import com.newbot.util.Text;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerLoginPacketListenerImpl;
import net.minecraft.server.players.NameAndId;

/**
 * 登录门禁：在登录握手完成、进入世界之前执行。
 * 通过 Mixin 注入 ServerLoginPacketListenerImpl#verifyLoginAndFinishConnectionSetup。
 */
public final class LoginGate {

    private LoginGate() {
    }

    /**
     * @return true 表示已断开该连接
     */
    public static boolean check(ServerLoginPacketListenerImpl handler, GameProfile profile) {
        NewBotMod mod = NewBotMod.get();
        if (mod == null || !mod.started()) {
            return false;
        }
        PluginConfig config = mod.config();
        if (config == null) {
            return false;
        }
        String playerName = profile.name();
        MinecraftServer server = NewBotMod.server();
        if (config.exemptOps() && server != null
                && server.getPlayerList().isOp(new NameAndId(profile))) {
            return false;
        }
        if (config.bypassPlayers().contains(Text.lower(playerName))) {
            return false;
        }

        if (mod.storageFailed()) {
            disconnect(handler, config.serviceUnavailableMessage());
            return true;
        }

        Binding binding = mod.bindingService() == null
                ? null : mod.bindingService().findByPlayer(playerName);
        if (binding != null) {
            mod.bindingService().touchUuid(binding, profile.id());
            return false;
        }

        if (!mod.isBotReady()) {
            if (config.failMode() == PluginConfig.FailMode.OPEN) {
                mod.recordFailOpen(playerName);
                return false;
            }
            disconnect(handler, config.serviceUnavailableMessage());
            return true;
        }

        VerificationCode code = mod.codeService().getOrCreate(playerName, profile.id(), "");
        disconnect(handler, config.kickMessage(code.code(), mod.botDisplayName()));
        return true;
    }

    private static void disconnect(ServerLoginPacketListenerImpl handler, String message) {
        handler.disconnect(Component.literal(message));
    }
}

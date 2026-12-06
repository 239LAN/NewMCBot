package com.newbot.mixin;

import com.mojang.authlib.GameProfile;
import com.newbot.gate.LoginGate;
import net.minecraft.server.network.ServerLoginPacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerLoginPacketListenerImpl.class)
public abstract class LoginGateMixin {

    @Inject(method = "verifyLoginAndFinishConnectionSetup", at = @At("HEAD"), cancellable = true)
    private void newbot$loginGate(GameProfile profile, CallbackInfo callback) {
        if (LoginGate.check((ServerLoginPacketListenerImpl) (Object) this, profile)) {
            callback.cancel();
        }
    }
}

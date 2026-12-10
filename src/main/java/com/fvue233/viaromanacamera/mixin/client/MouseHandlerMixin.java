package com.fvue233.viaromanacamera.mixin.client;

import com.fvue233.viaromanacamera.cinematic.client.CinematicJourney;

import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 电影视角期间屏蔽鼠标转视角。
 * 否则鼠标每帧改动 LocalPlayer 的 yRot/xRot，而客户端每 tick 又把朝向覆盖回前进方向，
 * 两者以不同频率拉扯，画面就会"一颤一颤"。
 */
@Mixin(MouseHandler.class)
public abstract class MouseHandlerMixin {

    @Inject(method = "turnPlayer(D)V", at = @At("HEAD"), cancellable = true)
    private void viaromanacamera$blockLook(double delta, CallbackInfo ci) {
        if (CinematicJourney.isActive()) ci.cancel();
    }
}

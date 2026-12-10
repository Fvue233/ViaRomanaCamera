package com.fvue233.viaromanacamera.mixin.client;

import com.fvue233.viaromanacamera.cinematic.client.CinematicJourney;

import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 电影视角期间屏蔽所有键位动作（打开背包/聊天、攻击、切换视角等）与 ESC 暂停菜单。 */
@Mixin(Minecraft.class)
public abstract class MinecraftMixin {

    @Inject(method = "handleKeybinds()V", at = @At("HEAD"), cancellable = true)
    private void viaromanacamera$blockKeybinds(CallbackInfo ci) {
        if (CinematicJourney.isActive()) ci.cancel();
    }

    @Inject(method = "pauseGame(Z)V", at = @At("HEAD"), cancellable = true)
    private void viaromanacamera$blockPause(boolean pauseOnly, CallbackInfo ci) {
        if (CinematicJourney.isActive()) ci.cancel();
    }
}

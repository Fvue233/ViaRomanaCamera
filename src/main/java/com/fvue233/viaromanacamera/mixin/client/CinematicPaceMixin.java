package com.fvue233.viaromanacamera.mixin.client;

import com.fvue233.viaromanacamera.cinematic.client.CinematicJourney;

import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 慢镜头期间彻底禁用原版冲刺：冲刺姿态会让步伐突然加快并与相机跟随打架，
 * 正是"一颤一颤"的来源之一。行走 / 奔跑的差别改由输入强度（0.32 / 0.52）体现。
 */
@Mixin(LocalPlayer.class)
public abstract class CinematicPaceMixin {

    @Inject(method = "canStartSprinting()Z", at = @At("HEAD"), cancellable = true)
    private void viaromanacamera$noSprint(CallbackInfoReturnable<Boolean> cir) {
        if (CinematicJourney.isActive()) cir.setReturnValue(false);
    }
}

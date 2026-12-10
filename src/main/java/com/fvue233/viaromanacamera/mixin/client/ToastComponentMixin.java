package com.fvue233.viaromanacamera.mixin.client;

import com.fvue233.viaromanacamera.cinematic.client.CinematicJourney;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.toasts.ToastComponent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 电影视角期间隐藏 toast 通知（它由 GameRenderer 单独绘制，不属于 HUD 图层）。 */
@Mixin(ToastComponent.class)
public abstract class ToastComponentMixin {

    @Inject(method = "render(Lnet/minecraft/client/gui/GuiGraphics;)V", at = @At("HEAD"), cancellable = true)
    private void viaromanacamera$hideToasts(GuiGraphics guiGraphics, CallbackInfo ci) {
        if (CinematicJourney.isActive()) ci.cancel();
    }
}

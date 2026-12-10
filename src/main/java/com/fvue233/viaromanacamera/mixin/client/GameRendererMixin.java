package com.fvue233.viaromanacamera.mixin.client;

import com.fvue233.viaromanacamera.cinematic.client.CinematicJourney;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.GameRenderer;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 电影镜头的"镜头光学"处理，参考 Memory Atlas 的 AtlasCinemaRendererMixin。
 *
 * - getFov：每段镜头用独立视场角（46°-62°），长焦压缩空间，切镜时平滑变焦。
 * - bobView / bobHurt：屏蔽走路上下摆动与受伤晃动，画面才稳。
 * - renderItemInHand：不渲染手持物品。
 * - shouldRenderBlockOutline：不显示方块选中框，保持画面干净。
 */
@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {

    @Inject(method = "getFov(Lnet/minecraft/client/Camera;FZ)D", at = @At("HEAD"), cancellable = true)
    private void viaromanacamera$lens(Camera camera, float partial, boolean useFovSetting,
                                      CallbackInfoReturnable<Double> cir) {
        if (CinematicJourney.isActive()) cir.setReturnValue((double) CinematicJourney.getFov());
    }

    @Inject(method = {
            "bobView(Lcom/mojang/blaze3d/vertex/PoseStack;F)V",
            "bobHurt(Lcom/mojang/blaze3d/vertex/PoseStack;F)V"
    }, at = @At("HEAD"), cancellable = true)
    private void viaromanacamera$steady(PoseStack pose, float partial, CallbackInfo ci) {
        if (CinematicJourney.isActive()) ci.cancel();
    }

    @Inject(method = "renderItemInHand(Lnet/minecraft/client/Camera;FLorg/joml/Matrix4f;)V",
            at = @At("HEAD"), cancellable = true)
    private void viaromanacamera$hideHand(Camera camera, float partial, Matrix4f projection, CallbackInfo ci) {
        if (CinematicJourney.isActive()) ci.cancel();
    }

    @Inject(method = "shouldRenderBlockOutline()Z", at = @At("HEAD"), cancellable = true)
    private void viaromanacamera$cleanShot(CallbackInfoReturnable<Boolean> cir) {
        if (CinematicJourney.isActive()) cir.setReturnValue(false);
    }
}

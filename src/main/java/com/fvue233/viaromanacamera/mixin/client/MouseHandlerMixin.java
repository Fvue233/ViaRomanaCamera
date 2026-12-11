package com.fvue233.viaromanacamera.mixin.client;

import com.fvue233.viaromanacamera.cinematic.client.CinematicJourney;

import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 电影视角期间屏蔽鼠标转视角；模式 4（自由相机）下把 Alt + 鼠标位移交给相机控制。
 *
 * 不屏蔽转视角的话，鼠标每帧改动 LocalPlayer 的 yRot/xRot，而客户端每 tick 又把朝向
 * 覆盖回前进方向，两者以不同频率拉扯，画面就会"一颤一颤"。
 */
@Mixin(MouseHandler.class)
public abstract class MouseHandlerMixin {

    /** MouseHandler 记录的上一次光标位置；onMove HEAD 时还没更新，差值就是本帧位移。 */
    @Shadow private double xpos;
    @Shadow private double ypos;

    @Inject(method = "turnPlayer(D)V", at = @At("HEAD"), cancellable = true)
    private void viaromanacamera$blockLook(double delta, CallbackInfo ci) {
        if (CinematicJourney.isActive()) ci.cancel();
    }

    /**
     * 模式 4：按住 Alt 移动鼠标时调整自由相机的方向（左右环绕 / 上下俯仰）。
     * 注入在 HEAD 且【不 cancel】——此时 xpos/ypos 仍是上一帧的值，
     * 之后让原版继续更新坐标；turnPlayer 已被上面的注入屏蔽，玩家视角不会被改动。
     */
    @Inject(method = "onMove(JDD)V", at = @At("HEAD"))
    private void viaromanacamera$freeCameraLook(long window, double x, double y, CallbackInfo ci) {
        if (!CinematicJourney.isFreeCameraActive() || !CinematicJourney.isAltDown()) return;
        CinematicJourney.adjustFreeCamera(x - this.xpos, y - this.ypos);
    }
}

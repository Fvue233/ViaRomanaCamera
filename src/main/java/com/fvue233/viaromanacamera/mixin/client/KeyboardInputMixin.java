package com.fvue233.viaromanacamera.mixin.client;

import com.fvue233.viaromanacamera.cinematic.client.CinematicJourney;

import net.minecraft.client.player.Input;
import net.minecraft.client.player.KeyboardInput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 电影视角期间向本地玩家注入真实的移动输入。
 *
 * 之前是服务端每 tick connection.teleport()，客户端只会把玩家"平移"过去，
 * walkAnimation 不更新，于是走路非常呆。改为让 LocalPlayer 按原版物理行走后，
 * 摆腿、摆臂、身体前倾、水中划水、船上划桨全部由原版动画系统自然产生。
 * （思路参考 Memory Atlas 的 AtlasTravelInputMixin。）
 *
 * 慢镜头：输入强度由 CinematicJourney.getForwardImpulse() 统一给出（0.32 / 0.52），
 * 终点镜头到达后返回 0，玩家就地停步。
 */
@Mixin(KeyboardInput.class)
public abstract class KeyboardInputMixin extends Input {

    @Inject(method = "tick", at = @At("TAIL"))
    private void viaromanacamera$cinematicWalk(boolean slow, float multiplier, CallbackInfo ci) {
        if (!CinematicJourney.isActive()) {
            // 电影刚结束：立刻清掉上一帧注入的"前进"，避免"到站还在跑"
            if (CinematicJourney.consumeForceStopInput()) {
                this.up = false;
                this.down = false;
                this.left = false;
                this.right = false;
                this.jumping = false;
                this.shiftKeyDown = false;
                this.forwardImpulse = 0.0F;
                this.leftImpulse = 0.0F;
            }
            return;
        }

        // 覆盖全部方向键状态，防止玩家自己按键干扰演出。
        // 注意 LocalPlayer.rideTick() 给 Boat.setInput() 传的是 Input.left/right/up/down
        // 这几个【布尔值】，不是 leftImpulse；船的转向必须靠它们。
        // up 必须与 forwardImpulse 同步：到达终点返回 0 时船也要停划，
        // 否则船靠 inputUp 仍会一直往前划（陆地靠 forwardImpulse 能停，船不行）。
        float forward = CinematicJourney.getForwardImpulse();
        boolean advance = forward > 0.0F;
        float strafe = CinematicJourney.getStrafeImpulse();
        this.up = advance;
        this.down = false;
        this.left = advance && strafe < -0.05F;
        this.right = advance && strafe > 0.05F;
        // 遇到 1 格高台阶 / 被地形卡住时跳一下，否则玩家会原地卡死
        this.jumping = CinematicJourney.shouldJump();
        this.shiftKeyDown = false;

        float scale = slow ? multiplier : 1.0F;
        this.forwardImpulse = forward * scale;
        // 陆地上不横移；乘船时的横移由上面的 left/right 布尔值转成划桨转向
        this.leftImpulse = 0.0F;
    }
}

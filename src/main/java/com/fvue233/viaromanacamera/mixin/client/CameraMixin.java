package com.fvue233.viaromanacamera.mixin.client;

import com.fvue233.viaromanacamera.cinematic.client.CinematicJourney;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 电影相机：在 Camera.setup 的 TAIL 直接覆盖相机位置与朝向。
 *
 * 参考 Memory Atlas 的 AtlasCinemaCameraMixin。关键点是【不调用 Minecraft.setCameraEntity】：
 * 一旦换成假相机实体，LocalPlayer.isControlledCamera() 会返回 false，原版
 * serverAiStep() 就不会把 Input 转成 xxa/zza，玩家只会原地站着。
 * 保持 cameraEntity 仍为玩家，输入链路才完整。
 */
@Mixin(Camera.class)
public abstract class CameraMixin {

    @Shadow
    private boolean detached;

    @Shadow
    protected abstract void setPosition(Vec3 pos);

    @Shadow
    protected abstract void setRotation(float yaw, float pitch);

    @Inject(method = "setup", at = @At("TAIL"))
    private void viaromanacamera$cinematicShot(BlockGetter level, Entity entity,
                                               boolean third, boolean mirrored,
                                               float partial, CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        if (!CinematicJourney.isActive()) return;
        if (mc.gameRenderer.getMainCamera() != (Camera) (Object) this) return;
        CinematicJourney.CameraPose pose = CinematicJourney.sampleCamera(partial);
        if (pose == null) return;
        this.detached = true;
        this.setPosition(pose.pos());
        this.setRotation(pose.yaw(), pose.pitch());
    }
}

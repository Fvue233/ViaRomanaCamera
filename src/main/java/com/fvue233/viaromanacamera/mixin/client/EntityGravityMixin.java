package com.fvue233.viaromanacamera.mixin.client;

import com.fvue233.viaromanacamera.cinematic.client.CinematicJourney;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 电影视角游泳期间暂时移除【本地玩家】的重力。
 *
 * Entity.getGravity() 与 LivingEntity.travel() 都通过 isNoGravity() 取重力，
 * 返回 true 时 getGravity() 为 0，玩家在水里就不会因重力缓慢下沉 —— 不再需要
 * 「按住跳跃键往上顶」那种模拟上浮，也不会上下抖动或做出扑腾动作。
 *
 * 为什么在取值处注入，而不是直接调 setNoGravity(true)：
 * setNoGravity 写的是 SynchedEntityData(DATA_NO_GRAVITY)，可能被服务端发来的
 * 实体数据包覆盖回 false，物理就重新下沉。这里拦截 isNoGravity()，恒定可靠，
 * 且只对本地玩家生效 —— 船、其他实体照常受重力，浮力 / 划桨不受影响。
 */
@Mixin(Entity.class)
public abstract class EntityGravityMixin {

    @Inject(method = "isNoGravity", at = @At("HEAD"), cancellable = true)
    private void viaromanacamera$swimNoGravity(CallbackInfoReturnable<Boolean> cir) {
        if (!CinematicJourney.isSwimGravityRemoved()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && (Entity) (Object) this == mc.player) {
            cir.setReturnValue(true);
        }
    }
}

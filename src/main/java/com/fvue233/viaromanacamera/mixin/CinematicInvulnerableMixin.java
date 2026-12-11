package com.fvue233.viaromanacamera.mixin;

import com.fvue233.viaromanacamera.cinematic.CinematicServerSession;

import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 电影寻路期间的免伤兜底：即使漏网的流矢、爆炸、环境伤害打到玩家，也不掉血。
 *
 * 注入 LivingEntity.isInvulnerableTo(DamageSource) 而不是 hurt：
 * Player.hurt / ServerPlayer.hurt 的第一行都会调用它，返回 true 时原版自己
 * 直接放弃这次伤害，不会有 hurt 动画、击退、combat tracker、仇恨记录等副作用；
 * 且 Player.isInvulnerableTo / ServerPlayer.isInvulnerableTo 都通过 super 走到这里，
 * 一个注入点覆盖全部玩家伤害路径。
 *
 * 无状态：只在会话存在期间返回 true，电影结束（或跳过）后立刻恢复正常，
 * 不会像 setInvulnerable(true) 那样写实体数据、需要手动还原。
 */
@Mixin(LivingEntity.class)
public abstract class CinematicInvulnerableMixin {

    @Inject(method = "isInvulnerableTo", at = @At("HEAD"), cancellable = true)
    private void viaromanacamera$invulnerableDuringJourney(DamageSource source,
                                                           CallbackInfoReturnable<Boolean> cir) {
        if (CinematicServerSession.isTravelling((LivingEntity) (Object) this)) {
            cir.setReturnValue(true);
        }
    }
}

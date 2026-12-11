package com.fvue233.viaromanacamera.mixin;

import com.fvue233.viaromanacamera.cinematic.CinematicServerSession;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.targeting.TargetingConditions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 电影寻路期间让所有 AI 目标选择忽略旅程中的玩家。
 *
 * 1.21.1 里绝大多数敌对生物选目标都走 TargetingConditions.test(attacker, target)：
 * NearestAttackableTargetGoal、HurtByTargetGoal 的援护、劫掠 / 村民 / 动物追随等
 * 共用这一个判定入口，在这里返回 false 等于「该玩家不可作为攻击目标」，
 * 比逐类改 AI 干净得多，也不会改变怪物对其它实体的正常行为。
 *
 * 只拦【新】锁定，已经咬住玩家的怪物由 CinematicServerSession.clearHostileTargets()
 * 每 tick 主动清 target 与 Brain 记忆；伤害由 CinematicInvulnerableMixin 兜底。
 */
@Mixin(TargetingConditions.class)
public abstract class MobTargetingMixin {

    @Inject(method = "test", at = @At("HEAD"), cancellable = true)
    private void viaromanacamera$ignoreTravellingPlayer(LivingEntity attacker, LivingEntity target,
                                                        CallbackInfoReturnable<Boolean> cir) {
        if (CinematicServerSession.isTravelling(target)) cir.setReturnValue(false);
    }
}

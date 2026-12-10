package com.fvue233.viaromanacamera.mixin;

import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.item.BoatItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * 暴露 BoatItem 的私有 getBoat(...)（即"放船"这一步）。
 *
 * 参考 Memory Atlas 的 AtlasBoatItemInvoker：直接 new Boat / ChestBoat 会丢失
 * 船的类型（运输船、竹筏）与放置逻辑；走 BoatItem 自己的方法才是真正的"放船"。
 * 之后再由 CinematicServerSession 广播进世界、消耗 1 个船物品、
 * player.startRiding(...) 模拟玩家右键坐上去。
 */
@Mixin(BoatItem.class)
public interface BoatItemInvoker {

    @Invoker("getBoat")
    Boat viaromanacamera$getBoat(Level level, HitResult hitResult, ItemStack stack, Player player);
}

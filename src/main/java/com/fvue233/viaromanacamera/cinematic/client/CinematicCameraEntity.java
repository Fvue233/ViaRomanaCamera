package com.fvue233.viaromanacamera.cinematic.client;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * 纯客户端的假相机实体。不作为世界实体加入，只用作 Minecraft 的 cameraEntity，
 * 这样第一人称渲染时仍会正常绘制真实玩家模型（行走/奔跑/游泳/乘船姿态）。
 */
public final class CinematicCameraEntity extends Entity {

    public CinematicCameraEntity(Level level) {
        super(EntityType.MINECART, level);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
    }

    /** 放置相机；保留上一 tick 的值用于渲染插值。 */
    public void place(Vec3 cameraPos, float yaw, float pitch) {
        float eye = this.getEyeHeight();
        this.xo = this.getX();
        this.yo = this.getY();
        this.zo = this.getZ();
        this.yRotO = this.getYRot();
        this.xRotO = this.getXRot();
        this.setPos(cameraPos.x, cameraPos.y - eye, cameraPos.z);
        this.setYRot(yaw);
        this.setXRot(Mth.clamp(pitch, -89.9F, 89.9F));
    }

    /** 立即放置（首帧），避免从世界原点插值造成跳变。 */
    public void placeImmediate(Vec3 cameraPos, float yaw, float pitch) {
        place(cameraPos, yaw, pitch);
        this.setOldPosAndRot();
    }
}

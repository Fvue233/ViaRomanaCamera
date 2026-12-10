package com.fvue233.viaromanacamera.cinematic;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;

/**
 * 一段电影镜头的数据。客户端用它计算相机机位；服务端在「分段模式」下
 * 用 center 把玩家定位到对应的 Via 路径锚点。
 * 该类和客户端/服务端都可见，不能引用任何仅在物理客户端存在的类。
 *
 * 相机参数采用「电影机位」模型（参考 Memory Atlas 的 AtlasCinema.Shot）：
 * 相机相对玩家脚部，沿前进方向 ahead、侧向 side、抬高 height，
 * 瞄点在玩家 aimHeight 高处并沿前进方向前伸 lead，每段镜头有独立 fov。
 *
 * 注意：water 只作为客户端的提示/机位微调依据。
 * 真正的上船 / 游泳切换由服务端按玩家实时所处水域动态管理，
 * 不再由镜头切换瞬移决定（那样会在水陆交界处错乱）。
 */
public record CinematicShot(
        BlockPos center,       // 该段起始的 Via 路径锚点（分段模式下服务端定位到这里）
        int durationTicks,     // 镜头时长（tick）
        float dirX,            // 该段起始的路径切线方向（归一化，XZ，世界坐标）
        float dirZ,
        boolean water,         // 该锚点附近是否为水（仅提示 / 机位微调）
        int style,             // 机位预设索引
        float ahead,           // 相机沿前进方向的偏移（负 = 身后）
        float side,            // 相机侧向偏移
        float height,          // 相机高于玩家脚部的高度
        float fov,             // 该镜头的视场角（度）
        float lead,            // 瞄点沿前进方向的前伸量
        float aimHeight        // 瞄点高于玩家脚部的高度
) {

    /** 机位预设索引（对应客户端 SHOT_PRESETS） */
    public static final int SHOT_WIDE = 0;
    public static final int SHOT_SIDE = 1;
    public static final int SHOT_FRONT = 2;
    public static final int SHOT_CHASE = 3;
    public static final int SHOT_FRONT_MEDIUM = 4;
    public static final int SHOT_REAR_FULL = 5;
    public static final int SHOT_LOW = 6;
    public static final int SHOT_AERIAL = 7;

    public void write(FriendlyByteBuf buf) {
        buf.writeBlockPos(center);
        buf.writeInt(durationTicks);
        buf.writeFloat(dirX);
        buf.writeFloat(dirZ);
        buf.writeBoolean(water);
        buf.writeInt(style);
        buf.writeFloat(ahead);
        buf.writeFloat(side);
        buf.writeFloat(height);
        buf.writeFloat(fov);
        buf.writeFloat(lead);
        buf.writeFloat(aimHeight);
    }

    public static CinematicShot read(FriendlyByteBuf buf) {
        return new CinematicShot(
                buf.readBlockPos(),
                buf.readInt(),
                buf.readFloat(),
                buf.readFloat(),
                buf.readBoolean(),
                buf.readInt(),
                buf.readFloat(),
                buf.readFloat(),
                buf.readFloat(),
                buf.readFloat(),
                buf.readFloat(),
                buf.readFloat()
        );
    }

    public static void writeList(FriendlyByteBuf buf, List<CinematicShot> shots) {
        buf.writeInt(shots.size());
        for (CinematicShot shot : shots) shot.write(buf);
    }

    public static List<CinematicShot> readList(FriendlyByteBuf buf) {
        int size = buf.readInt();
        if (size < 0 || size > 128) throw new IllegalArgumentException("Invalid cinematic shot count: " + size);
        List<CinematicShot> shots = new ArrayList<>(size);
        for (int i = 0; i < size; i++) shots.add(read(buf));
        return shots;
    }
}

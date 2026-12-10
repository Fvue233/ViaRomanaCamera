package com.fvue233.viaromanacamera.cinematic;

import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * 客户端 -> 服务端：开始一次电影视角旅程，携带完整镜头计划。
 *
 * continuous = true 表示「连续全程」模式（config cameraCount = 1）：
 * 玩家沿 Via 路径锚点从头走到尾，服务端不做任何镜头边界定位，
 * 只负责水路（乘船 / 游泳）与姿态管理。
 */
public record CinematicStartC2S(BlockPos originSignPos, BlockPos destinationPos,
                                List<CinematicShot> shots, boolean continuous)
        implements CustomPacketPayload {

    public static final Type<CinematicStartC2S> TYPE =
            new Type<>(ResourceLocation.parse("viaromanacamera:cinematic_start"));

    public static final StreamCodec<RegistryFriendlyByteBuf, CinematicStartC2S> STREAM_CODEC =
            new StreamCodec<>() {
                @Override
                public CinematicStartC2S decode(RegistryFriendlyByteBuf buf) {
                    return new CinematicStartC2S(
                            buf.readBlockPos(),
                            buf.readBlockPos(),
                            CinematicShot.readList(buf),
                            buf.readBoolean()
                    );
                }

                @Override
                public void encode(RegistryFriendlyByteBuf buf, CinematicStartC2S payload) {
                    buf.writeBlockPos(payload.originSignPos());
                    buf.writeBlockPos(payload.destinationPos());
                    CinematicShot.writeList(buf, payload.shots());
                    buf.writeBoolean(payload.continuous());
                }
            };

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}

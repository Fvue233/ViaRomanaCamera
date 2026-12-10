package com.fvue233.viaromanacamera.cinematic;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** 客户端 -> 服务端：镜头切换通知、跳过、正常结束。 */
public record CinematicControlC2S(int control, int shotIndex) implements CustomPacketPayload {

    public static final int TOGGLE_RUN = 0;
    public static final int SKIP = 1;
    public static final int FINISH = 2;
    /** 客户端进入第 N 个镜头时通知服务端定位（乘船/游泳/陆地贴地）。 */
    public static final int SET_SHOT = 3;

    public static final Type<CinematicControlC2S> TYPE =
            new Type<>(ResourceLocation.parse("viaromanacamera:cinematic_control"));

    public static final StreamCodec<RegistryFriendlyByteBuf, CinematicControlC2S> STREAM_CODEC =
            new StreamCodec<>() {
                @Override
                public CinematicControlC2S decode(RegistryFriendlyByteBuf buf) {
                    return new CinematicControlC2S(buf.readVarInt(), buf.readVarInt());
                }

                @Override
                public void encode(RegistryFriendlyByteBuf buf, CinematicControlC2S payload) {
                    buf.writeVarInt(payload.control());
                    buf.writeVarInt(payload.shotIndex());
                }
            };

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}

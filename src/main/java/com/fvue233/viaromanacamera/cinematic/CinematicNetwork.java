package com.fvue233.viaromanacamera.cinematic;

import com.fvue233.viaromanacamera.ViaRomanaCamera;

import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/** 注册本附加模组的自定义网络包（双端）。 */
@EventBusSubscriber(modid = ViaRomanaCamera.MODID)
public final class CinematicNetwork {

    private CinematicNetwork() {}

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1").optional();
        registrar.playToServer(
                CinematicStartC2S.TYPE,
                CinematicStartC2S.STREAM_CODEC,
                (payload, context) -> {
                    if (context.player() instanceof ServerPlayer serverPlayer) {
                        CinematicServerSession.start(serverPlayer, payload);
                    }
                }
        );
        registrar.playToServer(
                CinematicControlC2S.TYPE,
                CinematicControlC2S.STREAM_CODEC,
                (payload, context) -> {
                    if (context.player() instanceof ServerPlayer serverPlayer) {
                        CinematicServerSession.control(serverPlayer, payload);
                    }
                }
        );
    }
}

package com.fvue233.viaromanacamera.cinematic.client;

import com.fvue233.viaromanacamera.ViaRomanaCamera;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;

/** 客户端事件：推进镜头、隐藏所有 GUI 层、绘制黑边与提示、维持游泳姿态。 */
@EventBusSubscriber(modid = ViaRomanaCamera.MODID, value = Dist.CLIENT)
public final class CinematicClientEvents {

    private CinematicClientEvents() {}

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Pre event) {
        CinematicJourney.tick();
    }

    /**
     * Post 在 LocalPlayer.tick() 之后：原版 Player.updatePlayerPose() 每 tick 会重算 pose，
     * 会把服务端同步过来的游泳 flag 覆盖掉，所以在 tick 末尾再强制一次游泳姿态。
     */
    @SubscribeEvent
    public static void onClientTickPost(ClientTickEvent.Post event) {
        CinematicJourney.enforcePose();
    }

    /** 逐个取消所有 HUD 图层（准星、物品栏、血条、聊天、Boss 条、其他 mod 的层）。 */
    @SubscribeEvent
    public static void onGuiLayerPre(RenderGuiLayerEvent.Pre event) {
        if (CinematicJourney.isActive()) event.setCanceled(true);
    }

    /** Post 仍会触发，在这里画电影黑边和右下角提示。 */
    @SubscribeEvent
    public static void onGuiPost(RenderGuiEvent.Post event) {
        if (CinematicJourney.isActive()) CinematicRenderer.render(event.getGuiGraphics());
    }

    @SubscribeEvent
    public static void onMouseButton(InputEvent.MouseButton.Pre event) {
        if (CinematicJourney.isActive()) event.setCanceled(true);
    }

    /** 模式 4 按住 Alt + 滚轮调前后距离；电影期间滚轮一律吞掉，避免 GUI 缩放等干扰。 */
    @SubscribeEvent
    public static void onMouseScroll(InputEvent.MouseScrollingEvent event) {
        if (!CinematicJourney.isActive()) return;
        if (CinematicJourney.isFreeCameraActive() && CinematicJourney.isAltDown()) {
            CinematicJourney.adjustFreeDistance(event.getScrollDeltaY());
        }
        event.setCanceled(true);
    }
}

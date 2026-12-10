package com.fvue233.viaromanacamera.mixin;

import java.util.List;

import com.fvue233.viaromanacamera.cinematic.client.CinematicJourney;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.rasanovum.viaromana.client.FadeManager;
import net.rasanovum.viaromana.client.gui.TeleportMapScreen;
import net.rasanovum.viaromana.network.packets.DestinationResponseS2C;
import net.rasanovum.viaromana.storage.player.PlayerData;
import net.rasanovum.viaromana.teleport.TeleportHelper;
import net.rasanovum.viaromana.util.EffectUtils;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 拦截 Via Romana 地图界面的传送请求：把「直接传送」改为电影视角旅程。
 * 保留原版的三个前置校验（正在记录路径 / 旅途疲劳 / 正在渐隐），校验不通过时回退原版行为。
 */
@Mixin(value = TeleportMapScreen.class, remap = false)
public abstract class TeleportMapScreenMixin {

    @Shadow(remap = false) @Final private BlockPos signPos;
    @Shadow(remap = false) @Final private BlockPos sourceNodePos;
    @Shadow(remap = false) @Final private List<DestinationResponseS2C.NodeNetworkInfo> networkNodes;

    @Shadow(remap = false)
    public abstract void onClose();

    @Inject(method = "selectDestination", at = @At("HEAD"), cancellable = true, remap = false)
    private void viaromanacamera$startCinematic(TeleportHelper.TeleportDestination destination, CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null) return;

        // 让原版处理这些情况（显示提示并关闭界面）
        if (PlayerData.isChartingPath(player)
                || EffectUtils.hasEffect(player, "travellers_fatigue")
                || FadeManager.isActive()) {
            return;
        }

        if (!CinematicJourney.start(signPos, sourceNodePos, networkNodes, destination, player)) return;

        this.onClose();
        ci.cancel();
    }
}

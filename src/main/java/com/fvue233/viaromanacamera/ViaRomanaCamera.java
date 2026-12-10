package com.fvue233.viaromanacamera;

import org.slf4j.Logger;

import com.mojang.logging.LogUtils;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;

@Mod(ViaRomanaCamera.MODID)
public class ViaRomanaCamera {
    public static final String MODID = "viaromanacamera";
    public static final Logger LOGGER = LogUtils.getLogger();

    public ViaRomanaCamera(IEventBus modEventBus, ModContainer modContainer) {
        // 生成 config/viaromanacamera-client.toml，用户可直接改镜头数量
        modContainer.registerConfig(ModConfig.Type.CLIENT, CinematicConfig.SPEC);
    }
}

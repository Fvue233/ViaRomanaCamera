package com.fvue233.viaromanacamera.mixin.client;

import com.fvue233.viaromanacamera.cinematic.client.CinematicJourney;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyboardHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 电影视角快捷键：小键盘 1 / 2 / 3 / 4 与 ESC。
 *
 * 参考 Memory Atlas 的做法，在 KeyboardHandler.keyPress 的 HEAD 拦截，比
 * InputEvent.Key 更底层：不受 GUI 状态、也不受 handleKeybinds 屏蔽的影响。
 *
 * 键码来自 InputConstants（旧的硬编码 335/336/337 其实是 NUMPADENTER /
 * NUMPADEQUALS / 未定义，所以按键完全没反应）。
 * 同时兼容 NumLock 关闭时小键盘产生的 END / DOWN / PAGEDOWN / LEFT。
 */
@Mixin(KeyboardHandler.class)
public abstract class KeyboardHandlerMixin {

    private static final int GLFW_PRESS = 1;

    @Inject(method = "keyPress", at = @At("HEAD"), cancellable = true)
    private void viaromanacamera$cinematicKeys(long window, int key, int scancode,
                                               int action, int modifiers, CallbackInfo ci) {
        if (!CinematicJourney.isActive() || action != GLFW_PRESS) return;
        switch (key) {
            case InputConstants.KEY_NUMPAD1, InputConstants.KEY_END -> {
                CinematicJourney.toggleRun();
                ci.cancel();
            }
            case InputConstants.KEY_NUMPAD2, InputConstants.KEY_DOWN -> {
                CinematicJourney.toggleLetterbox();
                ci.cancel();
            }
            case InputConstants.KEY_NUMPAD3, InputConstants.KEY_PAGEDOWN -> {
                CinematicJourney.toggleHints();
                ci.cancel();
            }
            case InputConstants.KEY_NUMPAD4, InputConstants.KEY_LEFT -> {
                CinematicJourney.toggleCameraAvoidance();
                ci.cancel();
            }
            case InputConstants.KEY_ESCAPE -> {
                CinematicJourney.skip();
                ci.cancel();
            }
            default -> { /* 其余按键交给 MinecraftMixin 吞掉 */ }
        }
    }
}

package com.fvue233.viaromanacamera.cinematic.client;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.util.Mth;

/** 电影模式的 HUD：上下黑边、镜头切换淡场、右下角操作提示。 */
public final class CinematicRenderer {

    private CinematicRenderer() {}

    public static void render(GuiGraphics graphics) {
        Minecraft mc = Minecraft.getInstance();
        int width = mc.getWindow().getGuiScaledWidth();
        int height = mc.getWindow().getGuiScaledHeight();

        // 上下电影黑边（小键盘2 可开关，带平滑过渡）
        float amount = CinematicJourney.getLetterboxAmount();
        int bar = (int) (height * 0.11F * amount);
        if (bar > 0) {
            graphics.fill(0, 0, width, bar, 0xFF000000);
            graphics.fill(0, height - bar, width, height, 0xFF000000);
        }

        // 镜头切换时的短暂黑场
        float fade = CinematicJourney.getShotFade();
        if (fade > 0.001F) {
            int alpha = (int) (Mth.clamp(fade, 0.0F, 1.0F) * 255.0F) & 0xFF;
            graphics.fill(0, 0, width, height, (alpha << 24));
        }

        if (CinematicJourney.isShowHints()) {
            drawHints(graphics, mc.font, width, height, bar);
        }
    }

    private static void drawHints(GuiGraphics graphics, Font font, int width, int height, int bar) {
        List<Component> lines = new ArrayList<>();
        lines.add(hint("[小键盘1]", " 切换行走 / 奔跑   当前：",
                CinematicJourney.isRunning() ? "奔跑" : "行走",
                CinematicJourney.isRunning() ? ChatFormatting.RED : ChatFormatting.GREEN));
        lines.add(hint("[小键盘2]", " 电影黑边   ",
                CinematicJourney.isLetterbox() ? "开" : "关",
                CinematicJourney.isLetterbox() ? ChatFormatting.GREEN : ChatFormatting.GRAY));
        lines.add(hint("[小键盘3]", " 提示显示   ",
                CinematicJourney.isShowHints() ? "开" : "关",
                CinematicJourney.isShowHints() ? ChatFormatting.GREEN : ChatFormatting.GRAY));
        lines.add(hint("[小键盘4]", " 镜头避障   ",
                CinematicJourney.isCameraAvoidance() ? "开" : "关",
                CinematicJourney.isCameraAvoidance() ? ChatFormatting.GREEN : ChatFormatting.GRAY));
        lines.add(hint("[ESC]", " 跳过电影视角", "", ChatFormatting.WHITE));
        if (CinematicJourney.isFreeCamera()) {
            lines.add(hint("[Alt+鼠标]", " 相机方向   ",
                    (int) CinematicJourney.getFreeYaw() + "° / "
                            + (int) CinematicJourney.getFreePitch() + "°",
                    ChatFormatting.WHITE));
            lines.add(hint("[Alt+滚轮]", " 前后距离   ",
                    (Math.round(CinematicJourney.getFreeDistance() * 10.0) / 10.0) + "m",
                    ChatFormatting.WHITE));
        }
        String shotLabel = CinematicJourney.isFreeCamera() ? "自由镜头"
                : CinematicJourney.isContinuous() ? "机位" : "镜头";
        lines.add(Component.literal(shotLabel + " ")
                .withStyle(ChatFormatting.GRAY)
                .append(Component.literal((CinematicJourney.getShotIndex() + 1) + " / " + CinematicJourney.getShotCount())
                        .withStyle(ChatFormatting.WHITE))
                .append(Component.literal("   路程 " + (int) CinematicJourney.getTotalDistance() + "m   ")
                        .withStyle(ChatFormatting.GRAY))
                .append(CinematicJourney.getStatusComponent())
                .append(Component.literal("   " + CinematicJourney.getShotName()
                                + " · " + (int) CinematicJourney.getFovValue() + "°")
                        .withStyle(ChatFormatting.GOLD)));
        lines.add(Component.literal("模式 ")
                .withStyle(ChatFormatting.GRAY)
                .append(Component.literal(CinematicJourney.getModeLabel()).withStyle(ChatFormatting.YELLOW))
                .append(Component.literal("   路径锚点 ").withStyle(ChatFormatting.GRAY))
                .append(Component.literal(Math.min(CinematicJourney.getAnchorIndex() + 1,
                        CinematicJourney.getAnchorCount()) + " / " + CinematicJourney.getAnchorCount())
                        .withStyle(ChatFormatting.WHITE))
                .append(Component.literal(CinematicJourney.isContinuous()
                                ? "   （机位池循环切换）" : "   （切镜沿路径锚点）")
                        .withStyle(ChatFormatting.DARK_GRAY)));

        int maxWidth = 0;
        for (Component line : lines) maxWidth = Math.max(maxWidth, font.width(line));
        int padding = 7;
        int lineHeight = font.lineHeight + 3;
        int boxWidth = maxWidth + padding * 2;
        int boxHeight = lines.size() * lineHeight + padding * 2 - 3;
        int x = width - boxWidth - 14;
        int y = height - boxHeight - 14 - bar;

        graphics.fill(x - 1, y - 1, x + boxWidth + 1, y + boxHeight + 1, 0x30FFFFFF);
        graphics.fill(x, y, x + boxWidth, y + boxHeight, 0xB0000000);
        int cursorY = y + padding;
        for (Component line : lines) {
            graphics.drawString(font, line, x + padding, cursorY, 0xFFFFFFFF, true);
            cursorY += lineHeight;
        }
    }

    private static MutableComponent hint(String key, String body, String value, ChatFormatting valueColor) {
        MutableComponent component = Component.literal(key).withStyle(ChatFormatting.GOLD)
                .append(Component.literal(body).withStyle(ChatFormatting.WHITE));
        if (!value.isEmpty()) component.append(Component.literal(value).withStyle(valueColor));
        return component;
    }
}

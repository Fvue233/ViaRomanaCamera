package com.fvue233.viaromanacamera;

import com.fvue233.viaromanacamera.cinematic.client.CinematicJourney;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;

/**
 * 游戏内调整镜头数量 / 显示偏好的客户端指令，与 config 文件双向同步：
 *   /viaromanacamera                          查看当前值与显示状态
 *   /viaromanacamera cameraCount 1           设置并写回 viaromanacamera-client.toml
 *   /viaromanacamera hints off               永久隐藏右下角提示（小键盘3 亦可切换）
 *   /viaromanacamera bars off                永久关闭电影黑边（小键盘2 亦可切换）
 *   /viaromanacamera avoidance off           永久关闭自动镜头避障（小键盘4 亦可切换）
 *   /vrcamera ...                            短别名，同上
 *
 * cameraCount 只有 1 / 2 / 3 / 4 四档：
 *   1 = 连续全程（机位每 10-15 秒切换）  2 = 开头+结尾两段  3 = 按路程自动 3-6 段
 *   4 = 自由相机（Alt+鼠标调方向 / Alt+滚轮调前后距离）
 *
 * 因为镜头数量与显示偏好只影响客户端，且配置是 CLIENT 类型，所以用客户端命令栈；
 * 手动改 config 文件后，这里读到的也是最新值（spec 每次实时读取）。
 */
@EventBusSubscriber(modid = ViaRomanaCamera.MODID, value = Dist.CLIENT)
public final class CinematicCommands {

    private static final int TOGGLE_HINTS = 0;
    private static final int TOGGLE_BARS = 1;
    private static final int TOGGLE_AVOIDANCE = 2;

    private CinematicCommands() {}

    @SubscribeEvent
    public static void register(RegisterClientCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();
        dispatcher.register(root("viaromanacamera"));
        dispatcher.register(root("vrcamera"));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> root(String name) {
        return Commands.literal(name)
                .executes(ctx -> report(ctx.getSource()))
                .then(Commands.literal("cameraCount")
                        .executes(ctx -> report(ctx.getSource()))
                        .then(Commands.argument("count", IntegerArgumentType.integer(1, 4))
                                .executes(ctx -> set(ctx.getSource(),
                                        IntegerArgumentType.getInteger(ctx, "count")))))
                .then(toggle("hints", TOGGLE_HINTS))
                .then(toggle("bars", TOGGLE_BARS))
                .then(toggle("avoidance", TOGGLE_AVOIDANCE))
                .then(Commands.literal("info")
                        .executes(ctx -> report(ctx.getSource())));
    }

    /** hints = 右下角提示；bars = 电影黑边；avoidance = 自动镜头避障，均写回 config。 */
    private static LiteralArgumentBuilder<CommandSourceStack> toggle(String name, int which) {
        return Commands.literal(name)
                .executes(ctx -> report(ctx.getSource()))
                .then(Commands.literal("on")
                        .executes(ctx -> setToggle(ctx.getSource(), which, true)))
                .then(Commands.literal("off")
                        .executes(ctx -> setToggle(ctx.getSource(), which, false)));
    }

    private static int setToggle(CommandSourceStack source, int which, boolean value) {
        boolean saved = switch (which) {
            case TOGGLE_HINTS -> CinematicJourney.setHintsEnabled(value);
            case TOGGLE_AVOIDANCE -> CinematicJourney.setCameraAvoidanceEnabled(value);
            default -> CinematicJourney.setLetterboxEnabled(value);
        };
        String what = switch (which) {
            case TOGGLE_HINTS -> "右下角提示";
            case TOGGLE_AVOIDANCE -> "自动镜头避障";
            default -> "电影黑边";
        };
        String state = which == TOGGLE_AVOIDANCE
                ? (value ? "开启" : "关闭") : (value ? "显示" : "隐藏");
        source.sendSystemMessage(Component.literal(
                        "[Via Romana Camera] " + what + "已设为「" + state + "」"
                                + (saved ? "，已写入 config，之后每次传送 / 重启都保持该状态"
                                        : "（配置尚未加载，仅本次会话生效）"))
                .withStyle(saved ? ChatFormatting.GREEN : ChatFormatting.GOLD));
        if (which == TOGGLE_HINTS && !value) {
            source.sendSystemMessage(Component.literal(
                            "  恢复显示：/viaromanacamera hints on，或在电影视角中按小键盘3")
                    .withStyle(ChatFormatting.GRAY));
        }
        if (which == TOGGLE_AVOIDANCE) {
            source.sendSystemMessage(Component.literal(
                            value ? "  相机被方块挡住视线时会自动拉近到墙前"
                                    : "  机位严格按预设放置，不再自动拉近，可能穿墙")
                    .withStyle(ChatFormatting.GRAY));
        }
        return 1;
    }

    private static int set(CommandSourceStack source, int value) {
        if (!CinematicConfig.setCameraCount(value)) {
            source.sendFailure(Component.literal("[Via Romana Camera] 配置尚未加载完成，请稍后再试"));
            return 0;
        }
        source.sendSystemMessage(Component.literal(
                        "[Via Romana Camera] 镜头数量已设为 " + value
                                + "（" + CinematicConfig.modeName()
                                + "），已写入 config 文件，下次点击传送即生效")
                .withStyle(ChatFormatting.GREEN));
        return 1;
    }

    private static int report(CommandSourceStack source) {
        int n = CinematicConfig.cameraCount();
        source.sendSystemMessage(Component.literal(
                        "[Via Romana Camera] 当前 cameraCount = " + n
                                + "（" + CinematicConfig.modeName() + "）")
                .withStyle(ChatFormatting.GOLD));
        source.sendSystemMessage(Component.literal(
                        "  1 = 连续全程（每 " + CinematicConfig.continuousMinSeconds() + "-"
                                + CinematicConfig.continuousMaxSeconds() + " 秒切换机位）")
                .withStyle(ChatFormatting.GRAY));
        source.sendSystemMessage(Component.literal(
                        "  2 = 开头 + 结尾两个镜头    /    3 = 按路程长短自动分配 3-6 段")
                .withStyle(ChatFormatting.GRAY));
        source.sendSystemMessage(Component.literal(
                        "  4 = 自由相机：Alt+鼠标 调方向，Alt+滚轮 调前后距离")
                .withStyle(ChatFormatting.GRAY));
        source.sendSystemMessage(Component.literal(
                        "  右下角提示：" + onOff(CinematicJourney.isShowHints())
                                + "    电影黑边：" + onOff(CinematicJourney.isLetterbox())
                                + "    自动镜头避障：" + onOff(CinematicJourney.isCameraAvoidance()))
                .withStyle(ChatFormatting.GRAY));
        source.sendSystemMessage(Component.literal(
                        "  自动镜头避障：开 = 相机被挡自动拉近；关 = 机位固定，可能穿墙"
                                + "（电影中小键盘4 亦可切换）")
                .withStyle(ChatFormatting.DARK_GRAY));
        source.sendSystemMessage(Component.literal(
                        "  修改：/viaromanacamera cameraCount <1|2|3|4> | hints on|off |"
                                + " bars on|off | avoidance on|off")
                .withStyle(ChatFormatting.GRAY));
        source.sendSystemMessage(Component.literal(
                        "  也可直接编辑 config/viaromanacamera-client.toml")
                .withStyle(ChatFormatting.GRAY));
        return 1;
    }

    private static String onOff(boolean value) {
        return value ? "显示" : "隐藏";
    }
}

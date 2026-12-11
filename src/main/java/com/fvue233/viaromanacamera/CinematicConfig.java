package com.fvue233.viaromanacamera;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * 电影视角配置（客户端，文件：config/viaromanacamera-client.toml）。
 *
 * cameraCount 四档语义（指令 /viaromanacamera cameraCount 1|2|3|4）：
 *   1 = 连续全程：玩家沿 Via 路径锚点从起点一路走到终点，中途不分段瞬移；
 *       相机机位每 10-15 秒随机切换一次，全程都有摄像头覆盖。
 *   2 = 开头 + 结尾两个镜头：只在起点与终点各播一段，切镜时沿路径锚点定位。
 *   3 = 自动：按路程长短随机分配 3-6 段（起点 + 终点 + 中间段）。
 *   4 = 自由相机：全程连续行走，但机位不自动切换，改由玩家手动控制：
 *       按住 Alt + 移动鼠标 -> 调整相机方向（左右环绕 / 上下俯仰）；
 *       按住 Alt + 滚轮   -> 调整相机与玩家的前后距离。
 *
 * 显示偏好 showHints / letterbox 也会由小键盘 3 / 2 实时写回本文件：
 * 按一次隐藏后，后面每一次传送、乃至重启游戏都保持隐藏，不再每次重新弹出提示。
 * cameraAvoidance（自动镜头避障）由小键盘 4 切换并写回本文件：
 * 开启时相机做视线遮挡检测，被墙 / 树挡住就拉近到墙前；关闭时按预设机位原样放置，
 * 允许相机穿过方块，适合想要固定构图、不希望机位被自动拉近的场景。
 */
public final class CinematicConfig {

    /** 默认自动分段（模式 3） */
    private static final int DEFAULT_CAMERA_COUNT = 3;
    /** 模式 1 的机位切换间隔固定为 10-15 秒（不做成 config，避免旧 toml 残留值覆盖） */
    private static final int CONTINUOUS_MIN_SECONDS = 10;
    private static final int CONTINUOUS_MAX_SECONDS = 15;

    /** 模式：1=连续全程，2=开头+结尾两段，3=按路程自动 3-6 段，4=玩家自由控制相机。 */
    public static final ModConfigSpec.IntValue CAMERA_COUNT;
    /** 右下角操作提示（小键盘3 切换，状态持久化） */
    public static final ModConfigSpec.BooleanValue SHOW_HINTS;
    /** 电影上下黑边（小键盘2 切换，状态持久化） */
    public static final ModConfigSpec.BooleanValue LETTERBOX;
    /** 自动镜头避障：相机视线被方块挡住时自动拉近（小键盘4 切换，状态持久化） */
    public static final ModConfigSpec.BooleanValue CAMERA_AVOIDANCE;

    public static final ModConfigSpec SPEC;

    static {
        ModConfigSpec.Builder builder = new ModConfigSpec.Builder();

        builder.push("cinematic");
        CAMERA_COUNT = builder
                .comment(
                        "摄像机数量 / 模式（只能取 1、2、3、4）：",
                        "  1 = 连续全程：玩家沿 Via 路径锚点从头连续走到尾，不分段瞬移；",
                        "      相机机位每 10-15 秒随机切换一次，全程都有摄像头",
                        "  2 = 开头 + 结尾两个镜头（起点一段、终点一段）",
                        "  3 = 自动，按路程长短随机分配 3-6 段（起点 + 终点 + 中间段）",
                        "  4 = 自由相机：全程连续，机位由玩家手动控制",
                        "      Alt + 移动鼠标 调整相机方向；Alt + 滚轮 调整前后距离")
                .defineInRange("cameraCount", DEFAULT_CAMERA_COUNT, 1, 4);
        SHOW_HINTS = builder
                .comment(
                        "右下角操作提示是否显示（电影中小键盘3 可切换，切换结果会写回本文件）",
                        "设为 false 后，之后每次传送 / 重启游戏都不再显示提示，避免常驻文字占视角",
                        "也可用 /viaromanacamera hints off 永久隐藏")
                .define("showHints", true);
        LETTERBOX = builder
                .comment(
                        "电影上下黑边是否显示（电影中小键盘2 可切换，切换结果会写回本文件）",
                        "设为 false 后，之后每次传送 / 重启游戏都不再显示黑边",
                        "也可用 /viaromanacamera bars off 永久关闭")
                .define("letterbox", true);
        CAMERA_AVOIDANCE = builder
                .comment(
                        "自动镜头避障（电影中小键盘4 可切换，切换结果会写回本文件）",
                        "true  = 相机被墙 / 树等方块挡住视线时，自动拉近到遮挡物前方，避免穿墙",
                        "false = 机位严格按预设（或模式4 玩家手动设定）放置，不做遮挡拉近，可能穿墙",
                        "也可用 /viaromanacamera avoidance on|off 切换")
                .define("cameraAvoidance", true);
        builder.pop();

        SPEC = builder.build();
    }

    private CinematicConfig() {}

    /** 实时读取，永远返回 1 / 2 / 3 / 4。 */
    public static int cameraCount() {
        if (!SPEC.isLoaded()) return DEFAULT_CAMERA_COUNT;
        int v = CAMERA_COUNT.get();
        if (v < 1 || v > 4) return DEFAULT_CAMERA_COUNT;
        return v;
    }

    /**
     * 由 /viaromanacamera cameraCount 指令调用：改内存值并立即写回
     * config/viaromanacamera-client.toml，保证指令与配置文件双向同步。
     */
    public static boolean setCameraCount(int value) {
        if (!SPEC.isLoaded()) return false;
        int clamped = Math.max(1, Math.min(4, value));
        CAMERA_COUNT.set(clamped);
        CAMERA_COUNT.save();
        return true;
    }

    /** config 是否已完成加载（未加载时只改运行时状态，不写文件）。 */
    public static boolean isLoaded() {
        return SPEC.isLoaded();
    }

    public static boolean showHints() {
        return !SPEC.isLoaded() || SHOW_HINTS.get();
    }

    public static boolean letterbox() {
        return !SPEC.isLoaded() || LETTERBOX.get();
    }

    /** 自动镜头避障是否开启（未加载 config 时默认开启，保持原行为）。 */
    public static boolean cameraAvoidance() {
        return !SPEC.isLoaded() || CAMERA_AVOIDANCE.get();
    }

    /** 由小键盘3 / hints 指令调用：立即写回 toml，后续传送与重启都保持该状态。 */
    public static boolean setShowHints(boolean value) {
        if (!SPEC.isLoaded()) return false;
        SHOW_HINTS.set(value);
        SHOW_HINTS.save();
        return true;
    }

    /** 由小键盘2 / bars 指令调用：立即写回 toml，后续传送与重启都保持该状态。 */
    public static boolean setLetterbox(boolean value) {
        if (!SPEC.isLoaded()) return false;
        LETTERBOX.set(value);
        LETTERBOX.save();
        return true;
    }

    /** 由小键盘4 / avoidance 指令调用：立即写回 toml，后续传送与重启都保持该状态。 */
    public static boolean setCameraAvoidance(boolean value) {
        if (!SPEC.isLoaded()) return false;
        CAMERA_AVOIDANCE.set(value);
        CAMERA_AVOIDANCE.save();
        return true;
    }

    public static int continuousMinSeconds() {
        return CONTINUOUS_MIN_SECONDS;
    }

    public static int continuousMaxSeconds() {
        return CONTINUOUS_MAX_SECONDS;
    }

    /** 给 HUD 看的模式名。 */
    public static String modeName() {
        return switch (cameraCount()) {
            case 1 -> "连续全程（每 10-15 秒切换机位）";
            case 2 -> "开头 + 结尾 2 段";
            case 4 -> "自由相机（Alt+鼠标 / Alt+滚轮）";
            default -> "自动分段（按路程 3-6 段）";
        };
    }
}

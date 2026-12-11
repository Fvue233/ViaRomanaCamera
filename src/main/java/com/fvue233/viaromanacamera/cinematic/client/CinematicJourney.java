package com.fvue233.viaromanacamera.cinematic.client;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;

import com.fvue233.viaromanacamera.CinematicConfig;
import com.fvue233.viaromanacamera.cinematic.CinematicControlC2S;
import com.fvue233.viaromanacamera.cinematic.CinematicShot;
import com.fvue233.viaromanacamera.cinematic.CinematicStartC2S;

import com.mojang.blaze3d.platform.InputConstants;
import dev.corgitaco.dataanchor.network.broadcast.PacketBroadcaster;
import net.minecraft.ChatFormatting;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.item.BoatItem;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.neoforged.neoforge.network.PacketDistributor;
import net.rasanovum.viaromana.network.packets.DestinationResponseS2C;
import net.rasanovum.viaromana.network.packets.TeleportRequestC2S;
import net.rasanovum.viaromana.teleport.TeleportHelper;

/**
 * 客户端电影视角总状态机。
 *
 * 路径：用 Via Romana 的 NodeNetworkInfo.position / connections 做 BFS，
 * 得到玩家绘制路径时的【路径锚点链】。每 tick 把玩家朝向指向当前目标锚点并逐个推进，
 * 玩家只会沿这条折线走，不再朝"镜头中心到下一中心"的直线乱走
 * （旧代码还把 yaw 写成 atan2(dx, dz)，X 轴镜像，实际是朝反方向走）。
 *
 * 模式（config cameraCount，1 / 2 / 3 / 4 四档）：
 *   1  连续全程：玩家从头沿锚点连续走到终点，中途不瞬移；
 *      机位每 10-15 秒随机切换一次（机位池循环），全程有镜头覆盖。
 *   2  开头 + 结尾两段：切镜时通知服务端把玩家定位到该段的路径锚点。
 *   3  自动：按路程长短随机 3-6 段，切镜沿路径锚点定位。
 *   4  自由相机：同样全程连续，但不切镜；Alt+鼠标调方向、Alt+滚轮调前后距离。
 *
 * 相机实现参考 Memory Atlas 的 AtlasCinema：机位预设、独立 FOV、瞄点前伸、
 * 视线遮挡检测、与玩家同源的渲染插值位置。
 */
public final class CinematicJourney {

    // ---- 慢镜头参数：步伐慢、镜头长 ----
    private static final float WALK_IMPULSE = 0.32F;
    private static final float RUN_IMPULSE = 0.52F;
    /** 玩家正常行走约 4.317 m/s；0.32 输入 => 每 tick 约 0.069 格，用于估算连续模式时长 */
    private static final double BLOCKS_PER_TICK = WALK_IMPULSE * 4.317 / 20.0;
    /** 判定"到达终点"的水平距离阈值（格） */
    private static final double ARRIVE_RADIUS_SQ = 1.6 * 1.6;
    /** 距离当前路径锚点小于多少格就推进到下一个锚点 */
    private static final double ANCHOR_RADIUS_SQ = 2.2 * 2.2;
    /** 每 tick 最大转向角度：平滑转向，不再每 tick 硬设朝向 */
    private static final float MAX_TURN_PER_TICK = 7.0F;
    /** 相机位置 / 朝向低通滤波系数 */
    private static final double CAMERA_SMOOTH = 0.22;
    /** FOV 变焦平滑系数 */
    private static final float FOV_SMOOTH = 0.08F;
    /** 连续模式的机位池大小（每 10-15 秒切一次，循环使用，包体积小） */
    private static final int CONTINUOUS_POOL_SIZE = 24;
    /** 无船游泳时脚部保持在水面下方多少格（身体半浸，isInWater() 恒为 true） */
    private static final double SWIM_SURFACE_OFFSET = 0.42;
    /** 无重力下把玩家 Y 平滑拉向水面的系数，水面有落差时自然跟随，不硬瞬移 */
    private static final double SWIM_Y_LERP = 0.35;

    // ---- 局部避障（仅陆地步行时生效，乘船 / 游泳交给原版物理）----
    /** 前方 0.9~2.6 格开始探测：按 0.069 格/tick 约 30+ tick 提前量，足够把朝向转过去 */
    private static final double AVOID_PROBE_MIN = 0.9;
    private static final double AVOID_PROBE_MAX = 2.6;
    private static final double AVOID_PROBE_STEP = 0.55;
    /** 绕行偏航角（度）：起步 55°，随绕行推进收敛到 32°，绕过后自然回到路径方向 */
    private static final float AVOID_TURN = 55.0F;
    private static final float AVOID_TURN_MIN = 32.0F;
    /** 一次绕行至少维持的 tick（约 2 秒，够横向让开一格宽的树干） */
    private static final int AVOID_HOLD_TICKS = 40;
    /** 前方连续畅通多少 tick 后可以提前结束绕行 */
    private static final int AVOID_CLEAR_TICKS = 16;
    /** 绕行方向也走不动时，卡住多少 tick 就换另一侧 */
    private static final int AVOID_STALL_TICKS = 14;

    // ---- 模式 4：自由相机（玩家手动控制机位）----
    /** 相机与玩家的默认前后距离（格）及可调范围 */
    private static final double FREE_DISTANCE_DEFAULT = 6.5;
    private static final double FREE_DISTANCE_MIN = 2.0;
    private static final double FREE_DISTANCE_MAX = 16.0;
    /** 默认相对玩家行进方向的偏航 / 俯仰（度） */
    private static final float FREE_YAW_DEFAULT = 22.0F;
    private static final float FREE_PITCH_DEFAULT = 14.0F;
    private static final float FREE_PITCH_MIN = -30.0F;
    private static final float FREE_PITCH_MAX = 70.0F;
    /** 鼠标每像素改变的角度、滚轮每格改变的距离 */
    private static final double FREE_YAW_PER_PIXEL = 0.22;
    private static final double FREE_PITCH_PER_PIXEL = 0.16;
    private static final double FREE_DISTANCE_PER_SCROLL = 0.9;
    /** 瞄点高度（玩家脚部往上）与固定 FOV */
    private static final double FREE_AIM_HEIGHT = 1.15;
    private static final float FREE_FOV = 60.0F;

    /**
     * 电影机位预设：{ahead, side, height, fov, lead, aimHeight}。
     * 数值参考 Memory Atlas 的 AtlasCinema.Shot。
     */
    private static final float[][] SHOT_PRESETS = {
            {-9.5F, 5.5F, 6.10F, 59.0F, 0.65F, 1.04F}, // 0 WIDE 起点远景
            {-0.9F, 6.3F, 2.35F, 53.0F, 0.33F, 1.04F}, // 1 SIDE 侧跟
            { 3.9F, 1.7F, 1.65F, 46.0F, 0.04F, 1.23F}, // 2 FRONT 正面特写
            {-4.5F, 1.5F, 1.35F, 55.0F, 0.42F, 1.04F}, // 3 CHASE 追尾
            { 6.1F, 0.9F, 1.80F, 49.0F, 0.18F, 1.14F}, // 4 FRONT_MEDIUM 前中景
            {-4.8F, 6.1F, 3.60F, 51.0F, 0.80F, 0.92F}, // 5 REAR_FULL 终点后全景
            {-2.5F, 3.0F, 0.60F, 58.0F, 0.50F, 1.35F}, // 6 LOW 低机位
            {-6.0F, 2.0F, 12.0F, 62.0F, 1.20F, 0.60F}  // 7 AERIAL 俯拍
    };
    private static final String[] SHOT_NAMES = {
            "远景", "侧跟", "正面特写", "追尾", "前中景", "后全景", "低机位", "俯拍"
    };

    /** 视线遮挡检测的 5 条偏移射线，确保相机不穿墙 */
    private static final double[][] GUARD = {
            {0.0, 0.0, 0.0},
            {0.17, 0.13, 0.17},
            {-0.17, 0.13, -0.17},
            {0.17, -0.13, -0.17},
            {-0.17, -0.13, 0.17}
    };

    private static boolean active;
    private static List<CinematicShot> shots = List.of();
    /** Via 路径锚点链：BFS 出来的完整采样点序列，最后一个是终点节点 */
    private static List<BlockPos> pathAnchors = List.of();
    /** 分段模式下每个镜头对应的起始锚点索引 */
    private static int[] shotStartAnchor = new int[0];
    private static int anchorIndex;
    private static boolean continuous;
    private static BlockPos originSignPos;
    private static BlockPos destinationPos;
    private static boolean letterbox = true;
    private static boolean showHints = true;
    /** 自动镜头避障：相机被方块挡住时拉近到墙前（小键盘4 切换，config 持久化） */
    private static boolean cameraAvoidance = true;
    private static boolean running = false;
    private static boolean hasBoat = false;
    private static float letterboxAmount = 1.0F;
    private static double elapsed;
    private static double totalDuration;
    private static double cycleDuration;
    private static double totalDistance;
    private static int shotIndex;
    private static double shotElapsed;
    private static float shotProgress;
    private static CameraType previousCameraType = CameraType.FIRST_PERSON;
    private static boolean previousHideGui = false;
    /** finish 后置位，下一次 KeyboardInput.tick 立即清空注入的输入 */
    private static boolean forceStopInput;
    private static Vec3 smoothCameraPos;
    private static float currentFov;
    /** 平滑后的玩家行进朝向（度），相机 course 跟随它 */
    private static float travelYaw;
    private static float cameraYaw;
    /** 客户端实时水路状态（HUD 与游泳姿态用） */
    private static boolean waterVisual;
    /** 电影游泳期间是否暂时移除了本地玩家重力（EntityGravityMixin 读取此开关） */
    private static boolean swimGravityRemoved;
    /** 进入电影前玩家原本的重力状态，退出时恢复 */
    private static boolean previousNoGravity;
    /** 本 tick 是否需要注入跳跃（真正被地形卡住时才置位） */
    private static boolean needJump;
    /** 上一 tick 是否坐在船里：服务端回收船、玩家下船的瞬间要补一次跳跃 */
    private static boolean wasRidingBoat;
    /** 下船后允许注入跳跃的 tick 窗口（跳上岸，且只跳一次） */
    private static int shoreJumpTicks;
    /** 跳跃冷却，避免贴墙时原地连跳 */
    private static int jumpCooldown;
    /** 上一 tick 玩家水平位置，用于判断"是否几乎没动" */
    private static double lastJumpX;
    private static double lastJumpZ;
    /** 连续几乎不动的 tick 数 */
    private static int stallTicks;
    /** 局部避障：当前绕行方向（-1 左 / +1 右 / 0 不绕行） */
    private static int avoidSign;
    /** 剩余强制绕行 tick */
    private static int avoidTicks;
    /** 前方连续畅通 tick */
    private static int avoidClearTicks;
    /** 绕行期间连续几乎不动的 tick */
    private static int avoidStallTicks;
    private static double avoidLastX;
    private static double avoidLastZ;
    /** 模式 4：机位由玩家手动控制；三个参数跨旅程保留，调好一次后面继续用 */
    private static boolean freeCamera;
    private static float freeYaw = FREE_YAW_DEFAULT;
    private static float freePitch = FREE_PITCH_DEFAULT;
    private static double freeDistance = FREE_DISTANCE_DEFAULT;

    private CinematicJourney() {}

    /** 由 TeleportMapScreen.selectDestination 的 Mixin 调用。返回 false 时回退原版直接传送。 */
    public static boolean start(BlockPos signPos, BlockPos sourceNodePos,
                                List<DestinationResponseS2C.NodeNetworkInfo> networkNodes,
                                TeleportHelper.TeleportDestination destination, LocalPlayer player) {
        if (active) return false;
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || mc.player == null || destination == null) return false;

        BlockPos target = destination.position;
        List<BlockPos> anchors = normalizePath(buildPath(sourceNodePos, target, networkNodes,
                player.blockPosition()), target);
        double distance = Math.max(destination.distance, pathLength(anchors));

        int configured = CinematicConfig.cameraCount();
        // 模式 4 与模式 1 一样全程连续行走（不分段瞬移），但机位不自动切换、由玩家接管
        freeCamera = configured == 4;
        continuous = configured == 1 || freeCamera;
        List<CinematicShot> plan;
        int[] starts;
        if (freeCamera) {
            plan = buildFreeCameraShot(anchors);
            starts = new int[0];
        } else if (continuous) {
            plan = buildContinuousShots(anchors);
            starts = new int[0];
        } else {
            Plan p = buildSegmentedShots(level, anchors, target,
                    chooseShotCount(distance, configured));
            plan = p.shots();
            starts = p.startAnchors();
        }
        if (plan.isEmpty()) return false;

        shots = plan;
        pathAnchors = anchors;
        shotStartAnchor = starts;
        originSignPos = signPos;
        destinationPos = target;
        totalDistance = distance;
        cycleDuration = 0.0;
        for (CinematicShot shot : plan) cycleDuration += shot.durationTicks();
        // 连续模式：给足走完整条路的时间（保底上限，实际靠"到达终点"结束）
        totalDuration = continuous
                ? Mth.clamp(distance / BLOCKS_PER_TICK * 1.35 + 200.0, 600.0, 24000.0)
                : cycleDuration;
        elapsed = 0.0;
        shotIndex = 0;
        shotElapsed = 0.0;
        shotProgress = 0.0F;
        anchorIndex = 0;
        // 显示偏好从 config 读取：小键盘 2/3 的切换结果会写入 toml，
        // 因此下一次传送（以及重启游戏）不会再把提示 / 黑边重新打开。
        refreshDisplayPrefs();
        running = false;
        letterboxAmount = letterbox ? 1.0F : 0.0F;
        forceStopInput = false;
        smoothCameraPos = null;
        currentFov = 0.0F;
        waterVisual = false;
        swimGravityRemoved = false;
        previousNoGravity = player.isNoGravity();
        needJump = false;
        jumpCooldown = 0;
        stallTicks = 0;
        wasRidingBoat = false;
        shoreJumpTicks = 0;
        resetAvoidance();
        lastJumpX = mc.player.getX();
        lastJumpZ = mc.player.getZ();
        travelYaw = mc.player.getYRot();
        cameraYaw = travelYaw;
        hasBoat = player.getInventory().contains(stack -> stack.getItem() instanceof BoatItem);

        previousCameraType = mc.options.getCameraType();
        previousHideGui = mc.options.hideGui;
        // 第三人称让原版正常渲染玩家模型；相机实际位置/朝向由 CameraMixin 覆盖。
        // 关键：绝不调用 setCameraEntity 换假实体，否则 isControlledCamera() 变 false，
        // serverAiStep() 会丢弃注入的输入，玩家原地不动。
        mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
        mc.options.hideGui = true;

        active = true;
        PacketDistributor.sendToServer(new CinematicStartC2S(signPos, target, plan, continuous));
        return true;
    }

    /** 每个客户端 tick 推进镜头、沿 Via 路径锚点行走。 */
    public static void tick() {
        if (!active) return;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (mc.level == null || player == null) {
            finish(true);
            return;
        }
        mc.options.hideGui = true;
        elapsed += 1.0;
        if (elapsed >= totalDuration) {
            finish(false);
            return;
        }

        int previousIndex = shotIndex;
        updateShotTiming();
        if (shotIndex != previousIndex && !continuous) {
            // 黑场期间通知服务端把玩家定位到该镜头的 Via 路径锚点
            if (shotIndex < shotStartAnchor.length) {
                anchorIndex = Mth.clamp(shotStartAnchor[shotIndex], 0, pathAnchors.size() - 1);
            }
            PacketDistributor.sendToServer(new CinematicControlC2S(
                    CinematicControlC2S.SET_SHOT, shotIndex));
        }

        // 沿路径锚点逐个推进（玩家只会走这条折线）
        advanceAnchor(player);
        if (arrivedAtDestination(player)) {
            finish(false);
            return;
        }
        waterVisual = isWaterNow(mc.level, player);

        // 朝向指向当前目标锚点；yaw = atan2(-dx, dz)（原版 forward = (-sin y, 0, cos y)）
        Vec3 aim = targetAnchorPos();
        double dx = aim.x - player.getX();
        double dz = aim.z - player.getZ();
        float desired = (float) Math.toDegrees(Math.atan2(-dx, dz));
        // 局部避障：前方有树干 / 墙等高障碍时提前偏航绕开，不再怼着树走
        desired = applyObstacleAvoidance(mc.level, player, desired);
        float current = player.getYRot();
        float delta = (float) Mth.wrapDegrees((double) (desired - current));
        // 绕行时允许稍快转向，避免还没转过去就贴上障碍；仍是平滑转向不是硬设
        float maxTurn = avoidTicks > 0 ? 11.0F : MAX_TURN_PER_TICK;
        travelYaw = current + Mth.clamp(delta, -maxTurn, maxTurn);
        player.setYRot(travelYaw);
        player.setXRot(0.0F);

        updateSwimGravity(mc.level, player);
        updateJump(player);
        // 服务端在抵岸时下船、回收船并把玩家放到陆地：检测到「刚离开船」
        // 就补一次跳跃输入，视觉上是跳上岸，而不是凭空瞬移过去。
        boolean ridingBoat = player.getVehicle() instanceof Boat;
        if (wasRidingBoat && !ridingBoat) shoreJumpTicks = 3;
        wasRidingBoat = ridingBoat;
        letterboxAmount = Mth.lerp(0.18F, letterboxAmount, letterbox ? 1.0F : 0.0F);
    }

    /**
     * 客户端 tick 末尾（player.tick 之后）强制游泳姿态：
     * 原版 Player.updatePlayerPose() 每 tick 会重算 pose，覆盖服务端同步的 flag。
     */
    public static void enforcePose() {
        if (!active) return;
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) return;
        if (waterVisual && player.getVehicle() == null) {
            player.setSwimming(true);
            player.setPose(Pose.SWIMMING);
        }
    }

    /** 结束或跳过：恢复相机与 GUI，彻底停步，然后发送原版传送请求完成最终传送。 */
    public static void finish(boolean skip) {
        if (!active) return;
        active = false;
        freeCamera = false;
        smoothCameraPos = null;
        currentFov = 0.0F;
        waterVisual = false;
        restoreGravity();
        needJump = false;
        jumpCooldown = 0;
        stallTicks = 0;
        wasRidingBoat = false;
        shoreJumpTicks = 0;
        resetAvoidance();
        forceStopInput = true;
        Minecraft mc = Minecraft.getInstance();
        mc.options.setCameraType(previousCameraType);
        mc.options.hideGui = previousHideGui;
        if (mc.player != null) {
            mc.player.setSprinting(false);
            mc.player.setSwimming(false);
            mc.player.walkAnimation.setSpeed(0.0F);
            // 兜底：即使服务端同步过的 noGravity 实体数据残留，也强制恢复原重力
            mc.player.setNoGravity(previousNoGravity);
        }
        letterboxAmount = letterbox ? 1.0F : 0.0F;
        PacketDistributor.sendToServer(new CinematicControlC2S(
                skip ? CinematicControlC2S.SKIP : CinematicControlC2S.FINISH, -1));
        PacketBroadcaster.C2S.sendToServer(new TeleportRequestC2S(originSignPos, destinationPos));
    }

    /** 由 KeyboardInputMixin 在电影结束后的第一个 tick 消费一次。 */
    public static boolean consumeForceStopInput() {
        if (!forceStopInput) return false;
        forceStopInput = false;
        return true;
    }

    /** 当前 tick 应注入的前进输入；到达终点后返回 0，玩家就地停步。 */
    public static float getForwardImpulse() {
        if (!active || shots.isEmpty()) return 0.0F;
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null || arrivedAtDestination(player)) return 0.0F;
        return running ? RUN_IMPULSE : WALK_IMPULSE;
    }

    /**
     * 乘船时的转向输入。船由客户端权威驱动（Boat.controlBoat 读 inputLeft/inputRight，
     * 即 LocalPlayer.xxa），但船的 yRot 与玩家朝向相互独立，不给转向就会一直直行划出路径。
     * 这里把「玩家当前路径朝向 - 船朝向」映射成左右划桨，让船沿 Via 路径锚点转弯。
     */
    public static float getStrafeImpulse() {
        if (!active) return 0.0F;
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null || !(player.getVehicle() instanceof Boat boat)) return 0.0F;
        float diff = (float) Mth.wrapDegrees((double) (travelYaw - boat.getYRot()));
        return Mth.clamp(diff / 12.0F, -1.0F, 1.0F);
    }

    /**
     * 只有【真被卡住】才跳一次。
     * 上一版用「水平碰撞 / 前方有方块」判定，导致贴着任何方块走都一路跳。
     * 现在要求：在地面上 + 水平碰撞 + 连续 3 tick 水平位移几乎为 0，
     * 才注入一次跳跃（跳上 1 格台阶）；22 tick 冷却，水中与乘船时不跳。
     */
    private static void updateJump(LocalPlayer player) {
        double dx = player.getX() - lastJumpX;
        double dz = player.getZ() - lastJumpZ;
        lastJumpX = player.getX();
        lastJumpZ = player.getZ();

        if (jumpCooldown > 0) {
            jumpCooldown--;
            needJump = false;
            return;
        }
        if (waterVisual || player.getVehicle() != null || !player.onGround()) {
            needJump = false;
            stallTicks = 0;
            return;
        }

        if (dx * dx + dz * dz < 9.0E-4) stallTicks++;
        else stallTicks = 0;

        needJump = player.horizontalCollision && stallTicks >= 3;
        if (needJump) {
            jumpCooldown = 22;
            stallTicks = 0;
        }
    }

    // ------------------------------------------------------------------
    // 局部避障（只在陆地步行时生效；乘船 / 游泳交给原版物理）
    // ------------------------------------------------------------------

    /**
     * 前方有树干、栅栏、墙、树叶等【两层以上】实体阻挡时，选更空的一侧偏航绕开。
     *
     * 旧逻辑只把 yRot 指向路径锚点，遇到树就一直怼着走、靠 updateJump 徒劳地跳。
     * 这里不改路径锚点、不瞬移，只给目标朝向叠加一个偏航角，移动仍由
     * KeyboardInputMixin 注入的真实 Input 驱动原版物理，摆腿 / 转向动画照常。
     * 单层阻挡（1 格台阶）不算高障碍，仍交给 updateJump() 跳上去。
     */
    private static float applyObstacleAvoidance(ClientLevel level, LocalPlayer player, float desired) {
        if (waterVisual || player.getVehicle() != null || !player.onGround()) {
            resetAvoidance();
            return desired;
        }

        // 两条射线：当前实际朝向（会不会撞上）+ 去往锚点的直线（树是否还挡在路径上）。
        // 只有两者都畅通一段时间才回正，避免刚让开一点就又怼回去、左右摇摆。
        boolean blocked = frontBlocked(level, player, player.getYRot())
                || frontBlocked(level, player, desired);
        if (blocked) {
            avoidClearTicks = 0;
            if (avoidTicks <= 0 || avoidSign == 0) {
                avoidSign = chooseAvoidSide(level, player, player.getYRot());
                avoidTicks = AVOID_HOLD_TICKS;
                avoidStallTicks = 0;
                avoidLastX = player.getX();
                avoidLastZ = player.getZ();
            }
        } else {
            avoidClearTicks++;
        }

        if (avoidTicks <= 0) {
            resetAvoidance();
            return desired;
        }

        // 绕行方向也走不动（选错边 / 被夹住）：换另一侧再试
        double dx = player.getX() - avoidLastX;
        double dz = player.getZ() - avoidLastZ;
        avoidLastX = player.getX();
        avoidLastZ = player.getZ();
        if (dx * dx + dz * dz < 4.0E-4) avoidStallTicks++;
        else avoidStallTicks = 0;
        if (avoidStallTicks >= AVOID_STALL_TICKS) {
            avoidSign = -avoidSign;
            avoidTicks = AVOID_HOLD_TICKS;
            avoidStallTicks = 0;
            avoidClearTicks = 0;
        }

        avoidTicks--;
        if (!blocked && avoidClearTicks >= AVOID_CLEAR_TICKS) {
            avoidTicks = Math.min(avoidTicks, 3);
        }
        if (avoidTicks <= 0) {
            resetAvoidance();
            return desired;
        }

        // 偏角随绕行推进从 55° 收敛到 32°，绕过后自然回到路径方向
        float progress = 1.0F - (float) avoidTicks / (float) AVOID_HOLD_TICKS;
        float angle = AVOID_TURN + (AVOID_TURN_MIN - AVOID_TURN) * Mth.clamp(progress, 0.0F, 1.0F);
        return desired + avoidSign * angle;
    }

    /** 沿指定朝向探测前方 0.9~2.6 格，是否有 >=2 层实体阻挡（脚 / 头 / 头顶）。 */
    private static boolean frontBlocked(ClientLevel level, LocalPlayer player, float yaw) {
        double rad = Math.toRadians(yaw);
        double fx = -Math.sin(rad);
        double fz = Math.cos(rad);
        double y = player.getY();
        for (double d = AVOID_PROBE_MIN; d <= AVOID_PROBE_MAX; d += AVOID_PROBE_STEP) {
            double x = player.getX() + fx * d;
            double z = player.getZ() + fz * d;
            int layers = 0;
            for (int dy = 0; dy <= 2; dy++) {
                if (isBlocking(level, x, y + dy + 0.05, z)) layers++;
            }
            if (layers >= 2) return true;
        }
        return false;
    }

    /** 选更空的一侧绕行：向左右各偏 AVOID_TURN 探测，阻挡越少惩罚越低。 */
    private static int chooseAvoidSide(ClientLevel level, LocalPlayer player, float yaw) {
        double left = sidePenalty(level, player, yaw - AVOID_TURN);
        double right = sidePenalty(level, player, yaw + AVOID_TURN);
        if (Math.abs(left - right) < 0.01) return avoidSign != 0 ? avoidSign : 1;
        return left < right ? -1 : 1;
    }

    private static double sidePenalty(ClientLevel level, LocalPlayer player, float yaw) {
        double rad = Math.toRadians(yaw);
        double fx = -Math.sin(rad);
        double fz = Math.cos(rad);
        double y = player.getY();
        double penalty = 0.0;
        for (double d = 1.0; d <= 3.4; d += 0.6) {
            for (int dy = 0; dy <= 2; dy++) {
                if (isBlocking(level, player.getX() + fx * d, y + dy + 0.05,
                        player.getZ() + fz * d)) {
                    penalty += (4.0 - d) * 0.5;
                }
            }
        }
        return penalty;
    }

    /** 单个方块是否阻挡玩家：空气、流体、无碰撞箱的花草都不算。 */
    private static boolean isBlocking(ClientLevel level, double x, double y, double z) {
        BlockPos pos = BlockPos.containing(x, y, z);
        BlockState state = level.getBlockState(pos);
        if (state.isAir() || !state.getFluidState().isEmpty()) return false;
        return !state.getCollisionShape(level, pos).isEmpty();
    }

    private static void resetAvoidance() {
        avoidSign = 0;
        avoidTicks = 0;
        avoidClearTicks = 0;
        avoidStallTicks = 0;
        avoidLastX = 0.0;
        avoidLastZ = 0.0;
    }

    /**
     * 由 KeyboardInputMixin 在 TAIL 注入 Input.jumping。
     * 游泳时不再注入上浮：重力已在 EntityGravityMixin 里暂时移除，
     * 玩家靠 Y 吸附稳定贴在水面，不需要按跳跃键，也不会上下扑腾。
     */
    public static boolean shouldJump() {
        if (!active) return false;
        // 下船瞬间：只在真正落地那一 tick 跳一次，避免连跳 / 跳着走
        if (shoreJumpTicks > 0) {
            shoreJumpTicks--;
            LocalPlayer player = Minecraft.getInstance().player;
            if (player != null && player.onGround()) {
                shoreJumpTicks = 0;
                return true;
            }
            return false;
        }
        return needJump;
    }

    private static boolean arrivedAtDestination(LocalPlayer player) {
        if (destinationPos == null) return false;
        double dx = destinationPos.getX() + 0.5 - player.getX();
        double dz = destinationPos.getZ() + 0.5 - player.getZ();
        return dx * dx + dz * dz <= ARRIVE_RADIUS_SQ;
    }

    public static void toggleRun() {
        if (active) running = !running;
    }

    public static void toggleLetterbox() {
        if (active) setLetterboxEnabled(!letterbox);
    }

    public static void toggleHints() {
        if (active) setHintsEnabled(!showHints);
    }

    /** 小键盘4：切换自动镜头避障，结果写回 config，后续传送与重启都保持。 */
    public static void toggleCameraAvoidance() {
        if (active) setCameraAvoidanceEnabled(!cameraAvoidance);
    }

    /** 每次开始旅程时从 config 刷新显示 / 相机偏好（手动改 toml 也会在下次传送生效）。 */
    public static void refreshDisplayPrefs() {
        if (!CinematicConfig.isLoaded()) return;
        showHints = CinematicConfig.showHints();
        letterbox = CinematicConfig.letterbox();
        cameraAvoidance = CinematicConfig.cameraAvoidance();
    }

    /** 设置右下角提示：更新运行时状态并写回 config（小键盘3 / hints 指令共用）。 */
    public static boolean setHintsEnabled(boolean value) {
        showHints = value;
        return CinematicConfig.setShowHints(value);
    }

    /** 设置电影黑边：更新运行时状态并写回 config（小键盘2 / bars 指令共用）。 */
    public static boolean setLetterboxEnabled(boolean value) {
        letterbox = value;
        return CinematicConfig.setLetterbox(value);
    }

    /** 设置自动镜头避障：更新运行时状态并写回 config（小键盘4 / avoidance 指令共用）。 */
    public static boolean setCameraAvoidanceEnabled(boolean value) {
        cameraAvoidance = value;
        return CinematicConfig.setCameraAvoidance(value);
    }

    public static void skip() {
        if (active) finish(true);
    }

    // ------------------------------------------------------------------
    // 路径锚点（Via Romana PathGraph 的 NodeNetworkInfo）
    // ------------------------------------------------------------------

    /** BFS：从 sourceNodePos 沿 connections 走到 target，得到真实路径锚点链。 */
    private static List<BlockPos> buildPath(BlockPos source, BlockPos target,
                                            List<DestinationResponseS2C.NodeNetworkInfo> nodes,
                                            BlockPos playerPos) {
        Map<BlockPos, DestinationResponseS2C.NodeNetworkInfo> map = new HashMap<>();
        if (nodes != null) {
            for (DestinationResponseS2C.NodeNetworkInfo info : nodes) map.put(info.position, info);
        }
        List<BlockPos> path = new ArrayList<>();
        if (source != null && map.containsKey(source)) {
            Map<BlockPos, BlockPos> parent = new HashMap<>();
            Set<BlockPos> visited = new HashSet<>();
            Queue<BlockPos> queue = new ArrayDeque<>();
            queue.add(source);
            visited.add(source);
            while (!queue.isEmpty()) {
                BlockPos current = queue.poll();
                if (current.equals(target)) break;
                DestinationResponseS2C.NodeNetworkInfo info = map.get(current);
                if (info == null || info.connections == null) continue;
                for (BlockPos next : info.connections) {
                    if (map.containsKey(next) && visited.add(next)) {
                        parent.put(next, current);
                        queue.add(next);
                    }
                }
            }
            if (visited.contains(target)) {
                BlockPos current = target;
                while (current != null) {
                    path.add(current);
                    current = parent.get(current);
                }
                Collections.reverse(path);
            }
        }
        if (path.isEmpty()) {
            path.add(playerPos);
            path.add(target);
        }
        return path;
    }

    /** 保证路径末端是终点节点，且至少有两个点。 */
    private static List<BlockPos> normalizePath(List<BlockPos> path, BlockPos target) {
        List<BlockPos> out = new ArrayList<>();
        for (BlockPos p : path) {
            if (out.isEmpty() || !out.get(out.size() - 1).equals(p)) out.add(p);
        }
        if (out.isEmpty()) out.add(target);
        if (!out.get(out.size() - 1).equals(target)) out.add(target);
        if (out.size() == 1) out.add(0, target);
        return out;
    }

    private static double pathLength(List<BlockPos> path) {
        double length = 0.0;
        for (int i = 1; i < path.size(); i++) {
            length += Math.sqrt(path.get(i - 1).distSqr(path.get(i)));
        }
        return length;
    }

    /** 推进当前目标锚点：走近一个就换下一个，玩家因此沿折线路径行进。 */
    private static void advanceAnchor(LocalPlayer player) {
        int last = pathAnchors.size() - 1;
        while (anchorIndex < last) {
            BlockPos a = pathAnchors.get(anchorIndex);
            double dx = a.getX() + 0.5 - player.getX();
            double dz = a.getZ() + 0.5 - player.getZ();
            if (dx * dx + dz * dz > ANCHOR_RADIUS_SQ) break;
            anchorIndex++;
        }
    }

    /** 当前应朝向的点：最后一个锚点用精确终点坐标。 */
    private static Vec3 targetAnchorPos() {
        if (pathAnchors.isEmpty()) {
            return destinationPos == null ? Vec3.ZERO
                    : new Vec3(destinationPos.getX() + 0.5, 0.0, destinationPos.getZ() + 0.5);
        }
        int last = pathAnchors.size() - 1;
        if (anchorIndex >= last && destinationPos != null) {
            return new Vec3(destinationPos.getX() + 0.5, 0.0, destinationPos.getZ() + 0.5);
        }
        BlockPos a = pathAnchors.get(Mth.clamp(anchorIndex, 0, last));
        return new Vec3(a.getX() + 0.5, 0.0, a.getZ() + 0.5);
    }

    /** 锚点处的路径切线方向（世界坐标，归一化）。 */
    private static float[] anchorDirection(List<BlockPos> anchors, int idx) {
        int n = anchors.size();
        if (n == 0) return new float[]{0.0F, 1.0F};
        BlockPos a = anchors.get(Mth.clamp(idx, 0, n - 1));
        BlockPos b = anchors.get(Mth.clamp(idx + 1, 0, n - 1));
        double dx = b.getX() - a.getX();
        double dz = b.getZ() - a.getZ();
        double len = Math.sqrt(dx * dx + dz * dz);
        if (len < 1.0E-3) {
            BlockPos prev = anchors.get(Mth.clamp(idx - 1, 0, n - 1));
            dx = a.getX() - prev.getX();
            dz = a.getZ() - prev.getZ();
            len = Math.sqrt(dx * dx + dz * dz);
        }
        if (len < 1.0E-3) return new float[]{0.0F, 1.0F};
        return new float[]{(float) (dx / len), (float) (dz / len)};
    }

    /** 锚点附近是否真的有水（仅用于 HUD / 机位微调，不再据此传送玩家）。 */
    private static boolean isWaterAnchor(ClientLevel level, BlockPos anchor) {
        for (int dy = -1; dy <= 1; dy++) {
            BlockPos pos = anchor.offset(0, dy, 0);
            BlockState state = level.getBlockState(pos);
            if (state.getFluidState().is(FluidTags.WATER) || state.is(Blocks.WATER)) return true;
        }
        return false;
    }

    /** 客户端实时水路判断（服务端另有独立判断，双端各自管理姿态）。 */
    private static boolean isWaterNow(ClientLevel level, LocalPlayer player) {
        if (player.getVehicle() instanceof Boat) return true;
        if (player.isInWater()) return true;
        BlockPos feet = player.blockPosition();
        return level.getBlockState(feet).getFluidState().is(FluidTags.WATER)
                || level.getBlockState(feet.above()).getFluidState().is(FluidTags.WATER);
    }

    /**
     * 无船游泳：电影期间【暂时移除重力】。
     *
     * 旧做法是按水面高差注入 jumping（上浮输入）对抗重力，人物会在水面上下
     * 轻微抖动、还带扑腾动作。现在改为让重力为 0（EntityGravityMixin 拦截
     * isNoGravity()，getGravity() 因此返回 0），玩家既不下沉也不上浮；这里只把
     * Y 平滑贴到当前 XZ 列的开放水面下方一点，让身体保持半浸、水面有落差时
     * 自然跟随。水平移动仍完全由原版输入 / 物理驱动，划水动画照常。
     */
    private static void updateSwimGravity(ClientLevel level, LocalPlayer player) {
        boolean swimming = waterVisual && player.getVehicle() == null && player.isInWater();
        if (!swimming) {
            restoreGravity();
            return;
        }
        if (!swimGravityRemoved) {
            previousNoGravity = player.isNoGravity();
            swimGravityRemoved = true;
        }
        // 双保险：同时写同步实体数据，让服务端 / 其他客户端看到一致的重力状态；
        // 真正的物理保证由 EntityGravityMixin 在 isNoGravity() 取值处完成。
        if (!player.isNoGravity()) player.setNoGravity(true);

        double surface = waterSurfaceY(level, player.blockPosition());
        // 服务端抵岸判定已把玩家 teleport 到高于水面的陆地：立刻停止吸附并恢复重力。
        // 不这么做的话，客户端下一 tick 会把刚上岸的人又按回水面，看起来就是「上不了岸」。
        if (Double.isFinite(surface) && player.getY() > surface + 0.35) {
            restoreGravity();
            return;
        }

        // 无重力下垂直速度清零，避免残留速度把人带离水面
        Vec3 motion = player.getDeltaMovement();
        player.setDeltaMovement(motion.x, 0.0, motion.z);
        if (Double.isFinite(surface)) {
            double y = player.getY();
            double nextY = y + (surface - SWIM_SURFACE_OFFSET - y) * SWIM_Y_LERP;
            if (Math.abs(nextY - y) > 1.0E-4) {
                player.setPos(player.getX(), nextY, player.getZ());
            }
        }
    }

    /** 退出游泳 / 上船 / 上岸 / 电影结束：恢复进入电影前原本的重力状态。 */
    private static void restoreGravity() {
        if (!swimGravityRemoved) return;
        swimGravityRemoved = false;
        LocalPlayer player = Minecraft.getInstance().player;
        if (player != null) player.setNoGravity(previousNoGravity);
    }

    /** 由 EntityGravityMixin 读取：仅本地玩家、仅电影游泳期间返回 true。 */
    public static boolean isSwimGravityRemoved() {
        return active && swimGravityRemoved;
    }

    /** 玩家所在 XZ 列的开放水面顶面 Y（水层方块 Y + 1）；无开放水面返回 NaN。 */
    private static double waterSurfaceY(ClientLevel level, BlockPos ref) {
        int x = ref.getX();
        int z = ref.getZ();
        int bottom = Math.max(level.getMinBuildHeight() + 1, ref.getY() - 8);
        int top = Math.min(level.getMaxBuildHeight() - 2, ref.getY() + 24);
        int highestWater = Integer.MIN_VALUE;
        for (int y = bottom; y <= top; y++) {
            if (level.getFluidState(new BlockPos(x, y, z)).is(FluidTags.WATER)) {
                highestWater = y;
            }
        }
        if (highestWater == Integer.MIN_VALUE) return Double.NaN;
        // 水面被实体方块盖住（地下水 / 水下洞穴）时不算开放水面，避免一直往上顶
        for (int y = highestWater + 1; y <= Math.min(top, highestWater + 2); y++) {
            BlockPos p = new BlockPos(x, y, z);
            BlockState state = level.getBlockState(p);
            if (!state.getFluidState().is(FluidTags.WATER)
                    && !state.getCollisionShape(level, p, CollisionContext.empty()).isEmpty()) {
                return Double.NaN;
            }
        }
        return highestWater + 1.0;
    }

    // ------------------------------------------------------------------
    // 镜头计划
    // ------------------------------------------------------------------

    private record Plan(List<CinematicShot> shots, int[] startAnchors) {}

    /**
     * 模式 2 = 固定 2 段（开头 + 结尾）；
     * 模式 3 = 按路程长短自动随机 3-6 段。
     * 模式 1 是连续全程，在 start() 里直接走 buildContinuousShots，不调用这里。
     */
    private static int chooseShotCount(double distance, int configured) {
        if (configured == 2) return 2;
        int maxByDistance = Mth.clamp(3 + (int) (distance / 180.0), 3, 6);
        return 3 + RandomSource.create().nextInt(maxByDistance - 3 + 1);
    }

    /**
     * 分段模式：第 1 段起点、最后一段终点（从倒数第二个锚点走进终点），
     * 中间按路径比例取样锚点。每个镜头的 center 都是真实的 Via 路径锚点。
     */
    private static Plan buildSegmentedShots(ClientLevel level, List<BlockPos> anchors,
                                            BlockPos target, int count) {
        int n = anchors.size();
        int[] centerIdx = new int[count];
        RandomSource random = RandomSource.create();
        centerIdx[0] = 0;
        for (int i = 1; i <= count - 2; i++) {
            double t = i / (double) (count - 1);
            int idx = (int) Math.round(t * (n - 1)) + random.nextInt(3) - 1;
            centerIdx[i] = Mth.clamp(idx, 1, Math.max(1, n - 2));
        }
        // 终点镜头从倒数第二个锚点出发，沿路径真正走进终点
        centerIdx[count - 1] = Math.max(0, n - 2);

        List<CinematicShot> plan = new ArrayList<>();
        float sideSign = random.nextBoolean() ? 1.0F : -1.0F;
        int previousStyle = CinematicShot.SHOT_WIDE;
        int last = count - 1;
        double tailLength = Math.sqrt(anchors.get(Math.max(0, n - 2)).distSqr(target));

        for (int i = 0; i < count; i++) {
            int anchorIdx = Mth.clamp(centerIdx[i], 0, n - 1);
            BlockPos center = anchors.get(anchorIdx);
            float[] dir = anchorDirection(anchors, anchorIdx);
            boolean isWater = isWaterAnchor(level, center);

            int style;
            if (i == 0) {
                style = CinematicShot.SHOT_WIDE;
            } else if (i == last) {
                style = CinematicShot.SHOT_REAR_FULL;
            } else {
                style = 1 + random.nextInt(SHOT_PRESETS.length - 1);
                if (style == previousStyle) {
                    style = 1 + (style % (SHOT_PRESETS.length - 1));
                }
            }
            previousStyle = style;

            float[] preset = SHOT_PRESETS[style];
            float height = preset[2];
            float aimHeight = preset[5];
            float fov = preset[3];
            if (isWater) {
                // 水面机位保持在水面之上（不要压到水下，否则相机与船体/水面打架）
                height = Math.max(1.15F, height * 0.75F);
                aimHeight = 1.05F;
                fov = Math.min(64.0F, fov + 3.0F);
            }

            int duration;
            if (i == last) {
                // 终点段给足"从倒数第二锚点走到终点"的时间，避免还没走到就超时
                duration = (int) Mth.clamp(tailLength / BLOCKS_PER_TICK * 1.3 + 60.0,
                        200.0, 1400.0);
            } else if (i == 0) {
                duration = 200 + random.nextInt(60);
            } else {
                duration = 170 + random.nextInt(70);
            }

            plan.add(new CinematicShot(center, duration, dir[0], dir[1], isWater, style,
                    preset[0], preset[1] * sideSign, height, fov, preset[4], aimHeight));
        }
        return new Plan(plan, centerIdx);
    }

    /**
     * 连续模式：不分段、不瞬移。生成一个机位池，每 10-15 秒切一个机位并循环使用，
     * 玩家则从起点沿完整锚点链一路走到终点，全程都有镜头覆盖。
     */
    private static List<CinematicShot> buildContinuousShots(List<BlockPos> anchors) {
        int minTicks = Math.max(20, CinematicConfig.continuousMinSeconds() * 20);
        int maxTicks = Math.max(minTicks, CinematicConfig.continuousMaxSeconds() * 20);
        RandomSource random = RandomSource.create();
        float sideSign = random.nextBoolean() ? 1.0F : -1.0F;
        BlockPos startAnchor = anchors.isEmpty() ? BlockPos.ZERO : anchors.get(0);
        float[] dir = anchorDirection(anchors, 0);
        int previousStyle = -1;

        List<CinematicShot> plan = new ArrayList<>(CONTINUOUS_POOL_SIZE);
        for (int i = 0; i < CONTINUOUS_POOL_SIZE; i++) {
            int duration = minTicks + random.nextInt(maxTicks - minTicks + 1);
            int style = random.nextInt(SHOT_PRESETS.length);
            if (style == previousStyle) style = (style + 1) % SHOT_PRESETS.length;
            previousStyle = style;
            float[] preset = SHOT_PRESETS[style];
            plan.add(new CinematicShot(startAnchor, duration, dir[0], dir[1], false, style,
                    preset[0], preset[1] * sideSign, preset[2], preset[3], preset[4], preset[5]));
        }
        return plan;
    }

    /** 计算当前镜头索引与段内进度；连续模式按机位池循环。 */
    private static void updateShotTiming() {
        if (shots.isEmpty()) return;
        double t = elapsed;
        if (continuous && cycleDuration > 0.0) {
            t = t % cycleDuration;
        } else {
            t = Math.min(t, Math.max(0.0, totalDuration - 0.001));
        }
        double acc = 0.0;
        int idx = shots.size() - 1;
        for (int i = 0; i < shots.size(); i++) {
            int d = shots.get(i).durationTicks();
            if (t < acc + d) {
                idx = i;
                break;
            }
            acc += d;
        }
        shotIndex = idx;
        shotElapsed = t - acc;
        shotProgress = (float) Mth.clamp(
                shotElapsed / Math.max(1.0, shots.get(idx).durationTicks()), 0.0, 1.0);
    }

    // ------------------------------------------------------------------
    // 相机计算（电影机位模型）
    // ------------------------------------------------------------------

    /** 电影相机位姿；由 CameraMixin 在每个渲染帧读取。 */
    public record CameraPose(Vec3 pos, float yaw, float pitch) {}

    /** 前进方向的右向量（参考 AtlasCinema.flank）。 */
    private static Vec3 flank(Vec3 forward) {
        return new Vec3(-forward.z, 0.0, forward.x);
    }

    /**
     * 视线遮挡检测：从玩家眼睛向候选机位发 5 条偏移射线，把相机拉回墙前。
     * 自动镜头避障关闭（小键盘4 / config cameraAvoidance=false）时直接返回候选机位，
     * 机位严格按预设（或模式4 玩家手动设定）放置，不再为了避免穿墙而自动拉近。
     */
    private static Vec3 safeCameraPos(Minecraft mc, LocalPlayer player, Vec3 eye, Vec3 site) {
        if (!cameraAvoidance) return site;
        double length = eye.distanceTo(site);
        if (length < 0.15) return eye;
        double fraction = 1.0;
        for (double[] d : GUARD) {
            Vec3 from = eye.add(d[0], d[1], d[2]);
            Vec3 to = site.add(d[0], d[1], d[2]);
            // 必须忽略流体：水中镜头若用 Fluid.ANY，5 条射线都会命中水面，
            // 相机被拉回玩家眼睛 -> 切到船/游泳时视角贴脸卡住。
            BlockHitResult hit = mc.level.clip(new ClipContext(from, to,
                    ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, player));
            if (hit.getType() != HitResult.Type.MISS) {
                fraction = Math.min(fraction,
                        Mth.clamp((from.distanceTo(hit.getLocation()) - 0.22) / length, 0.0, 1.0));
            }
        }
        return eye.lerp(site, fraction);
    }

    /** 按渲染帧 partial 计算机位；course 跟随玩家实时（平滑后的）行进方向。 */
    public static CameraPose sampleCamera(float partial) {
        if (!active || shots.isEmpty()) return null;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null) return null;

        CinematicShot shot = shots.get(Mth.clamp(shotIndex, 0, shots.size() - 1));
        double progress = Mth.clamp(
                (shotElapsed + Mth.clamp(partial, 0.0F, 1.0F))
                        / Math.max(1.0, shot.durationTicks()), 0.0, 1.0);

        // 相机朝向按渲染帧向玩家行进朝向平滑靠拢，转弯时机位自然跟过去
        float diff = (float) Mth.wrapDegrees((double) (travelYaw - cameraYaw));
        cameraYaw += diff * (float) CAMERA_SMOOTH;
        float yawRad = (float) Math.toRadians(cameraYaw);
        Vec3 course = new Vec3(-Mth.sin(yawRad), 0.0, Mth.cos(yawRad));
        Vec3 side = flank(course);

        Vec3 feet = player.getPosition(partial);
        // 模式 4：忽略自动机位，改用玩家手动控制的轨道相机
        if (freeCamera) {
            return freeCameraPose(mc, player, feet, cameraYaw);
        }
        Vec3 aim = feet.add(0.0, shot.aimHeight(), 0.0).add(course.scale(shot.lead()));

        double drift = (progress - 0.5) * 1.8;
        double breathe = Math.sin(progress * Math.PI * 2.0) * 0.12;
        Vec3 site = feet
                .add(course.scale(shot.ahead() + drift))
                .add(side.scale(shot.side()))
                .add(0.0, shot.height() + breathe, 0.0);

        Vec3 eye = feet.add(0.0, 1.46, 0.0);
        Vec3 target = safeCameraPos(mc, player, eye, site);
        if (smoothCameraPos == null) {
            smoothCameraPos = target;
        } else {
            smoothCameraPos = smoothCameraPos.lerp(target, CAMERA_SMOOTH);
        }
        Vec3 cam = smoothCameraPos;

        Vec3 look = aim.subtract(cam);
        float yaw = (float) Math.toDegrees(Math.atan2(-look.x, look.z));
        float pitch = (float) (-Math.toDegrees(Math.atan2(look.y, Math.hypot(look.x, look.z))));
        return new CameraPose(cam, yaw, pitch);
    }

    /** 当前镜头的视场角，切镜时平滑变焦（由 GameRendererMixin 注入 getFov）。 */
    public static float getFov() {
        if (!active || shots.isEmpty()) return 70.0F;
        float target = shots.get(Mth.clamp(shotIndex, 0, shots.size() - 1)).fov();
        currentFov = currentFov <= 0.0F ? target : Mth.lerp(FOV_SMOOTH, currentFov, target);
        return currentFov;
    }

    public static float getFovValue() {
        return currentFov > 0.0F ? currentFov : 70.0F;
    }

    public static String getShotName() {
        if (!active || shots.isEmpty()) return "";
        if (freeCamera) return "自由机位";
        int s = shots.get(Mth.clamp(shotIndex, 0, shots.size() - 1)).style();
        return s >= 0 && s < SHOT_NAMES.length ? SHOT_NAMES[s] : "";
    }

    // ------------------------------------------------------------------
    // 模式 4：自由相机（镜头计划 / 位姿 / 输入 / 状态）
    // ------------------------------------------------------------------

    /**
     * 单段镜头覆盖全程：不切镜、不随机换机位，实际结束靠 arrivedAtDestination。
     * duration 取 24000 tick（与连续模式上限一致）只给镜头计时一个足够大的上限。
     */
    private static List<CinematicShot> buildFreeCameraShot(List<BlockPos> anchors) {
        BlockPos startAnchor = anchors.isEmpty() ? BlockPos.ZERO : anchors.get(0);
        float[] dir = anchorDirection(anchors, 0);
        return List.of(new CinematicShot(startAnchor, 24000, dir[0], dir[1], false,
                CinematicShot.SHOT_WIDE, 0.0F, 0.0F, 2.0F, FREE_FOV, 0.0F,
                (float) FREE_AIM_HEIGHT));
    }

    /**
     * 轨道式自由相机：相对玩家行进方向偏 freeYaw、抬 freePitch、距瞄点 freeDistance。
     * 瞄点固定在玩家胸口，所以 Alt+鼠标 = 绕着玩家转 / 抬高降低机位，
     * Alt+滚轮 = 拉近拉远。仍走 safeCameraPos（受自动镜头避障开关控制）与低通平滑。
     */
    private static CameraPose freeCameraPose(Minecraft mc, LocalPlayer player,
                                             Vec3 feet, float baseYaw) {
        float rad = (float) Math.toRadians(baseYaw + freeYaw);
        Vec3 dir = new Vec3(-Mth.sin(rad), 0.0, Mth.cos(rad));
        Vec3 aim = feet.add(0.0, FREE_AIM_HEIGHT, 0.0);
        double pitch = Math.toRadians(freePitch);
        double horizontal = freeDistance * Math.cos(pitch);
        double vertical = freeDistance * Math.sin(pitch);
        Vec3 site = aim.subtract(dir.scale(horizontal)).add(0.0, vertical, 0.0);
        Vec3 eye = feet.add(0.0, 1.46, 0.0);
        Vec3 target = safeCameraPos(mc, player, eye, site);
        if (smoothCameraPos == null) {
            smoothCameraPos = target;
        } else {
            smoothCameraPos = smoothCameraPos.lerp(target, CAMERA_SMOOTH);
        }
        Vec3 cam = smoothCameraPos;
        Vec3 look = aim.subtract(cam);
        float yaw = (float) Math.toDegrees(Math.atan2(-look.x, look.z));
        float pit = (float) (-Math.toDegrees(Math.atan2(look.y, Math.hypot(look.x, look.z))));
        return new CameraPose(cam, yaw, pit);
    }

    /** Alt + 鼠标移动（由 MouseHandlerMixin 传入本帧位移）：左右环绕、上下俯仰。 */
    public static void adjustFreeCamera(double dx, double dy) {
        if (!active || !freeCamera) return;
        freeYaw = (float) Mth.wrapDegrees(freeYaw + dx * FREE_YAW_PER_PIXEL);
        freePitch = (float) Mth.clamp(freePitch - dy * FREE_PITCH_PER_PIXEL,
                FREE_PITCH_MIN, FREE_PITCH_MAX);
    }

    /** Alt + 滚轮：向上滚拉近、向下滚拉远（由 CinematicClientEvents 调用）。 */
    public static void adjustFreeDistance(double scrollDelta) {
        if (!active || !freeCamera) return;
        freeDistance = Mth.clamp(freeDistance - scrollDelta * FREE_DISTANCE_PER_SCROLL,
                FREE_DISTANCE_MIN, FREE_DISTANCE_MAX);
    }

    /** 直接查 GLFW 按键状态：电影期间按键事件被吞掉也能读到修饰键。 */
    public static boolean isAltDown() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.getWindow() == null) return false;
        long w = mc.getWindow().getWindow();
        return InputConstants.isKeyDown(w, InputConstants.KEY_LALT)
                || InputConstants.isKeyDown(w, InputConstants.KEY_RALT);
    }

    public static boolean isFreeCameraActive() {
        return active && freeCamera;
    }

    public static boolean isFreeCamera() {
        return freeCamera;
    }

    public static float getFreeYaw() {
        return freeYaw;
    }

    public static float getFreePitch() {
        return freePitch;
    }

    public static double getFreeDistance() {
        return freeDistance;
    }

    // ------------------------------------------------------------------
    // 渲染用的状态
    // ------------------------------------------------------------------

    public static boolean isActive() {
        return active;
    }

    public static boolean isLetterbox() {
        return letterbox;
    }

    public static boolean isShowHints() {
        return showHints;
    }

    /** 自动镜头避障是否开启（HUD / 指令 report 用）。 */
    public static boolean isCameraAvoidance() {
        return cameraAvoidance;
    }

    public static boolean isRunning() {
        return running;
    }

    public static boolean hasBoat() {
        return hasBoat;
    }

    public static boolean isContinuous() {
        return continuous;
    }

    public static float getLetterboxAmount() {
        return letterboxAmount;
    }

    public static int getShotIndex() {
        return shotIndex;
    }

    public static int getShotCount() {
        return shots.size();
    }

    public static double getTotalDistance() {
        return totalDistance;
    }

    public static CinematicShot getCurrentShot() {
        if (!active || shots.isEmpty()) return null;
        return shots.get(Mth.clamp(shotIndex, 0, shots.size() - 1));
    }

    public static float getShotProgress() {
        return shotProgress;
    }

    /** 切镜转场：分段模式用较柔和的黑场；连续模式切得更频繁，用轻一些的半透明转场。 */
    public static float getShotFade() {
        // 自由相机不切镜，不该有机位转场黑场
        if (freeCamera) return 0.0F;
        float edge = continuous ? 0.05F : 0.12F;
        float fadeIn = 1.0F - Mth.clamp(shotProgress / edge, 0.0F, 1.0F);
        float fadeOut = Mth.clamp((shotProgress - (1.0F - edge)) / edge, 0.0F, 1.0F);
        float strength = continuous ? 0.5F : 1.0F;
        return Math.max(fadeIn, fadeOut) * strength;
    }

    public static Component getStatusComponent() {
        String text;
        if (waterVisual) {
            text = hasBoat ? "乘船航行" : "游泳前进";
        } else if (avoidTicks > 0) {
            text = (running ? "奔跑赶路" : "徒步行走") + " · 绕行避障";
        } else {
            text = running ? "奔跑赶路" : "徒步行走";
        }
        return Component.literal(text).withStyle(ChatFormatting.AQUA);
    }

    /** HUD 显示的模式标签。 */
    public static String getModeLabel() {
        return CinematicConfig.modeName();
    }

    /** 当前已走到的路径锚点序号（HUD 调试用）。 */
    public static int getAnchorIndex() {
        return anchorIndex;
    }

    public static int getAnchorCount() {
        return pathAnchors.size();
    }
}

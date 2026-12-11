package com.fvue233.viaromanacamera.cinematic;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.fvue233.viaromanacamera.ViaRomanaCamera;
import com.fvue233.viaromanacamera.mixin.BoatItemInvoker;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.Brain;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.item.BoatItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/**
 * 服务端电影旅程会话。
 *
 * 移动完全由客户端注入真实输入、LocalPlayer 按原版物理行走完成。
 * 这里只负责两件事：
 *
 *  1) 分段模式：客户端切镜时发 SET_SHOT，服务端把玩家定位到该镜头的 Via 路径锚点。
 *     【关键】水域锚点必须定位到【真实水面】，不能用 findGroundY —— 水方块没有
 *     碰撞箱，findGroundY 会一路"穿水"扫到海床，把玩家丢进深水；再在海底放船
 *     就成了"水下开船"。现在改为 waterSurfaceAt() 先找水体顶面。
 *
 *  2) 水路：按玩家实时位置动态进入 / 退出，参考 Memory Atlas 的 AtlasTravelBoat。
 *     入水：BoatItem.getBoat -> addFreshEntity -> 消耗 1 个船 -> startRiding
 *           （模拟玩家右键坐上去）；背包没船则维持游泳姿态。
 *     上岸：下船 -> 移除临时船 -> 归还那 1 个船 -> 把玩家挪到【干燥可站立地面】。
 *     【关键 1】船浮水判定只看「船所在方块 + 正下方一格」，不再做 3x3 扩散 ——
 *     旧实现船靠岸后周围只要还剩一格水就永远判「在水里」，导致不下船、不回收。
 *     【关键 2】船撞到岸边不会自己爬上岸，仍浮在水里顶着陆地，dryTicks 每 tick
 *     都被清零，只等「船离水」就永远不下船。所以另做「抵岸」判定：船连续几 tick
 *     不前进 + 紧邻 3.5 格内有干燥陆地，就主动下船上岸；客户端在下船瞬间补一次
 *     跳跃输入，表现为跳到陆地上。
 *     【关键 3】无船游泳时暂时移除重力：服务端 setNoGravity(true)，客户端由
 *     EntityGravityMixin 拦截 isNoGravity()。否则服务端自己会按重力慢慢下沉，
 *     与客户端位置打架；双端无重力后人就稳定停在水面，不需要靠跳跃键上浮。
 *
 *  3) 寻路期间取消敌对生物仇恨：每 tick 清掉附近怪物已锁定的目标（含 Brain 的
 *     ATTACK_TARGET / ANGRY_AT 记忆），并由 MobTargetingMixin 在目标选择层拒绝
 *     把旅程中的玩家列为攻击目标、CinematicInvulnerableMixin 兜底免伤。
 */
@EventBusSubscriber(modid = ViaRomanaCamera.MODID)
public final class CinematicServerSession {

    private static final Map<UUID, CinematicServerSession> SESSIONS = new HashMap<>();
    /** 连续若干 tick 在水中才判定入水，避免踩到一格水坑就上船 */
    private static final int ENTER_WATER_TICKS = 5;
    /** 连续若干 tick 离水才判定上岸（收紧：船一离水就尽快下船回收） */
    private static final int EXIT_WATER_TICKS = 4;
    /** 船头顶住岸边、连续这么多 tick 不再前进就判定「已抵岸」，主动下船 */
    private static final int ASHORE_TICKS = 5;
    /** 抵岸探测半径：只有紧邻 3.5 格内有干燥陆地才算到岸，深水中不误判 */
    private static final double ASHORE_PROBE_DISTANCE = 3.5;
    /** 刚放船的这十几 tick 不做抵岸判定，避免在岸边入水时立刻被误判上岸 */
    private static final int ASHORE_MIN_WATER_TICKS = 15;
    /** 上岸落点与当前高度的最大落差，避免把玩家瞬移到高崖上 */
    private static final double MAX_SHORE_HEIGHT_DELTA = 2.5;
    /** 每 tick 清理仇恨的半径（格）；覆盖怪物常见追击范围，开销限于该 AABB 内实体 */
    private static final double HOSTILE_CLEAR_RADIUS = 32.0;
    /** Brain 异常情况只警告一次，避免每 tick 刷屏 */
    private static boolean brainWarned;

    private final ServerPlayer player;
    private final List<CinematicShot> shots;
    private final boolean continuous;
    private int shotIndex = -1;
    private float yaw;
    private Boat boat;
    /** 放船时从背包消耗的那 1 个船，上岸/结束时归还 */
    private ItemStack loanedBoat = ItemStack.EMPTY;
    private boolean waterMode;
    private int wetTicks;
    private int dryTicks;
    private int waterTicks;
    private int ashoreTicks;
    /** 无船游泳期间暂时移除服务端重力，避免自己下沉、与客户端位置打架 */
    private boolean removedGravity;
    private boolean previousNoGravity;
    /** 上一 tick 抵岸停滞判定的水平位置（坐船记船、无船游泳记玩家自身） */
    private boolean lastBoatPosValid;
    private double lastBoatX;
    private double lastBoatZ;

    private CinematicServerSession(ServerPlayer player, List<CinematicShot> shots,
                                   boolean continuous) {
        this.player = player;
        this.shots = List.copyOf(shots);
        this.continuous = continuous;
        this.previousNoGravity = player.isNoGravity();
    }

    public static void start(ServerPlayer player, CinematicStartC2S payload) {
        if (payload.shots() == null || payload.shots().isEmpty()) return;
        CinematicServerSession old = SESSIONS.remove(player.getUUID());
        if (old != null) old.cleanup();
        CinematicServerSession session = new CinematicServerSession(
                player, payload.shots(), payload.continuous());
        SESSIONS.put(player.getUUID(), session);
        // 起点：只复位姿态，绝不传送（玩家从自己当前位置开始沿路径走）
        session.resetPose();
        session.shotIndex = 0;
    }

    public static void control(ServerPlayer player, CinematicControlC2S payload) {
        CinematicServerSession session = SESSIONS.get(player.getUUID());
        if (session == null) return;
        switch (payload.control()) {
            // 连续模式（模式 1）下机位每 10-15 秒切换只是换机位，不移动玩家
            case CinematicControlC2S.SET_SHOT -> {
                if (!session.continuous) session.beginShot(payload.shotIndex());
            }
            case CinematicControlC2S.SKIP, CinematicControlC2S.FINISH -> {
                session.cleanup();
                SESSIONS.remove(player.getUUID());
            }
            default -> { /* TOGGLE_RUN 完全由客户端处理 */ }
        }
    }

    /**
     * 供 common mixin 查询：该实体是否是【正在电影旅程中】的服务端玩家。
     * 无状态时延 —— 会话 cleanup 后立即返回 false，怪物可以重新正常锁定玩家。
     * 客户端的 LocalPlayer 不是 ServerPlayer，天然不会命中。
     */
    public static boolean isTravelling(Entity entity) {
        return entity instanceof ServerPlayer player && SESSIONS.containsKey(player.getUUID());
    }

    /** 每 tick 维护水路状态、仇恨清理，并做失效清理（死亡 / 离开 / 断线）。 */
    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.level().isClientSide()) return;
        CinematicServerSession session = SESSIONS.get(player.getUUID());
        if (session == null) return;
        if (!player.isAlive() || player.isRemoved() || player.connection == null) {
            session.cleanup();
            SESSIONS.remove(player.getUUID());
            return;
        }
        session.clearHostileTargets();
        session.tickWater();
    }

    /**
     * 取消敌对生物仇恨：目标选择层（MobTargetingMixin）只会阻止【新】锁定，
     * 已经咬住玩家的怪物不会每 tick 重选目标，所以还要主动清掉现有目标。
     * Goal 系怪物用 Mob.target 字段；Brain 系（猪灵 / 监守者等）用记忆模块，
     * 一并擦除 ATTACK_TARGET 与 ANGRY_AT，否则擦了 target 下一 tick 又从记忆恢复。
     *
     * 【关键】不能用 Brain.getMemory(type)：1.21.1 里它对【未注册】该记忆模块的
     * Brain 直接抛 IllegalStateException("Unregistered memory fetched: ...")。
     * 每种生物的 memories 集合由各自 BrainProvider 决定，绝大多数普通怪物并没有
     * 注册 ATTACK_TARGET / ANGRY_AT —— 整合包里一进电影就 Ticking player 崩溃。
     * isMemoryValue() 先走 hasMemoryValue() -> checkMemory()，未注册返回 false，
     * 是安全的判定入口；eraseMemory() 内部用 containsKey 判断，未注册直接忽略。
     */
    private void clearHostileTargets() {
        ServerLevel level = player.serverLevel();
        double r = HOSTILE_CLEAR_RADIUS;
        AABB area = new AABB(player.getX() - r, player.getY() - r, player.getZ() - r,
                player.getX() + r, player.getY() + r, player.getZ() + r);
        List<Mob> mobs = level.getEntities(EntityTypeTest.forClass(Mob.class), area,
                this::targetsPlayer);
        for (Mob mob : mobs) {
            if (mob.getTarget() == player) mob.setTarget(null);
            try {
                Brain<?> brain = mob.getBrain();
                if (brain.isMemoryValue(MemoryModuleType.ATTACK_TARGET, player)) {
                    brain.eraseMemory(MemoryModuleType.ATTACK_TARGET);
                }
                if (brain.isMemoryValue(MemoryModuleType.ANGRY_AT, player.getUUID())) {
                    brain.eraseMemory(MemoryModuleType.ANGRY_AT);
                }
            } catch (RuntimeException e) {
                // 整合包里可能有 mod 魔改 Brain；降级为只清 Mob.target，绝不崩服
                if (!brainWarned) {
                    brainWarned = true;
                    ViaRomanaCamera.LOGGER.warn(
                            "[Via Romana Camera] 清理 Brain 仇恨记忆时异常，已降级为清 Mob.target: {}",
                            e.toString());
                }
            }
        }
    }

    /**
     * 过滤谓词：Mob 是否锁定 / 记恨当前玩家。只用 Brain 的安全 API。
     * 整合包里可能有 mod 魔改 Brain，这里再兜一层异常，避免每 tick 崩服。
     */
    private boolean targetsPlayer(Mob mob) {
        if (mob.getTarget() == player) return true;
        try {
            Brain<?> brain = mob.getBrain();
            return brain.isMemoryValue(MemoryModuleType.ATTACK_TARGET, player)
                    || brain.isMemoryValue(MemoryModuleType.ANGRY_AT, player.getUUID());
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    /** 分段模式：切镜时定位到该段的 Via 路径锚点，一次即可。 */
    private void beginShot(int index) {
        if (index < 0 || index >= shots.size() || index == shotIndex) return;
        // 切镜一律先下船回收；随后按新锚点是水还是陆分别定位
        exitWater(false);
        shotIndex = index;
        CinematicShot shot = shots.get(index);
        yaw = yawFromDir(shot.dirX(), shot.dirZ());
        if (index == 0) {
            resetPose();
            return;
        }

        ServerLevel level = player.serverLevel();
        BlockPos anchor = shot.center();
        double x = anchor.getX() + 0.5;
        double z = anchor.getZ() + 0.5;
        double surface = waterSurfaceAt(level, anchor);

        if (Double.isFinite(surface)) {
            // 水域锚点：定位到【水面略下方】而不是海床，然后立刻进入水路（放船/游泳）。
            // 略低于水面才能让 isInWater() 成立，否则没船游泳时会被 tickWater
            // 立即判成"离水"、四 tick 后又误触发上岸。
            player.connection.teleport(x, surface - 0.4, z, yaw, 0.0F);
            resetPose();
            enterWater(level);
        } else {
            // 陆地锚点：贴到干燥可站立地面
            double y = findGroundY(level, BlockPos.containing(x, anchor.getY(), z));
            player.connection.teleport(x, y, z, yaw, 0.0F);
            resetPose();
        }
        level.getChunkSource().move(player);
    }

    // ------------------------------------------------------------------
    // 水路：按玩家实时位置进入 / 退出
    // ------------------------------------------------------------------

    private void tickWater() {
        ServerLevel level = player.serverLevel();
        BlockPos feet = player.blockPosition();
        boolean ridingBoat = player.getVehicle() instanceof Boat;

        // 身体浸在水里（未乘船时）。坐在船上时玩家脚部是空气，不能据此判 wet。
        boolean bodyWet = !ridingBoat && (player.isInWater()
                || level.getFluidState(feet).is(FluidTags.WATER)
                || level.getFluidState(feet.above()).is(FluidTags.WATER));

        // 船是否还浮在水面：只认【船所在方块】与【正下方一格】。
        // 旧实现用 3x3 扩散，船靠岸后周围仍有一格水就永远判定在水里 -> 不下船。
        boolean boatFloating = false;
        if (ridingBoat && boat != null && !boat.isRemoved()) {
            BlockPos bp = boat.blockPosition();
            boatFloating = level.getFluidState(bp).is(FluidTags.WATER)
                    || level.getFluidState(bp.below()).is(FluidTags.WATER);
        }

        boolean wet = bodyWet || boatFloating;
        if (wet) {
            wetTicks++;
            dryTicks = 0;
        } else {
            dryTicks++;
            wetTicks = 0;
        }
        if (waterMode) waterTicks++;

        // 抵岸判定：船 / 人都不会自己爬上岸。
        // 坐船：船撞岸后仍浮在水里顶着陆地，boatFloating 恒 true、dryTicks 每 tick
        // 归零，只等「船离水」就永远不下船。
        // 无船游泳：客户端在电影期间暂时移除了重力并把 Y 贴在水面，玩家同样爬不上
        // 高于水面的岸（模式 1 连续全程不切镜，全靠这里判定，最容易卡在水里）。
        // 因此两者统一用「连续几 tick 几乎不动 + 紧邻 3.5 格内有干燥陆地」主动上岸。
        boolean ashore = false;
        if (waterMode && waterTicks >= ASHORE_MIN_WATER_TICKS) {
            // lastBoat* 这组变量：坐船时记船的位置，无船游泳时记玩家自身位置
            double px;
            double pz;
            if (ridingBoat && boat != null && !boat.isRemoved()) {
                px = boat.getX();
                pz = boat.getZ();
            } else {
                px = player.getX();
                pz = player.getZ();
            }
            // 0.05 格：正常游泳每 tick 约 0.069 格，只有顶住岸 / 被地形挡住才会低于它
            boolean stalled = lastBoatPosValid
                    && Math.abs(px - lastBoatX) < 0.05
                    && Math.abs(pz - lastBoatZ) < 0.05;
            lastBoatX = px;
            lastBoatZ = pz;
            lastBoatPosValid = true;
            if (stalled) {
                ashore = findShorePos(new double[3], ASHORE_PROBE_DISTANCE);
            }
        } else {
            lastBoatPosValid = false;
        }
        ashoreTicks = ashore ? ashoreTicks + 1 : 0;

        if (!waterMode && wetTicks >= ENTER_WATER_TICKS) {
            enterWater(level);
        } else if (waterMode && (dryTicks >= EXIT_WATER_TICKS || ashoreTicks >= ASHORE_TICKS)) {
            // 只有附近确实有干燥陆地才判定上岸，下船后把人挪到岸上。
            // 否则（船在深水里短暂浮高、或游泳时露出水面）会反复放船/收船，
            // 船物品在背包里来回进出，看起来就是"水路切换抽风"。
            if (findShorePos(new double[3])) {
                exitWater(true);
            } else {
                dryTicks = 0;
                ashoreTicks = 0;
            }
        }

        // 游泳姿态会被原版 Player.updatePlayerPose() 每 tick 重算，这里持续维持；
        // 客户端另在 ClientTickEvent.Post 里强制，保证视觉一致。
        if (waterMode && boat == null && !ridingBoat) {
            player.setSwimming(true);
            player.setPose(Pose.SWIMMING);
            player.fallDistance = 0.0F;
            // 无船游泳：暂时移除重力，服务端不会自己按重力下沉，与客户端物理一致。
            // 客户端由 EntityGravityMixin 在 isNoGravity() 取值处保证。
            if (!removedGravity) {
                previousNoGravity = player.isNoGravity();
                removedGravity = true;
            }
            if (!player.isNoGravity()) player.setNoGravity(true);
        } else if (removedGravity) {
            // 上船 / 上岸 / 离开水路：恢复原本重力
            restoreGravity();
        }
    }

    private void enterWater(ServerLevel level) {
        if (waterMode) return;
        waterMode = true;
        wetTicks = 0;
        dryTicks = 0;
        waterTicks = 0;
        ashoreTicks = 0;
        lastBoatPosValid = false;
        // 先放船（消耗背包里 1 个船），再模拟玩家右键坐上去；没船就游泳
        spawnBoat(level);
        if (boat == null) {
            player.setSwimming(true);
            player.setPose(Pose.SWIMMING);
        }
    }

    /**
     * 真实放船流程（参考 AtlasTravelBoat.launch）：
     * BoatItem.getBoat -> addFreshEntity -> 消耗 1 个船物品 -> startRiding 上船。
     * 船高度用 waterSurfaceAt() 找真实水面，深水也不会把船生成到水下。
     */
    private void spawnBoat(ServerLevel level) {
        if (player.isPassenger()) return;
        ItemStack stack = findBoatStack();
        if (stack.isEmpty() || !(stack.getItem() instanceof BoatItem item)) return;

        double surface = waterSurfaceAt(level, player.blockPosition());
        if (!Double.isFinite(surface)) surface = player.getY() + 0.9;
        // 玩家若已被丢进深水（旧逻辑残留 / 意外落水），先抬到水面再放船
        if (player.getY() < surface - 1.5) {
            player.connection.teleport(player.getX(), surface + 0.05, player.getZ(),
                    player.getYRot(), player.getXRot());
        }

        // 船放在玩家前方 0.8 格，避免船体与玩家 AABB 重叠 -> "坐不进船里"
        float rad = (float) Math.toRadians(player.getYRot());
        double fx = -Mth.sin(rad);
        double fz = Mth.cos(rad);
        Vec3 at = new Vec3(player.getX() + fx * 0.8, surface - 0.11,
                player.getZ() + fz * 0.8);
        BlockPos block = BlockPos.containing(at);
        BlockHitResult hit = new BlockHitResult(at, Direction.UP, block, false);

        Boat entity = ((BoatItemInvoker) item).viaromanacamera$getBoat(level, hit, stack, player);
        if (entity == null) return;
        entity.setYRot(player.getYRot());
        entity.setDeltaMovement(Vec3.ZERO);
        // 不加 noGravity：让船按原版浮力贴在水面上，划桨输入才能正常推进
        if (!level.addFreshEntity(entity)) {
            entity.remove(Entity.RemovalReason.DISCARDED);
            return;
        }
        // 等价于玩家对船右键：直接骑乘并广播给客户端
        if (!player.startRiding(entity, true)) {
            entity.remove(Entity.RemovalReason.DISCARDED);
            return;
        }
        // 上船后立刻把玩家放到船座位并广播位置，避免"视角还留在水里 / 位置突变"
        player.setPos(entity.getX(), entity.getY() + 0.62, entity.getZ());
        level.getChunkSource().move(player);

        // 消耗 1 个船并记下，上岸/结束时原样放回背包（自动回收）
        loanedBoat = stack.copyWithCount(1);
        stack.shrink(1);
        player.getInventory().setChanged();

        boat = entity;
        player.setSwimming(false);
        player.setSprinting(false);
        player.setDeltaMovement(Vec3.ZERO);
    }

    /** 下船 -> 移除临时船 -> 归还船物品；findShore 时把玩家挪到干燥岸上。 */
    private void exitWater(boolean findShore) {
        // 先在下船前定好落点：此时玩家还坐在船上，Y 稳定在水面附近，
        // 探测基准不会因 stopRiding() 后掉进水里而漂移。
        double[] shore = null;
        if (findShore) {
            double[] pos = new double[3];
            if (findShorePos(pos)) shore = pos;
        }
        waterMode = false;
        wetTicks = 0;
        dryTicks = 0;
        waterTicks = 0;
        ashoreTicks = 0;
        lastBoatPosValid = false;
        if (boat != null) {
            player.stopRiding();
            boat.remove(Entity.RemovalReason.DISCARDED);
            boat = null;
        }
        if (!loanedBoat.isEmpty()) {
            player.getInventory().placeItemBackInInventory(loanedBoat);
            loanedBoat = ItemStack.EMPTY;
        }
        player.setSwimming(false);
        player.setPose(Pose.STANDING);
        player.fallDistance = 0.0F;
        if (shore != null) placeOnShore(shore);
        // 上岸后恢复重力，否则玩家在陆地上会飘着不下落
        restoreGravity();
    }

    /**
     * 上岸：落到最近的一块【干燥、可站立】地面上。
     * 客户端检测到「刚下船」时会补一次跳跃输入，视觉上就是跳上岸而不是凭空瞬移。
     */
    private void placeOnShore(double[] pos) {
        ServerLevel level = player.serverLevel();
        player.connection.teleport(pos[0], pos[1], pos[2], player.getYRot(), player.getXRot());
        player.fallDistance = 0.0F;
        level.getChunkSource().move(player);
    }

    /** 探测附近干燥落点，结果写入 out = {x, y, z}；找到返回 true。 */
    private boolean findShorePos(double[] out) {
        return findShorePos(out, 7.0);
    }

    /** 带距离上限的探测：抵岸判定只认紧邻的陆地，避免把远处海岸误当「已到岸」。 */
    private boolean findShorePos(double[] out, double maxDistance) {
        ServerLevel level = player.serverLevel();
        float rad = (float) Math.toRadians(player.getYRot());
        double fx = -Mth.sin(rad);
        double fz = Mth.cos(rad);
        double rx = fz;
        double rz = -fx;
        for (double d = 0.0; d <= maxDistance; d += 0.5) {
            for (double side : new double[]{0.0, -1.0, 1.0, -2.0, 2.0}) {
                double nx = player.getX() + fx * d + rx * side;
                double nz = player.getZ() + fz * d + rz * side;
                BlockPos probe = BlockPos.containing(nx, player.getY(), nz);
                double y = findDryGroundY(level, probe);
                // 落点不能比脚下高太多，否则会把玩家瞬移到高崖上（而不是「跳上岸」）
                if (!Double.isFinite(y) || Math.abs(y - player.getY()) > MAX_SHORE_HEIGHT_DELTA) {
                    continue;
                }
                out[0] = nx;
                out[1] = y;
                out[2] = nz;
                return true;
            }
        }
        return false;
    }

    private ItemStack findBoatStack() {
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (stack.getItem() instanceof BoatItem) return stack;
        }
        return ItemStack.EMPTY;
    }

    /**
     * 该 XZ 列真实水体的【顶面】世界 Y（水层方块 Y + 1.0）；无水返回 NaN。
     * 向下 24 格（锚点在桥/高岸上）、向上 72 格（玩家被丢进深海），不再只扫脚上 5 格。
     * 额外校验"水面之上没有被实体方块盖住"，避免把陆地锚点下方的【地下水】
     * 误判成水面，导致玩家被传送进地底。
     */
    private static double waterSurfaceAt(ServerLevel level, BlockPos ref) {
        int x = ref.getX();
        int z = ref.getZ();
        int bottom = Math.max(level.getMinBuildHeight() + 1, ref.getY() - 24);
        int top = Math.min(level.getMaxBuildHeight() - 2, ref.getY() + 72);
        int highestWater = Integer.MIN_VALUE;
        for (int y = bottom; y <= top; y++) {
            if (level.getFluidState(new BlockPos(x, y, z)).is(FluidTags.WATER)) {
                if (y > highestWater) highestWater = y;
            }
        }
        if (highestWater == Integer.MIN_VALUE) return Double.NaN;

        int checkTop = Math.min(level.getMaxBuildHeight() - 2,
                Math.max(ref.getY(), highestWater) + 2);
        for (int y = highestWater + 1; y <= checkTop; y++) {
            BlockPos p = new BlockPos(x, y, z);
            BlockState state = level.getBlockState(p);
            // 含水方块（waterlogged）本身也是水，不算遮挡；普通实体方块才算
            if (!state.getFluidState().is(FluidTags.WATER)
                    && !state.getCollisionShape(level, p, CollisionContext.empty()).isEmpty()) {
                return Double.NaN;
            }
        }
        return highestWater + 1.0;
    }

    /** 找该 XZ 列最高的一块【干燥可站立】地面；找不到返回 NaN。 */
    private static double findDryGroundY(ServerLevel level, BlockPos center) {
        int x = center.getX();
        int z = center.getZ();
        int top = Math.min(level.getMaxBuildHeight() - 2, center.getY() + 14);
        int bottom = Math.max(level.getMinBuildHeight() + 1, center.getY() - 14);
        for (int y = top; y >= bottom; y--) {
            BlockPos feet = new BlockPos(x, y, z);
            BlockPos below = feet.below();
            BlockState belowState = level.getBlockState(below);
            if (belowState.isAir()
                    || belowState.getCollisionShape(level, below, CollisionContext.empty()).isEmpty()) {
                continue;
            }
            if (!level.getBlockState(feet).getCollisionShape(level, feet, CollisionContext.empty()).isEmpty()
                    || !level.getBlockState(feet.above())
                            .getCollisionShape(level, feet.above(), CollisionContext.empty()).isEmpty()) {
                continue;
            }
            // 排除水列：否则纯水区域会把"海床上方"当成干燥落点，玩家又被放回水下
            if (level.getFluidState(feet).is(FluidTags.WATER)
                    || level.getFluidState(feet.above()).is(FluidTags.WATER)
                    || level.getFluidState(below).is(FluidTags.WATER)) {
                continue;
            }
            return y;
        }
        return Double.NaN;
    }

    // ------------------------------------------------------------------
    // 通用
    // ------------------------------------------------------------------

    private static double findGroundY(ServerLevel level, BlockPos center) {
        double y = findDryGroundY(level, center);
        return Double.isFinite(y) ? y : center.getY() + 2.0;
    }

    private void resetPose() {
        player.setSwimming(false);
        player.setPose(Pose.STANDING);
        player.setSprinting(false);
        player.setDeltaMovement(Vec3.ZERO);
        player.fallDistance = 0.0F;
    }

    private void cleanup() {
        exitWater(false);
        restoreGravity();
        player.setSprinting(false);
    }

    /** 上岸 / 上船 / 会话结束：恢复玩家进入电影前原本的重力状态。 */
    private void restoreGravity() {
        if (!removedGravity) return;
        removedGravity = false;
        player.setNoGravity(previousNoGravity);
    }

    /**
     * 原版 forward = (-sin(yaw), 0, cos(yaw))，所以要朝 (dx, dz) 前进，
     * yaw 必须是 atan2(-dx, dz)。旧代码写成 atan2(dx, dz)，X 轴镜像，
     * 玩家会朝反方向走 —— 这正是"到处乱走"的根因之一。
     */
    private static float yawFromDir(float dx, float dz) {
        float y = (float) Math.toDegrees(Math.atan2(-dx, dz));
        return Float.isFinite(y) ? y : 0.0F;
    }
}

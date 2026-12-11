# Via Romana Camera

把 **Via Romana** 的「点击地图直接传送」改成一段**电影视角旅程**：隐藏全部 GUI、沿 Via 路径锚点真实行走、多机位镜头切换、水路自动乘船或游泳，播完（或按 ESC 跳过）后再执行原版的真正传送。

- 模组 ID：`viaromanacamera` ｜ 作者：Fvue233 ｜ 许可：MIT
- 本模组借助ai开发，有bug及时反馈，或者借鉴参考开发更好的版本。

---

## 一、运行环境与前置模组

| 项目 | 版本 | 说明 |
| --- | --- | --- |
| Minecraft | `1.21.1` | 必需（`versionRange=[1.21.1]`） |
| Java | `21` | 编译与运行均需（Gradle toolchain 21） |
| NeoForge | `21.1.265+` | 必需（`versionRange=[21.1.265,)`） |
| **Via Romana** | **`2.2.3+1.21.1-neoforge`** | **核心前置，必需**，声明为 `required` / `AFTER` / `BOTH` |
| Moonlight Lib | `1.21.1-3.9.3` | Via Romana 自身依赖，运行时需一并安装 |
| MidnightLib | `1.10.0` | Via Romana 自身依赖（`[1.9.0,)`） |
| Data Anchor | `2.0.0.18` | Via Romana 自身依赖（`[2.0.0.16,)`），本模组借它发网络包 |

**安装**：客户端与专用服务器都需安装本模组；配置与指令是客户端侧的（`ModConfig.Type.CLIENT` / `RegisterClientCommandsEvent`）。

---

## 二、主要功能

### 1. 拦截直接传送，改为电影视角
在 `TeleportMapScreen.selectDestination` 的 HEAD 取消原版传送请求。保留 Via 原版的三个前置校验（正在记录路径 / 旅途疲劳 / 渐隐中），校验不通过时回退原版行为。电影结束后仍发送原版 `TeleportRequestC2S`，因此疲劳、距离、目标合法性等规则完全沿用 Via Romana。

### 2. 纯净的电影画面
- 隐藏全部 HUD 图层（准星、物品栏、血条、聊天、Boss 条及其他模组图层）、Toast、手部、方块选中框、视角摇晃与受伤摇晃；
- `hideGui`、鼠标移动 / 点击 / 滚轮、ESC 暂停菜单在电影期间全部屏蔽；
- 上下电影黑边（带平滑过渡）、切镜短暂淡场；
- 右下角提示框显示按键、当前机位 / 镜头序号、路程、路径锚点进度、模式与 FOV；
- **自动镜头避障**（小键盘 4 / `cameraAvoidance`）：默认开启，相机被方块挡住时自动拉近到遮挡物前；可关闭以固定机位构图。

### 3. 按键（仅电影期间生效）

| 按键 | 功能 |
| --- | --- |
| 小键盘 1（NumLock 关：END） | 切换 行走 / 奔跑 |
| 小键盘 2（NumLock 关：↓） | 电影上下黑边 开 / 关 |
| 小键盘 3（NumLock 关：PageDown） | 右下角提示 显示 / 隐藏 |
| 小键盘 4（NumLock 关：←） | **自动镜头避障** 开 / 关（开：相机被挡自动拉近到墙前；关：机位严格按预设放置，可能穿墙） |
| ESC | 跳过电影视角，立即完成传送（不会弹出暂停菜单） |
| 按住 Alt + 移动鼠标 | **仅模式 4**：调整自由相机方向（左右环绕 / 上下俯仰） |
| 按住 Alt + 滚轮 | **仅模式 4**：调整相机与玩家的前后距离（向上滚拉近、向下滚拉远） |

小键盘 2 / 3 / 4 的开关状态会**实时写回 config**，之后每次传送、重启游戏都保持上次状态，不会每次重新弹出提示。

### 4. 四种镜头模式（`cameraCount`）

| 值 | 模式 | 行为 |
| --- | --- | --- |
| `1` | 连续全程 | 沿路径锚点从起点一路走到终点、中途不分段瞬移；机位每 **10-15 秒**随机切换一次，全程有镜头 |
| `2` | 开头 + 结尾 | 只在起点与终点各播一段，切镜时沿路径锚点定位 |
| `3`（默认） | 自动分段 | 按路程长短随机分配 **3-6 段**（起点 + 终点 + 中间段） |
| `4` | 自由相机 | 全程连续行走，但**不自动切镜**，机位完全由玩家手动控制 |

模式 4 采用轨道式相机（相对玩家行进方向的偏航/俯仰 + 到玩家的前后距离）：按住 **Alt + 移动鼠标** 环绕 / 抬高机位，按住 **Alt + 滚轮** 拉近拉远（2~16 格，默认 6.5 格）。调好的角度与距离会保留到后续旅程；相机仍走遮挡检测（自动镜头避障可关）与低通平滑，玩家行走、避障、水路逻辑与模式 1 完全一致，HUD 会显示当前角度与距离。

### 5. 电影机位
参考 Memory Atlas 的 `AtlasCinema`，8 种机位预设：远景、侧跟、正面特写、追尾、前中景、后全景、低机位、俯拍。每段镜头有独立的 `ahead / side / height / fov / lead / aimHeight`；FOV 约 46°-62° 平滑变焦，相机位姿按渲染帧插值，5 条射线做视线遮挡检测避免穿墙，水中用 `Fluid.NONE` 避免贴脸。**自动镜头避障**（小键盘 4 / `cameraAvoidance`）可关闭：关闭后不再因遮挡把相机拉近，机位严格按预设或模式 4 玩家手动设定放置；低通平滑始终保留，切换时不会瞬跳。

### 6. 沿 Via 路径锚点真实行走
- 用 `DestinationResponseS2C.NodeNetworkInfo.position / connections` 做 **BFS**，得到玩家绘制路径时的锚点链，逐锚点推进（修正 `yaw = atan2(-dx, dz)`），不会朝直线乱走；
- 移动由 `KeyboardInput.tick` 注入真实 `Input` 驱动 `LocalPlayer` 按原版物理行走，**不用逐 tick 瞬移**；平滑转向、慢镜头步伐；
- **局部避障**：每 tick 沿当前朝向与「去往锚点的直线」探测前方 0.9~2.6 格、脚部往上 3 格，遇到树干 / 栅栏 / 墙 / 树叶等两层以上高障碍时，选更空的一侧偏航 55°→32° 绕开（绕行中走不动会自动换边），绕过后自然回到路径方向；仍在真实输入驱动下完成，不瞬移、不改路径锚点，HUD 会显示「绕行避障」；
- 遇到 1 格台阶卡住时自动跳一次（不会一直跳着走）；到达终点前停下、到站立即收尾；
- 分段模式下切镜由服务端把玩家定位到对应锚点，水域锚点会定位到**真实水面**而非海床。

### 7. 水路：乘船 / 游泳 / 上岸
按玩家**实时所处水域**动态切换，而非由镜头切换决定：
- **背包有船**：`BoatItem.getBoat` 放船 → 消耗背包 1 个船 → `startRiding` 模拟右键坐上去 → 真实划船前进；
- **抵岸**：船停滞且紧邻有干燥陆地时，下船 → 移除临时船 → 把那 1 个船归还背包 → 落到最近干燥岸点；客户端在下船瞬间补一次跳跃，视觉上是跳到陆地上；
- **背包无船**：维持游泳姿态，双端**暂时移除重力**（`EntityGravityMixin` 拦截 `isNoGravity()`），Y 平滑贴在水面下 0.42 格，人不会慢慢下沉也不会浮出水面；上岸 / 上船 / 电影结束自动恢复重力；
- 上岸判定同样覆盖游泳（连续模式 `cameraCount=1` 也能正常上木板 / 沙滩）。

### 8. 配置与指令（双向同步）
配置文件：`config/viaromanacamera-client.toml`

```toml
[cinematic]
cameraCount     = 3      # 1 / 2 / 3 / 4，范围 1~4；4 = 自由相机
showHints       = true   # 右下角提示
letterbox       = true   # 电影上下黑边
cameraAvoidance = true   # 自动镜头避障：被方块挡住时相机自动拉近；false = 机位固定，可能穿墙
```

| 指令（短别名 `/vrcamera` 同效） | 作用 |
| --- | --- |
| `/viaromanacamera` 或 `/viaromanacamera info` | 查看当前模式与显示状态 |
| `/viaromanacamera cameraCount 1\|2\|3\|4` | 切换模式并写回 config，下次点击传送生效 |
| `/viaromanacamera hints on\|off` | 永久显示 / 隐藏右下角提示 |
| `/viaromanacamera bars on\|off` | 永久开启 / 关闭电影黑边 |
| `/viaromanacamera avoidance on\|off` | 永久开启 / 关闭自动镜头避障（电影中小键盘 4 亦可切换） |

指令是客户端命令栈，手动编辑 toml 后读取到的也是最新值。

### 9. 寻路期间取消敌对生物仇恨

电影旅程从开始到结束（含 ESC 跳过后的收尾），服务端会取消附近敌对生物对玩家的仇恨并兜底免伤，避免走路途中被打断或掉血：

- **目标选择层**：`MobTargetingMixin` 注入 `TargetingConditions.test`，旅程中的玩家不会被列为攻击目标（各类 `NearestAttackableTargetGoal`、援护、Brain 行为共用这一入口），怪物对其它实体的行为不变；
- **已有仇恨**：`CinematicServerSession.clearHostileTargets()` 每 tick 扫描玩家周围 32 格，把已锁定玩家的怪物 `setTarget(null)`，并擦除 Brain 的 `ATTACK_TARGET` / `ANGRY_AT` 记忆（猪灵、监守者等 Brain 系怪物不擦记忆下一 tick 又会恢复）；
- **免伤兜底**：`CinematicInvulnerableMixin` 注入 `LivingEntity.isInvulnerableTo`，旅程中玩家对一切伤害返回无敌，漏网的流矢 / 爆炸 / 环境伤害也不会掉血；
- 三层都是**按会话实时判断、无状态残留**：电影结束或跳过后怪物立刻恢复正常锁定与伤害，不需要手动还原实体数据。

---

## 三、实现概要

- **入口**：`ViaRomanaCamera`（注册 CLIENT config）、`CinematicCommands`（客户端指令）。
- **客户端状态机**：`cinematic/client/CinematicJourney`（BFS 锚点、镜头计划、输入与相机采样、收尾发包）、`CinematicRenderer`（黑边 / 提示 HUD）、`CinematicClientEvents`（tick / GUI 层 / 鼠标事件）。
- **双端数据**：`CinematicShot`（镜头段，可序列化）、`CinematicStartC2S` / `CinematicControlC2S` / `CinematicNetwork`（NeoForge payload）。
- **服务端会话**：`CinematicServerSession`（`PlayerTickEvent`，分段定位、水路放船 / 回收 / 上岸 / 重力同步、仇恨清理）。
- **Mixin**（`src/main/resources/viaromanacamera.mixins.json`，共 13 个）：common 侧 `BoatItemInvoker`、`MobTargetingMixin`、`CinematicInvulnerableMixin`；client 侧 `TeleportMapScreenMixin`、`MinecraftMixin`、`ToastComponentMixin`、`KeyboardHandlerMixin`、`KeyboardInputMixin`、`CinematicPaceMixin`、`CameraMixin`、`MouseHandlerMixin`、`GameRendererMixin`、`EntityGravityMixin`。

---

## 四、构建与开发

```bash
./gradlew build --offline      # 编译并打包到 build/libs/
./gradlew runClient --offline  # 启动开发客户端
```

项目基于 NeoForge MDK（`net.neoforged.moddev` 2.0.150），使用 Mojang 官方映射名；`src/main/templates/META-INF/neoforge.mods.toml` 是元数据模板，构建时由 `generateModMetadata` 展开。`000/` 目录存放 Via Romana 源码与参考用的 Memory Atlas jar，仅作开发参考，不参与构建。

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
- 右下角提示框显示按键、当前机位 / 镜头序号、路程、路径锚点进度、模式与 FOV。

### 3. 按键（仅电影期间生效）

| 按键 | 功能 |
| --- | --- |
| 小键盘 1（NumLock 关：END） | 切换 行走 / 奔跑 |
| 小键盘 2（NumLock 关：↓） | 电影上下黑边 开 / 关 |
| 小键盘 3（NumLock 关：PageDown） | 右下角提示 显示 / 隐藏 |
| ESC | 跳过电影视角，立即完成传送（不会弹出暂停菜单） |

小键盘 2 / 3 的开关状态会**实时写回 config**，之后每次传送、重启游戏都保持上次状态，不会每次重新弹出提示。

### 4. 三种镜头模式（`cameraCount`）

| 值 | 模式 | 行为 |
| --- | --- | --- |
| `1` | 连续全程 | 沿路径锚点从起点一路走到终点、中途不分段瞬移；机位每 **10-15 秒**随机切换一次，全程有镜头 |
| `2` | 开头 + 结尾 | 只在起点与终点各播一段，切镜时沿路径锚点定位 |
| `3`（默认） | 自动分段 | 按路程长短随机分配 **3-6 段**（起点 + 终点 + 中间段） |

### 5. 电影机位
参考 Memory Atlas 的 `AtlasCinema`，8 种机位预设：远景、侧跟、正面特写、追尾、前中景、后全景、低机位、俯拍。每段镜头有独立的 `ahead / side / height / fov / lead / aimHeight`；FOV 约 46°-62° 平滑变焦，相机位姿按渲染帧插值，5 条射线做视线遮挡检测避免穿墙，水中用 `Fluid.NONE` 避免贴脸。

### 6. 沿 Via 路径锚点真实行走
- 用 `DestinationResponseS2C.NodeNetworkInfo.position / connections` 做 **BFS**，得到玩家绘制路径时的锚点链，逐锚点推进（修正 `yaw = atan2(-dx, dz)`），不会朝直线乱走；
- 移动由 `KeyboardInput.tick` 注入真实 `Input` 驱动 `LocalPlayer` 按原版物理行走，**不用逐 tick 瞬移**；平滑转向、慢镜头步伐；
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
cameraCount = 3      # 1 / 2 / 3，范围 1~3
showHints   = true   # 右下角提示
letterbox   = true   # 电影上下黑边
```

| 指令（短别名 `/vrcamera` 同效） | 作用 |
| --- | --- |
| `/viaromanacamera` 或 `/viaromanacamera info` | 查看当前模式与显示状态 |
| `/viaromanacamera cameraCount 1\|2\|3` | 切换模式并写回 config，下次点击传送生效 |
| `/viaromanacamera hints on\|off` | 永久显示 / 隐藏右下角提示 |
| `/viaromanacamera bars on\|off` | 永久开启 / 关闭电影黑边 |

指令是客户端命令栈，手动编辑 toml 后读取到的也是最新值。

---

## 三、实现概要

- **入口**：`ViaRomanaCamera`（注册 CLIENT config）、`CinematicCommands`（客户端指令）。
- **客户端状态机**：`cinematic/client/CinematicJourney`（BFS 锚点、镜头计划、输入与相机采样、收尾发包）、`CinematicRenderer`（黑边 / 提示 HUD）、`CinematicClientEvents`（tick / GUI 层 / 鼠标事件）。
- **双端数据**：`CinematicShot`（镜头段，可序列化）、`CinematicStartC2S` / `CinematicControlC2S` / `CinematicNetwork`（NeoForge payload）。
- **服务端会话**：`CinematicServerSession`（`PlayerTickEvent`，分段定位、水路放船 / 回收 / 上岸 / 重力同步）。
- **Mixin**（`src/main/resources/viaromanacamera.mixins.json`，共 11 个）：common 侧 `BoatItemInvoker`；client 侧 `TeleportMapScreenMixin`、`MinecraftMixin`、`ToastComponentMixin`、`KeyboardHandlerMixin`、`KeyboardInputMixin`、`CinematicPaceMixin`、`CameraMixin`、`MouseHandlerMixin`、`GameRendererMixin`、`EntityGravityMixin`。

---

## 四、构建与开发

```bash
./gradlew build --offline      # 编译并打包到 build/libs/
./gradlew runClient --offline  # 启动开发客户端
```

项目基于 NeoForge MDK（`net.neoforged.moddev` 2.0.150），使用 Mojang 官方映射名；`src/main/templates/META-INF/neoforge.mods.toml` 是元数据模板，构建时由 `generateModMetadata` 展开。`000/` 目录存放 Via Romana 源码与参考用的 Memory Atlas jar，仅作开发参考，不参与构建。

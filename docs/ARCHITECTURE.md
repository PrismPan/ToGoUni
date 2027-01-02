# ToGoUni Architecture Overview

本文档面向希望快速理解 ToGoUni 源码结构的开发者，介绍 9 个 Gradle 模块的职责边界、统一 Mochi UI/动画架构层、数据流与冷启动设计原则。

---

## 1. 模块分层

| 模块 | 类型 | 核心职责 |
| :--- | :--- | :--- |
| `:core:model` | 纯 Kotlin JVM | 领域模型、纯函数解析器（HTML/JSON/文本）、统计聚合与默认配置 |
| `:core:data` | Android Library | Room 单一数据源（SSOT）、DataStore 偏好存储、Tink `SecureVault`、OkHttp 工厂与持久化 Cookie 存储、`CampusHubStore` & `TguPreferencesGateway` 接口、加密换机备份编解码 |
| `:core:designsystem` | Android Library | 统一 **Mochi Compose 0.8.8**（含纯 Mochi `mochi-m3:0.8.8`）正交六层底层架构：`theme/TguMochiTheme`（`WallpaperManager` 色度动态取色 `SPEC_2025` + `TguFontFamily` / `google_sans.ttf` SIL OFL 1.1 子集排印 + AMOLED 纯黑 + 深色自愈 + 默认浅色带壁纸色调表面 `LocalMochiTonalSurfaces` 与独立分块列表 `LocalMochiSegmentedLists` + 圆形揭示切换）、`TguOverlayBackdrop`（按需液态玻璃采样计数与 Vulkan 安全隔离）、`TguMochiScaffolds`（根 Tab / 二级工作台宿主 + `TguMochiSecondaryTabHost` 跨标签弹簧切页 + `TguNavIds` 共享顶栏变形标识 + `TguTopBar` 统一 `MochiScrollEdge` 柔化虚化）、`TguMochiOverlays`（全量常驻受控 `TguMochiSheetHost` / `TguMochiLazySheet` 含冷启自愈与标题防重叠双保险）、`TguMochiList`（`TguMochiLazyColumn` / `tguMochiListSection` 按行回收懒加载分组 + `TguListContainerWidthHost` 保持 Mochi 0.8.8 零裁切 `rowPlain` 快路径 + 动态带宽跑马灯）、`TguMochiFeedback`（0.8.x 原生 `MochiEmptyState` + `TguMochiIconBadge`）、`TguMochiFilters`、`TguMochiHeroStage`（`M3WavyProgressBar`）、`TguMochiMotion`（带首帧溢宽守卫的统一滚轮/跑马灯文本引擎）、`TguIcons`（Lucide）与 `TguMochiCharts`（零 Material3 / 零 Haze 依赖） |
| `:connector:jwxs` | Android Library | 新 URP 教务课表、成绩、培养方案、考试时间轴与空教室协议客户端与同步协调器 |
| `:connector:wxykt` | Android Library | 校园一卡通余额、流水、付款码与宿舍电费原生缴费协议客户端与协调器 |
| `:connector:ujing` | Android Library | U 净设备雷达、扫码下单、BLE 控制与官方支付调起协调器 |
| `:connector:chaoxing` | Android Library | 学习通待办、原生分页作业引擎、课堂签到、章节树与图书馆选座客户端与协调器 |
| `:connector:parcel` | Android Library | 三平台身份码与待取看板策略、运单追踪客户端与协调器 |
| `:app` | Android Application | 基于 `MochiNavHost` + `TguMochiTabScaffold` 的根路由与四大 Tab、按业务域拆分的 `*HubDelegate`、自研 Camera2 + `zxing-core` 扫码器、Glance 微件、提醒与后台同步、快捷磁贴、通知监听服务及手动懒加载 `AppContainer` |

---

## 2. 统一 UI 与动画引擎原则

1. **零 Material3 / 零 Haze / 纯 Mochi 0.8.8 默认外观与排印**：全量 UI、导航、弹窗、表单、波浪进度条（`M3WavyProgressBar`）、图表与图标统一收口在 `mochi-compose:0.8.8` + `mochi-icons:0.8.8` + 纯 Mochi `mochi-m3:0.8.8` 之上；`TguMochiRoot` 通过 `WallpaperManager` 色度优选动态提取壁纸种子并经 `MochiLookColors.seed(..., tonalSurfaces).colorScheme(...)` 驱动 `SPEC_2025` 浅色带壁纸色调表面与独立分块列表（`LocalMochiSegmentedLists`），默认启用轻量裁剪版 SIL OFL 1.1 `Google Sans` 可变字体（`~114 KB` 拉丁/数字/符号子集，保留 `tnum` 等宽数字，中文回退系统字体）；扫码器采用 Android Platform Camera2 + `ImageReader(YUV_420_888)` + `zxing-core` 自研实现，彻底移除 `androidx.compose.material3`、`material-icons-extended`、`dev.chrisbanes.haze`、`glance-material3` 与 `zxing-android-embedded`。
2. **三档渲染、按需液态玻璃采样与 Vulkan 隔离**：`TguMochiRoot` 将 `VisualPerformanceTier`（`HIGH` / `BALANCED` / `LITE`）统一映射至 `MochiMaterials`、`MochiGraphics.level`、`MochiShadows` 与 `LocalMochiReduceMotion`。根壳与根 Tab 通过 `TguDemandBackdropBox` 仅在弹出层挂载及退场宽限期内按需录制 `mochiBackdropSource`（常态零离屏层开销），正文子树固定 `LocalMochiBackdrop = null` 经 `LocalTguOverlayBackdrop` 桥接至独立 `InWindowOverlay` 防止 HWUI `RenderNode` 自采样循环；弹窗宿主与壳层/列表采用同级隔离实现打开 0 重组；所有 `WebView`、`TextureView` 与 `VideoView` 宿主剥离采样源并隔离在 `MochiMaterialsScope(MochiMaterials())` 内保障 Vulkan 合成安全。
3. **统一顶栏虚化、共享 `navId` 变形与跨标签弹簧切页**：主 Tab `TguTopBar` 与二级页 `MochiTitleBar` 共享同一 `TguTopBarScrollEdge` 柔化虚化曲线，并通过 `TguNavIds` 在 `MochiNavHost` 侧推/返回时完成顶栏胶囊平滑变形；根导航栈固定 `windowGlass = false` 承载系统预测返回；五大二级工作台统一使用 `TguMochiSecondaryTabHost`（Mochi 物理弹簧方向滑切 + `rememberSaveableStateHolder` 状态保留 + 避让子横滑的协作手势）取代多页 `HorizontalPager` 消除跨页跳切与手势冲突；高频长列表与长选择抽屉采用 `TguMochiLazyColumn` / `TguMochiLazySheet` + `tguMochiListSection` 实现按行回收与统一 `MochiScrollDefaults.flingBehavior()` 惯性手感。

---

## 3. 数据流与状态管理

1. **单向数据流 + Room SSOT**：各 `*SyncCoordinator` 实现 `CampusConnectorContract`，拉取远端数据后通过 `:core:data` 暴露的 `CampusHubStore` 接口写入 Room；UI 层经 `TguHubViewModel` 及业务 Delegate 订阅 `Flow` 并合并为 `@Immutable` 的 UI State。
2. **冷启动优化**：
   - `AppContainer` 所有核心依赖使用 `by lazy` 惰性初始化，确保首帧渲染期间不在主线程同步构造 `OkHttpClient` 或 Tink 密钥集；
   - DataStore JSON 解码与 ViewModel 多流 `combine` 运行于后台计算调度器（`Dispatchers.Default`）；
   - 网络刷新与登录态恢复在首帧后错峰下沉至 `Dispatchers.IO`。
3. **无三方重型 DI/Mock 框架**：采用显式手动容器 + 接口注入（客户端支持注入 `baseUrl` 配合 `MockWebServer` 测试），保持编译速度和 R8 产物体积可控。

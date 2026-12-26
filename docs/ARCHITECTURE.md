# ToGoUni Architecture Overview

本文档面向希望快速理解 ToGoUni 源码结构的开发者，介绍 9 个 Gradle 模块的职责边界、统一 Mochi UI/动画架构层、数据流与冷启动设计原则。

---

## 1. 模块分层

| 模块 | 类型 | 核心职责 |
| :--- | :--- | :--- |
| `:core:model` | 纯 Kotlin JVM | 领域模型、纯函数解析器（HTML/JSON/文本）、统计聚合与默认配置 |
| `:core:data` | Android Library | Room 单一数据源（SSOT）、DataStore 偏好存储、Tink `SecureVault`、OkHttp 工厂与持久化 Cookie 存储、`CampusHubStore` & `TguPreferencesGateway` 接口、加密换机备份编解码 |
| `:core:designsystem` | Android Library | 统一 **Mochi Compose** 底层架构层：`TguMochiRoot`（Material You 动态取色 + AMOLED 纯黑 + 深色自愈 + 圆形揭示切换）、`TguMochiMotion` 物理弹簧引擎、`TguIcons`（Lucide 语义图标注册表）、`TguMochiTabScaffold` / `TguMochiSecondaryScaffold` / `TguMochiHeroStage` / `TguMochiStatusChip` / `TguMochiSheet` / `TguMochiConfirmDialog` 零跳闪容器、`TguMochiCharts` 统一图表适配与作用域液态玻璃三档性能降级（零 Material3 / 零 Haze 依赖） |
| `:connector:jwxs` | Android Library | 新 URP 教务课表、成绩、培养方案、考试时间轴与空教室协议客户端与同步协调器 |
| `:connector:wxykt` | Android Library | 校园一卡通余额、流水、付款码与宿舍电费原生缴费协议客户端与协调器 |
| `:connector:ujing` | Android Library | U 净设备雷达、扫码下单、BLE 控制与官方支付调起协调器 |
| `:connector:chaoxing` | Android Library | 学习通待办、原生分页作业引擎、课堂签到、章节树与图书馆选座客户端与协调器 |
| `:connector:parcel` | Android Library | 三平台身份码与待取看板策略、运单追踪客户端与协调器 |
| `:app` | Android Application | 基于 `MochiNavHost` + `TguMochiTabScaffold` 的根路由与四大 Tab、按业务域拆分的 `*HubDelegate`、自研 Camera2 + `zxing-core` 扫码器、Glance 微件、提醒与后台同步、快捷磁贴、通知监听服务及手动懒加载 `AppContainer` |

---

## 2. 统一 UI 与动画引擎原则

1. **零 Material3 / 零 Haze / 零重型 UI 依赖**：全量 UI、导航、弹窗、表单、图表与图标统一收口在 `mochi-compose` + `mochi-icons` 之上；扫码器采用 Android Platform Camera2 + `ImageReader(YUV_420_888)` + `zxing-core` 自研实现，彻底移除 `androidx.compose.material3`、`material-icons-extended`、`dev.chrisbanes.haze`、`glance-material3` 与 `zxing-android-embedded`。
2. **三档渲染与液态玻璃降级**：`TguMochiRoot` 将 `VisualPerformanceTier`（`HIGH` / `BALANCED` / `LITE`）统一映射至 `MochiMaterials`、`MochiGraphics.level`、`MochiShadows` 与 `LocalMochiReduceMotion`；所有 `WebView`、`TextureView` 与 `VideoView` 宿主隔离在 `MochiMaterialsScope(MochiMaterials())` 内保障 Vulkan 合成安全。
3. **单一导航栈与手势无冲突**：主页与二级校园工作台通过根 `MochiNavHost`（`windowGlass = false`）统一承载系统预测返回；快递聚合页采用底部 `MochiTabBar` 切页（无外层横向滑动），保障 `MochiSwipeRow` 左滑标记取件/删除手势零冲突。

---

## 3. 数据流与状态管理

1. **单向数据流 + Room SSOT**：各 `*SyncCoordinator` 实现 `CampusConnectorContract`，拉取远端数据后通过 `:core:data` 暴露的 `CampusHubStore` 接口写入 Room；UI 层经 `TguHubViewModel` 及业务 Delegate 订阅 `Flow` 并合并为 `@Immutable` 的 UI State。
2. **冷启动优化**：
   - `AppContainer` 所有核心依赖使用 `by lazy` 惰性初始化，确保首帧渲染期间不在主线程同步构造 `OkHttpClient` 或 Tink 密钥集；
   - DataStore JSON 解码与 ViewModel 多流 `combine` 运行于后台计算调度器（`Dispatchers.Default`）；
   - 网络刷新与登录态恢复在首帧后错峰下沉至 `Dispatchers.IO`。
3. **无三方重型 DI/Mock 框架**：采用显式手动容器 + 接口注入（客户端支持注入 `baseUrl` 配合 `MockWebServer` 测试），保持编译速度和 R8 产物体积可控。

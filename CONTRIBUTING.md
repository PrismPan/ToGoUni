# Contributing to ToGoUni

感谢您关注并参与 **ToGoUni** 开源共建！在提交 Issue 或 Pull Request 前，请阅读以下工程规范与协作约定。

---

## 1. 参与前须知

- 参与社区讨论与贡献请遵守 [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md)。
- 贡献代码即视为您同意以 [Apache License 2.0](LICENSE) 许可您的提交。
- **合规与反滥用红线**：本项目严格定位为合规的校园生活与学习辅助工具，**不接受**任何定时抢座、并发刷接口、虚拟定位、自动代签、隐藏/自动点击官方协议或绕过人机验证（CAPTCHA）的功能与 PR。

---

## 2. 架构与编码规范

### 2.1 严格单向模块依赖
严禁跨层穿透或反向依赖：
- `:core:model`（纯 Kotlin JVM，零 Android SDK 依赖）
- `:core:data`（Room、DataStore、Tink `SecureVault`、OkHttp 与数据接口；仅依赖 `:core:model`）
- `:connector:{jwxs,wxykt,ujing,chaoxing,parcel}`（仅依赖 `:core:model` 与 `:core:data` 接口，**严禁反向依赖 `:app`**）
- `:core:designsystem`（纯 **Mochi Compose 0.8.8** 六层底层架构：`TguMochiTheme`、`TguOverlayBackdrop`、`TguMochiScaffolds`、`TguMochiOverlays`、`TguMochiList`、`TguMochiFeedback`、`TguMochiMotion`、`TguIcons` 与原生 Canvas 图表；零 Material3 / 零 Haze / 零业务 ViewModel 依赖）
- `:app`（主壳、业务页、Delegate 化 ViewModel 与系统能力）

### 2.2 关键工程约定
- **依赖节制**：优先复用 Android 平台原生能力与现有依赖，不随意引入重型第三方框架（如 MockK / Mockito / Hilt / Koin 等）。
- **状态与协程**：
  - 传入 Compose 的 UI State 与 Shell Action Holder 须标注 `@Immutable`。
  - 挂起代码块容错统一使用 `runSuspendCatching`（严禁裸 `runCatching` 吞掉 `CancellationException`）；OkHttp 异步调用统一使用可取消的 `Call.awaitResponse()`。
  - Room 严禁使用 `fallbackToDestructiveMigration()`，数据库结构变更须配套显式 `Migration` 与迁移测试。
- **深色模式与视觉一致性**：
  - 严禁硬编码文字色/背景色，统一使用 `MochiTheme.colorScheme` 与 `MochiTheme.tguSemanticColors`（严禁重新引入 Material 3 或 Haze）。
  - 动效、玻璃材质与阴影须响应 `LocalTguPerformanceTier`（`HIGH` / `BALANCED` / `LITE`）与系统减弱动态效果；所有滚动容器须统一挂载 `MochiScrollDefaults.flingBehavior()`，裸 `.clickable` 须配 `mochiPressIndication`（或 `indication = null`）。
  - **`:core:designsystem` 叶子原语硬约束**：所有可能落入列表行、按钮、下拉菜单、筛选浮层或 `IntrinsicSize` 容器的叶子原语（文本、状态标签、徽章），**严禁使用 `BoxWithConstraints` 或 `SubcomposeLayout`**（会破坏 Compose 固有尺寸查询并触发运行时崩溃）；需要宽度感知时统一使用完整实现 4 项 Intrinsic 方法的单遍 `Layout`（已由 `TguMochiFoundationTest` 自动拦截）。
- **Mochi 上游升级轻量检查流程**：
  1. 对照上游 Release / Diff 核查两项关键变更：**公开控件默认外观**（如 `M3ControlStyle` 覆盖范围变化）与**内部布局/性能契约**（如 `0.8.8` 中 `MochiListRow` 的 `info.rowPlain = modifier === Modifier` 零裁切快路径、`MochiSheet` 的分帧构建与预绘）。
  2. 升级依赖或改动 `:core:designsystem` 后，签包发布前须在模拟器实跑全核心页面 Compose 渲染冒烟套件（`TguCoreScreensRenderSmokeTest` + `JwxsFreeClassroomRenderTest`，含 `360dp` + `1.3x` 大字号体检）并确认 `adb logcat -d -b crash` 为空。
- **安全与隐私底线**：
  - 严禁在日志、异常文案、测试夹具或诊断报告中写入真实学号、密码、JWT、Cookie、完整卡号、手机号、取件码、运单号或准考证号。
  - 所有单元测试夹具必须使用明显合成的占位数据（如 `0000000000`、`13800138000`、`YT0000000000001`）。

---

## 3. 零 Mock 单元测试规范

- **`:core:model`**：纯 JVM JUnit 测试，覆盖解析器、正则、日期/周次与边界异常。
- **`:connector:*`**：使用 `OkHttp MockWebServer` + 轻量内存 Fake（`FakeStore` / `FakePrefs` / `FakeVault`），验证请求契约、异常隔离与取消清理逻辑。
- **`:app`**：使用 `StandardTestDispatcher` + `runTest`，验证 ViewModel 状态流、偏好持久化与交互判定函数。

---

## 4. 本地开发、测试与提交流程

1. Fork 本仓库并基于默认分支创建特性/修复分支（如 `feat/xxx`、`fix/xxx`）。
2. 提交前在本地运行全量验证（含 Android Lint 0 Error）并确保退出码为 `0`：
   ```bash
   ./gradlew :core:model:test testDebugUnitTest :app:assembleDebug :app:assembleRelease :app:lintDebug :core:designsystem:lintDebug --console=plain
   ```
   > 若修改 `:core:model` 公开类型导致 KSP 增量快照不匹配，可在上述命令前增加 `:core:data:clean`。
3. 提交信息遵循 **Conventional Commits**：
   ```text
   <type>(<scope>): <concise summary>
   ```
   常用 `type`：`feat`、`fix`、`perf`、`refactor`、`test`、`docs`、`chore`、`ci`。
4. 发起 Pull Request 时完整填写 PR 模板，确保所有 CI 检查通过。

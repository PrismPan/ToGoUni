# Changelog

All notable changes to **ToGoUni** will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/).

---

## [Aries 2.03] - 2027-01-02

🎆 **2027 新年特别版**：底层 UI 引擎同步升级至 Mochi Compose `0.8.8`、列表滚动与数字滚轮溢宽根因修复、课表视觉细节打磨及全核心页面渲染冒烟测试加固（`versionName = "Aries 2.03"`, `versionCode = 7`）。新岁启封，愿 ToGoUni 在 2027 年继续陪你轻盈走过天工大的每一天。

### Changed
- **底层 UI 引擎升级至 Mochi Compose `0.8.8` 与列表零裁切滚动快路径**：同步升级 `mochi-compose`、`mochi-icons` 与 `mochi-m3` 至 `0.8.8`；新增容器级单次测宽宿主 `TguListContainerWidthHost`，确保 `MochiListRow` 保持无外挂修改器直通 `0.8.8` 的 `rowPlain` 零 `clipPath` 滚动快路径，并同步更新架构与贡献文档。

### Fixed
- **全局数字滚轮窄宽字符堆叠与 Intrinsic 测量崩溃根治**：在 `TguMochiAnimatedText` 中引入经 `shouldUseTguNumericWheel` 守卫的宽度预算判定、排除 `HH:mm-HH:mm` 课节时间段误走滚轮，并以实现全部 4 项 Intrinsic 协议的单遍 `Layout`（`TguBoundedWidthObserverBox`）替代 `SubcomposeLayout` 测宽，根治窄列数字末尾字符堆叠以及设置页「外观与性能」下拉选择行与教务空教室筛选标签的 Intrinsic 测量闪退。
- **课表周网格时间线、日时间轴徽章与窄屏大字号适配**：周网格当前时刻指示线迁至前景层 `drawWithContent` 并钳位圆点光晕边界，彻底消除被课程块遮挡或上下沿裁切；日时间轴节次徽标在分块列表模式下直出原生圆底文字，消除方套圆双层容器残影；加固周网格 `34dp` 左侧节次轴与顶部日期列，确保 `360dp` 窄屏 + `1.3x` 大字号下不换行、不截断。

### Engineering & Testing
- **全核心页面 Compose 渲染冒烟套件与静态护栏**：新增 `TguCoreScreensRenderSmokeTest`（覆盖 4 大主 Tab、设置弹窗全部选择器、4 大二级工作台及 `360dp / 1.3x` 窄屏大字号压测）与 `PersonalizationSheet` 渲染回归用例，同步在 `TguMochiFoundationTest` 增加 `:core:designsystem` 叶子原语禁用 `BoxWithConstraints` / `SubcomposeLayout` 的自动化静态守卫。

## [Aries 2.02] - 2026-12-30

超星学习通原生位置签到协议对齐与内置官方签到页百度同源反地理编码修复更新（`versionName = "Aries 2.02"`, `versionCode = 6`）。

### Fixed
- **超星学习通原生位置签到「环境异常」修复**：将 `/pptSign/stuSignajax` 切换为 `POST` `application/x-www-form-urlencoded` 表单提交并补齐 `Origin`/`Referer` 请求头；位置签到改传含 `mockData` 的 `locationResult` 字段，同步补齐 `courseId`、`validate`、`vpProbability=-1` 及 `SecureVault` 持久化的零隐私匿名安装设备上下文与规范移动端 UA，修复原生定位签到频繁触发「签到环境异常」的问题；补充 `fail-need-qrcode` 与同设备重复签到的明确提示。
- **超星内置官方签到页定位地址与官方 App 对齐**：在 `SIGN_IN_LOCATION_BRIDGE_SHIM_JS` 桥接回调中直接复用官方页面已加载的百度地图 `BMap`/`BMapGL` `Geocoder` 对真实 BD-09 坐标执行同源反地理编码并补齐 `"中国"` 前缀（超时自动回退 Android 系统 `Geocoder`），消除与官方学习通客户端底部地址文案不一致的问题；同步补全 `CLIENT_USER_LOCATION` 载荷 `mockData`、WebView 规范 UA 后缀，并在点击页内刷新定位按钮时跳过旧缓存拉取最新系统定位。

## [Aries 2.01] - 2026-12-29

超星学习通位置签到协议与内置官方签到页修复、文档视觉预览扩充更新（`versionName = "Aries 2.01"`, `versionCode = 5`）。

### Fixed
- **超星学习通原生位置签到握手修复**：适配超星线上 `/pptSign/analysis` 返回的 JS 字符串拼接格式（`analysis2?...&code='+'<hex>'`），补齐 `resolveAnalysisUrl()` 自动修复 `preSign` 页面提取到的残缺 `aid=` 链接，彻底解决原生定位签到因 `/pptSign/analysis2` 未发送而触发「签到环境异常」的问题。
- **超星内置官方签到页地图空白修复**：对齐超星线上 `CXJSBridge.js` Android 生命周期，新增受限 `*.chaoxing.com` 域名的 `androidjsbridge` 原生接口，捕获 `jsbridge://NotificationReady` 并在 `DOMContentLoaded`/`onPageFinished` 精确触发一次 `jsBridge.setDevice('android')`（唤醒 `window._jsBridgeReady()`）；统一支持 `CLIENT_*LOCATION*` 真实系统定位回传（走 `jsBridge.trigger`）、`CLIENT_EXIT_*` 平滑退出与 `CLIENT_DEVICE_ID` 防挂起响应，并在保持全局禁明文策略不变的前提下对可信超星/地图子资源透明升级 `https://`。

### Docs
- **README 功能预览扩充与表述统一**：新增 8 张零隐私纯合成实机功能截图（总计 16 张，覆盖一卡通/电费、U 净洗烘、学习通待办速览、教务成绩/培养方案/空教室、运单时间轴与国产 ROM 权限自检），并将底层界面章节统一为「融合底层统一UI引擎」，同步在致谢区补齐 `feice11/mochi-compose` 仓库链接。

## [Aries 2] - 2026-12-29

纯 Mochi Compose 0.8.5 架构重构、AGSL 液态玻璃交互、Google Sans 排印与主页自定义化大版本更新（`versionName = "Aries 2"`, `versionCode = 4`）。

### Added
- **纯 Mochi Compose 0.8.5 六层设计系统与动态壁纸色调**：升级至 `mochi-compose:0.8.5`、`mochi-icons:0.8.5` 与零 Material 3 依赖的 `mochi-m3:0.8.5`，默认启用浅色带壁纸色调表面（`LocalMochiTonalSurfaces`）与独立分块列表（`LocalMochiSegmentedLists`）；经 `WallpaperManager` 色度优选动态取色生成 `SPEC_2025` 配色并支持实时热更新、AMOLED 纯黑模式与圆形揭示深浅色切换。
- **Google Sans 轻量可变字体排印（SIL OFL 1.1）**：内置按拉丁/数字/符号子集裁剪的 `google_sans.ttf`（`~114 KB`，保留 `wght`/`opsz` 可变轴与 `tnum` 等宽数字，中文自动回退系统字体），在「外观与性能 → 字体与排版」支持 `Google Sans / 跟随系统` 一键切换并同步加密换机备份与开源许可声明。
- **主页自定义化重塑与居中「每日一言」**：快捷操作扩展至覆盖五大校园服务全部二级标签及扫码/亮码直达的 **23 项**，支持 2–4 枚自适应焦点圆钮与长按直达定制；重构「自定义主页」为 `主页结构 | 快捷操作` 两段式抽屉（固定顶部智能建议与快捷区，支持 5 项校园摘要排序与显隐）；新增纯本地零联网居中「每日一言」并支持轻点弹簧切换。
- **全局三档动效引擎与原生液态玻璃交互**：引入 `TguMotionPolicy` 与 `TguMochiSecondaryTabHost`，统一主页底栏/二级全屏工作台居中悬浮液态玻璃胶囊、跨 Tag 方向感知物理弹簧切页、共享顶栏 `navId` 平滑变形、原生 `40dp` 胶囊筛选下拉/浮层、按行回收长列表（`TguMochiLazyColumn` / `TguMochiLazySheet`）及自研 Camera2 + `zxing-core` 扫码引擎。

### Changed
- **全应用视觉语言与导航层级收敛**：彻底移除 Google `material3`、`material-icons-extended`、`haze`、`glance-material3` 与 `zxing-android-embedded` 依赖；全应用一级 Tab、二级工作台与速览抽屉统一采用「无框读数舞台 + 标准分块列表 + 中性单色符号」三层表面规范，全局提示收敛至 `MochiToastHost`，波浪进度条全面迁移至 `M3WavyProgressBar`。
- **五大二级工作台切页体验统一**：一卡通、教务、U 净、学习通与快递五大二级全屏页全部迁离多页硬切 `HorizontalPager`，统一由 `TguMochiSecondaryTabHost` 承载以保留标签页滚动状态并消除跨页跳切与手势冲突。

### Fixed
- **液态玻璃自采样崩溃与 WebView Vulkan 隔离**：引入按需采样计数（`TguDemandBackdropBox`）与 `LocalTguOverlayBackdrop` 安全桥接，杜绝 `MochiSearchBar` 等内联控件自采样引发的 HWUI `RenderNode` 栈溢出；剥离快递/内嵌 WebView 路由的采样源，保障 Vulkan 合成零崩溃。
- **底抽屉冷启塌陷、标题重叠与退场动画修复**：通过单向锁存测量门控、零双倍留白标题避让兜底与全量常驻受控弹窗（消除 `if (...) visible = true` 硬卸载），彻底修复抽屉冷启白屏、首帧与顶栏重叠及关闭途中重开卡顿问题。
- **深色动态色、教务乱码与微件闪烁修复**：修复深色动态配色容器对比度自愈并消除冷启配色渐变闪；清洗教务 `/main/academicInfo` 返回的问号乱码 `gpaName` 并隔离未出分成绩；优化 `TodayScheduleWidget` 按课节时段指纹去重刷新，消除桌面微件闪屏。

## [Aries 1.02] - 2026-12-25

校园协议修复、学业数据去重与离线体验改善更新（`versionName = "Aries 1.02"`, `versionCode = 3`）。

### Fixed
- **U 净全校洗衣房雷达与关键词搜索**：恢复东苑坐标无关键词多页扫描与东苑锚点多页查询，联网搜索启用西/东苑双锚点并在细粒度连字符词返回空时自动放宽前缀合并去重，修复东苑部分洗衣房（如“工大-工大”运营主体下楼栋）无法检索的问题；本地筛选归一化空白与全半角连字符。
- **超星学习通课堂签到（原生 + 内置官方页）**：补全原生签到 `preSign → /pptSign/analysis → /pptSign/analysis2 → stuSignajax` 握手链路并识别「签到环境异常」一键引导至内置官方页；内置官方签到 WebView 改用 Document-Start 注入并桥接真实系统定位，修复官方签到页地图空白及点击签到无响应的问题。
- **教务成绩与培养方案重复记录/重复计分**：统一以 `executiveEducationPlanNumber` 规范化学期并优先 `kch_zj` 对齐分级子课号，补齐 `coursePropertyName` 与 `examtime`，隔离尚未录入成绩课程的默认 `0.0` 绩点（保留课程展示但不计入 GPA 分母、不标红），在解析层/连接器/ViewModel 合流层全链路去重并支持离线旧缓存自愈；修复培养方案 `zNodes` 的 `yxxf = 0.0` 截断真实最低修读学分（`zsxf` / `最低修读学分`）问题，显式过滤课程叶节点，移除误判 `pId = "0"` 子模块为根节点的逻辑，并统一方案页、首页小组件与学业速览抽屉的根模块学分汇总。

### Added
- **教务空教室自动离线缓存**：空教室实时查询及核心区预热成功后按 `(区域, 星期)` 自动持久化全天各节次快照（独立 DataStore 键，不拖慢冷启动），在教务登录态过期或实时拉取失败时自动按「当日同区 → 近 14 天同星期同区」回退并展示缓存时间提示卡与重新登录刷新入口。
- **U 净洗衣房速览冷启动优化**：持久化常用洗衣房设备槽位并在首帧合流阶段立即水合、抽屉常驻稳定卡片骨架，消除杀后台重启后速览抽屉控件延迟闪现的问题。

### Changed
- **U 净吹风机操作流程简化**：移除不可靠的吹风机 `/status` 占用状态探测与下单禁用门控，改为用户现场确认空闲后直接扫码选档下单。

## [Aries 1.01] - 2026-12-24

日常体验修复与协议适配更新（`versionName = "Aries 1.01"`, `versionCode = 2`）。

### Fixed
- **课表与超星学习通联动**：新增多信号模糊课程与考试匹配器（`TimetableCourseLinkIndex`），修复课程简称/括号命名差异导致作业与考试未能关联到课表的问题；修复括号规范化正则，并在课表日视图同时展示考试与待交作业角标。
- **U 净吹风机实时状态**：以 `/status` 作为实时占用状态权威来源（兼容他人使用时脱敏为 `orderId = 0` 的场景），并在指定子设备解析时同步校验状态；新增已扫描吹风机卡片一键刷新按钮。
- **U 净洗衣机下单与未支付订单体验**：升级客户端协议版本头（`2.4.21` / Weex `1.1.90`）并增加低版本报错 `payVersion=2` 自动重试，修复下单提示“版本过低”问题；支付宝未完成支付返回后保留待支付订单号，提供 5 分钟自动取消倒计时、手动取消订单及同单继续支付。
- **淘宝校园取件码静默同步**：对齐静默同步 WebView 与可见页策略，补齐脱敏控制台异常采集，并通过 Document-Start `jsonpIncPrefix` 隔离双版本 `lib-mtop` JSONP 计数器，修复 `mtopjsonp1 is not defined` 导致的同步超时。

### Changed
- **U 净统一全屏导航**：主页快捷扫码、小组件入口、手动输码与诊断统一跳转全屏「U 净校园生活」二级工作台并自动切换至对应服务标签页（洗烘/饮水/洗浴/吹风），彻底清理旧版 `UjingHubSheet` 底部弹窗残留。

### Docs & Engineering
- **README 视觉展示**：新增自适应浅/深色主横幅与 8 张零隐私纯合成实机展示截图（覆盖主页面、二级工作台与自定义壁纸液态玻璃效果）。
- **跨平台仓库规范**：新增 `.gitattributes` 统一跨平台 LF/CRLF 换行符行为并保持 `gradlew` 可执行权限。

## [Aries 1] - 2026-12-23

首个公开发布的开源正式版本（`versionName = "Aries 1"`, `versionCode = 1`, Apache License 2.0）。

### Added
- **今日工作台与 Material You 视觉体系**：可定制排序与样式的 Bento 2.0 卡片矩阵、实时下节课倒计时、三档性能渲染模式（`HIGH` / `BALANCED` / `LITE`）、Glance 桌面课表微件与离线壁纸预模糊。
- **教务系统（`:connector:jwxs`）**：新 URP 课表同步与离线本地微调、成绩与培养方案学分分析、分段隔离的考试中心（教务考试 / 学习通考试）及详情抽屉、东/西/北区空教室查询。
- **校园一卡通（`:connector:wxykt`）**：实时余额与过渡余额刷新、流水记录与原生 Canvas 消费统计图表、默认防截屏付款码与快捷磁贴、宿舍电费原生扣款、支付宝自动增量充值过桥及可选生物识别快捷支付。
- **U 净校园生活（`:connector:ujing`）**：洗衣机 / 饮水 / 淋浴 / 吹风机四合一、全校三主体设备雷达与楼栋筛选、二维码扫码直达、离线 BLE 蓝牙控制与运行倒计时提醒。
- **超星学习通（`:connector:chaoxing`）**：待办 DDL 面板、原生分页作业作答/暂存/重做与图文公式/多媒体附件预览、课堂签到（二维码/签到码/手势/真实系统定位手动签到）、课程章节树、天工大图书馆原生阅览室选座与防违约提醒。
- **快递聚合（`:connector:parcel`）**：淘宝校园 / 拼多多 / 京东校园三平台内嵌活码舞台与纯原生待取看板、可选端侧通知取件码识别、多承运商运单原生时间轴追踪。
- **隐私、换机与开源工程基础设施**：本机加密换机备份（`.tgu.enc`）、国产 ROM 权限与后台自检引导、按平台解耦的通知渠道、全量零 Mock 单元测试套件、Apache-2.0 许可与 GitHub Actions CI/Release 流水线。

[Aries 2.03]: https://github.com/PrismPan/ToGoUni/compare/aries-2.02...aries-2.03
[Aries 2.02]: https://github.com/PrismPan/ToGoUni/compare/aries-2.01...aries-2.02
[Aries 2.01]: https://github.com/PrismPan/ToGoUni/compare/aries-2...aries-2.01
[Aries 2]: https://github.com/PrismPan/ToGoUni/compare/aries-1.02...aries-2
[Aries 1.02]: https://github.com/PrismPan/ToGoUni/compare/aries-1.01...aries-1.02
[Aries 1.01]: https://github.com/PrismPan/ToGoUni/compare/aries-1...aries-1.01
[Aries 1]: https://github.com/PrismPan/ToGoUni/releases/tag/aries-1

# Changelog

All notable changes to **ToGoUni** will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/).

---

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

[Aries 1.02]: https://github.com/PrismPan/ToGoUni/compare/aries-1.01...aries-1.02
[Aries 1.01]: https://github.com/PrismPan/ToGoUni/compare/aries-1...aries-1.01
[Aries 1]: https://github.com/PrismPan/ToGoUni/releases/tag/aries-1

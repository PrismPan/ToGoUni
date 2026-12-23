# Changelog

All notable changes to **ToGoUni** will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/).

---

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

[Aries 1]: https://github.com/PrismPan/ToGoUni/releases/tag/aries-1

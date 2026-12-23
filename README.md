<div align="center">

# ToGoUni (TGU)

**天津工业大学一站式开源智慧校园 Android 客户端**

*An open-source, local-first Material You campus companion app for Tiangong University (Android 12+).*

[![License](https://img.shields.io/badge/License-Apache_2.0-blue.svg)](LICENSE)
[![Platform](https://img.shields.io/badge/Android-12%2B%20(API%2031%2B)-3DDC84?logo=android&logoColor=white)](https://developer.android.com/)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.3.20-7F52FF?logo=kotlin&logoColor=white)](https://kotlinlang.org/)
[![Release](https://img.shields.io/github/v/release/PrismPan/ToGoUni?label=Release)](https://github.com/PrismPan/ToGoUni/releases)
[![CI](https://github.com/PrismPan/ToGoUni/actions/workflows/ci.yml/badge.svg)](https://github.com/PrismPan/ToGoUni/actions/workflows/ci.yml)

</div>

---

## 项目简介

**ToGoUni** 是一款面向天津工业大学在校生打造的第三方开源智慧校园客户端，采用 **Jetpack Compose + Material 3 Expressive Bento + Material You 动态取色** 构建。

应用坚持 **纯本地直连、零自建后端** 架构：所有学号、会话凭据、校园卡设置与快递信息均仅加密存储于用户本机，由设备直连学校与对应官方服务接口。

> [!IMPORTANT]
> **非官方声明**：ToGoUni 为学生开源共建的第三方学习与生活辅助工具，与天津工业大学官方、超星学习通、U 净、淘宝校园、拼多多、京东等机构或平台**无任何官方隶属关系**。所有选座、签到、提交作业、缴费等主动操作均需用户本人确认触发。

---

## 核心功能

| 模块 | 主要能力 |
| :--- | :--- |
| **今日工作台 (`Today`)** | 可自定义排序与样式的 Bento 小组件（下节课倒计时、电费/余额、学习通 DDL、U 净洗衣倒计时、快递待取、快捷操作坞）、Glance 桌面课表微件、三档视觉性能降级（`HIGH` / `BALANCED` / `LITE`） |
| **教务系统 (`:connector:jwxs`)** | 新 URP 课表同步（支持离线查看与个人微调）、成绩与培养方案统计、考试时间轴（与学习通考试分区隔离）、东/西/北区空教室查询 |
| **校园一卡通 (`:connector:wxykt`)** | 实时余额与过渡余额查询、消费流水与原生 Canvas 消费统计图、付款码快捷磁贴（默认开启防截屏 `FLAG_SECURE`）、宿舍电费原生缴费与支付宝一键充值过桥、可选生物识别快捷支付 |
| **U 净校园生活 (`:connector:ujing`)** | 洗衣机 / 饮水 / 淋浴 / 吹风机四合一、全校三主体设备雷达与楼栋快筛、扫码直达、离线蓝牙（BLE）控制与运行倒计时提醒 |
| **学习通 (`:connector:chaoxing`)** | 待办/DDL 聚合、原生分页作业作答/暂存/附件预览、课堂签到（二维码/手势/签到码/真实定位手动签到）、课程章节树、天工大图书馆原生阅览室选座与防违约提醒 |
| **快递聚合 (`:connector:parcel`)** | 淘宝校园 / 拼多多 / 京东校园三平台活码舞台与取件码看板、本机通知端侧识别（可选）、多承运商运单原生时间轴追踪 |
| **隐私与换机就绪** | 本机加密换机备份（`.tgu.enc`，严格排除密码/Cookie/JWT/生物识别密钥）、国产 ROM 后台与权限自检引导、按平台解耦的通知渠道管理 |

---

## 模块架构

项目采用严格单向依赖的 9 模块架构，核心解析与统计逻辑位于纯 JVM 模块（零 Android 依赖）：

```mermaid
flowchart TB
  App[":app\nCompose UI / Delegates / Widgets / System"]
  DS[":core:designsystem\nTguTheme / Haze Glass / Native Canvas Charts"]
  C1[":connector:jwxs"]
  C2[":connector:wxykt"]
  C3[":connector:ujing"]
  C4[":connector:chaoxing"]
  C5[":connector:parcel"]
  Data[":core:data\nRoom SSOT / DataStore / Tink Vault / OkHttp"]
  Model[":core:model\nPure Kotlin JVM Models & Parsers"]

  App --> DS
  App --> C1 & C2 & C3 & C4 & C5
  App --> Data
  App --> Model
  C1 & C2 & C3 & C4 & C5 --> Data
  C1 & C2 & C3 & C4 & C5 --> Model
  Data --> Model
```

更多架构设计见 [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)。

---

## 隐私与安全底线

- **零第三方中转服务器**：应用不采集任何遥测、分析或个人账号数据，详见 [PRIVACY.md](PRIVACY.md)。
- **硬件级本地加密**：敏感会话与可选生物识别凭据使用 Google Tink（AES-256-GCM + Android Keystore）存储，并禁用 Android 云备份（`allowBackup="false"`）。
- **默认安全防护**：付款码/身份码页面默认启用 `FLAG_SECURE` 防截屏；全局默认禁止明文 HTTP，仅在 `network_security_config.xml` 中对纯 HTTP 的校内一卡通域名精准放行；所有内置协议诊断报告自动脱敏。
- **反滥用原则**：严禁且不内置任何定时抢座、并发刷接口、虚拟定位、自动代签或绕过人机验证功能。

---

## 系统要求与下载安装

- **最低系统版本**：Android 12（API 31）及以上（`targetSdk = 36`）
- **正式安装包**：请前往 [GitHub Releases](https://github.com/PrismPan/ToGoUni/releases) 下载对应版本的 `ToGoUni-<version>-release.apk` 及 `.sha256` 校验文件。

安装前建议核对 SHA-256 校验值：

```bash
sha256sum -c ToGoUni-aries-1-release.apk.sha256
```

---

## 从源码构建

### 环境要求

- **JDK 21**（推荐 Eclipse Temurin 21；字节码目标 JVM 17）
- **Android SDK**：`compileSdk = 37`（`platforms;android-37.0`），`minSdk = 31`

### 常用构建与验证命令

```bash
# 运行全部单元测试 + Debug 与 Release（R8 混淆与资源压缩）构建
./gradlew :core:model:test testDebugUnitTest :app:assembleDebug :app:assembleRelease --console=plain

# 若处于中国大陆网络环境，可按需启用阿里云镜像加速依赖解析
./gradlew :core:model:test testDebugUnitTest :app:assembleDebug -PuseCnMirror=true --console=plain
```

> Release 签名配置（环境变量 / `local.properties`）及详细构建说明请查阅 [docs/BUILDING.md](docs/BUILDING.md)。

---

## 参与贡献与问题反馈

- **功能建议与 Bug 反馈**：请使用仓库内置的 [Issue 模板](https://github.com/PrismPan/ToGoUni/issues/new/choose)，提交截图或日志前请务必确认已移除学号、密码、Cookie、手机号与取件码。
- **安全漏洞披露**：请勿公开提 Issue，请通过 [GitHub Private Vulnerability Reporting](https://github.com/PrismPan/ToGoUni/security/advisories/new) 私密报告，详见 [SECURITY.md](SECURITY.md)。
- **代码贡献**：请先阅读 [CONTRIBUTING.md](CONTRIBUTING.md) 与 [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md)。

---

## 开源协议与致谢

本项目基于 **[Apache License 2.0](LICENSE)** 开源，第三方依赖及闭源组件边界说明见 [NOTICE](NOTICE)。

感谢以下优秀开源项目与社区思路的启发与支持：
- Android Jetpack / Kotlin / OkHttp / Google Tink / Haze / ZXing / Jsoup
- [Alansmaolt/SchedR](https://github.com/Alansmaolt/SchedR)、[baijuqi/ujing-mini](https://github.com/baijuqi/ujing-mini) 与 [xianhe51920/handycode](https://github.com/xianhe51920/handycode) 生态隔离容器思路

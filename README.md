<div align="center">

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/assets/banner-dark.svg">
  <source media="(prefers-color-scheme: light)" srcset="docs/assets/banner-light.svg">
  <img alt="ToGoUni Aries 2.03 — 天津工业大学一站式开源智慧校园客户端" src="docs/assets/banner-light.svg" width="100%">
</picture>

<br/>

**✨ 让天工大的每一天，更轻盈、更顺手、更安心 ✨**

*An open-source, local-first Material You campus companion for Tiangong University (Android 12+).*

<p>
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-Apache_2.0-2563EB?style=for-the-badge&logo=apache&logoColor=white" alt="License: Apache-2.0"></a>
  <a href="https://developer.android.com/"><img src="https://img.shields.io/badge/Android-12%2B_(API_31%2B)-3DDC84?style=for-the-badge&logo=android&logoColor=white" alt="Android 12+"></a>
  <a href="https://kotlinlang.org/"><img src="https://img.shields.io/badge/Kotlin-2.3-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white" alt="Kotlin"></a>
  <a href="https://github.com/PrismPan/ToGoUni/releases"><img src="https://img.shields.io/github/v/release/PrismPan/ToGoUni?style=for-the-badge&label=Release&color=FF7F5C" alt="Latest Release"></a>
  <a href="https://github.com/PrismPan/ToGoUni/actions/workflows/ci.yml"><img src="https://img.shields.io/github/actions/workflow/status/PrismPan/ToGoUni/ci.yml?style=for-the-badge&label=Android%20CI" alt="Android CI"></a>
</p>

<p>
  <a href="#-界面预览">📱 界面预览</a> ·
  <a href="#-功能全景">✨ 功能全景</a> ·
  <a href="#-隐私与安全底线">🛡️ 隐私安全</a> ·
  <a href="#-模块架构">🏗️ 架构设计</a> ·
  <a href="#-下载安装与源码构建">🚀 下载构建</a> ·
  <a href="#-参与贡献与致谢">🤝 参与贡献</a>
</p>

</div>

---

## 👋 关于 ToGoUni

**ToGoUni (TGU)** 是一款面向**天津工业大学**在校生打造的开源智慧校园 Android 客户端。它把日常最常用的 **教务课表、校园一卡通与宿舍电费、U 净洗烘饮水、超星学习通与图书馆选座、三平台快递取件** 优雅地整合进一套基于 **融合底层统一 UI 引擎**（液态玻璃交互 + 物理弹簧动效 + 壁纸动态取色 + AMOLED 纯黑模式）的轻量界面里。

我们始终坚持 **「纯本地直连 · 零自建后端」** 理念：你的学号、会话凭据、支付设置与快递数据全部加密保存在手机本地，直连学校与对应官方服务，没有任何第三方中转服务器。

> [!IMPORTANT]
> **非官方免责声明**：ToGoUni 为学生开源共建的第三方学习与生活辅助工具，与天津工业大学官方、超星学习通、U 净、淘宝校园、拼多多、京东等机构或平台**无任何官方隶属关系**。选座、签到、交作业、缴费等主动操作均需由你本人确认触发。

---

## 📱 界面预览

> 展示截图均来自 `Aries 2.01` 真实渲染，采用 100% 纯合成演示数据（零真实个人信息）。

### 🧭 核心主页与深浅色体验
<table>
  <tr>
    <td align="center" width="25%">
      <img src="docs/assets/screenshots/today-light.png" alt="今日工作台（浅色模式）" width="100%"/>
      <br/><sub><b>☀️ 今日工作台（浅色）</b><br/>无框焦点舞台 · 快捷簇 · 每日一言</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/assets/screenshots/today-dark.png" alt="今日工作台（深色模式）" width="100%"/>
      <br/><sub><b>🌙 今日工作台（深色）</b><br/>动态深色自愈 · Google Sans 排印</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/assets/screenshots/timetable-dark.png" alt="全周网格课表（深色模式）" width="100%"/>
      <br/><sub><b>📅 全周网格课表</b><br/>莫奈派生色块 · 离线秒开</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/assets/screenshots/hub-light.png" alt="校园服务矩阵（浅色模式）" width="100%"/>
      <br/><sub><b>🧭 五大校园服务矩阵</b><br/>悬浮液态玻璃底栏 · 分块列表</sub>
    </td>
  </tr>
</table>

### ✨ 主页定制与生活服务速览
<table>
  <tr>
    <td align="center" width="25%">
      <img src="docs/assets/screenshots/home-customize.png" alt="主页自定义液态玻璃抽屉" width="100%"/>
      <br/><sub><b>🧩 主页自定义抽屉</b><br/>液态玻璃 · 主页结构与快捷操作</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/assets/screenshots/peek-wallet.png" alt="一卡通与宿舍电费速览抽屉" width="100%"/>
      <br/><sub><b>💳 一卡通与电费速览</b><br/>实时余额 · 剩余电量 · 近期消费</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/assets/screenshots/peek-laundry.png" alt="U 净洗衣房速览抽屉" width="100%"/>
      <br/><sub><b>🫧 U 净洗烘状态速览</b><br/>常用楼栋空闲机型 · 运行倒计时</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/assets/screenshots/peek-chaoxing.png" alt="超星学习通待办速览抽屉" width="100%"/>
      <br/><sub><b>📝 学习通待办 DDL 速览</b><br/>课程作业聚合 · 截止倒计时提醒</sub>
    </td>
  </tr>
</table>

### 🎓 教务学业全景工作台
<table>
  <tr>
    <td align="center" width="25%">
      <img src="docs/assets/screenshots/jwxs-secondary.png" alt="教务概览与考试中心" width="100%"/>
      <br/><sub><b>🎓 教务概览与考试中心</b><br/>学期进度 · 分段隔离考试日程</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/assets/screenshots/jwxs-grades.png" alt="教务成绩单与 GPA 汇总" width="100%"/>
      <br/><sub><b>📈 成绩单与 GPA 统计</b><br/>学期筛选 · 绩点明细 · 未出分隔离</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/assets/screenshots/jwxs-plan.png" alt="培养方案学分进度" width="100%"/>
      <br/><sub><b>🎯 培养方案学分进度</b><br/>总学分达成 · 一级根模块汇总</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/assets/screenshots/jwxs-freeroom.png" alt="东/西/北区空教室查询" width="100%"/>
      <br/><sub><b>🏫 东/西/北区空教室</b><br/>节次筛选 · 座位容量 · 离线缓存</sub>
    </td>
  </tr>
</table>

### 📦 快递聚合、个性外观与隐私自检
<table>
  <tr>
    <td align="center" width="25%">
      <img src="docs/assets/screenshots/parcel-secondary.png" alt="快递聚合待取看板" width="100%"/>
      <br/><sub><b>📦 快递登机牌待取看板</b><br/>三平台聚合 · 东/西苑快筛</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/assets/screenshots/parcel-waybill.png" alt="多承运商运单原生时间轴" width="100%"/>
      <br/><sub><b>🚚 运单物流原生追踪</b><br/>多承运商时间轴 · 到站状态联动</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/assets/screenshots/settings-wallpaper.png" alt="外观性能与隐私安全中心" width="100%"/>
      <br/><sub><b>🎨 外观性能与隐私中心</b><br/>壁纸色调 · Google Sans · 加密备份</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/assets/screenshots/settings-permissions.png" alt="国产 ROM 权限与后台自检引导" width="100%"/>
      <br/><sub><b>🛡️ 权限与后台保活自检</b><br/>通知 / 闹钟 / 电池白名单一键直达</sub>
    </td>
  </tr>
</table>

---

## 🎨 融合底层统一UI引擎

ToGoUni 底层构建了一套融合 **[Mochi Compose](https://github.com/feice11/mochi-compose)** 与自研六层设计系统（`:core:designsystem`）的纯原生统一 UI 与物理弹簧交互引擎，完全移除 Google `material3`、`haze`、`material-icons-extended`、`glance-material3` 与 `zxing-android-embedded` 等重型 UI 依赖：

- 🧊 **原生液态玻璃、壁纸动态色调与独立分块列表**：通过 `WallpaperManager` 色度优选动态提取壁纸主色生成 `SPEC_2025` 配色，默认启用浅色带壁纸色调表面与独立分块卡片列表，支持 **AMOLED 纯黑模式**、圆形揭示主题切换、按需采样的 AGSL 液态玻璃弹出层、共享顶栏平滑变形，以及全应用统一的顶栏柔化虚化过渡。
- 🔤 **Google Sans 轻量可变字体排印（SIL OFL 1.1）**：内置按拉丁/数字/符号子集裁剪的 `google_sans.ttf`（仅 `~114 KB`，保留 `wght`/`opsz` 可变轴与 `tnum` 等宽数字，中文自动回退系统字体），在「外观与性能」支持 `Google Sans / 跟随系统` 自由切换。
- 🌀 **统一跨标签弹簧切页与自研扫码引擎**：五大校园二级工作台统一采用方向感知物理弹簧切页与居中悬浮胶囊底栏；内置零三方视图依赖的 **Camera2 + ZXing-Core** 扫码引擎，支持 U 净设备码、课堂签到码、图书馆座位签到码与快递运单条形码极速识别。
- ⚡ **三档渲染性能模式与零重组懒加载**：一键切换 `精致全特效 (HIGH)` / `均衡流畅 (BALANCED)` / `极速省电 (LITE)`，自动联动玻璃折射质量、动效与减弱动态效果；高频长列表与选择抽屉按行回收，弹窗宿主同级隔离零重组，兼顾旗舰颜值与轻量化续航。

---

## ✨ 功能全景

| 模块 | 亮点能力 |
| :--- | :--- |
| ☀️ **今日工作台 (`Today`)** | 无框动态焦点舞台（实时下节课倒计时）、2–4 枚可定制快捷操作圆钮（23 项覆盖五大服务全标签与扫码/亮码直达）、动态「此刻待办」、纯本地居中「每日一言」、两段式「自定义主页」与 **Glance 桌面课表微件** |
| 📚 **教务系统 (`:connector:jwxs`)** | 新 URP 课表同步与离线本地微调、成绩与培养方案学分统计、**分段隔离的考试中心**（教务官方考试 / 学习通考试独立提醒）、东/西/北区空教室实时查询 |
| 💳 **校园一卡通 (`:connector:wxykt`)** | 实时余额与过渡余额秒刷新、消费流水与零依赖原生 Canvas 统计图表、默认防截屏付款码与系统快捷磁贴、**宿舍电费原生缴费**、支付宝一键充值增量过桥、可选指纹/面容快捷支付 |
| 🫧 **U 净校园生活 (`:connector:ujing`)** | **洗烘 / 饮水 / 洗浴 / 吹风** 四合一，自动合并天工大全校三运营主体雷达与楼栋快筛、扫码直达、离线 BLE 蓝牙控制与运行完成倒计时提醒 |
| 🎓 **超星学习通 (`:connector:chaoxing`)** | 待办 DDL 聚合看板、**原生分页作业引擎**（作答 / 云端暂存 / 重做 / 公式图与视频 PDF 预览）、课堂签到（二维码/手势/签到码/真实定位手动签到）、课程章节树、**天工大图书馆原生选座**与防违约提醒 |
| 📦 **快递聚合 (`:connector:parcel`)** | **淘宝校园 / 拼多多 / 京东校园** 三平台内嵌活码舞台与待取码看板、可选端侧通知自动识别取件码、多承运商运单原生时间轴追踪 |
| 🎨 **视觉与体验细节** | 完整支持壁纸色度动态取色（`SPEC_2025`）、AMOLED 纯黑模式、**Google Sans（OFL 1.1）** 可选排印、融合底层统一 UI 液态玻璃与跨标签物理弹簧引擎、**三档渲染性能模式**（`HIGH` / `BALANCED` / `LITE`）、Android 16 实时进展通知（Live Updates）、国产 ROM 后台权限自检引导 |

---

## 🛡️ 隐私与安全底线

- 🔒 **零后端 · 纯本地直连**：不架设任何开发者服务器，不收集遥测、埋点或个人数据，详见 [PRIVACY.md](PRIVACY.md)。
- 🔐 **硬件级加密存储**：登录态与可选生物识别凭据使用 **Google Tink（AES-256-GCM + Android Keystore）** 加密保存，并关闭系统云备份（`allowBackup="false"`）。
- 🙈 **默认隐私防护**：付款码与身份码默认启用 `FLAG_SECURE` 防截屏；全局默认禁止明文 HTTP（仅精准放行纯 HTTP 的校内一卡通域名）；所有内置诊断报告自动脱敏。
- 💾 **安全的加密换机备份**：`.tgu.enc` 加密备份仅迁移外观布局、提醒偏好、课表微调与快递记录，**严格排除**账号密码、Cookie、JWT、准考证号与生物识别密钥。
- ⚖️ **严格反滥用原则**：绝不内置且不接受任何定时抢座、并发刷接口、虚拟定位、自动代签或绕过人机校验（CAPTCHA）的功能。

---

## 🏗️ 模块架构

项目采用严格单向依赖的 **9 模块分层架构**，零重型 DI/Mock 框架，核心解析器与统计逻辑全部位于纯 Kotlin JVM 模块：

```mermaid
flowchart TB
  App[":app\nCompose UI · Delegates · Widgets · System"]
  DS[":core:designsystem\nTguMochiRoot · Mochi Motion · Lucide Icons · Charts"]
  C1[":connector:jwxs\n教务"]
  C2[":connector:wxykt\n一卡通"]
  C3[":connector:ujing\nU 净"]
  C4[":connector:chaoxing\n学习通"]
  C5[":connector:parcel\n快递"]
  Data[":core:data\nRoom SSOT · DataStore · Tink Vault · OkHttp"]
  Model[":core:model\nPure Kotlin JVM Models & Parsers"]

  App --> DS
  App --> C1 & C2 & C3 & C4 & C5
  App --> Data
  App --> Model
  C1 & C2 & C3 & C4 & C5 --> Data
  C1 & C2 & C3 & C4 & C5 --> Model
  Data --> Model
```

深入阅读模块边界与冷启动优化设计：[docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)。

---

## 🚀 下载安装与源码构建

### 📲 下载正式版 APK

- **系统要求**：Android 12（API 31）及以上（`targetSdk = 36`）
- **下载地址**：前往 [**GitHub Releases**](https://github.com/PrismPan/ToGoUni/releases) 下载最新正式签名包（如 `ToGoUni-aries-2.03-release.apk`）及 `.sha256` 校验文件。

```bash
# 安装前核对安装包 SHA-256 完整性
sha256sum -c ToGoUni-aries-2.03-release.apk.sha256
```

<details>
<summary>🛠️ <b>展开查看：从源码自行编译与国内镜像加速命令</b></summary>

#### 环境要求
- **JDK 21**（推荐 Eclipse Temurin 21；字节码目标 JVM 17）
- **Android SDK**：`compileSdk = 37`（`platforms;android-37.0`），`minSdk = 31`

#### 常用构建与全量验证命令
```bash
# 运行全部单元测试 + Debug / Release (R8) 构建 + Android Lint
./gradlew :core:model:test testDebugUnitTest :app:assembleDebug :app:assembleRelease :app:lintDebug --console=plain

# 若处于中国大陆网络环境，可按需开启阿里云镜像加速
./gradlew :core:model:test testDebugUnitTest :app:assembleDebug -PuseCnMirror=true --console=plain
```

正式 `.jks` 签名配置与 CI 环境变量说明详见 [docs/BUILDING.md](docs/BUILDING.md)。

</details>

---

## 🤝 参与贡献与致谢

- 🐛 **反馈 Bug / 接口变动 / 功能建议**：欢迎使用 [Issue 模板](https://github.com/PrismPan/ToGoUni/issues/new/choose)（提交截图或诊断摘要前请务必确认不含个人学号、密码、Cookie、手机号与取件码）。
- 🚨 **安全漏洞私密披露**：请勿公开提 Issue，请通过 [**GitHub Private Vulnerability Reporting**](https://github.com/PrismPan/ToGoUni/security/advisories/new) 报告，详见 [SECURITY.md](SECURITY.md)。
- 💡 **提交 Pull Request**：欢迎先阅读 [CONTRIBUTING.md](CONTRIBUTING.md) 与 [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md)。

### 💛 开源协议与特别鸣谢

本项目基于 **[Apache License 2.0](LICENSE)** 协议开源，完整第三方依赖与闭源支付组件边界声明见 [NOTICE](NOTICE)。

特别感谢以下优秀开源项目与社区思路的启发与滋养：
- Android Jetpack · Kotlin · [**Mochi Compose**](https://github.com/feice11/mochi-compose) · OkHttp · Google Tink · ZXing Core · Jsoup
- [**feice11/mochi-compose**](https://github.com/feice11/mochi-compose) · [**Alansmaolt/SchedR**](https://github.com/Alansmaolt/SchedR) · [**baijuqi/ujing-mini**](https://github.com/baijuqi/ujing-mini) · [**xianhe51920/handycode**](https://github.com/xianhe51920/handycode)

---

<div align="center">
  <sub>如果 ToGoUni 让你的天工大校园生活更顺手了一点，欢迎点一颗 ⭐ Star 支持开源共建！</sub>
</div>

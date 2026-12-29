# Security Policy

## Supported Versions

| Version | Supported |
| :--- | :--- |
| `Aries 1.x` (latest public release) | :white_check_mark: |
| Pre-open-source internal snapshots | :x: |

---

## Reporting a Vulnerability

**请勿通过公开 GitHub Issue、Discussion 或 Pull Request 报告安全漏洞。**

如果您发现任何安全隐患（包括但不限于本地凭据加密缺陷、WebView 越权或脚本注入风险、敏感信息泄露、权限滥用或依赖供应链漏洞），请统一通过 **GitHub Private Vulnerability Reporting** 私密提交：

- **提交入口**：<https://github.com/PrismPan/ToGoUni/security/advisories/new>

为便于快速定位与修复，请在报告中尽量提供：
1. 漏洞类型与影响范围（对应模块/页面/Android 版本）；
2. 最小可复现步骤或概念验证（**请先脱敏移除个人学号、密码、Token、Cookie、手机号与运单号**）；
3. 潜在安全影响评估与建议修复思路（如有）。

维护者将在收到私密报告后尽快确认、评估并协同发布修复版本。在修复发布前，请协助遵循负责任披露原则，避免公开漏洞利用细节。

---

## Security & Compliance Boundaries

- ToGoUni 为纯本地直连客户端，**不持有任何用户账号数据库或云端中转服务**。
- 有关学校官方系统（教务、一卡通等）或第三方平台（学习通、U 净、电商平台）自身服务端的安全问题，请直接向对应官方安全应急响应中心报告。
- 本项目拒绝任何涉及绕过人机校验（CAPTCHA）、伪造定位、自动抢座、高频刷接口或未授权抓取他人数据的改动与 PR。

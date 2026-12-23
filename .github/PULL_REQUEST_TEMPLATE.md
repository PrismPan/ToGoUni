## 变更摘要

<!-- 请简明说明本次 PR 解决的问题、改动动机与核心变更点 -->

## 关联 Issue

- Closes #

## 变更类型

- [ ] `feat` 新功能
- [ ] `fix` 缺陷修复
- [ ] `perf` 性能优化
- [ ] `refactor` 重构（不改变外部行为）
- [ ] `test` 单元测试补充/修复
- [ ] `docs` / `chore` / `ci` 文档或工程维护

## 自检清单

- [ ] 严格遵守单向模块依赖（`:core:model` → `:core:data` → `:connector:*` → `:core:designsystem` → `:app`），未引入非必要重型依赖
- [ ] 无真实学号、密码、Cookie、JWT、手机号、取件码、运单号、密钥或抓包文件进入代码与测试夹具
- [ ] 若改动 UI，已在浅色与深色模式（含动态取色）下核对可读性与对比度
- [ ] 若改动协议解析或同步逻辑，已补充对应零 Mock 单元测试
- [ ] 已本地运行并通过：
  `./gradlew :core:model:test testDebugUnitTest :app:assembleDebug :app:assembleRelease --console=plain`

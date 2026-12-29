# Building & Signing ToGoUni

本文档说明如何在本地编译、测试及为正式 Release 包签名。

---

## 1. 环境准备

- **JDK**：JDK 21（推荐 Eclipse Temurin 21；模块编译目标为 JVM 17）
- **Android SDK**：
  - `compileSdk = 37`（`platforms;android-37.0`）
  - `minSdk = 31`（Android 12+）
  - `targetSdk = 36`
  - 对应 `build-tools`（如 `36.0.0`）
- **Gradle Wrapper**：仓库内置 Gradle `9.3.1`（已配置 `distributionSha256Sum` 完整性校验）

---

## 2. 本地编译与测试

### 使用默认官方源（推荐 / CI 标准）

```bash
# 运行全部单元测试 + Debug / Release (R8) 构建 + Android Lint（0 Error 门禁）
./gradlew :core:model:test testDebugUnitTest :app:assembleDebug :app:assembleRelease :app:lintDebug :core:designsystem:lintDebug --console=plain
```

> 若修改 `:core:model` 公开类型或签名导致 KSP 增量快照错配，请在命令前增加 `:core:data:clean`。

### 使用可选国内镜像加速

若在中国大陆网络环境拉取 Google / Maven Central 较慢，可传入 `-PuseCnMirror=true`（或设置环境变量 `TGU_USE_CN_MIRROR=true`）临时启用阿里云 Maven 镜像：

```bash
./gradlew :core:model:test testDebugUnitTest :app:assembleDebug :app:lintDebug -PuseCnMirror=true --console=plain
```

> Windows PowerShell 请将 `./gradlew` 替换为 `.\gradlew.bat`。

### UI 与液态玻璃渲染回归测试（可选）

涉及 Mochi AGSL 液态玻璃、抽屉弹窗布局或导航转场的改动，建议在 API 37 模拟器配合宿主硬件 GPU（`-gpu host`，避免软件渲染器卡死）运行 `JwxsFreeClassroomRenderTest`：

```bash
./gradlew :app:assembleDebug :app:assembleDebugAndroidTest --console=plain
adb install -r -t app/build/outputs/apk/debug/app-debug.apk
adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w -r \
  -e class com.togouni.app.timetable.JwxsFreeClassroomRenderTest \
  com.togouni.app.test/androidx.test.runner.AndroidJUnitRunner
adb logcat -d -b crash
```

---

## 3. Release 正式签名配置

`app/build.gradle.kts` 通过环境变量或本地 `local.properties`（已加入 `.gitignore`，严禁入库）按需读取签名信息：

| 参数键 | 说明 |
| :--- | :--- |
| `TGU_RELEASE_STORE_FILE` | `.jks` / `.keystore` 密钥库路径（支持相对项目根目录路径或绝对路径） |
| `TGU_RELEASE_STORE_PASSWORD` | 密钥库密码 |
| `TGU_RELEASE_KEY_ALIAS` | 签名密钥别名 |
| `TGU_RELEASE_KEY_PASSWORD` | 签名密钥密码 |

### 方式 A：通过环境变量（推荐用于 CI / 发版脚本）

```bash
export TGU_RELEASE_STORE_FILE="/path/to/togouni-release.jks"
export TGU_RELEASE_STORE_PASSWORD="***"
export TGU_RELEASE_KEY_ALIAS="togouni"
export TGU_RELEASE_KEY_PASSWORD="***"

./gradlew :app:assembleRelease --console=plain
```

### 方式 B：通过本地 `local.properties`

在仓库根目录 `local.properties` 中追加：

```properties
TGU_RELEASE_STORE_FILE=C:/secure/togouni-release.jks
TGU_RELEASE_STORE_PASSWORD=***
TGU_RELEASE_KEY_ALIAS=togouni
TGU_RELEASE_KEY_PASSWORD=***
```

> 未提供上述 4 项配置时，`:app:assembleRelease` 仍可正常编译 R8 混淆与资源压缩后的未签名 APK（`app-release-unsigned.apk`），便于 CI 验证 Release 构建链路。

---

## 4. 生成正式签名密钥库（首次发布）

```bash
keytool -genkeypair -v \
  -keystore togouni-release.jks \
  -keyalg RSA \
  -keysize 4096 \
  -validity 10000 \
  -alias togouni
```

生成后请立即离线多份备份 `.jks` 文件与密码；**请勿**使用 `debug.keystore` 发布公开 Release。

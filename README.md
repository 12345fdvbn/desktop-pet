# 桌宠 App (PetApp)

一个极简安卓桌宠 App：选一张精灵图（sprite sheet），指定行列数，App 自动把整图按 `行 × 列` 均分成帧并循环播放成动画。

设计思想借鉴自 `hatch-pet` 技能：**一张规则网格图 → 等分切帧 → 循环播放**。区别是切帧在手机端实时完成，你只需给一张图。

## 功能

- 从相册选择任意精灵图
- 配置行数（默认 2）、列数、帧率（fps）
- 实时切帧并循环播放，帧居中等比缩放，保留透明背景
- 播放 / 停止切换

## 帧排布约定

- 整图会被均分为 `行 × 列` 个等大格子
- 帧顺序：**从左到右、从上到下**
- 例如两排 6 列 = 12 帧，先播放第一排 6 帧，再第二排 6 帧

## 项目结构

```
petapp/
├── settings.gradle
├── build.gradle
├── gradle.properties
├── gradle/wrapper/gradle-wrapper.properties
├── .github/workflows/build-apk.yml    # 云端自动出 APK
└── app/
    ├── build.gradle
    └── src/main/
        ├── AndroidManifest.xml
        ├── java/com/example/petapp/
        │   ├── MainActivity.kt         # 选图 + 参数 + 播放
        │   ├── SpriteSlicer.kt         # 核心：按行列均分切帧
        │   └── PetView.kt              # 自定义 View：循环播放帧
        └── res/                        # 布局、字符串、主题、图标
```

## 如何编译出 APK

### 方式一：云端自动编译（推荐，本地零环境）

1. 把 `petapp/` 目录作为一个仓库推送到 GitHub。
2. GitHub Actions 会自动运行 `.github/workflows/build-apk.yml`。
3. 在该次运行的 **Artifacts** 中下载 `petapp-debug-apk`，解压得到 `app-debug.apk`。
4. 传到手机安装（需允许"未知来源"安装）。

> 也可在仓库 Actions 页面手动触发（workflow_dispatch）。

### 方式二：本地编译

需要先安装 JDK 17 + Android SDK。然后在 `petapp/` 目录执行：

```bash
# 首次需要生成 Gradle Wrapper（若缺少 gradle-wrapper.jar）
gradle wrapper --gradle-version 8.6

# 编译 debug APK
./gradlew assembleDebug        # Windows: gradlew.bat assembleDebug
```

产物路径：`app/build/outputs/apk/debug/app-debug.apk`

### 方式三：Android Studio

用 Android Studio 直接 `Open` 这个 `petapp/` 目录，等待 Gradle 同步后点击 **Run** 或 `Build > Build APK(s)`。

## 说明

- `minSdk 24`（Android 7.0+），`targetSdk 34`。
- 这是 debug 包，未做签名优化；如需上架或长期使用，请配置 release 签名。
- 若要做成"悬浮在桌面上的真桌宠"（悬浮窗），可在此基础上加 `SYSTEM_ALERT_WINDOW` 权限与前台服务，需要额外授权。

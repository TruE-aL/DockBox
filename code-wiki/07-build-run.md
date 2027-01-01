# 07 · 构建、运行与测试

## 7.1 环境要求

| 项 | 版本 / 说明 |
|---|---|
| JDK | 21（`compileOptions` 与 `jvmTarget` 均为 21） |
| Gradle | Wrapper `9.8.2`（`gradle/wrapper/gradle-wrapper.properties`） |
| Android Gradle Plugin | `9.4.1` |
| Kotlin | `2.4.21` |
| Android SDK | `compileSdk = 37`、`targetSdk = 37`、`minSdk = 24` |
| Build-Tools | CI 固定安装 `36.0.0` 与 `37.0.0`；ARM 本地构建需 **aarch64 版 aapt2**（通常来自 35.0.0 / 36.0.0） |
| Python | 3.11（Chaquopy 构建期生成 Python 资源、打包 pyc 需要；必须与原版 pyc magic 匹配） |
| Chaquopy | 17.1.0（仅 `:runtime-python` 应用） |

版本管理集中在 `gradle/libs.versions.toml`；根 `build.gradle.kts` 只声明插件 `apply false`。

## 7.2 构建命令

### 7.2.1 CI / 常规环境（x86-64 或完整 SDK 环境）

```bash
# CI build.yml 实际执行的任务
./gradlew :sasa-kernel:testDebugUnitTest \
          :plugin-comic:testDebugUnitTest \
          :plugin-novel:testDebugUnitTest \
          :app:assembleDebug \
          :runtime-python:assembleDebug \
          :plugin-comic:packageSasap \
          :plugin-novel:packageSasap \
          --no-daemon --stacktrace
```

补充命令：

```bash
# 小说插件包（CI 已产出，可单独打包）
./gradlew :plugin-novel:packageSasap

# 测试 HOST 的 .sasap 包
./gradlew :plugin-test-host:packageSasap

# 发布内核 AAR（需 GITHUB_ACTOR/GITHUB_TOKEN 等凭据）
./gradlew :sasa-kernel:publish -PsasaVersion=0.1.0 --stacktrace

# Python 桥接层本机验证（需要 Python 3.11 与依赖）
python3.11 runtime-python/src/test/python/test_bridge_runtime.py
# 或通过 Gradle Exec 任务（可用 PYTHON311 指定解释器）
./gradlew :runtime-python:testPythonBridge
```

### 7.2.2 产物清单

| 任务 | 产物路径 | 说明 |
|---|---|---|
| `:app:assembleDebug` | `app/build/outputs/apk/debug/dockbox_debug.apk` | 主程序（输出名由 `androidComponents.onVariants` 固定为 `dockbox_<buildType>.apk`） |
| `:app:assembleRelease` | `app/build/outputs/apk/release/dockbox_release.apk` | 开启 minify + shrinkResources，需要 `dockbox` 签名配置 |
| `:runtime-python:assembleDebug` | `runtime-python/build/outputs/apk/debug/dockbox_python_runtime_debug.apk` | 独立 Python 运行时 APK（arm64-v8a，需与主 APK 同签名） |
| `:plugin-comic:packageSasap` | `plugin-comic/build/outputs/sasap/plugin-comic.sasap` | 漫画主插件包（zip 内 `plugin.json` + `plugin.apk`），应用内导入 |
| `:plugin-novel:packageSasap` | `plugin-novel/build/outputs/sasap/plugin-novel.sasap` | 小说主插件包（完整 Legado 引擎 + Rhino/JsonPath 等专属依赖 + 内置阅读器），应用内导入 |
| `:plugin-test-host:packageSasap` | `plugin-test-host/build/outputs/sasap/plugin-test-host.sasap` | 测试主插件包（同样也会预置进主 APK assets） |
| `:plugin-test-filter:assembleDebug` | `plugin-test-filter/build/outputs/apk/debug/*.apk` | 由主 App 构建期 `copyTestPluginAssets` 自动复制并改名为 `plugin.apk` |

CI 会把产物重命名并放到 `out/`：

```text
out/dockbox_<YYYYMMDD>_<sha>_debug.apk
out/dockbox_python_runtime_<YYYYMMDD>_<sha>_debug.apk
out/plugin-comic_<YYYYMMDD>_<sha>.sasap
out/plugin-novel_<YYYYMMDD>_<sha>.sasap
```

### 7.2.3 签名配置

所有需要签名的模块（`app`、`runtime-python`）在 `signingConfigs` 中读取环境变量：

| 环境变量 | 含义 |
|---|---|
| `DOCKBOX_KEYSTORE_FILE` | keystore 文件路径（CI 中由 `DOCKBOX_KEYSTORE_BASE64` 解码到 `$RUNNER_TEMP/dockbox.jks` 后写入 `GITHUB_ENV`） |
| `DOCKBOX_KEYSTORE_PASSWORD` | keystore 密码 |
| `DOCKBOX_KEY_ALIAS` | key 别名 |
| `DOCKBOX_KEY_PASSWORD` | key 密码 |

- `DOCKBOX_KEYSTORE_FILE` 未配置或文件不存在时，不创建 `dockbox` signingConfig；debug 构建退回 Android 默认 debug 签名。
- release 构建未配置 `dockbox` 签名时 `signingConfig` 为 null（未签名）。
- **主 APK 与运行时 APK 必须使用同一签名**，否则签名权限 `com.sasa.box.permission.PYTHON_RUNTIME` 校验失败、Binder 绑定被拒。
- 仓库不包含 keystore / `.key/` / `RELEASE_*` 材料；`.key/`、`*.jks`、`*.keystore`、`*.p12` 已在 `.gitignore`。

## 7.3 安装与首次使用

1. 安装主程序 `dockbox_<date>_<sha>_debug.apk`。
2. 需要影视 Python 源时，再安装同一次构建的 `dockbox_python_runtime_<date>_<sha>_debug.apk`（同签名）。
3. 需要漫画模块时，在 App 侧边栏「插件」页点击「导入 .sasap / .zip 插件包」，选择 `plugin-comic_<date>_<sha>.sasap`。
   - 导入成功后侧边栏即时出现「漫画」入口。
   - 预置的 `addon.video.testfilter` 若因缺少 `host.comic` 在启动时警告，会在导入 `host.comic` 后由 `retryPendingPlugins` 自动补装。
4. 影视（`host.video`）为内置主插件，安装主 APK 后直接出现在侧边栏；小说（`host.novel`）与漫画（`host.comic`）一样需要导入 `.sasap`：
   - 在「插件」页导入 `plugin-novel_<date>_<sha>.sasap`，侧边栏出现「小说」入口；导入后历史 Legado 书源会自动恢复。
5. 进入对应 HOST 页面 → 「源管理 / 书源 / 影视源」Tab 导入源：
   - 漫画：Mihon 源选择 APK 文件 / 输入 APK 直链 / 从内置 Keiyoushi 扩展仓库或自定义仓库安装；Venera 源选择 `.js` 文件 / 输入脚本直链 / 从内置 Venera 官方源仓库安装；
   - 源列表右侧齿轮进入「源设置与登录」：Mihon 可编辑 `ConfigurableSource` 偏好并网页登录同步 Cookie；Venera 可编辑 settings，并使用密码 / Cookie / 网页登录；
   - 小说：选择 Legado 书源 JSON 文件或输入订阅 URL；
   - 影视：输入 hipy 源地址、本地脚本路径或内联代码（支持 JSON 数组 `[{key,name}]` 或每行一个 key，`#` 注释）。
6. 在「发现 / 搜索」中浏览内容，进入详情选择章节打开查看器：漫画由 `plugin-comic` 提供的内置全屏阅读器（纵向 / 左翻 / 右翻、缩放、音量键、进度条），小说由 `plugin-novel` 提供的内置阅读器（章节 / 目录、字号 / 主题、进度、缓存）；未提供自定义阅读器的类型使用宿主通用文本 / ExoPlayer / WebView 兜底查看器。
7. 插件控制台可查看运行时服务状态（`PythonRuntimeProbe`），未安装/签名不一致时提示「打开下载页」（nightly Release）与「重新检测」。

> 首次启动会自动释放 assets 内预置测试插件；在控制台卸载它们会写墓碑，重启不再出现。重新导入同 id 插件会清除墓碑。

## 7.4 CI 工作流

### 7.4.1 `.github/workflows/build.yml`

- 触发：push 到 `main`（忽略 `**.md` 与 `docs/**`），或 `workflow_dispatch`（带 `release` 布尔输入，但当前流程始终发布）。
- 权限：`contents: write`、`packages: write`；并发组 `build-<ref>`，取消进行中的旧构建；超时 60 分钟。
- 步骤：
  1. `actions/checkout@v4`（`fetch-depth: 0`）；
  2. JDK 21（temurin）；
  3. Python 3.11（Chaquopy 需要）；
  4. Gradle setup；
  5. sdkmanager 安装 `platform-tools`、`platforms;android-37.0`、`build-tools;36.0.0`、`build-tools;37.0.0`；
  6. `chmod +x gradlew`；
  7. 解码签名 keystore（`secrets.DOCKBOX_KEYSTORE_BASE64` → `DOCKBOX_KEYSTORE_FILE`），未配置则用临时 debug 签名并打印提示；
  8. 执行 7.2.1 的 Gradle 测试 + 构建任务；
  9. 收集产物到 `out/` 并输出 `apk_path/apk_name/sha/date/size` 供后续步骤；
  10. 上传 artifact `DockBox-debug`（`out/*.apk`、`out/*.sasap`，保留 30 天）；
  11. **每次构建都发布/更新 tag `nightly` 的 prerelease Release**（`softprops/action-gh-release@v2`，`make_latest: true`），Release notes 自动列出构建信息、最新提交、已装插件表与安装步骤；
  12. 失败时上传 `build-reports`（测试/构建报告）。
- 下载页：`https://github.com/TruE-aL/DockBox/releases/tag/nightly`。

### 7.4.2 `.github/workflows/publish-kernel.yml`

- 触发：push tag `v*` 或 `workflow_dispatch`（输入 `version`）。
- 步骤：checkout → JDK 21 → Gradle → Android SDK → 从 tag 名去 `v` 或手动输入解析版本 → `./gradlew :sasa-kernel:publish -PsasaVersion=<v> --stacktrace`，环境变量 `GITHUB_ACTOR/GITHUB_TOKEN` 用于 GitHub Packages 认证 → 输出 Summary。
- 发布坐标：`com.sasa.box:sasa-kernel:<version>`，仓库 `https://maven.pkg.github.com/TruE-aL/DockBox`（POM 许可证 AGPL-3.0）。
- 插件侧引用方式：
  ```kotlin
  compileOnly("com.sasa.box:sasa-kernel:0.1.0")
  ```
  或使用 JitPack `com.github.TruE-aL.DockBox:sasa-kernel:0.1.0`（`docs/PluginRepo.md` 的备选方案）。
- `settings.gradle.kts` 在检测到 `GITHUB_ACTOR/GITHUB_TOKEN` 或 Gradle 属性 `gpr.user/gpr.key` 时才注册该 Maven 源；插件模块可通过 `-PsasaKernelFromRepo=true -PsasaKernelVersion=...` 切到远程依赖（目前 `plugin-comic` 与 `plugin-test-filter` 已实现该分支）。

## 7.5 本地 ARM（aarch64）构建：`build-local.sh`

脚本面向 Termux / proot Ubuntu 等 ARM 环境，自动处理四个坑：

1. **架构与环境探测**：识别 `termux` / `proot` / `linux`；非 aarch64 仅告警但仍继续。
2. **JDK 21 查找**：优先 `JAVA_HOME`（版本 ≥21），否则遍历 `/usr/lib/jvm/java-21-openjdk-*`、`/usr/lib/jvm/openjdk-21*`、`$PREFIX/opt/openjdk`、Termux 路径。
3. **Android SDK 查找**：`ANDROID_HOME` / `ANDROID_SDK_ROOT`，否则 `$HOME/Android`、`$HOME/Android/Sdk`、`/root/Android`、`$PREFIX/opt/android-sdk`、`/opt/android-sdk`；找到后写入 `local.properties`（`sdk.dir=...`，不入库）。
4. **aarch64 aapt2（最关键）**：按 `36.0.0 → 35.0.0 → 34.0.0 → 33.0.1` 找 `build-tools/*/aapt2`，用 `file` 输出确认包含 `ARM aarch64`；否则尝试任意可运行 aapt2，或 PATH 中的 `aapt2`（Termux `pkg install aapt2`）。
   - 原因：AGP 从 Maven 拉的 aapt2 是 x86-64，ARM 上执行失败（`error: 2 / No such file or directory`）。
   - **35/36 的 build-tools 自带 aarch64 aapt2；37 的是 x86-64，不要用**。
   - 注意：`android.aapt2FromMavenOverride` 是命令行 `-P` 传入，不可写进 `gradle.properties`。
5. **内存自适应 Xmx**：`MemTotal + SwapTotal ≥ 8000MB → 3072m`；`≥ 5500MB → 2560m`；否则 `2048m` 并警告。Gradle 9 + AGP 9 + Kotlin 2.4 峰值约 3GB。
6. **模式**：
   - `check`：只输出环境自检（JAVA_HOME / SDK_DIR / aapt2 / Xmx）并退出；
   - `debug`（默认）：`:app:assembleDebug`；
   - `release`：`:app:assembleRelease`；
   - `clean`：`clean :app:assembleDebug`。
   - 统一追加 `--no-daemon --stacktrace -Pandroid.aapt2FromMavenOverride=$AAPT2 -Dorg.gradle.jvmargs=-Xmx$XMX -XX:MaxMetaspaceSize=768m -Dfile.encoding=UTF-8`。
7. **产物汇总**：列出 `app/build/outputs/apk/**/*.apk` 与大小；在 Termux 环境且 `/sdcard/Download` 存在时，自动复制到 `/sdcard/Download/DockBox/`。
   - 注意脚本只构建 `:app` 任务；需要运行时 APK、漫画 `.sasap` 时需额外手动执行对应 Gradle 任务。

其他已知 ARM 注意点：
- `zipalign` 无需处理：AGP 9 使用 apksigner v2/v3 对齐，构建日志不调用 zipalign。
- `d8` / `apksigner` 是 shell 脚本 + jar，有 JDK 即可运行。
- 镜像构建产物依赖 `local.properties` 本机路径，换机器需重新生成。

## 7.6 测试体系

| 测试文件 | 用例数 | 覆盖 |
|---|---|---|
| `sasa-kernel/src/test/java/com/sasa/box/kernel/SasaKernelTest.kt` | 20 | 清单反序列化/校验、拓扑安装、嵌套扩展点、契约校验、`maxBindings`、回滚、重复 id、依赖环、版本比较、HOST 资源清理、运行时服务 |
| `plugin-comic/src/test/java/com/sasa/box/plugin/comic/MihonSourceValidationTest.kt` | 3 | Mihon 适配器端到端链路、`HttpSource` 规范包名、二进制兼容红线（Venera JS 引擎目前通过编译 + Node 模拟桥接验证，无 JVM 单测） |
| `plugin-comic/src/test/java/com/sasa/box/plugin/comic/MihonSourceAdapterFilterTest.kt` | 2 | `content.filter` 在取图链路中被调用与过滤效果 |
| `plugin-novel/src/test/java/com/sasa/box/plugin/novel/LegadoSourceValidationTest.kt` | 6 | Legado 导入与全链路、exploreUrl、远程订阅、过滤非法源、畸形 JSON、`@js` 由 Rhino 执行 |
| `plugin-novel/src/test/java/com/sasa/box/plugin/novel/LegadoEngineCompatibilityTest.kt` | 10 | URL 选项/编码/解析规则/JS/变量/Cookie/多页目录与正文/持久化/沙箱限制 |
| `runtime-python/src/test/python/test_bridge_runtime.py` | 脚本断言 | `zero_bridge` + 原版 hipy 资源在 CPython 3.11 下的桥接验证（不依赖 Android） |

合计 JUnit `@Test` 41 个；`plugin-video-zero` 与 `runtime-python` Kotlin 部分暂无单测（其行为主要通过 Python 脚本与真机验证）。

## 7.7 开发流程与常见 AGP 9 坑

仓库 `AGENTS.md` 约定：Termux 侧只改代码 + 推送，容器 `/root/work/avbox` 负责 `git pull --ff-only` + 构建；两边以 `origin/main` 为准。

已验证的 AGP 9 / Gradle 9.8 构建注意点：

| 坑 | 现象 | 解法 |
|---|---|---|
| `tasks.registering {}` | AGP 9 升级为编译错误 | 改用 `tasks.register("name")` |
| `addGeneratedSourceDirectory` | 需要 `DirectoryProperty` | 直接把生成目录加入 `sourceSets.main.assets`（本项目即如此处理测试插件 assets） |
| `mergeDebugAssets` 依赖挂接 | `onVariants` 回调时任务可能尚未注册 | 用 `tasks.matching { it.name == "merge${name}Assets" }.configureEach {}` |
| `material-icons-extended` | 版本目录项无 `version.ref`，靠 Compose BOM | 必须加 `implementation(platform(libs.androidx.compose.bom))` |
| 跨模块可空属性 | 无法 smart cast | 用 `mapNotNull { ... ?: return@mapNotNull null }` |
| Gson + Kotlin 默认值 | `Unsafe` 构造绕过默认值，集合字段变 `null` | 统一用 `PluginManifest.gson()` 并显式归一化 |
| 签名材料 | `.key/`、keystore、`RELEASE_*` 不在仓库 | 用 CI Secrets 或本地未跟踪环境变量注入 |

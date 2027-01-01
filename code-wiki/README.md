# DockBox 代码 Wiki

> 分析对象：当前仓库 `/workspace`（DockBox，原名 sasaBox，包名 `com.sasa.box`）
> 代码基线提交：`1193bcf`（Wiki 初版基于 `2c9b834`；已同步 Venera JS 源、源登录、漫画/小说阅读器迁入插件、小说完整 Legado 引擎并外置为 `.sasap`）
> 文档依据：仓库源码、Gradle 构建脚本、CI 工作流与现有 `AGENTS.md` / `README.md`、`docs/PluginRepo.md` 交叉核对。
> 说明：文中的路径均相对于仓库根目录；行号随代码演进仅供参考。

---

## 1. DockBox 是什么

**DockBox 是一个 Android 端的插件化内容聚合宿主（超级 App 壳）。**
它自身不内置任何具体媒体类型，只提供：

1. **内核**（`:sasa-kernel`）：插件清单协议、插件树、扩展点绑定、DEX 加载与安装。
2. **宿主 App**（`:app`）：单 Activity + Jetpack Compose，负责插件控制台、内容源导入/持久化、通用内容消费 UI。
3. **运行时契约与独立运行时 APK**（`:runtime-python-api` / `:runtime-python`）：把 CPython（Chaquopy）拆到同签名侧载 APK，通过 AIDL 向宿主和插件提供 Python 能力。
4. **内容主插件（HOST）**：漫画（Mihon + Venera）、小说（完整 Legado 引擎）、影视（CatVod / hipy Python 源）；以及验证 DEX 链路的测试插件。

一句话架构：

> 内核只认 `ContentSource` 接口与类型中立的 `ContentPayload`；具体内容类型由 **HOST 主插件**声明，增强能力由挂在扩展点上的 **ADDON 子插件**提供，二者通过 `parentId + extensionPointId` 组成可无限嵌套的插件树。

---

## 2. 模块地图

| 模块 | 类型 | 角色 | 关键产物 |
|---|---|---|---|
| `sasa-kernel` | Android Library + maven-publish | 插件内核，不依赖 app，可独立发布 AAR | `sasa-kernel` AAR |
| `app` | Android Application | 宿主：Application、插件引导、Compose UI、内容源仓库、Python 远程客户端 | `dockbox_debug.apk` |
| `runtime-python-api` | Android Library | Python 运行时轻量契约（接口、AIDL、JSON 编解码、安装探测） | 被 app 与 plugin-video-zero 共同依赖 |
| `runtime-python` | Android Application（Chaquopy） | 独立侧载的 Python 运行时 APK，提供 `PythonRuntimeHostService` | `dockbox_python_runtime_debug.apk` |
| `plugin-comic` | Android Application（外部插件） | 漫画 HOST：Mihon 源 APK 兼容层 + Venera JS 源（QuickJS）+ 官方源仓库 + 源设置/登录 + 新版阅读器 | `plugin-comic.sasap`（手动导入） |
| `plugin-novel` | Android Application（外部插件） | 小说 HOST：完整 Legado 规则引擎（Rhino `@js`、CSS/JSONPath/XPath/正则、变量、Cookie、多页目录/正文）+ 内置阅读器（`HostContentViewProvider`） | `plugin-novel.sasap`（手动导入） |
| `plugin-video-zero` | Android Library（内置） | 影视 HOST：hipy / CatVod 协议 ↔ 内核模型适配 | 编译进 app |
| `pyramid` | Android Library（仅为 Chaquopy 提供 Python 源） | 归零box Python 层明文重建源码（`base/spider.py`、`htmlParser.py`、`localProxy.py` 等） | 被 runtime-python 以 `srcDir("../pyramid/src/python")` 引入 |
| `plugin-test-filter` | Android Application（外部插件） | ADDON 测试插件，验证 DEX 跨 classloader 装载与 `content.filter` 绑定 | 打包进 app `assets/plugins/addon.video.testfilter/` |
| `plugin-test-host` | Android Application（外部插件） | HOST 测试插件，验证外部 DEX 主插件热插拔与 `HostUiProvider` 原生页面 | 打包进 app `assets/plugins/host.test/` + 可生成 `.sasap` |

> 注：当前 `app/build.gradle.kts` 实际只依赖 `:sasa-kernel`、`:runtime-python-api`、`:plugin-video-zero`。**漫画 `plugin-comic` 与小说 `plugin-novel` 都不内置进主 APK，而是以 `.sasap` 形式外部导入**（CI 同时产出两个包）。

---

## 3. 文档目录

| 文档 | 内容 |
|---|---|
| [01-overview.md](01-overview.md) | 项目定位、仓库目录、端到端运行流程、设计原则与架构不变量 |
| [02-architecture.md](02-architecture.md) | 分层架构、模块依赖图、插件树模型、生命周期与关键时序 |
| [03-kernel.md](03-kernel.md) | `sasa-kernel` 详解：数据模型、`PluginManifest`、`SasaKernel`、`DexPluginLoader`、`PluginInstaller`、扩展点、`HostUiProvider`、运行时服务 |
| [04-app-host.md](04-app-host.md) | `app` 宿主：启动引导（含 QuickJS 初始化）、`PluginBootstrap`、`SourceRepository`、Compose UI 导航与内容页、源设置/登录 UI、内容 View 委托、主题 |
| [05-plugins.md](05-plugins.md) | 各内容插件：`plugin-comic`（Mihon 兼容层 + Venera JS 源）、`plugin-novel`（完整 Legado 引擎 + 阅读器）、`plugin-video-zero`（CatVod/hipy）、测试插件 |
| [06-runtime-python.md](06-runtime-python.md) | Python 运行时体系：契约/API、AIDL、`RemotePythonRuntime`、`ChaquopyPythonRuntime`、`zero_bridge.py`、`pyramid` Python 层 |
| [07-build-run.md](07-build-run.md) | 环境要求、构建/运行/安装、签名、CI 流程、本地 ARM 构建脚本、测试 |
| [08-dependencies.md](08-dependencies.md) | 模块依赖矩阵、第三方库清单、关键类/函数索引、已知限制与待办 |

---

## 4. 快速命令

```bash
# 常规/CI 环境（JDK 21 + Android SDK 37 + Python 3.11），构建与测试
./gradlew :sasa-kernel:testDebugUnitTest :plugin-comic:testDebugUnitTest \
          :plugin-novel:testDebugUnitTest :app:assembleDebug \
          :runtime-python:assembleDebug :plugin-comic:packageSasap \
          :plugin-novel:packageSasap --no-daemon --stacktrace

# ARM aarch64 本机环境（自动探测 JDK/SDK/aarch64 aapt2 与内存）
./build-local.sh check      # 只做环境自检
./build-local.sh            # 构建 debug APK
./build-local.sh release    # 构建 release APK
./build-local.sh clean      # 清理后重新构建

# 可选：用本机 Python 3.11 跑 Python 桥接层验证
python3.11 runtime-python/src/test/python/test_bridge_runtime.py
```

完整构建说明见 [07-build-run.md](07-build-run.md)。

---

## 5. 关键事实速查

| 问题 | 结论 |
|---|---|
| 内核在哪 | `sasa-kernel/src/main/java/com/sasa/box/kernel/` |
| 插件入口如何实例化 | DEX 插件由 `DexPluginLoader` 反射无参构造入口类；内置插件直接 `new` 后交给 `installAll()` |
| 为什么插件要 `compileOnly` | 经 `DexClassLoader` 加载的插件不能带内核类副本，否则 `is SasaPlugin` 失败 |
| Venera JS 源跑在哪 | 宿主 App 提供 `wang.harlon.quickjs:wrapper-android` 原生库（`QuickJSLoader.init()`，只保留 arm64-v8a / armeabi-v7a）；漫画插件 `compileOnly` 使用 wrapper Java 类 |
| 源登录怎么做 | Venera：密码 / Cookie 字段 / WebView；Mihon：`ConfigurableSource` 持久化偏好 + WebView 登录同步 Cookie（`MihonCookieStore` / `PersistentCookieJar`） |
| 漫画阅读器在哪 | `plugin-comic/.../ui/ComicReader.kt`：插件实现 `HostContentViewProvider` 返回 `ComposeView`，宿主只负责嵌入；纵向 / 左翻 / 右翻、缩放、点击与音量键翻页、进度条、邻页预加载、章节切换 |
| 小说阅读器在哪 | `plugin-novel/.../NovelReader.kt`：`NovelHostPlugin` 实现 `HostContentViewProvider` 返回原生 `NovelReaderView`；章节 / 目录、HTML 正文、字号 / 主题、滚动进度、内存缓存与邻章预取；未提供 Provider 时宿主 `TextViewer` 兜底 |
| 插件层级怎么表达 | `PluginManifest.parentId` + `extensionPointId`；任意插件都可声明 `extensionPoints` |
| 任务安装失败会怎样 | `SasaKernel.installAll` 先整批预检，再逐个提交；单个失败回滚自身树边/绑定/资源，不污染其他插件 |
| Python 为什么拆 APK | 主 App 不含 Chaquopy/libpython；`runtime-python` 独立 APK 经签名权限 AIDL 提供服务 |
| 主 App 当前内置哪些 HOST | 仅 `host.video`；`host.comic`、`host.novel` 均以 `.sasap` 导入 |
| 用户卸载预置插件后会复活吗 | 不会：`PluginBootstrap` 把 id 写入 SharedPreferences 墓碑 `removed_builtin_ids`，`BuiltinPluginExtractor` 重启时跳过 |
| 测试位置 | `sasa-kernel`、`plugin-comic`、`plugin-novel` 的 `src/test`，以及 `runtime-python/src/test/python/test_bridge_runtime.py` |

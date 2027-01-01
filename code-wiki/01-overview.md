# 01 · 项目概览

## 1.1 定位

DockBox（旧名 sasaBox）是一个 **Android 插件化内容聚合应用**。它把内容能力全部外置为插件：

- **内核**不认识「视频 / 漫画 / 小说 / 音乐」的具体实现，只认识：
  - `ContentType`（`VIDEO` / `COMIC` / `NOVEL` / `MUSIC` / `LIVE`）
  - `ContentSource`（统一内容源接口）
  - `ContentPayload`（类型中立的内容载荷：`Video` / `Images` / `Text` / `Audio` / `Web` / `Empty`）
- **主插件（HOST）**：按内容类型提供内容入口、声明扩展点、注册 `SourceFactory`。
- **子插件（ADDON）**：挂到某个插件的扩展点，通过 `provide()` 提供能力实现。

目标形态：主 App 只做「插件宿主 + 控制台」，装插件即增加内容入口；不装插件时是一个干净的空壳。

## 1.2 仓库目录（当前提交）

```text
/workspace
├── settings.gradle.kts            # 模块注册、仓库、GitHub Packages 凭据
├── build.gradle.kts               # 根构建脚本（插件版本声明）
├── gradle.properties              # JVM 参数、sasaVersion、分仓库开关注释
├── gradle/libs.versions.toml      # 版本目录（AGP 9.4.1 / Kotlin 2.4.21 / Chaquopy 17.1.0 ...）
├── build-local.sh                 # ARM aarch64 本地构建脚本
│
├── sasa-kernel/                   # ① 插件内核（library，可发布 AAR）
│   ├── build.gradle.kts           # maven-publish：groupId=com.sasa.box artifactId=sasa-kernel
│   └── src/main/java/com/sasa/box/kernel/
│       ├── SasaKernel.kt          # 注册中心：安装/拓扑/扩展点/运行时/源管理/卸载
│       ├── model/Media.kt         # ContentType/Capability/MediaItem/Chapter/MediaDetail/Filter...
│       ├── model/ContentPayload.kt# 内容载荷 sealed class
│       ├── source/ContentSource.kt# ContentSource / SourceFactory / SourceConfig / SourceRepository
│       ├── plugin/Plugin.kt       # PluginManifest / SasaPlugin / HostPlugin / AddonPlugin / PluginContext
│       ├── plugin/HostUi.kt       # HostUiProvider / HostCustomScreen（原生 View 扩展）
│       ├── extension/StandardExtensions.kt # 7 个标准扩展点契约与声明
│       ├── runtime/RuntimeService.kt       # 运行时服务抽象（非插件）
│       └── loader/                # PluginLoader / DexPluginLoader / PluginInstaller
│
├── app/                           # ② 宿主 App（单 Activity + Compose）
│   └── src/main/java/com/sasa/box/
│       ├── base/SasaApp.kt        # Application：后台线程启动 PluginBootstrap
│       ├── plugin/PluginBootstrap.kt # 内核初始化 + 外部插件导入/卸载 + 墓碑/补装 + AndroidPluginContext + BuiltinPluginExtractor
│       ├── runtime/python/RemotePythonRuntime.kt # Python 运行时 Binder 客户端
│       └── ui/
│           ├── MainActivity.kt
│           ├── SasaBoxApp.kt      # 主导航、插件控制台、HOST 页面装配
│           ├── content/SourceRepository.kt  # 内容源导入/持久化/恢复/仓库解析（Mihon + Venera 仓库）
│           ├── content/HostContent.kt       # 发现 / 搜索 / 源管理 / 详情
│           ├── content/ContentViewer.kt     # 统一内容查看器（文本/视频/Web + 外部 HOST 自定义界面入口）
│           ├── content/SourceSettingsDialog.kt # 源设置 / 登录（密码、Cookie、WebView）
│           └── theme/             # Material You 主题 + UiSettings（动态取色/纯黑）
│
├── runtime-python-api/            # ③ Python 运行时契约
│   └── src/main/
│       ├── aidl/.../IPythonRuntime.aidl
│       └── java/.../PythonRuntimeService.kt / PythonRuntimeCodec.kt / PythonRuntimeProbe.kt
│
├── runtime-python/                # ④ 独立侧载 Python 运行时 APK（唯一用 Chaquopy 的模块）
│   ├── src/main/java/.../PythonRuntimeHostService.kt
│   ├── src/main/java/.../ChaquopyPythonRuntime.kt
│   ├── src/main/python/zero_bridge.py
│   ├── src/main/python/jsonpath.py
│   └── src/main/assets/python-assets/requirements.txt
│
├── pyramid/                       # ⑤ hipy / 归零box Python 层明文重建源码
│   └── src/python/{app,runner,trigger,crypto_protocol_dh}.py 与 base/{spider,htmlParser,localProxy}.py
│
├── plugin-comic/                  # ⑥ 漫画 HOST（外部 .sasap）
│   ├── plugin.json                # id=host.comic, engine=dex
│   ├── src/main/java/com/sasa/box/plugin/comic/{ComicHostPlugin,MihonSourceAdapter}.kt
│   │   ├── ui/                    # 内置漫画阅读器（ComposeView，复用宿主 Compose 运行时）
│   │   ├── venera/                # Venera JS 源引擎（QuickJS 桥接、源工厂/适配器、数据存储）
│   │   └── network/               # PersistentCookieJar / MihonCookieStore
│   ├── src/main/venera/           # Venera init.js（GPL-3.0）+ DockBox 辅助 JS 源码
│   └── src/main/java/eu/kanade/tachiyomi/**   # Mihon API 兼容层
│       └── uy/kohesive/injekt/**              # Injekt 兼容层
│
├── plugin-novel/                  # ⑦ 小说 HOST（外部 .sasap）
│   ├── plugin.json                # id=host.novel, engine=dex
│   └── src/main/java/com/sasa/box/plugin/novel/
│       ├── {NovelHostPlugin,NovelReader}.kt
│       └── legado/                # Rhino JS / JsonPath / XPath / 规则分析 / WebBook 流程
│
├── plugin-video-zero/             # ⑧ 影视 HOST（内置 library）
│   └── src/main/java/com/sasa/box/plugin/zero/{VideoHostPlugin,ZeroSource}.kt
│
├── plugin-test-filter/            # ⑨ 测试 ADDON（DEX）
├── plugin-test-host/              # ⑩ 测试 HOST（DEX + HostUiProvider）
│
├── docs/PluginRepo.md             # 分仓库/插件市场方案
├── .github/workflows/             # build.yml（构建+nightly Release）、publish-kernel.yml（tag 发布 AAR）
└── AGENTS.md / README.md          # 协作约定与项目说明
```

## 1.3 当前模块装配现状（以源码为准）

- **主 App 编译期内置**：
  - `host.video`（`VideoHostPlugin`）
  - 运行时服务客户端 `RemotePythonRuntime`（`id = "python"`，`builtin = false`）
- **主 App assets 预置（外部 DEX 插件，构建期自动生成）**：
  - `addon.video.testfilter`（来自 `:plugin-test-filter` + 动态生成 `plugin.json`，`parentId=host.comic`、挂 `content.filter`）
  - `host.test`（来自 `:plugin-test-host`，`contentType=MUSIC`，实现 `HostUiProvider`）
- **独立 `.sasap` 分发（手动导入）**：
  - `host.comic`（`:plugin-comic:packageSasap` 产出 `plugin-comic.sasap`）
  - `host.novel`（`:plugin-novel:packageSasap` 产出 `plugin-novel.sasap`）
- **独立 APK 侧载**：
  - `com.sasa.box.runtime.python`（`:runtime-python:assembleDebug` 产出 `dockbox_python_runtime_debug.apk`）

## 1.4 一次典型启动流程

```mermaid
sequenceDiagram
    participant OS as Android
    participant App as SasaApp
    participant Boot as PluginBootstrap.init
    participant Ctx as AndroidPluginContext
    participant K as SasaKernel
    participant Py as RemotePythonRuntime
    participant D as DexPluginLoader
    participant Repo as SourceRepository

    OS->>App: onCreate()
    App->>Boot: 后台线程 sasa-kernel-boot
    Boot->>Ctx: 创建上下文
    Boot->>K: SasaKernel(ctx, appContext.classLoader)
    Boot->>Ctx: attach(kernel)
    Boot->>K: registerRuntime(RemotePythonRuntime)
    Boot->>K: installAll([NovelHostPlugin, VideoHostPlugin])
    Boot->>Boot: BuiltinPluginExtractor 释放 assets/plugins（跳过墓碑）
    Boot->>D: scan() / loadAll()
    D-->>Boot: LoadedPlugin 列表
    Boot->>K: installAll(外部插件)
    Boot-->>Repo: bind(appContext, kernel)
    Repo->>Repo: 后台 restoreAll() 恢复已保存源
```

注意：`addon.video.testfilter` 在预置扫描时 parent 为 `host.comic`，若此时漫画插件尚未导入，其安装会被内核以「缺少依赖」拒绝并记入启动警告；用户导入 `host.comic` 后，`PluginBootstrap.retryPendingPlugins()` 会把已装载待装的子插件补装回来。

## 1.5 端到端内容消费流程

以漫画为例（其他内容类型同构）：

```mermaid
flowchart LR
    A[SDK/仓库导入源 APK] --> B[SourceRepository.importRaw]
    B --> C[host.comic 的 MihonSourceFactory.createAll]
    C --> D[MihonSourceLoader.loadFromApk<br/>DexClassLoader 父加载器=插件 classloader]
    D --> E[MihonSourceAdapter 包装为 ContentSource]
    E --> F[SasaKernel.registerSource(source, hostId)]
    F --> G[HostDiscoverTab 调用 source.home()]
    G --> H[ContentDetailDialog.detail/chapters]
    H --> I[ContentViewerDialog.content]
    I --> J[filterImages 执行 content.filter 扩展点]
    J --> K[ContentPayload.Images 渲染]
```

关键点：UI 只依赖内核的 `ContentSource` / `ContentPayload`，不感知 Mihon、Venera、Legado 或 hipy 生态差异。

Venera 路径与 Mihon 同构：`VeneraSourceFactory.createAll` 在 QuickJS 中实例化 `ComicSource` 脚本，`VeneraSourceAdapter` 把它们包装成 `ContentSource`；图片通过 `ContentPayload.Images.resolveImage` 按需解析 `onImageLoad` 与解密变换。QuickJS native 由宿主 App 的 `quickjs-wrapper-android` 提供（只保留 arm64-v8a / armeabi-v7a）。

漫画阅读器放在 `plugin-comic` 内部：`ComicHostPlugin` 实现内核 `HostContentViewProvider`，用 `ComposeView` 复用宿主 classloader 的 Compose 运行时；宿主的 `ContentViewerDialog` 只负责在漫画源时调用该 Provider，返回原生 View 就直接全屏嵌入，不再持有漫画阅读器代码。

小说阅读器同样放在 `plugin-novel` 内部：`NovelHostPlugin` 实现 `HostContentViewProvider`，返回原生 `NovelReaderView`（不依赖 Compose）；`plugin-novel` 以外部 `.sasap` 分发，导入后由 `SourceRepository.onHostInstalled()` 恢复该宿主历史书源配置。宿主通用 `TextViewer` 只作为未提供 Provider 时的兜底，不承载小说专属阅读体验。宿主与插件的边界是：内核定义 `ContentSource` / `ContentPayload` / `HostContentViewProvider` 契约，宿主提供插件管理、源管理、列表/详情骨架与通用兜底 Viewer，具体阅读器跟随各自 HOST 插件升级。

## 1.6 设计原则与不变量

1. **内核零 app 依赖**：`:sasa-kernel` 不依赖 Android App 模块，可单独发布 AAR（`maven-publish` + CI `publish-kernel.yml`）。Android 能力通过 `PluginContext`（含可选 `androidContext()`）注入。
2. **插件间不直接依赖**：插件之间通过 `PluginContext.extensionsOf(pluginId, pointId, cls)` 纵向查询对方契约实现；插件只能拿到其他插件的 `PluginManifest` 不可变数据，拿不到实例。
3. **DEX 插件依赖必须 `compileOnly`**：经 `DexClassLoader` 加载的模块（`plugin-comic`、`plugin-novel`、`plugin-test-filter`、`plugin-test-host`）用 `compileOnly(project(":sasa-kernel"))`；编译期内置模块（`plugin-video-zero`）用 `implementation(project(":sasa-kernel"))`。
4. **父 classloader 必须是宿主**：`DexPluginLoader` 与 `MihonSourceLoader` 都传宿主（或插件自身）classloader，否则类型判断和兼容父类解析会失败。
5. **两阶段安装**：`SasaKernel.installAll` 统一做清单校验、依赖/父子拓扑排序、扩展点契约与 `maxBindings` 预检，再逐个 `commit`；失败只回滚当前插件与隔离下游。
6. **资源归属内核化**：`registerSource(source, ownerPluginId)` 记录归属；卸载 HOST 时内核注销其 `SourceFactory`、移除并 `close()` 名下所有源。失败回滚共用同一套清理逻辑。
7. **Python 运行时不属于主 App 也不属于插件**：独立 APK + 签名权限；主 App 仅保留轻量 `runtime-python-api` 契约与 Binder 客户端。
8. **持久化极简**：设置/源配置/插件墓碑都用 `SharedPreferences`，未引入 Room/DataStore。
9. **观测/安全边界**：无沙箱权限模型，插件 `onInstall` 拿不到 `Context`（只能通过 `PluginContext`），但 DEX 代码仍以宿主进程权限运行；仅依赖签名/合法来源约束。

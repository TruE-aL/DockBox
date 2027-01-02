# 02 · 整体架构

## 2.1 分层视图

```mermaid
flowchart TB
    subgraph Host["宿主进程（com.sasa.box）"]
        direction TB
        App["app<br/>MainActivity / SasaBoxApp<br/>PluginBootstrap / SourceRepository"]
        K["sasa-kernel<br/>SasaKernel / PluginManifest / ContentSource<br/>DexPluginLoader / PluginInstaller"]
        API["runtime-python-api<br/>PythonRuntimeService / AIDL / Codec / Probe"]
        BuiltinHosts["内置 HOST 插件<br/>plugin-video-zero"]
        Dexp["外部 DEX 插件<br/>plugin-comic(.sasap) · plugin-novel(.sasap)<br/>plugin-test-host · plugin-test-filter"]
        ExtApps["外部 APK 容器 / 源 APK<br/>Mihon 漫画源 APK"]
    end

    Py["独立 APK 进程（com.sasa.box.runtime.python）<br/>PythonRuntimeHostService · ChaquopyPythonRuntime<br/>CPython 3.11 + zero_bridge + pyramid"]

    App --> K
    App --> API
    App --> BuiltinHosts
    App -. "assets 释放 + SAF 导入" .-> Dexp
    BuiltinHosts --> K
    BuiltinHosts --> API
    Dexp -. "compileOnly 内核契约" .-> K
    Dexp --> ExtApps
    App -. "Binder（签名权限）" .-> Py
    API -. AIDL .-> Py
```

## 2.2 模块依赖图（Gradle 真实依赖）

```mermaid
flowchart LR
    app["app"]
    kernel["sasa-kernel"]
    api["runtime-python-api"]
    rtp["runtime-python"]
    novel["plugin-novel"]
    video["plugin-video-zero"]
    comic["plugin-comic"]
    tf["plugin-test-filter"]
    th["plugin-test-host"]
    pyramid["pyramid"]

    app -->|implementation| kernel
    app -->|implementation| api
    app -->|implementation| video
    app -.->|"构建期打包 assets<br/>(plugin-test-filter:assembleDebug)"| tf
    app -.->|"构建期打包 assets<br/>(plugin-test-host:assembleDebug)"| th

    novel -.->|"compileOnly: sasa-kernel + 协程/Gson/Jsoup/OkHttp<br/>Rhino/JsonPath/JsoupXpath 随插件 APK"| kernel
    video -->|implementation| kernel
    video -->|implementation| api
    rtp -->|implementation| api
    pyramid -.->|"仅提供 Python 源（srcDir）"| rtp

    comic -.->|"compileOnly: sasa-kernel<br/>及其他宿主已提供的库"| kernel
    tf -.->|"compileOnly: sasa-kernel + 协程"| kernel
    th -.->|"compileOnly: sasa-kernel + 协程"| kernel
```

要点：

- `sasa-kernel` **不依赖** `app`、`runtime-python-api` 或任何插件，仅通过 `api` 暴露 Coroutines、Gson、OkHttp（供插件编译期使用），测试依赖 JUnit。
- `runtime-python-api` 只依赖 Gson；它既服务主 App 的 Binder 客户端，也服务影视插件的 `PythonRuntimeService` 类型。
- `plugin-comic` 是独立应用模块，用 `compileOnly` 引内核及宿主已提供的库（协程、OkHttp、Jsoup、androidx.preference、Compose 运行时、QuickJS wrapper Java 类），并用 `implementation` 自带漫画专属依赖（RxJava、kotlinx-serialization、okhttp-brotli/logging）和内置漫画阅读器；QuickJS native、`QuickJSLoader`、`okhttp-zstd`（zstd-kmp native，真实 Mihon 扩展会引用 `okhttp3.zstd.Zstd`）仍由宿主 App 提供（QuickJS 与 zstd-kmp 的 Android AAR 均提供 arm64-v8a / armeabi-v7a / x86 / x86_64；宿主保留 arm64-v8a / armeabi-v7a / x86_64 以支持 emulator 冒烟）；宿主也显式依赖 `kotlinx-serialization-json`（与插件同版本 1.13.0），避免 lifecycle-viewmodel-compose 传递带入的旧版 core（1.7.x）在父 classloader 中遮蔽新版，导致 Mihon 扩展触发 `GeneratedSerializer.typeParametersSerializers()` 的 `AbstractMethodError`。宿主在未白名单 http 域名前默认阻止明文流量（见 04-app-host.md），支持 `sasaKernelFromRepo=true` 时内核改为从 GitHub Packages 拉 `com.sasa.box:sasa-kernel:<ver>`。
- 宿主 UI 壳层：顶层 `HorizontalPager`（`userScrollEnabled = true`，`beyondViewportPageCount = 1`，`pageSize = PageSize.Fixed(maxWidth)`，页间距 56dp）实现整页横向跟手翻页；`SasaBoxApp` 使用 `AppViewModel` + `AppUiState` 单向数据流，按职责拆分为 `AppDestinations / Sidebar / AppPanels / PluginDashboard / HostModule / AppComponents / AppDialogs / AggregatePanel`（均 ≤ 500 行）。
- 插件自定义 Dock：`HostDockProvider.createDockView(context, pluginContext)`（`sasa-kernel/.../plugin/HostUi.kt`）返回原生 View 时整页替换默认四 Tab 骨架并隐藏底栏；返回 null/异常回退并记日志；顶栏始终由宿主持有。支持清单可选 `uiHint { accentColor, title, icon }`（不升 `apiVersion`）。
- 消费闭环：`LibraryStore`（SQLite：`shelf_items / history_entries / progress_entries`，`source_id+item_id` 唯一）保存书架、历史与进度；`HostContentViewCallbacks.onProgress(chapterId, page, total)` 默认空实现，阅读器上报后更新进度；`AggregatePanel` 提供继续阅读、书架、历史与跨源并发聚合搜索（单源失败局部错误态）。
- 插件安装/升级安全：`PluginBootstrap.preparePackage` 只解析清单与计算 sha256，确认页展示 id/名称/版本/作者/来源/风险提示后可填可选 SHA-256；`importPreparedPackage` 支持同 id 原地升级（`SasaKernel.compareVersion` 防降级、备份旧目录、级联卸载旧实例、失败恢复备份并重装旧版，保留 `plugin-data/<id>` 与源配置）；`PluginInstaller` 限制压缩包 ≤ 256MB、条目 ≤ 512、单文件 ≤ 64MB、解压总量 ≤ 128MB。
- `plugin-novel` 已外置为 `.sasap`（`engine=dex`）：`compileOnly` 引内核与宿主已提供的协程/Gson/Jsoup/OkHttp，Rhino/JsonPath/JsoupXpath 等随插件 APK 打包，并启用 core library desugaring 兼容 minSdk 24/25；同时实现 `HostContentViewProvider` 返回原生 `NovelReaderView`。宿主 `ContentViewer` 只保留通用兜底查看器。
- `plugins-test-*` 同样 `compileOnly`，并且 APK 被主 App 构建任务复制进生成的 `assets/plugins/<id>/`。
- 外部导入只接受 `.sasap` 与 `.zip`（zip 容器 + `plugin.json`）；`PluginInstaller` / `PluginBootstrap` 均拒绝裸 `.dex` / `.apk`。
- P1 新增：`sasa-kernel/.../security/`（`PluginPermission`、`PluginSignature` Ed25519/BouncyCastle、`SecretBox` AndroidKeyStore AES/GCM）；`app/.../market/`（索引解析/过滤/依赖闭包/HTTP 缓存与下载）；`app/.../network/`（明文白名单 + OkHttp `Platform` 桥接）；`app/src/main/java/com/sasa/box/ui/MarketPanel.kt`；`app/.../plugin/PluginTrustStore.kt`。
- 插件市场是宿主固定页 `__market`（`DestinationKind.MARKET`）；安装走 `prepareDownloadedPackage` + 确认页 + `importPreparedPackages` 拓扑批量，强制 SHA-256。
- R2 新增：分仓库（`plugin-comic`/`plugin-novel` 迁至 `DockBox-plugins`，内核 `v0.1.0` 发布 GitHub Packages）；`backup/`（`.dockbox-backup` 导出/恢复）；`download/`（downloader 扩展点消费 + 离线缓存 + `OfflineAwareContentSource`）；stable 发布通道（tag `v*`）；中英资源 `values-en` 与市场 `i18n` 覆盖。
- 插件启停：`SasaKernel.disabledPlugins` 控制可见性（`sourcesOf`/`source`/`hostsOf`/`roots`/`extensionsOf`/`childrenOf`），持久化在 `dockbox_plugins_state/disabled_plugin_ids`。
- `comic` 不在 `app` 的编译依赖中；它以 `.sasap` 运行时导入（与注释/README 图示存在差异，见 [01-overview.md](01-overview.md)）。

## 2.3 核心抽象关系

```mermaid
classDiagram
    class SasaPlugin {
        <<interface>>
        +manifest: PluginManifest
        +onInstall(context: PluginContext)
        +onEnable()
        +onDisable()
        +onUninstall()
    }
    class HostPlugin {
        <<interface>>
        +sourceFactories: List~SourceFactory~
    }
    class AddonPlugin {
        <<interface>>
        +provide(): Any
    }
    class HostUiProvider {
        <<interface>>
        +customScreens(): List~HostCustomScreen~
    }
    class SasaKernel {
        +installAll(List~SasaPlugin~): InstallReport
        +uninstall(id): Boolean
        +extensionsOf(providerId, pointId, cls)
        +registerSource(source, ownerPluginId)
        +registerSourceFactory(factory)
        +registerRuntime(runtime)
    }
    class ContentSource {
        <<interface>>
        +id/name/contentType/capabilities/meta
        +home()/category()/search()/detail()/chapters()/content()/filters()
    }
    class SourceFactory {
        <<interface>>
        +engine: String
        +create(config): ContentSource?
        +createAll(raw): List~ContentSource~
    }
    class PluginContext {
        <<interface>>
        +pluginDataDir()/cacheDir()/log()/http()
        +config()/putConfig()
        +registerSourceFactory()
        +extensionsOf()/childrenOf()/parentManifestOf()/manifestOf()
        +runtime(id)/androidContext()
    }

    SasaPlugin <|.. HostPlugin
    SasaPlugin <|.. AddonPlugin
    HostUiProvider ..|> HostPlugin : 可选混入实现
    SasaKernel o-- SasaPlugin
    HostPlugin o-- SourceFactory
    SourceFactory ..> ContentSource : creates
    SasaPlugin ..> PluginContext : receives
```

## 2.4 插件树模型

### 2.4.1 字段

```kotlin
enum class PluginKind { HOST, ADDON }   // 只区分是否 UI 顶层入口

data class PluginManifest(
    val id: String,                       // 全局唯一，domain 风格
    val name: String,
    val version: String,
    val apiVersion: Int = 1,
    val kind: PluginKind,
    val contentType: ContentType? = null, // HOST 必填
    val extensionPoints: List<ExtensionPointDecl> = emptyList(),
    val parentId: String? = null,         // 父插件 id，null = 根
    val extensionPointId: String? = null, // 挂在父的哪个扩展点
    val dependsOn: List<String> = emptyList(), // 纯依赖，与父子关系正交
    val minKernel: String = "1.0.0",
    val author/description/icon: String? = null,
    val entryClass: String? = null,       // dex 插件必填
    val engine: String = "dex",           // dex / builtin / ...
    val permissions: List<String> = emptyList(), // network / storage / runtime.python / webview
    val signature: String? = null,        // 可选签名元数据（展示/市场）
    val pubkeyId: String? = null,         // 可选公钥标识，声明时须与 SIGNATURE 一致
)
```

### 2.4.2 校验规则（`PluginManifest.validate()`）

- `id` 与 `parentId` 符合 `[A-Za-z0-9][A-Za-z0-9._-]{0,127}`。
- `name`、`version`、`engine`、`minKernel` 非空；`apiVersion` 在 `1..PLUGIN_API_VERSION(1)`。
- `HOST` 必须有 `contentType` 且必须是根插件（`parentId == null`）。
- `ADDON` 必须有 `parentId`；有 `parentId` 必须有 `extensionPointId`；根插件不能有 `extensionPointId`。
- `parentId != id`；`dependsOn` 不含空串、非法 id、自己、重复项。
- `extensionPoints` 的 id 唯一、合法，`name`/`contract` 非空，`maxBindings > 0`。
- `engine == "dex"` 时必须有 `entryClass`。
- `permissions` 只能取 `PluginPermission` 枚举（`network` / `storage` / `runtime.python` / `webview`）且不重复。

> Gson 反序列化细节：`PluginManifest.gson()` 注册了专用 `PluginManifestDeserializer`，在反序列化后显式归一化所有可选项与集合默认值（避免 Gson `Unsafe` 绕过 Kotlin 默认值导致 `null`）。

### 2.4.3 示例树

```text
host.comic (HOST, COMIC)                      漫画（外部 .sasap）
  └─ addon.video.testfilter (ADDON)           测试去广告，挂 content.filter
host.video (HOST, VIDEO)                      影视（内置，依赖 python 运行时）
host.novel (HOST, NOVEL)                      小说（外部 .sasap，v2.0.0）
host.test (HOST, MUSIC, HostUiProvider)       外部 DEX 测试主插件
```

`SasaKernel.installAll()` 同时满足 `parentId` 与 `dependsOn` 的拓扑顺序；`uninstall()` 通过 `subtreeOf()` 逆序级联卸载整棵子树。

生命周期并发模型（P1）：预检、拓扑与 id 预留（状态 `INSTALLING`）在锁内完成；`prepareBinding`（`provide()`）、`onInstall`、`onEnable`、`onUninstall` 全部在锁外执行；成功后在锁内一次性发布插件/树边/绑定并置 `INSTALLED`，失败回滚并清理资源。`uninstall()` 先预留整棵子树为 `UNINSTALLING`，拒绝并发装卸同 id；查询方法在回调期间不会长时间阻塞且不暴露半安装插件。`setEnabled`/`isEnabled` 维护停用集合，停用时隐藏源、HOST 入口与扩展点绑定，但保留实例/数据/升级路径。

权限软隔离（R2）：内核在 `onInstall` 向每个插件传入按清单包装的 `PermissionScopedPluginContext`——`http()` 未声明 `network` 抛 `SecurityException`，`runtime("python")` 未声明 `runtime.python` 抛 `SecurityException`；宿主 `HostViewPolicy` 检查 `HostDockProvider` / `HostUiProvider` 返回的 View 树是否含 `WebView`，未声明 `webview` 则拒绝显示并回退/提示。**边界**：`pluginDataDir`/`cacheDir` 之外的文件能力不做内核级承诺；DEX 插件与宿主同进程，直接 `new OkHttpClient()`、使用 `androidContext()` 或反射仍可绕过——以上只是「声明式软隔离 + 意外防护」，不是安全沙箱。真正硬隔离需要独立进程（多进程插件宿主 + Binder/Socket），列为后续选项，本轮不做。

## 2.5 扩展点体系

`StandardExtensions` 定义 7 个标准扩展点，主插件在 `PluginManifest.extensionPoints` 中声明，子插件实现对应接口并通过 `provide()` 返回：

| 常量 | id | 契约接口 | 关键方法 | maxBindings |
|---|---|---|---|---|
| `TRANSLATE` | `translate` | `Translator` | `translate(text, targetLang)` | 1 |
| `IMAGE_ENHANCE` | `image.enhance` | `ImageEnhancer` | `enhance(imageBytes)` | 1 |
| `CONTENT_FILTER` | `content.filter` | `ContentFilter` | `filterText` / `filterImages` / `filterPlayUrl`（默认原样返回） | 8 |
| `SEARCH_RANK` | `search.rank` | `SearchRanker` | `rank(query, results)` | 1 |
| `DOWNLOADER` | `downloader` | `Downloader` | `download(item, chapters)` | 1 |
| `PAYLOAD_POST` | `payload.post` | `PayloadPostProcessor` | `process(payload)` | 8 |
| `SOURCE_ADAPTER` | `source.adapter` | `SourceAdapter` | `displayName` / `engine` | 16 |

当前实际被调用的标准扩展点：`content.filter`（`MihonSourceAdapter.filterImages()` 与 `VeneraSourceAdapter` 都会查询 `host.comic/content.filter` 并依次执行）。其余扩展点已定义但尚无消费方，属于预留能力。

### 2.5.1 绑定校验（`SasaKernel.validateBinding`）

- `HOST` 插件必须实现 `HostPlugin`，`ADDON` 必须实现 `AddonPlugin`（`Plugin.kt` 中定义）。
- 父插件必须已安装或在同批计划中；父清单必须声明对应 `extensionPointId`。
- 扩展点 `contract` 必须能由 `hostClassLoader` 加载且是接口。
- 已有绑定数 + 本批计划 + 1 不得超过 `maxBindings`。
- 提交时 `bindOne()` 还会校验 `AddonPlugin.provide()` 返回对象实现了契约接口（否则抛异常并回滚安装）。

## 2.6 生命周期与关键时序

### 2.6.1 内核初始化

`SasaApp.onCreate()` 在名为 `sasa-kernel-boot` 的后台线程调用 `PluginBootstrap.init(appContext)`：

1. 构造 `AndroidPluginContext`，创建 `SasaKernel(ctx, appContext.classLoader)`，`ctx.attach(kernel)` 打破循环引用。
2. `registerRuntime(RemotePythonRuntime(appContext))`：注册即可，不绑定服务；首次真正需要时 `bindService`。
3. `installAll([VideoHostPlugin()])`：内置主插件；`host.novel` 改为外部 `.sasap` 后不再内置。
4. `BuiltinPluginExtractor.extract(...)` 把 `assets/plugins/<id>/{plugin.json, plugin.apk, classes.dex}` 释放到 `files/plugins/<id>/` 并设只读；跳过墓碑中的 id。
5. `DexPluginLoader.scan()` 扫描 `files/plugins/*/plugin.json`，`loadAll()` 逐个创建 `DexClassLoader`、实例化入口类；失败只记录不死全量。
6. `installAll(外部插件)`；失败记入 `warnings`。
7. 发布 `PluginBootstrap.State.Ready(kernel, revision, warnings)`。
8. `SourceRepository.bind(appContext, kernel)` 后台恢复已保存的内容源。

### 2.6.2 运行时导入插件（SAF）

`PluginBootstrap.importPackage(context, uri)` 与初始化共用同一把 `operationLock`，串行化执行：

```text
复制 SAF 文件到 cache/plugin-imports
→ PluginInstaller.install(allowOverwrite = false)   // 解压 .sasap/.zip、校验清单、原子落盘
→ DexPluginLoader.scan() 定位新目录 → load() 得实例
→ kernel.installAll([plugin])
→ 清除该插件的“已卸载预置插件”墓碑
→ retryPendingPlugins() 补装此前缺少父/依赖的子插件
→ revision += 1，更新 State.Ready
→ 锁外调用 SourceRepository.onHostInstalled(hostId) 恢复该宿主的历史源
失败时 finally 回滚：kernel.uninstall + dexLoader.unload + installer.uninstall + 删除临时包
```

### 2.6.3 卸载插件

`PluginBootstrap.uninstallPlugin(context, pluginId)`：

- 只允许卸载 `engine == "dex"` 的外部插件（内置插件不允许从控制台卸载）。
- `kernel.uninstall(pluginId)` 级联卸载子树；`dexLoader.unload`；`PluginInstaller.uninstall` 删除目录。
- 若该 id 来自 `assets/plugins`，写入墓碑 `removed_builtin_ids`，防止重启复活。
- `revision += 1`，UI 依据 `revision` 重新生成侧边栏与页面。

### 2.6.4 内容源导入与恢复

`SourceRepository` 是宿主侧的源生命周期管理器（详见 [04-app-host.md](04-app-host.md)）：

- `importRaw / importFromUri / importFromUrl / importFromRepository` → 调用 HOST 注册的 `SourceFactory.createAll(raw)` → `kernel.registerSource(source, hostId)` → 把原始 raw 写入 `files/source-configs/<uuid>.cfg`，元数据存 SharedPreferences `dockbox_sources`。
- 重启时 `bind()` 启动后台线程 `restoreAll()`：逐条重新调用工厂 `createAll` 并注册（跳过用户移除过的 source id）。
- `remove(sourceId)` 会调用 `kernel.removeSource` 并写入 `disabled` 集合。

### 2.6.5 UI 页面装配

`SasaBoxApp()` 从 `PluginBootstrap.state` 读取 `Ready`，按 `kernel.installed()` 动态生成侧边栏与横向 Pager 页面：

- 通用页（固定）：`__general`（外观开关/HTTP 明文白名单/关于）、`__plugins`（插件控制台）、`__market`（插件市场）、`__aggregate`（聚合）。
- 每个**启用中**的 HOST 插件追加一个页面：底部子 Tab = 发现 / 搜索 / 源管理 / 设置 + `HostUiProvider.customScreens()` 返回的原生 View 页（通过 `AndroidView` 包裹）；停用 HOST 不出现在主导航，可在控制台重新启用。
- HOST 的 4 个基础 Tab 分别渲染 `HostDiscoverTab / HostSearchTab / HostSourcesTab / HostSettingsTab`，统一基于 `ContentSource` 与 `SourceRepository`，不感知具体生态。

## 2.7 错误隔离策略

| 层级 | 失败处理 |
|---|---|
| 单个 DEX 插件装载失败 | `DexPluginLoader.loadAll` 捕获并返回失败列表，不影响其他插件 |
| 单个插件安装失败 | `SasaKernel.commit` 捕获，回滚 `plugins/children/bindings`、清理工厂/源、调用 `onUninstall`（若已开始） |
| 批次内依赖失败 | `installAll` 预检隔离依赖失败者，依赖它的插件标记失败且不提交 |
| 插件清单 Gson 字段缺失 | `PluginManifest.gson()` 专用反序列化器归一化默认值，坏字段抛 `JsonParseException` |
| 源仓库/导入失败 | `SourceRepository` 返回 `Outcome(ok=false, message)`，UI 以 Toast 展示；临时文件清理 |
| 内容源方法异常 | 适配器记录日志并把真实异常抛给 UI 错误态（支持重试）；取消异常（`CancellationException`）原样重抛，不显示为错误。`ZeroSource` 等空实现仍返回空结果 |
| Python 运行时不可用 | `RemotePythonRuntime` 先 `PythonRuntimeProbe.inspect`，失败返回明确中文原因；主线程调用直接返回不可用 |
| 内容过滤插件异常 | `MihonSourceAdapter.filterImages` 按插件 `runCatching`，失败保留当前列表并记日志 |

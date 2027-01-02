# 04 · 宿主 App（:app）

> 根目录：`app/src/main/java/com/sasa/box/`
> 定位：极简插件宿主 —— 内核初始化、插件控制台、内容源管理、通用内容消费 UI；本身不实现任何具体内容生态。

---

## 4.1 应用入口与生命周期

### 4.1.1 `SasaApp`（`base/SasaApp.kt`）

- `onCreate()`：保存单例 `instance`，调用 `QuickJSLoader.init()` 加载 QuickJS native（失败仅记日志，供 Venera JS 源使用），再启动名为 `sasa-kernel-boot` 的线程执行 `PluginBootstrap.init(this)`。
- 刻意保持极简：不初始化 KV、HTTP 客户端池、EPG、播放器等；这些应属于插件。

### 4.1.2 `MainActivity`（`ui/MainActivity.kt`）

- 唯一 Activity，`enableEdgeToEdge()`，`UiSettings.attach(this)`。
- `setContent { SasaBoxTheme(dynamicColor, pureBlack) { SasaBoxApp() } }`。

---

## 4.2 插件引导 `PluginBootstrap`（`plugin/PluginBootstrap.kt`）

### 4.2.1 状态模型

```kotlin
sealed interface State {
    data object Initializing : State
    data class Ready(val kernel: SasaKernel, val revision: Long, val warnings: List<String>) : State
    data class Failed(val message: String) : State
}
data class ImportOutcome(val success: Boolean, val message: String, val pluginId: String? = null)
```

对外暴露 `state: StateFlow<State>` 与 `kernel()`、`installedLoader`。所有会修改内核的操作共用 `operationLock` 串行化。

### 4.2.2 `init(appContext): SasaKernel`（幂等）

1. `AndroidPluginContext(appContext)` + `SasaKernel(ctx, appContext.classLoader)`，再 `ctx.attach(realKernel)` 打破循环。
2. 注册外部运行时客户端：`realKernel.registerRuntime(RemotePythonRuntime(appContext))`（不立即绑定）。
3. 安装内置主插件：`VideoHostPlugin()`；`host.novel` 与 `host.comic` 均为外部 `.sasap` 插件，失败写入 warnings。
4. `BuiltinPluginExtractor.extract(appContext, files/plugins, removedBuiltinIds)` 释放 assets 内预置插件。
5. `DexPluginLoader(pluginRoot=files/plugins, optRoot=codeCacheDir/dexopt, hostClassLoader=appContext.classLoader, kernelVersion, logger)`。
6. `scan()` + `loadAll()`；装载失败记 warnings；成功实例交给 `kernel.installAll(plugins)`。
7. 发布 `State.Ready`，后台 `SourceRepository.bind(appContext, realKernel)`。

### 4.2.3 `importPackage(context, uri)`（SAF 导入）

- 仅接受 `.sasap` / `.zip`；复制到 `cache/plugin-imports/<timestamp>-<safeName>`。
- `PluginInstaller.install(packageFile, allowOverwrite = false)` → 扫描定位目录 → `dexLoader.load` → `kernel.installAll([plugin])`。
- 成功后：清除墓碑（`setBuiltinRemoved(..., false)`）；`retryPendingPlugins()` 补装之前因缺父/依赖失败的已装载插件并更新 warnings；`revision += 1` 刷新 UI；返回结果。
- 失败清理：`finally` 中若未提交，执行 `kernel.uninstall`、`dexLoader.unload`、`installer.uninstall`，并删除临时包。
- 锁外调用 `SourceRepository.onHostInstalled(hostId)` 恢复该 HOST 历史源配置。

### 4.2.4 `uninstallPlugin(context, pluginId)`

- 仅允许 `manifest.engine == "dex"`；`kernel.uninstall(pluginId)`（级联子树）→ `dexLoader.unload` → `installer.uninstall` 删除目录；同时清理每个子树 id 的 `disabled_plugin_ids` 记录。
- 若 id 存在于 `assets/plugins`，写入墓碑 `removed_builtin_ids`。
- `revision += 1`。

### 4.2.7 插件启停 `setPluginEnabled(context, pluginId, enabled)`

- 与导入/卸载共用 `operationLock`；调用 `kernel.setEnabled`（锁外回调）并更新 `dockbox_plugins_state/disabled_plugin_ids`，`revision += 1`。
- 启动时 `init` 在外部插件安装完成后调用 `applyPersistedDisabled`，保证「禁用-重启-仍禁用」；升级/导入后也按持久化记录恢复停用状态。
- 内核侧停用语义见 [02-architecture.md](02-architecture.md) 2.6：源、HOST 入口、扩展点绑定与子插件绑定全部隐藏，实例/数据保留，再次启用即时恢复。

### 4.2.8 市场安装与签名信任

- `prepareDownloadedPackage(context, file, displayName, expectedSha256)`：重新计算并校验 SHA-256，走与 SAF 导入相同的确认信息（含 `PluginSignature.VerifyResult` 与 `PluginTrustStore` 决策）。
- `importPreparedPackages(context, packages, allowKeyChange)`：按拓扑顺序批量调用 `importPreparedPackage`；任一失败清理剩余临时包并返回 `BatchImportOutcome(results)`。`importPreparedPackage` 在 `PreparedPackage.expectedSha256` 非空时强制再次校验 SHA-256，并执行 TOFU 换钥拦截（`allowKeyChange=false` 时 `KeyChanged` 直接失败）。
- `PluginTrustStore`（`plugin/PluginTrustStore.kt`）：内置默认官方公钥 `618343aac77a05df`；其他公钥首装记录到 `dockbox_plugin_trust`，同 id 换钥返回 `KeyChanged`，确认页要求勾选二次确认后才会覆盖记录。
- 签名/权限确认页：`ImportConfirmDialog` 展示签名状态、权限图标+说明、TOFU 状态与换钥复选框；批量确认由 `MarketPanel.BatchInstallDialog` 承担。
- 明文 HTTP：`Manifest` 使用 `networkSecurityConfig`（默认禁止明文）；`SourceRepository.importRaw` / `importFromUrl` 检测 http 域名写入 `CleartextAllowlist` 待确认并阻止导入；`CleartextPlatformBridge` 在 `SasaApp.onCreate` 安装，包装 OkHttp `Platform`，仅放行白名单域名。数据加密：`PersistentCookieJar` / `VeneraSourceStore` / `MihonCompatPrefs` / `source-configs/*.cfg` 使用 `SecretBox` / `EncryptedTextFile`，旧明文自动迁移。

### 4.2.5 预置插件墓碑与补装

- SharedPreferences：`dockbox_plugins_state` / `removed_builtin_ids`。
- `BuiltinPluginExtractor`：读取 `assets/plugins` 目录；跳过墓碑 id；已存在完整 `plugin.json` 的目录保留不覆盖；复制 `plugin.json`、`plugin.apk`、`classes.dex`（存在才复制），完成后设只读。
- `retryPendingPlugins`：把 `dexLoader.loadedPlugins()` 中尚未在 `kernel.installed()` 的实例再次 `installAll`，并移除已过期的启动警告。

### 4.2.6 `AndroidPluginContext`（内核上下文 Android 实现）

| 方法 | 实现 |
|---|---|
| `pluginDataDir(id)` | `filesDir/plugin-data/<sanitize(id)>`（与插件代码目录分离，升级保留；首次访问会把旧布局 `filesDir/plugins/<id>` 的非代码文件迁移过来） |
| `cacheDir()` | `appContext.cacheDir` |
| `log` | `Log.i("DockBox/Plugin", "[id] msg")` |
| `http()` | OkHttp 实现 `OkHttpPluginHttp`：connect 15s / read 20s / 跟随重定向，强制默认移动 UA |
| `config` / `putConfig` | SharedPreferences `sasa_plugin_config` |
| `registerSourceFactory` / `extensionsOf` / `childrenOf` / `parentManifestOf` / `manifestOf` / `runtime` | 转发到 `kernelRef` |
| `androidContext()` | 返回 `ApplicationContext` |

---

## 4.3 Python 远程客户端 `RemotePythonRuntime`

文件：`runtime/python/RemotePythonRuntime.kt`；同时实现 `PythonRuntimeService`（来自 `runtime-python-api`）与内核 `RuntimeService`：

- `id = "python"`、`name = "Python 运行时"`、`builtin = false`（表示可独立更新的外部组件）。
- `getService()`（`@Synchronized`）：
  - 已连接直接复用；
  - 若在主线程调用直接返回 `null`（`bindService` 回调在主线程，同步等待会死锁）；
  - 先 `PythonRuntimeProbe.inspect(appContext).compatible` 自检，不通过不等待；
  - `bindService(ComponentName("com.sasa.box.runtime.python", "...PythonRuntimeHostService"), connection, BIND_AUTO_CREATE)`，`CountDownLatch` 最多等 5 秒。
- 失败时 `unavailableMessage()` 给出具体原因：未安装 / 签名不一致 / 缺服务组件 / 版本过旧 / 无法连接。
- 代理所有方法（`start`、`loadSpider`、`invoke`、`proxyInvoke`、`t4Api`、`selfCheck`、`logs`、`clear`、`setConfig`、`setRecentPyKey`）到 `IPythonRuntime`，并通过 `PythonRuntimeCodec` 做 JSON 编解码。
- `close()` 解除绑定。

详细契约见 [06-runtime-python.md](06-runtime-python.md)。

---

## 4.4 内容源仓库 `SourceRepository`（UI 层单例）

文件：`ui/content/SourceRepository.kt`。负责源配置的导入、持久化、恢复与 UI 刷新，解析交给各 HOST 的 `SourceFactory`。

### 4.4.1 状态与持久化

- `revision: StateFlow<Long>`：UI 订阅以刷新源列表。
- SharedPreferences `dockbox_sources`：
  - `records`：`StoredRecord(hostId, engine, configFile)` 的 JSON 列表；
  - `disabled`：用户移除过的 source id 集合。
- 原始配置写入 `files/source-configs/<uuid>.cfg`；Mihon APK 下载到 `files/mihon-sources/`。
- `bind(context, kernel)`：绑定上下文并在后台线程 `runBlocking(Dispatchers.IO) { restoreAll() }`。

### 4.4.2 导入入口

| 方法 | 行为 |
|---|---|
| `factoriesOf(hostId)` | `(kernel.plugin(hostId) as? HostPlugin)?.sourceFactories` |
| `sourcesOf(type)` | `kernel.sourcesOf(type)` |
| `importRaw(hostId, engine, raw)` | 找到对应 engine 工厂 → `factory.createAll(raw)` → 逐个 `kernel.registerSource(it, hostId)` → 写配置文件与记录（并从 disabled 中移除这些 id）→ `revision += 1`。返回 `Outcome(ok, message, count)` |
| `importFromUri(hostId, engine, uri, displayName)` | `mihon`：复制 APK 到 `files/mihon-sources/<ts>-<safeName>` 再 `importRaw(path)`；其他 engine（含 `venera` 的 `.js`、`legado` JSON）：按 UTF-8 文本读取再 `importRaw(text)` |
| `importFromUrl(hostId, engine, url)` | `mihon`：OkHttp 下载 APK 到私有目录再 `importRaw(path)`；`venera`：下载 JS 文本后 `importRaw(hostId, "venera", text)`（离线可恢复）；其他：直接把 URL 作为 raw 交给工厂 |
| `importFromRepository(hostId, entry)` | 按 `entry.engine` 分发：`venera` 下载 JS 文本 → `importRaw(hostId, "venera", script)`；`mihon` 下载 APK 到私有目录 → `importRaw(hostId, "mihon", path)` |
| `remove(sourceId)` | `kernel.removeSource(sourceId)`；把 id 加入 disabled；刷新 revision |

### 4.4.3 扩展仓库（Mihon / Keiyoushi 与 Venera 官方仓库）

- 数据类 `RemoteExtension(name, packageName, lang, version, apkUrl, sources, nsfw, engine, description)`、`RemoteExtensionRepo(name, entries, engine)`。
- `fetchExtensionRepo(indexUrl, mirrorUrl?)`：按候选地址顺序尝试，自动识别三种索引格式：
  - Mihon 新版 `index.json`：`extensionList.extensions[]`，字段 `resources.apkUrl`、`sources[].language/name`、`contentWarning` 含 NSFW；
  - Mihon 旧版 `index.min.json`：顶层数组，`apk` 相对/绝对路径、`pkg`、`lang`、`version`、`nsfw=1`；
  - Venera `venera-configs/index.json`：顶层数组，字段 `name` / `fileName` / `key` / `version` / `description`，下载地址由索引 URL 所在目录拼接。
- 内置来源：`MihonSourceFactory.defaultRepository`（Keiyoushi）与 `VeneraSourceFactory.defaultRepository`（Venera 官方源仓库）；UI 按工厂 engine 切到对应默认仓库。
- 删除/恢复：`restoreRecord` 重新调用工厂 `createAll(raw)`，跳过 `disabled` 中的源 id。
- `onHostInstalled(hostId)`：热安装 HOST 后按其 hostId 过滤 `records` 恢复。

---

## 4.5 主导航与插件控制台（`ui/SasaBoxApp.kt`）

### 4.5.1 页面模型

```kotlin
private enum class DestinationKind { GENERAL, PLUGINS, MARKET, AGGREGATE, HOST }
private data class Destination(id, title, icon, kind, hostId?, contentType?)
```

- 固定页：通用、插件、市场（`__market`，见 `ui/MarketPanel.kt`）、聚合；市场页含三 Tab、索引设置、批量确认与下载进度。
- `SasaBoxApp` 用 `visibleManifests`（过滤停用 HOST）生成导航；控制台使用全部已装清单并显示启停开关（`PluginCard.enabled/onEnabledChange`）。

`buildDestinations(manifests, orderIds)` 生成：
- 固定页：`__general`（通用）、`__plugins`（插件）、`__aggregate`（聚合占位，功能未实现）；
- 每个 `HOST` 插件一个页面（图标按 `ContentType` 映射：VIDEO/LIVE→播放图标、COMIC→书籍、NOVEL→阅读、MUSIC→音乐）。
- 侧边栏顺序保存在 SharedPreferences，可通过抽屉编辑模式调整。

UI 结构：
- `ModalNavigationDrawer` + `Scaffold` + `HorizontalPager`（左右滑动切页）；顶部栏标题为当前页面标题。
- `SasaBoxApp()` 监听 `PluginBootstrap.state`：`Initializing` 显示 `BootStatus`，`Failed` 显示错误，`Ready` 展示主界面。
- 导航抽屉由 `ModalNavigationDrawer` + `SidebarContent` 承载；`HostBottomBar` 为每个 HOST 页面提供底部子导航（可上下滑动手势在 Tab 间切换）。

### 4.5.2 通用页 `GeneralPanel`

- 外观开关：动态取色（`UiSettings.updateDynamicColor`）、纯黑模式（`UiSettings.updatePureBlack`）。
- 关于：DockBox 版本（`BuildConfig.VERSION_NAME`）、内核版本、已装插件数、包名。
- 提示：抽屉内可调整侧边栏顺序。

### 4.5.3 插件控制台 `PluginDashboard`（`__plugins`）

- 导入按钮：通过 SAF 选择 `*/*`，调用 `PluginBootstrap.importPackage`。
- 启动警告卡片：展示 `ready.warnings`。
- **内置运行时服务**：`kernel.runtimes()` 列表；对 `id == "python"` 额外展示 `PythonRuntimeProbe.inspect(context)` 的状态（已安装版本/不兼容原因）、「重新检测」按钮；不兼容时提供「打开下载页」（指向 `https://github.com/TruE-aL/DockBox/releases/tag/nightly`）。
- **插件依赖树**：`buildTreeRows(manifests)` 生成带 `├─ / └─` 前缀的树形行。
- **已安装插件**：每项 `PluginCard` 展示 id/kind/版本/engine/描述/作者/扩展点等；仅 `engine == "dex"` 的插件显示卸载按钮，卸载前弹出确认对话框。

### 4.5.4 HOST 页面 `HostModule`

`hostSubTabs(type, customScreens)` 生成底部 Tab：

1. 发现（`HostDiscoverTab`）
2. 搜索（`HostSearchTab`）
3. 源管理（标签按内容类型显示「影视源 / 漫画源 / 书源 / 音源」，`HostSourcesTab`）
4. 设置（`HostSettingsTab`）
5. `HostUiProvider.customScreens()` 追加的原生页面（`HostCustomScreenView` 用 `AndroidView` 调 `screen.createView(context, pluginContext)`，异常回退为 TextView 错误提示）

`HostSettingsTab`：展示 HOST 清单卡片、卸载入口、`kernel.childrenOf(hostId)` 返回的已挂载子插件 id 列表。

### 4.5.5 主题与设置

- `Theme.kt`：`SasaBoxTheme(darkTheme, dynamicColor, pureBlack, content)`
  - Android 12+ 且开启动态取色 → `dynamicDark/LightColorScheme`；
  - 动态取色但系统 < 12 → `materialkolor.dynamicColorScheme(seedColor = SeedRed, style = TonalSpot)`；
  - 否则 `darkColorScheme()/lightColorScheme()`；
  - `pureBlack && darkTheme` 时映射为纯黑背景；
  - 状态栏/导航栏透明、图标深浅随主题。
- `UiSettings`：SharedPreferences `dockbox_ui` 保存 `dynamic_color`（默认 true）、`pure_black`（默认 false）与 `reader_mode`（`vertical` / `ltr` / `rtl`），Compose `mutableStateOf` 驱动重组。
- `Color.kt` / `Type.kt`：种子红与字体排版。

---

## 4.6 内容消费 UI（`ui/content/`）

### 4.6.1 `HostContent.kt`

| Composable | 职责 |
|---|---|
| `HostDiscoverTab(kernel, hostId, hostName, hostDescription, contentType, revision, onOpenSources)` | 读取 `SourceRepository.sourcesOf(contentType)`；顶部横向选择源；`source.home()` 拉取列表并展示卡片网格/列表；无源时展示 `EmptySourcesHint`（引导去导入源）；点击条目打开 `ContentDetailDialog`；`LaunchedEffect` 内对 `CancellationException` 重抛，切换源/刷新/离开页面时不把协程取消显示成错误 |
| `HostSearchTab(...)` | 汇总所有 `Capability.SEARCH` 源，`coroutineScope { sources.map { async(IO) { source.search(keyword, 1) } }.awaitAll() }` 并行搜索并合并结果；支持 IME 搜索键；点击进入详情 |
| `HostSourcesTab(kernel, hostId, contentType, revision, onOpenDiscover)` | 源管理页：按 `factory.engine` 渲染导入入口（`mihon` 文件/网络/仓库；`venera` 文件/网络/仓库；`legado` 文件/网络；`hipy` 地址/内联代码）；已导入源支持「设置/登录」与移除；仓库对话框按当前 engine 展示内置仓库（Keiyoushi 或 Venera 官方），支持浏览/搜索/安装与自定义仓库地址 |
| `ContentDetailDialog(kernel, source, item, onDismiss)` | 进入即拉取 `source.detail(item.id)` 与章节（优先 `detail.chapters`，否则 `source.chapters`）；展示封面（带 `coverHeaders`）、标题、副标题、来源、`metadata`、简介、标签、章节列表；点击章节打开 `ContentViewerDialog` 并传入 `kernel.contentViewProviderFor(source.id)`；加载失败提供重试 |
| `CoverImage(url, modifier, headers)`（在 `ContentViewer.kt`） | 通过 OkHttp 拉取并解码封面 Bitmap（支持请求头），带 Loading/Failed/Ready 三态 |

### 4.6.2 `ContentViewer.kt`

`ContentViewerDialog(source, item, chapters, initialIndex, onDismiss, customViewProvider)`：

- 先询问源的 HOST 是否通过 `HostContentViewProvider.createContentView` 提供自定义 View（漫画插件返回 `ComposeView` 阅读器，小说插件返回原生 `NovelReaderView`）：非空则用 `AndroidView` 全屏嵌入，宿主不再取 `source.content`；返回 null 或抛异常时回退通用查看器。
- 通用路径维护章节索引、加载态、错误、`payload` 与重试计数；切换章节时在 `Dispatchers.IO` 调 `source.content(item.id, chapter.id)`；保留顶栏 + `PayloadView`。
- `PayloadView(payload)` 按类型分发：

| 载荷 | 渲染器 | 实现 |
|---|---|---|
| `Images` | `ImagesViewer`（无自定义 View 时兜底） | `LazyColumn` 逐张解码；新版漫画阅读器已移入 `plugin-comic`，见 4.6.3 |
| `Text` | `TextViewer` | 未提供自定义阅读器时的通用兜底（如旧小说插件）：`isHtml=true` 用禁用 JS 的 WebView + `wrapHtml` 注入深/浅色样式；否则 `SelectionContainer + Text` 可滚动阅读 |
| `Video` / `Audio` | `VideoPlayer` | Media3 `ExoPlayer`：`DefaultHttpDataSource.Factory().setDefaultRequestProperties(headers).setAllowCrossProtocolRedirects(true)`；`.m3u8` 走 `HlsMediaSource`，其余 `DefaultMediaSourceFactory`；`PlayerView` 包装，`DisposableEffect` 中 prepare/release，底部显示错误 |
| `Web` | `WebViewer` | 开启 JS/DOM Storage 的 WebView；有 headers 时 `loadUrl(url, headers)` |
| `Empty` | — | 提示「源没有返回可显示的内容」 |

> `needProxy` 字段当前在 UI 中未消费（适配器会设置，但 `VideoPlayer` 直接用 `headers` 注入 ExoPlayer；本地代理能力尚未接入）。

### 4.6.3 插件内置阅读器（已迁出宿主）

- **漫画阅读器**：位置 `plugin-comic/src/main/java/com/sasa/box/plugin/comic/ui/ComicReader.kt`；`ComicHostPlugin` 实现内核 `HostContentViewProvider`，返回 `ComposeView`，宿主 `ContentViewerDialog` 只负责全屏嵌入原生 View。
- 模式：`ComicReaderSettings.readerMode` = `vertical`（纵向连续）/ `ltr`（左翻）/ `rtl`（日漫右翻）；顶部按钮循环切换，并通过 `PluginContext.config("host.comic.reader_mode")` 持久化。
- 翻页：点击左右 30% 区域、音量键（`Key.VolumeUp/Down`）、进度条跳页；左右区域在 `rtl` 下反向；中间轻点显示/隐藏控制栏。
- 手势：`detectTapGestures`（单击/双击缩放）与 `detectTransformGestures`（双指缩放 1x–4x、拖动）；缩放时禁用 Pager/LazyColumn 滚动并在离开页面时重置。
- 图片加载：`ReaderImageCache` 使用 OkHttp + `LruCache<PageImage>`，支持每页 `imageHeaders`、`resolveImage` 按需解析、`ImagePage.transform` 字节变换与 `onLoadFailed` 重试；下载请求会过滤 `Accept-Encoding` 并补齐默认 User-Agent；长图按约 4MB 切成竖向 tile 后用 Compose `Canvas` 仅提交可见 strip，避免 GPU 最大纹理限制导致的白带/错位；自动预加载当前页 ±1/±2，失败可重试；保持屏幕常亮。宿主 Manifest 开启 `usesCleartextTraffic=true` 以允许第三方源的 HTTP 请求。
- 手势：`detectTapGestures` 管点击/双击缩放；自定义 `awaitEachGesture` 仅在双指或已放大时消费拖动，1x 单指拖动交给 `LazyColumn`/`HorizontalPager`，修复长条漫无法纵向滚动。
- 章节：`ComicReaderRoute` 负责取图加载/重试与章节索引；上一章/下一章按钮、向后翻越边界自动切章、纵向模式末尾「下一章」按钮。
- **小说阅读器**：位置 `plugin-novel/src/main/java/com/sasa/box/plugin/novel/NovelReader.kt`；`NovelHostPlugin` 实现 `HostContentViewProvider`，返回原生 `NovelReaderView`（纯 framework View，不依赖 Compose）。支持章节切换与目录跳转、HTML/纯文本正文渲染、字号（14–30sp）与四套主题（白色 / 纸张 / 护眼 / 夜间）设置、滚动进度、章节内存缓存与相邻章节预取；设置持久化在 `PluginContext.config` 的 `host.novel.reader_font_sp` / `host.novel.reader_theme`。
- 说明：插件内部漫画用 `ComposeView`（`compileOnly` 引用宿主 Compose 运行时），小说用原生 View；内核契约仍是纯原生 `View`，宿主不再包含漫画或小说的专属阅读器代码，仅在插件未提供 Provider 时回退通用 `ImagesViewer` / `TextViewer`。

### 4.6.4 `SourceSettingsDialog.kt`（源设置与登录）

- 打开时调用 `source.accountState()` / `source.configFields()`，用通用表单展示：
  - 设置项：`TEXT` / `PASSWORD` / `MULTILINE` / `SWITCH` / `SELECT`，保存调用 `source.saveConfigField(key, value)`；分组标题来自 `SourceField.group`。
  - 登录：`SourceLoginMethod.PASSWORD`（账号/密码 → `login`）、`COOKIES`（按 `cookieFields` 生成输入框 → `loginWithCookies`）、`WEBVIEW`（打开 `WebLoginDialog`）。
- `WebLoginDialog`：全屏 WebView（JS/DOM Storage/第三方 Cookie）；`onPageFinished` 与 `onReceivedTitle` 回调 `source.checkWebLogin(url, title)` 自动判定；也可点「完成」手动触发。成功后读取 `CookieManager.getCookie(url)` 与 `window.localStorage`，调用 `source.completeWebLogin(url, cookies, localStorage)`。
- Mihon 源：设置项来自 `ConfigurableSource.setupPreferenceScreen`（`PreferenceDataStore` 转发到持久化的 `SharedPreferences`）；登录区域提供网页登录同步 Cookie，Cookie 存入 `MihonCookieStore` / `PersistentCookieJar`。
- Venera 源：设置项来自 `settings`；登录区域密码 / Cookie / 网页登录由 Venera 源脚本的 `account` 配置决定。

---

## 4.7 App Manifest 与权限

- 权限：`INTERNET`、`ACCESS_NETWORK_STATE`。
- 明文 HTTP：`android:networkSecurityConfig="@xml/network_security_config"`，base 禁止明文，仅 localhost / 127.0.0.1 放行；移除全局 `usesCleartextTraffic=true`。动态白名单经 OkHttp Platform 包装按 host 精确放行（WebView/HttpURLConnection 仍遵循系统策略）。
- 自定义签名权限：`com.sasa.box.permission.PYTHON_RUNTIME`（`protectionLevel="signature"`）并声明 `uses-permission`。
- `queries`：`<package android:name="com.sasa.box.runtime.python" />`（Android 11+ 包可见性）。
- Application：`.base.SasaApp`；单一 `MainActivity`（`configChanges` 覆盖常见配置变化）。
- 构建配置：`applicationId = "com.sasa.box"`，`minSdk = 24`，`compileSdk/targetSdk = 37`，`versionName = "0.1.0"`，`multiDexEnabled = true`；`ndk.abiFilters = [arm64-v8a, armeabi-v7a, x86_64]`（QuickJS 与 zstd-kmp 的 Android AAR 均含 x86_64，支持 CI emulator 冒烟）；debug 未混淆，release 开启 minify + shrinkResources（需配置固定签名）。ProGuard 保留 `okhttp3.internal.platform.**`、`CleartextPlatformBridge`、`CleartextAllowlist` 以支持反射替换 OkHttp Platform。
- `app/build.gradle.kts` 自定义构建期任务：
  - `copyTestPluginAssets` / `genTestPluginManifest` → 生成 `build/generated/testPluginAssets/plugins/addon.video.testfilter/{plugin.apk, plugin.json}`；
  - `copyTestHostAssets` → 复制 `plugin-test-host` APK 与 `plugin.json` 到 `build/generated/testHostPluginAssets/plugins/host.test/`；
  - `androidComponents.onVariants` 中给 `merge*Assets` 挂依赖；
  - 两个生成目录加入 `main.assets.directories`，因此预置测试插件随 APK 打包。

---

## 4.8 UI 文件定位

| 文件 | 核心内容 |
|---|---|
| `ui/SasaBoxApp.kt` | 主导航、侧边栏、通用页、插件控制台、市场、HOST 页面装配 |
| `ui/MarketPanel.kt` | 插件市场三视图、索引设置、批量确认与下载进度 |
| `market/*.kt` | 索引解析、兼容/更新过滤、依赖闭包、HTTP 缓存、下载校验、索引源配置 |
| `network/CleartextAllowlist.kt` / `CleartextPlatformBridge.java` | 明文白名单存储与 OkHttp Platform 桥接 |
| `plugin/PluginTrustStore.kt` | 签名公钥 TOFU 信任库 |
| `sasa-kernel/.../security/*.kt` | 权限枚举、Ed25519 签名校验、AES/GCM SecretBox/EncryptedTextFile、EncryptionHealth |
| `backup/*.kt` | `.dockbox-backup` 归档（BackupArchive）与 Android 导出/导入（BackupManager） |
| `download/*.kt` | downloader 扩展点消费方、内置离线下载、离线感知源包装 |
| `res/values-en/strings.xml` | 英文界面资源（默认中文在 `values/strings.xml`） |
| `ui/content/HostContent.kt` | 发现 / 搜索 / 源管理 / 详情 |
| `ui/content/ContentViewer.kt` | 统一查看器（文本/视频/Web 与 HOST 自定义内容 View 入口；无插件的图片兜底） |
| `ui/content/SourceSettingsDialog.kt` | 源设置与登录（密码/Cookie/WebView） |
| `ui/content/SourceRepository.kt` | 源导入、仓库索引解析（Mihon/Venera）、持久化恢复 |
| `plugin/PluginBootstrap.kt` | 初始化、导入/卸载、墓碑、补装、AndroidPluginContext |
| `runtime/python/RemotePythonRuntime.kt` | Binder 客户端 |
| `ui/theme/*.kt` | 主题、颜色、字体、UiSettings |
| `base/SasaApp.kt` | Application（含 QuickJS 初始化） |
| `ui/MainActivity.kt` | 唯一 Activity |

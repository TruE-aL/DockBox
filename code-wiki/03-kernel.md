# 03 · 内核模块 sasa-kernel

> 根目录：`sasa-kernel/src/main/java/com/sasa/box/kernel/`
> 依赖：`api()` 暴露 Coroutines、Gson、OkHttp（插件编译期可见），测试依赖 JUnit；不依赖 Android App、不依赖插件模块。可独立发布为 AAR（`com.sasa.box:sasa-kernel`，POM 许可证 AGPL-3.0）。

---

## 3.1 文件清单

| 文件 | 职责 |
|---|---|
| `SasaKernel.kt` | 内核注册中心：安装/拓扑、扩展点、树查询、运行时服务、源与工厂管理、卸载与资源清理 |
| `plugin/Plugin.kt` | 插件清单协议：`PluginKind`、`PluginManifest`（含 Gson 反序列化器）、`ExtensionPointDecl`、`SasaPlugin`、`HostPlugin`、`AddonPlugin`、`PluginContext`、`PluginHttp` |
| `plugin/HostUi.kt` | 第二层 UI 扩展：`HostUiProvider`、`HostCustomScreen` |
| `source/ContentSource.kt` | 统一内容源契约：`SourceMeta`、`ContentSource`、`SourceRepository`（仓库描述）、`SourceFactory`、`SourceConfig` |
| `model/Media.kt` | 类型中立模型：`ContentType`、`Capability`、`MediaItem`、`Chapter`、`MediaDetail`、`PagedResult`、`Filter`、`FilterValue`、`Subtitle` |
| `model/ContentPayload.kt` | 内容载荷：`Video` / `Images` / `Text` / `Audio` / `Web` / `Empty` |
| `extension/StandardExtensions.kt` | 7 个标准扩展点契约接口与 `ExtensionPointDecl` 常量、`ALL` 汇总 |
| `runtime/RuntimeService.kt` | 运行时服务抽象（非插件，不参与插件树/卸载） |
| `loader/PluginLoader.kt` | 加载器抽象：`InstalledPlugin`、`LoadedPlugin`、`PluginLoadError`、`PluginLoader` |
| `loader/DexPluginLoader.kt` | DEX 插件扫描 / 装载 / 批量装载 / 卸载，五条关键设计 |
| `loader/PluginInstaller.kt` | `.zip` / `.sasap` / `.dex` 包的解压、校验、原子安装与卸载 |

---

## 3.2 数据模型（`model/`）

### 3.2.1 `ContentType` 与 `Capability`

```kotlin
enum class ContentType { VIDEO, COMIC, NOVEL, MUSIC, LIVE }
// ContentType.of(raw) 忽略大小写解析

enum class Capability { HOME, CATEGORY, SEARCH, DETAIL, CHAPTERS, CONTENT, FILTER, LOGIN, COMMENT, SUBSCRIBE }
```

### 3.2.2 列表与详情模型

| 数据类 | 字段 |
|---|---|
| `MediaItem` | `id`、`title`、`cover?`、`subtitle?`、`description?`、`tags`、`extra: Map<String,String>`、`sourceId?`、`coverHeaders: Map<String,String>`（封面请求头） |
| `Chapter` | `id`、`title`、`order=0`、`group?`（卷/季/线路）、`extra` |
| `MediaDetail` | `item: MediaItem`、`chapters`、`chaptersReversed=false`、`metadata: Map<String,String>` |
| `PagedResult<T>` | `items`、`page`、`hasMore` |
| `Filter` / `FilterValue` | `key`、`name`、`values` / `value`、`name` |
| `Subtitle` | `url`、`lang?`、`title?` |

### 3.2.3 `ContentPayload`（sealed class）

| 子类 | 字段 | 语义 |
|---|---|---|
| `Video` | `url`、`headers`、`subtitles`、`line?`、`needProxy=false` | 播放直链/HLS 与请求头 |
| `Images` | `urls`、`headers`、`captions`、`needProxy=false`、`imageHeaders`、`resolveImage: (suspend (Int) -> ImagePage?)?` | 漫画/图集；支持每页请求头与按需解析（Venera `onImageLoad`） |
| `ImagePage`（辅助数据类） | `url`、`headers`、`transform: (suspend (ByteArray) -> ByteArray?)?` | 解析后的单张图片与可选字节变换（解密） |
| `Text` | `content`、`isHtml=false`、`nextId?` | 正文 |
| `Audio` | `url`、`headers`、`lyric?`、`durationMs=0` | 音频 |
| `Web` | `url`、`headers` | 交给 WebView 兜底（如 CatVod `parse=1`） |
| `Empty` | — | 无内容 |

辅助方法：
- `belongsTo(type)`: VIDEO/LIVE→Video、COMIC→Images、NOVEL→Text、MUSIC→Audio。
- `emptyFor(type)`: 返回对应类型的空载荷。

---

## 3.3 统一内容源契约（`source/ContentSource.kt`）

### 3.3.1 `ContentSource`

```kotlin
interface ContentSource {
    val id: String
    val name: String
    val contentType: ContentType
    val capabilities: Set<Capability>
    val meta: SourceMeta

    suspend fun home(): List<MediaItem> = emptyList()
    suspend fun category(categoryId: String, page: Int, filter: Map<String, String> = emptyMap()): PagedResult<MediaItem>
    suspend fun search(query: String, page: Int): PagedResult<MediaItem>
    suspend fun detail(itemId: String): MediaDetail? = null
    suspend fun chapters(itemId: String): List<Chapter> = emptyList()
    suspend fun content(itemId: String, chapterId: String): ContentPayload = ContentPayload.Empty
    suspend fun filters(): List<Filter> = emptyList()
    fun close() {}
    fun supports(capability: Capability): Boolean = capability in capabilities

    // 可选：源设置与登录（默认不支持）
    suspend fun configFields(): List<SourceField> = emptyList()
    suspend fun saveConfigField(key: String, value: String): Boolean = false
    suspend fun accountState(): SourceAccountState? = null
    suspend fun login(username: String, password: String): Result<String>? = null
    suspend fun loginWithCookies(values: Map<String, String>): Result<String>? = null
    suspend fun logout(): Result<Unit>? = null
    suspend fun checkWebLogin(url: String, title: String): Boolean = false
    suspend fun completeWebLogin(
        url: String, cookies: List<Pair<String, String>>, localStorage: Map<String, String>,
    ): Result<String>? = null
}
```

设计约定：
- 所有方法有默认实现，源按 `capabilities` 声明支持范围。
- 方法全为 `suspend`，源内部可自由切线程/协程。
- `SourceMeta.engine` 标识实现类型（`builtin` / `mihon` / `venera` / `legado` / `hipy` / `testhost` 等），`extra` 存放生态私有信息。
- 源设置与登录通过 `SourceField` / `SourceFieldType` / `SourceAccountState` / `SourceLoginMethod` 做通用抽象：Venera 暴露 settings 与 account，Mihon 暴露 `ConfigurableSource` 偏好与网页登录 Cookie 同步；UI 不感知具体引擎。

### 3.3.2 `SourceFactory`、`SourceConfig`、`SourceRepository`（描述）

```kotlin
interface SourceFactory {
    val engine: String
    val defaultRepository: SourceRepository? get() = null
    suspend fun create(config: SourceConfig): ContentSource?
    suspend fun createAll(raw: String): List<ContentSource> = emptyList()
}

data class SourceConfig(val key: String, val name: String? = null,
                        val contentType: ContentType? = null,
                        val raw: String, val extra: Map<String, String> = emptyMap())

data class SourceRepository(val id: String, val name: String,
                            val indexUrl: String, val mirrorUrl: String? = null,
                            val description: String? = null)
```

> 注意这里有两个同名概念：`sasa-kernel` 的 `SourceRepository` 是**数据类**（源仓库/扩展仓库描述）；`app` 的 `com.sasa.box.ui.content.SourceRepository` 是**单例对象**（源导入/持久化管理器）。二者用途不同，见 [04-app-host.md](04-app-host.md)。

---

## 3.4 插件协议（`plugin/Plugin.kt`）

### 3.4.1 生命周期接口

```kotlin
interface SasaPlugin {
    val manifest: PluginManifest
    fun onInstall(context: PluginContext) // 注册时调用一次，不应耗时
    fun onEnable() {}
    fun onDisable() {}
    fun onUninstall() {}
}

interface HostPlugin : SasaPlugin {
    val sourceFactories: List<SourceFactory>
}

interface AddonPlugin : SasaPlugin {
    fun provide(): Any // 必须实现父扩展点声明的接口契约
}
```

### 3.4.2 `PluginContext`（内核暴露给插件的能力）

| 方法 | 说明 |
|---|---|
| `pluginDataDir(pluginId)` | 插件私有目录（Android 实现为 `files/plugins/<sanitized>`） |
| `cacheDir()` | 全局缓存目录 |
| `log(pluginId, message)` | 日志 |
| `http(): PluginHttp` | 最小 HTTP 抽象：`get` / `post` / `getBytes`（均 suspend） |
| `config(key)` / `putConfig(key, value)` | 宿主配置读写 |
| `registerSourceFactory(factory)` | 主插件在 `onInstall` 中注册源工厂 |
| `extensionsOf(pluginId, pointId, cls)` | 查询某插件某扩展点上的实现列表（插件间纵向调用唯一途径） |
| `childrenOf(pluginId)` | 直接子插件 id |
| `parentManifestOf(pluginId)` / `manifestOf(pluginId)` | 只读清单，不暴露实例（避免跨 classloader 强转） |
| `runtime(id): RuntimeService?` | 获取宿主注册的运行时服务（默认 null） |
| `androidContext(): android.content.Context?` | 可选 Android Context（默认 null；Mihon 兼容层等需要） |

### 3.4.3 清单反序列化

- `PluginManifest.gson()` 返回注册了 `PluginManifestDeserializer` 的 Gson。
- 反序列化逻辑：必填字符串缺失或类型错误抛 `JsonParseException`；`kind` 转大写枚举；`contentType` 解析 `ContentType`；`extensionPoints`/`dependsOn` 缺省为空列表；`apiVersion` 默认 `PLUGIN_API_VERSION`；`engine` 默认 `"dex"`；`minKernel` 默认 `"1.0.0"`。
- `DexPluginLoader` 与 `PluginInstaller` 统一使用 `PluginManifest.gson()`，禁止另建 Gson。

### 3.4.4 原生 UI 扩展（`plugin/HostUi.kt`）

```kotlin
interface HostUiProvider {
    fun customScreens(): List<HostCustomScreen>
}

data class HostCustomScreen(
    val id: String,
    val title: String,
    val createView: (Context, PluginContext) -> View,
)
```

宿主 UI（`SasaBoxApp`）检测 HOST 是否同时实现 `HostUiProvider`，若实现则在底部导航追加页面并用 `AndroidView` 嵌入原生 `View`。不使用 Compose 契约，避免动态 DEX 插件与宿主 Compose 运行时 ABI 耦合。

---

## 3.5 注册中心 `SasaKernel`

### 3.5.1 内部状态

| 字段 | 类型 | 说明 |
|---|---|---|
| `plugins` | `LinkedHashMap<String, SasaPlugin>` | 已安装插件 |
| `bindings` | `HashMap<providerId, MutableMap<pointId, MutableList<Bound>>>` | 扩展点绑定（含顺序 `order`） |
| `children` | `LinkedHashMap<String, LinkedHashSet<String>>` | 父子树边 |
| `factories` | `LinkedHashMap<String, SourceFactory>` | engine → 工厂 |
| `pluginFactories` | `HashMap<pluginId, List<SourceFactory>>` | 插件注册的工厂，卸载清理用 |
| `sources` / `sourceOwners` | `LinkedHashMap` / `HashMap` | 已注册源及归属插件 |
| `runtimeServices` | `LinkedHashMap<String, RuntimeService>` | 内置/宿主运行时服务 |

所有方法围绕 `lock` 做同步；`kernelVersion` 默认 `"1.0.0"`（`var` 私有 set，可外部设置以支持测试）。

### 3.5.2 安装：`installAll(all: List<SasaPlugin>): InstallReport`

返回 `InstallReport(installed: List<String>, failures: List<InstallFailure>)`，`isSuccess = failures.isEmpty()`。

流程（`SasaKernel.kt`）：

1. **批内去重**：统计重复 id，重复的全部拒绝（不静默挑一个）。
2. **清单自检与已装检查**：`manifest.validate()` 失败 / id 已存在 → 记入 failures。
3. **迭代拓扑选择**（`while` + 多轮扫描）：
   - 计算 `allDeps = [parentId] + dependsOn`。
   - 有依赖在 `failedIds` 或不在 `knownIds` → 立即失败并移除；
   - 有依赖尚未满足 → 留到下一轮；
   - `minKernel > kernelVersion` → 失败；
   - `validateBinding(plugin, planned = accepted)` 校验 HOST/ADDON 接口类型、父插件与扩展点、契约类可解析且为接口、`maxBindings`；
   - 通过则加入 `accepted` 并把 id 加入 `available`。
   - 多轮仍无法满足的剩余项：报告「依赖关系存在环或无法满足」/「父子关系存在环或无法满足」。
4. **逐个提交**：`commit(plugin)`；若依赖其的插件已在 `commitFailed`，直接失败（隔离下游）；运行期异常只回滚当前插件。

**`commit(plugin)` 细节**：

- 先登记 `plugins[id]` 与 `children[parentId]`，使插件在 `onInstall` 中即可查询自身关系；
- `bindOne(plugin)`：取父插件声明的扩展点，加载契约类，调用 `addon.provide()` 并校验 `contractClass.isInstance(impl)`，再检查 `maxBindings` 后追加 `Bound` 并记日志「已挂载到 parent/point」；
- 调用 `plugin.onInstall(context)`；
- 若是 `HostPlugin` 且 `sourceFactories` 非空，记入 `pluginFactories[id]`；
- 调用 `onEnable()`（失败只记日志不阻断安装）；
- 任一环节抛异常：移除 `plugins/children/bindings` 中该插件痕迹，调用 `cleanupResources`（注销工厂 + 移除并关闭其归属源），若 `onInstall` 已开始则 `runCatching { plugin.onUninstall() }`，最终抛 `IllegalStateException("安装失败：...")`。

**`cleanupResources(pluginId, plugin)`**：
- 从 `pluginFactories` 与 `HostPlugin.sourceFactories` 收集工厂对象引用，按对象身份从 `factories` 中删除对应 engine；
- 找出 `sourceOwners[id] == pluginId` 的所有源，移除并 `close()`。

### 3.5.3 查询与扩展点

| 方法 | 说明 |
|---|---|
| `extensionsOf(providerId, pointId, cls)` | 取绑定实现（按 `order` 排序），类型不匹配的静默跳过 |
| `firstExtensionOf(...)` | 取第一个 |
| `extensionPointsOf(pluginId)` / `allExtensionPoints()` | 查询插件声明的扩展点总表 |
| `childrenOf(pluginId)` / `parentManifestOf(pluginId)` / `manifestOf(pluginId)` | 树查询 |
| `installed()` / `manifest(pluginId)` / `plugin(pluginId)` | 已装清单/实例 |
| `hostsOf(type)` | 按 `ContentType` 查 `HostPlugin` |
| `roots()` | 根插件清单 |
| `subtreeOf(pluginId)` | 含自身的整棵子树 id（递归） |

### 3.5.4 运行时服务

```kotlin
fun registerRuntime(service: RuntimeService) // 同名 id 覆盖
fun runtime(id: String): RuntimeService?
fun runtimes(): List<RuntimeService>
```

`RuntimeService`（`runtime/RuntimeService.kt`）只有 `id` / `name` / `version` / `description?` / `builtin=true` / `close()`。运行时服务不参与插件树、不能被卸载。当前实现：`RemotePythonRuntime`（app）+ `ChaquopyPythonRuntime`（runtime-python 进程内）。

### 3.5.5 源与工厂管理

```kotlin
fun registerSourceFactory(factory: SourceFactory)
fun sourceFactory(engine: String): SourceFactory?
fun engines(): List<String>

fun registerSource(source: ContentSource, ownerPluginId: String? = null)
fun sourcesOf(type: ContentType): List<ContentSource>
fun source(id: String): ContentSource?
fun removeSource(id: String) // 移除并 close()
```

### 3.5.6 卸载与启停

- `uninstall(pluginId): Boolean`：`subtreeOf(pluginId).drop(1).reversed()` 先叶子后根逐个 `uninstallOne`。
- `uninstallOne`：移除作为提供方的 `bindings[pluginId]`、作为挂载方的绑定、树边、`plugins`；`cleanupResources`；`runCatching { plugin?.onUninstall() }`。
- `setEnabled(pluginId, enabled)`：调用 `onEnable` / `onDisable`，失败记日志。
- `compareVersion(a, b)`：按 `.` / `-` / `+` 切分数字段比较（`1.2.10 > 1.2.9`）。

---

## 3.6 DEX 加载器 `DexPluginLoader`

构造参数：`pluginRoot`（`files/plugins`）、`optRoot`（`codeCacheDir/dexopt`）、`hostClassLoader`、`kernelVersion`、`logger`。

### 3.6.1 五条设计原则（注释与实现一致）

1. **父 classloader 必须是宿主**：`DexClassLoader(..., parent = hostClassLoader)`，否则插件里的 `SasaPlugin` 是另一个类，`is SasaPlugin` 失败。
2. **每个插件独立 classloader**：插件之间不能互相引用；协作走扩展点。
3. **dex 必须 `setReadOnly()`**：Android 安全策略要求。
4. **优化目录按插件隔离**：`optRoot/sanitize(pluginId)`，避免 oat 缓存争抢；卸载时删除该目录。
5. **清单先校验再装载**：`manifest.validate()` + `minKernel` 双重拦截。

### 3.6.2 关键方法

| 方法 | 行为 |
|---|---|
| `scan(): List<InstalledPlugin>` | 遍历 `pluginRoot` 子目录；必须有 `plugin.json`；解析失败跳过；代码文件优先 `classes.dex`，否则取目录内首个 `.apk`/`.jar` |
| `load(plugin): LoadedPlugin` | 若同 id 同 version 已装载则复用；版本变化先 `unload`；校验清单与 `minKernel`；仅支持 `engine == "dex"`；创建 classloader；加载 `entryClass`；反射无参构造；校验 `is SasaPlugin`；缓存并记录日志 |
| `loadAll(plugins)` | 逐个 `runCatching`，返回 `(成功列表, 失败(id→原因)列表)` |
| `unload(pluginId)` | 移除缓存与 classloader 引用，删除该插件优化目录 |
| `loadedPlugins()` | 当前内存中已装载插件 |
| `sha256(file)`（companion） | 计算文件 SHA-256 |

### 3.6.3 错误模型

`PluginLoadError`（`loader/PluginLoader.kt`）：`ManifestRejected`、`KernelTooOld`、`UnsupportedEngine`、`DexMissing`、`EntryClassMissing`、`EntryClassNotPlugin`、`InstantiationFailed` 等；对应参数见 `PluginLoadError` 定义。

---

## 3.7 插件安装器 `PluginInstaller`

构造参数 `pluginRoot`、`logger`；使用 `PluginManifest.gson()`。

### 3.7.1 支持的包格式

- `.zip` / `.sasap`：zip 根目录含 `plugin.json` + `classes.dex` 或 `plugin.apk`（任意 `.apk`）。
- `.dex`：裸 dex，复制为 `classes.dex`，目录内仍需提供 `plugin.json`。

### 3.7.2 `install(packageFile, expectedSha256?, overrideId?, allowOverwrite = true)`

流程：

1. 校验文件存在；若提供 `expectedSha256`，与 `DexPluginLoader.sha256` 忽略大小写比较。
2. 解压/复制到 `pluginRoot/.staging-<timestamp>`；`unzip` 防 zip slip（拒绝以 `/` 开头或包含 `..` 的条目）。
3. 读取并校验 `plugin.json`（`manifest.validate()`）。
4. 目标目录 `pluginRoot/sanitize(pluginId)`：已存在时若 `allowOverwrite=false` 抛 `InstallError("已安装；外部导入不会覆盖现有版本")`，否则删除旧目录。
5. `renameTo` 原子移动，失败退化为递归复制后删除 staging。
6. 任意异常清理 staging 并包装为 `InstallError`；成功返回 `Result(pluginId, version, dir)`。

`uninstall(pluginId)`：目录不存在返回 false；恢复可写后递归删除。

> `PluginBootstrap.importPackage` 调用 `install(..., allowOverwrite = false)`，因此应用内 SAF 导入**不允许覆盖同 id 已安装插件**。

---

## 3.8 内核单测（`sasa-kernel/src/test/.../SasaKernelTest.kt`）

共 20 个 `@Test` 用例，覆盖：
- Gson 反序列化默认值填充、默认 engine=`dex`、错误类型/未知 contentType/不支持 apiVersion 拒绝；
- 子插件缺父被拒但兄弟仍可装、父已装后子可装、嵌套扩展点整树可查；
- `provide()` 返回错误类型拒绝、契约类不存在/非接口拒绝、未知扩展点拒绝、`maxBindings` 上限；
- `onInstall` 失败回滚树边/绑定/已注册工厂与源；
- 批内重复 id 全部拒绝、重复安装已装 id 拒绝、缺失依赖与依赖环均显式失败；
- `minKernel` 版本门槛、`compareVersion` 数值段排序；
- HOST 安装调用 `onEnable`、卸载清理归属源与工厂；
- 运行时服务与插件分开注册。

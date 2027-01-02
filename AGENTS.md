# AGENTS.md

> 本文件面向所有接手本仓库的 AI agent 与人类开发者。
> 读它只需要 10 分钟，但能省掉你半天踩坑。
>
> **最后更新**：2027-01-02（P1：插件市场、Ed25519 签名/权限、锁外生命周期、Keystore 加密与明文白名单、插件启停）

---

## 0. 三十秒速览

| 问题 | 答案 |
|---|---|
| 这是什么 | **sasaBox / DockBox** —— Android 手机端「多内容类型 + 插件化」超级应用 |
| 技术栈 | Kotlin + Jetpack Compose + Gradle 9.8.2 + AGP 9.4.1 + Kotlin 2.4.21 |
| 仓库地址 | `https://github.com/TruE-aL/DockBox`（**注意：仓库已从 `sasaBox` 改名为 `DockBox`**） |
| 编辑代码路径 | Termux / ZeroTermux 侧的工作副本（轻，只改代码不构建） |
| 构建代码路径 | `/root/work/avbox`（Operit Ubuntu 容器，Android SDK + aarch64 aapt2 在那） |
| 当前状态 | 内核 + UI + DEX 插件真机链路已跑通；Mihon 源 APK 兼容性尚未验证（见 §7） |
| 最要紧的事 | 别把 AVBox 的旧代码当参考，它已被删除，只在 `backup-avbox-full` 分支 |

### 一句话架构

> **内核不认识任何具体媒体**，只认 `ContentSource` 接口。视频/漫画/小说/音乐全部是**主插件**；给主插件加功能的是**子插件**。层级由 `parentId` 自然形成一棵树，不限层数。

---

### UI 设计系统（Compose 原生 Material 3 + Venera 交互范式）

- 宿主全部界面使用 **Compose 原生 Material 3**（`MaterialTheme` + `dynamicLightColorScheme/dynamicDarkColorScheme`；自定义色用 materialkolor `TonalSpot`），
  交互范式参考 **Venera-Next（GPL-3.0）**（只借鉴交互与布局，不复制 Dart）。
- **禁止自建视觉令牌体系**：不新增 `Calm*`/自定义色板/形状/密度令牌；颜色只能取自 `MaterialTheme.colorScheme`，
  页面外禁止 `Color(0x...)` 字面量（`tools/check-ui-colors.sh` 门禁）。`sasa-ui` 模块已整体删除。
- 主题源只有两项：`wallpaper`（跟随壁纸，Android 12+ 动态取色，低版本 M3 默认方案）与 `custom`（自定义颜色，materialkolor 派生）；
  旧六种子值在 `sanitizeThemeSource` 统一迁移为 `wallpaper`；`UiSettings` 保存 `themeSource` / `customAccent` / `libraryLayout` /
  `pureBlack` / `edgeOnlyPageSwipe`（无 density；旧备份中的 density 忽略，旧 themeSource/libraryLayout 可恢复）。
- 导航：手机（<600dp）无底栏：底部常驻手柄 `BottomNavHandle`（44dp + 当前页标题，点击或上拉打开底部抽屉配置 `PullDrawerPanel(edge=BOTTOM)`），
  与顶栏下拉/☰ 打开的顶部抽屉 `PullDrawerPanel(edge=TOP)` 共享同一套 `PullDrawerState` / 抽屉内容，两个抽屉互斥（打开一个先关另一个）；
  底部手势只在手柄区域识别且系统手势条不参与，内容区上拉不打开。
  600–1300dp 左侧收起 `NavigationRail`；≥1300dp 左侧扩展导航；宽屏点击切页不翻页；☰ 在宽屏隐藏。
  `HorizontalPager` 参数（`beyondViewportPageCount=1`、`pageSpacing=56dp`、`PagerSnapDistance.atMost(1)`、`snapPositionalThreshold=0.12f`）
  与 `edgeOnlyPageSwipe` 只影响手机形态，不得改动。
- 组件行为约定：顶栏滚动折叠用 `LargeTopAppBar` + `exitUntilCollapsedScrollBehavior`；HOST 四子 Tab 在顶部 `ScrollableTabRow`；
  搜索用 `DockSearchBar` 全屏搜索态（返回键先收起搜索态）；书架/历史/发现封面统一 `DockBoxCover` + 详情/画廊双模式
  （`libraryLayout = comfortable | gallery | list`，`compact` 仅作历史兼容）；长列表右侧 `DockScrollbar`（只消费纵向拖拽）；
  操作反馈统一 Snackbar（`LocalUiNotice`），危险确认用 `AlertDialog`，禁止 Toast。
- 插件主题读取走 `plugin-ui-bridge` 的不可变 `PluginThemeSnapshot`（从 `MaterialTheme.colorScheme` 派生，零 Compose 依赖），
  详见 `docs/PluginUiBridge.md`；宿主 `DockBoxTheme` 在 `SideEffect` 更新快照，不改内核契约。
- 页面文件 ≤500 行：市场拆为 `MarketPanel` / `MarketEntrySection` / `MarketDialogs`，诊断拆为 `DiagnosticsUi` / `DiagnosticsEntryCard`；
  聚合拆为 `AggregatePanel` / `AggregateSections` / `AggregateSearch` / `AggregateComponents`。

## 1. 目录地图

```
/root/work/avbox
├── sasa-kernel/          ⭐ 内核：不依赖 app，可独立发布为 AAR
│   └── src/main/java/com/sasa/box/kernel/
│       ├── model/            Media.kt / ContentPayload.kt      内容模型（类型中立）
│       ├── source/           ContentSource.kt                  统一源接口 + SourceFactory
│       ├── plugin/           Plugin.kt                         清单、生命周期、树形模型
│       ├── extension/        StandardExtensions.kt             7 个标准扩展点
│       ├── loader/           DexPluginLoader.kt                跨 classloader 装载
│       │                     PluginInstaller.kt                zip/sasap/dex 安装
│       │                     PluginLoader.kt                   加载器抽象
│       └── SasaKernel.kt     注册中心（安装/拓扑排序/扩展点查询/卸载）
│
├── plugin-comic/         ⭐ 漫画主插件（HOST）
│   └── src/main/
│       ├── java/com/sasa/box/plugin/comic/  ComicHostPlugin.kt / MihonSourceAdapter.kt
│       │   ├── venera/                      Venera JS 源引擎（QuickJS + 桥接 + 适配器）
│       │   └── network/                     PersistentCookieJar（Mihon / Venera 共用持久 Cookie）
│       ├── java/eu/kanade/tachiyomi/        ⚠️ Mihon 兼容层（重建，非引用）
│       └── venera/                          Venera init.js（GPL-3.0）与 DockBox 辅助 JS
│           ├── source/Source.kt          Source / CatalogueSource / HttpSource
│           ├── source/model/Models.kt    SManga / SChapter / Page / Filter 系列
│           └── network/NetworkHelper.kt
│
├── plugin-novel/         ⭐ 小说主插件（HOST，外部 .sasap）：完整 Legado 引擎（Rhino JS / JsonPath / XPath / 正则）+ 内置阅读器
├── plugin-video-zero/    影视主插件（HOST）：CatVod / hipy 源适配，依赖内置 Python 运行时服务
├── runtime-python/       ⭐ 内置运行时服务：Chaquopy CPython 3.11 + pyc 资源 + Python 桥接
├── pyramid/              归零box Python 层的明文重建源码（由 runtime-python 引入）
├── plugin-test-filter/   子插件（ADDON），用于验证 DEX 跨 classloader 装载
│
├── sasa-kernel/src/test/ 内核单测（SasaKernelTest.kt，18 个用例）
│
├── app/                  ⭐ 宿主：单 Activity + Compose
│   └── src/main/java/com/sasa/box/
│       ├── base/SasaApp.kt               Application，后台线程初始化内核
│       ├── plugin/PluginBootstrap.kt     释放 assets 插件 + 扫描已下载插件
│       ├── ui/MainActivity.kt
│       ├── ui/SasaBoxApp.kt              Scaffold + 底部导航（由已装 HOST 动态生成）
│       └── ui/theme/                     Color.kt / Theme.kt / Type.kt（借鉴 AVBox）
│
├── docs/PluginRepo.md    分仓库方案（内核发布 + 插件独立仓库）
├── build-local.sh        ⭐ ARM aarch64 本地构建脚本（详见 §5）
└── .github/workflows/
    ├── build.yml         CI：构建 + 可选自动发 Release
    └── publish-kernel.yml 打 tag 时发布内核到 GitHub Packages
```

### ⚠️ 三个容易踩的陷阱

1. **签名材料不随仓库分发**。`.key/`、keystore 和 `RELEASE_*` 属性已移出仓库；
   正式签名应通过 CI Secrets 或本地未跟踪配置注入。
2. **`AGENTS.md` 曾被 AVBox 版覆盖过**，旧版引用 `skill/SKILL.md`（已删除）。若你看到别的文档提到 `skill/`，那是过期的。
3. **`local.properties` 是本机路径**，不进 git。换机器要重新生成（`build-local.sh` 会自动做）。

---

## 2. 架构不变量（改代码前必读）

### 2.1 依赖方向（不可逆）

```
app  ──→  plugin-comic  ──→  sasa-kernel
 │                              ↑
 └──────────────────────────────┘
```

- **`sasa-kernel` 绝对不能依赖 `app`**。这是它可独立发布为 AAR 的前提。
- 插件可以依赖内核，**不能依赖 `app`**（否则分仓库后编译不过）。
- 插件之间**不能互相依赖**。要协作就走扩展点。

### 2.2 插件的两种依赖声明（极易搞错）

| 插件形态 | 声明方式 | 判据 |
|---|---|---|
| 编译期内置（如 `plugin-comic` 由 app 直接引用） | `implementation(project(":sasa-kernel"))` | 不经过 `DexClassLoader` |
| 运行时动态装载（如 `plugin-test-filter` 的 APK） | `compileOnly(project(":sasa-kernel"))` | **经过 `DexClassLoader`** |

**判据只有一条：是否经 `DexClassLoader` 加载。** 是则必须 `compileOnly`，否则宿主和插件里会出现两份 `SasaPlugin` 类，`is` 判断失败。

### 2.3 树形插件模型

```kotlin
PluginKind { HOST, ADDON }   // 只区分「是否是 UI 顶层入口」，不限制嵌套层数
```

层级完全由这两个字段表达：

```kotlin
val parentId: String?         // 父插件 id，null 表示根
val extensionPointId: String? // 挂在父插件的哪个扩展点上
```

`PluginManifest.validate()` 会校验：
- `HOST` 必须有 `contentType`
- 有 `parentId` 就必须有 `extensionPointId`
- `parentId` 不能指向自己
- `engine == "dex"` 时必须有 `entryClass`

三层示例：

```
host.comic                      漫画模块（HOST）
  └─ addon.comic.translate      翻译路由层（ADDON，挂 translate 扩展点）
       └─ addon.translate.baidu 具体 API 实现（ADDON）
```

中间层的价值：**宿主只依赖 `Translator` 接口**，中间层负责路由/缓存/降级，叶子只调具体 API。

`SasaKernel.installAll()` 会同时做**依赖拓扑排序**和**父子排序**；`uninstall()` 用 `subtreeOf()` **级联卸载**。

### 2.4 7 个标准扩展点（`StandardExtensions.kt`）

| 常量 | id | 用途 |
|---|---|---|
| `TRANSLATE` | `translate` | 翻译 |
| `IMAGE_ENHANCE` | `image.enhance` | 图片增强/超分 |
| `CONTENT_FILTER` | `content.filter` | 内容过滤/去广告 |
| `SEARCH_RANK` | `search.rank` | 搜索结果重排 |
| `DOWNLOADER` | `downloader` | 下载器 |
| `PAYLOAD_POST` | `payload.post` | 内容载荷后处理 |
| `SOURCE_ADAPTER` | `source.adapter` | 源适配 |

新增扩展点时，**必须在主插件里也声明**（任意插件都可声明 `extensionPoints`）。

### 2.5 Mihon 兼容层：三个二进制兼容红线

`plugin-comic` 里重建了 `eu.kanade.tachiyomi.*`，目的是让 **Mihon 源 APK 零修改运行**。三条铁律，违反任意一条都会在运行时炸：

| 红线 | 错误做法 | 后果 |
|---|---|---|
| `*Parse` 参数类型 | 用 `Any` 代替 `okhttp3.Response` | `AbstractMethodError` |
| `SManga` / `SChapter` 继承关系 | `SManga : SChapter()` | 与 Mihon 不一致，字段错位 |
| `DexClassLoader` 父加载器 | 传 `null` 或不传宿主 | `NoClassDefFoundError`（找不到 `HttpSource`） |

正确写法（`SManga` 与 `SChapter` **平级**）：

```kotlin
open class SManga { /* ... */ }
open class SChapter { /* ... */ }
```

### 2.6 DEX 加载器五条设计（`DexPluginLoader.kt`，注释里也有）

1. **父 classloader 必须传宿主** —— 否则插件里的 `SasaPlugin` 是"另一个类"
2. **每插件独立 classloader** —— 插件间不能互相引用
3. **dex 必须 `setReadOnly()`** —— 否则 Android 14+ 加载失败
4. **优化目录按插件隔离** —— 避免 oat 文件争抢
5. **清单自检 + `minKernel` 双重拦截** —— 单插件失败不影响其他

### 2.7 插件清单反序列化：统一走 `PluginManifest.gson()`

`PluginManifest` 的 `extensionPoints`、`dependsOn` 等字段是 Kotlin 非空集合，
默认值是构造器参数。Gson 通过 `Unsafe` 创建对象时会**绕过构造器默认值**，
JSON 里省略这些字段时它们会变成 `null`，随后触发：

```text
Parameter specified as non-null is null:
CollectionsKt.collectionSizeOrDefault
```

因此 `DexPluginLoader` 和 `PluginInstaller` 都必须使用
`PluginManifest.gson()`，不能各自 `GsonBuilder().create()`。
给清单新增可选字段时，也要同步更新 `PluginManifestDeserializer`。

### 2.8 运行时服务（方案 A：独立侧载 APK）

Python 运行时已从主 App 拆出，不再是内置编译模块，也不是普通插件：

- `:runtime-python-api`：轻量契约模块（`PythonRuntimeService` + AIDL `IPythonRuntime` + `PythonRuntimeCodec`），
  不依赖 `sasa-kernel`、不包含 Chaquopy；主 App 与 `plugin-video-zero` 都只依赖它。
- `:runtime-python`：独立 `applicationId=com.sasa.box.runtime.python` 的 APK，是唯一应用 Chaquopy 的模块
  （CPython 3.11 + pip + pyc，arm64-v8a）；通过 `PythonRuntimeHostService` 暴露 AIDL，受签名权限
  `com.sasa.box.permission.PYTHON_RUNTIME` 保护。
- 主 App 不再依赖 Chaquopy、不再声明 `abiFilters arm64-v8a`，APK 不含 `libpython`/pyc。
- `PluginBootstrap` 注册 `RemotePythonRuntime`（`app/.../runtime/python/RemotePythonRuntime.kt`），
  它同时实现 `PythonRuntimeService` 与内核 `RuntimeService`（`builtin=false`）；首次调用时通过
  `bindService` 连接显式组件 `com.sasa.box.runtime.python/.PythonRuntimeHostService`，Binder 调用是同步的，
  因此只能在后台线程调用（主线程调用会直接返回不可用）。
- app manifest 声明了 `<permission ... protectionLevel="signature">`、对应 `uses-permission`，以及
  `<queries><package android:name="com.sasa.box.runtime.python"/></queries>`。
- 主 App 用 `PythonRuntimeProbe.inspect(context)` 识别运行时：包是否存在、versionCode >= `MIN_VERSION_CODE`、
  服务组件是否存在、`checkSignatures` 与主程序一致；控制台运行时卡片展示状态并支持重新检测/打开下载页，
  `RemotePythonRuntime` 绑定前也会先做同样检查，失败时给出具体原因。
- 两个 APK 必须同一次构建/同一签名（CI 同时构建 `:app:assembleDebug` 与 `:runtime-python:assembleDebug`）；
  CI 产物同时上传并发布这两个 APK。
- 约束：Chaquopy 只能在运行时 APK 的构建期打包；Python 版本锁 3.11（匹配 pyc magic `a70d0d0a`），
  升级 pip 依赖或解释器需重发运行时 APK，主 App 不受影响。

### 2.9 主插件热插拔与第二层 UI 扩展

- HOST 插件入口必须**无参构造**，依赖统一从 `onInstall(context)` 的 `PluginContext` 获取
  （例如 `context.runtime("python")` 取 Python 运行时服务），这样同一套代码既可作为
  内置插件，也可打包成外部 DEX 插件。
- 内核按插件归属管理资源：`registerSource(source, ownerPluginId)` 记录归属，
  `uninstall` 时注销该 HOST 的 `SourceFactory` 并移除、`close()` 名下所有源；
  安装失败回滚同样清理。新增 HOST 时不要绕过 `SourceRepository` 直接写死源引用。
- `PluginBootstrap` 在外部插件导入成功后调用 `SourceRepository.onHostInstalled(hostId)`
  恢复该宿主此前保存的源配置；重启时由 `SourceRepository.bind` 统一恢复。
- 第二层原生 UI：HOST 可选实现 `HostUiProvider`（`sasa-kernel/.../plugin/HostUi.kt`），
  返回 `HostCustomScreen`（原生 `View` 工厂），宿主在底部导航追加页面并用 `AndroidView` 嵌入。
  不采用 Compose 契约，避免动态 DEX 插件与宿主 Compose 运行时 ABI 耦合。
- 示例：`:plugin-test-host` 产出 `host.test`（HOST + 自定义 View 页面）；
  `:plugin-test-host:packageSasap` 生成可导入的 `.sasap`，APK 也会把它打进 assets 便于真机验证。
- 限制：Android 无法可靠卸载已加载的 DEX 类，热替换/升级仍建议重建 classloader 或重启进程。
- 预置插件卸载持久化：`BuiltinPluginExtractor` 会跳过 `removed_builtin_ids`（SharedPreferences
  `dockbox_plugins_state`）中的 id，已有完整插件目录也不再覆盖；`uninstallPlugin` 对 assets 预置插件写入墓碑，
  `importPackage` 成功后清除墓碑，避免卸载后重启又出现。

---

### 2.10 内核冻结与发版流程（v0.1.0 起）

- **兼容承诺（`PluginManifest.apiVersion = 1`）**：
  - 新增**可选**清单字段（带默认值或可空）、新增扩展点常量、新增带默认实现的接口方法：**不升 `apiVersion`**；清单字段必须在 `PluginManifestDeserializer` 中显式归一化默认值。
  - 破坏性变更（删除/改名/改签名/改语义/二进制布局变化）必须升 `apiVersion`，并在 `PluginManifest.validate()` / `DexPluginLoader` 拒绝超出支持范围的清单；主仓与插件仓库同步记录迁移说明。
- **分仓库边界**：主仓 `:sasa-kernel` 是唯一内核来源；`plugin-comic` / `plugin-novel` 已迁至 `TruE-aL/DockBox-plugins`，通过 `compileOnly("com.sasa.box:sasa-kernel:<ver>")` 引入内核，不得依赖 `app`；插件包仍为 `.sasap`/`.zip`（`plugin.json` + `plugin.apk`/`classes.dex` + 可选 `SIGNATURE`）。
- **发版流程**：
  1. 主仓内核变更合并 `main`，CI 全绿（`:sasa-kernel:testDebugUnitTest` 必须通过）。
  2. 打 tag `v<semver>`（当前首个冻结版本 `v0.1.0`）；`publish-kernel.yml` 以 `-PsasaVersion=<tag>` 执行 `:sasa-kernel:publish` 发布到 GitHub Packages（`com.sasa.box:sasa-kernel`，`packages: write`）。
  3. 插件仓库 `DockBox-plugins` 将 `gradle.properties` 的 `sasaKernelVersion` 升级到同一版本并运行 CI；构建、测试、用 Secret `DOCKBOX_PLUGIN_SIGNING_KEY` 签名 `.sasap`、发布 Release、自动更新 `market.json`。
  4. 应用内市场索引沿用 `https://raw.githubusercontent.com/TruE-aL/DockBox-plugins/main/market.json`；插件包 `sha256` 强校验与 Ed25519 签名规范（`code-wiki/05-plugins.md` 5.5）随 apiVersion=1 一并冻结，变更签名/摘要规范需升签名规范版本并保留旧验签路径。
- **签名私钥纪律**：`DOCKBOX_PLUGIN_SIGNING_KEY` 只存 GitHub Actions Secrets（主仓与插件仓库各一份），CI 仅写入临时文件并在步骤结束删除；禁止打印、禁止提交到仓库或文档。

---

## 3. 关键 API 速查

### 3.1 `ContentSource`（插件实现的核心接口）

```kotlin
interface ContentSource {
    val id: String
    val name: String
    val contentType: ContentType
    val capabilities: Set<Capability>
    val meta: SourceMeta

    suspend fun home(): List<MediaItem>
    suspend fun category(page: Int, filter: FilterValue?): PagedResult<MediaItem>
    suspend fun search(query: String, page: Int): PagedResult<MediaItem>
    suspend fun detail(itemId: String): MediaDetail?
    suspend fun chapters(itemId: String): List<Chapter>
    suspend fun content(itemId: String, chapterId: String): ContentPayload
    suspend fun filters(): List<Filter>
    fun close()
    fun supports(capability: Capability): Boolean
}
```

所有方法都有默认实现，**按能力实现即可**（比如漫画源不用管 `category`）。

### 3.2 `ContentPayload`（类型中立的分发核心）

```kotlin
sealed class ContentPayload {
    data class Video(...)   // 视频流 + 字幕 + 请求头
    data class Images(...)  // 图片列表（漫画）
    data class Text(...)    // 纯文本（小说）
    data class Audio(...)   // 音频
    data class Web(...)     // 兜底：交给 WebView
    data object Empty
}
```

### 3.3 `SasaKernel` 主要方法

```kotlin
kernel.installAll(list)                       // 安装（自动拓扑 + 父子排序）
kernel.uninstall(pluginId)                    // 级联卸载整棵子树
kernel.setEnabled(pluginId, enabled)
kernel.hostsOf(ContentType.COMIC)             // 某类型的 HOST 插件
kernel.roots()                                // 根插件清单
kernel.installed()                            // 全部已装清单
kernel.extensionsOf(providerId, pointId, cls) // 查扩展点实现
kernel.childrenOf(pluginId) / subtreeOf(id)   // 树查询
kernel.registerSourceFactory(factory)
kernel.sourcesOf(ContentType.VIDEO)
```

### 3.4 枚举取值

- `ContentType`: `VIDEO` `COMIC` `NOVEL` `MUSIC`
- `Capability`: `LIVE` `HOME` `CATEGORY` `SEARCH` `DETAIL` `CHAPTERS` `CONTENT` `FILTER` `LOGIN` `COMMENT` `SUBSCRIBE`

---

## 4. 构建

### 4.0 标准开发流程：本地改，容器编，GitHub 传

**Android 构建吃内存和 aarch64 工具链，不要在 Termux 侧构建。** 固定流程：

1. **本地（Termux / ZeroTermux）**：只改代码，`git add -A && git commit && git push origin main`。
   本地不跑 Gradle（要跑也就跑 `:sasa-kernel:testDebugUnitTest` 这种纯 JVM 的）。
2. **容器（Operit Ubuntu，`/root/work/avbox`）**：`git pull --ff-only` 拉最新代码，
   在容器里构建 + 跑测试（见 §4.2）。
3. **GitHub**：既是两地同步通道，也是云端 CI 的触发点（见 §4.1）。

容器内定位就是「Android SDK + aapt2 + 构建/测试环境」，不是唯一的代码作者；
两边都以 `origin/main` 为准，避免手工互相拷文件导致 diff 分散。

用到的工具：

- Termux → 容器：`operit-container` skill 的 helper（`status` / `run` / `put` / `get` / `tmux-*`）。
- 容器 → Termux：反向拉代码走 `git pull`；传单个文件用 helper 的 `get`。

### 4.1 云端（推荐）

推送到 `main` 即自动构建。

```bash
git push origin main
gh run list --workflow=build.yml --limit 3
gh run watch <run-id>
```

产物：
- **Artifact**：Actions 页面 → `DockBox-debug`
- **Release**：**每次构建都自动更新** tag `nightly` 的 Release（含主 APK 与 Python 运行时 APK），不再依赖 `[release]` 标记

固定下载链接（手机浏览器直接点）：
```
https://github.com/TruE-aL/DockBox/releases/tag/nightly
```

### 4.2 容器 / 本地 ARM 构建

**必须先看 §5 的坑，否则 100% 失败。**

容器里（推荐，直接跑，不用脚本）：

```bash
cd /root/work/avbox && git pull --ff-only
./gradlew :sasa-kernel:testDebugUnitTest \
          :plugin-comic:testDebugUnitTest \
          :app:testDebugUnitTest \
          :app:assembleDebug \
          --no-daemon --stacktrace \
          -Pandroid.aapt2FromMavenOverride=/root/Android/build-tools/36.0.0/aapt2
```

长时间构建用 tmux，别让 SSH 断线杀掉进程：

```bash
tmux new-session -d -s dockbox-build 'cd /root/work/avbox && ./gradlew ... > /tmp/dockbox-build.log 2>&1'
tmux capture-pane -p -t dockbox-build
```

容器没有 `rg`，用 `grep -rn`。

Termux 侧要跑就用脚本：

```bash
./build-local.sh check     # 环境自检
./build-local.sh           # debug
./build-local.sh release   # release
./build-local.sh clean     # 清理重建
```

实测：**冷构建约 4m，增量 35s–1m10s**，产物约 21–22MB。
APK 输出名统一为 `dockbox_<buildType>.apk`。

### 4.3 测试粒度

优先跑这两个模块的定向单测：

```bash
./gradlew :sasa-kernel:testDebugUnitTest    # 清单/签名/权限、父子拓扑、并发生命周期、启停、回滚
./gradlew :plugin-comic:testDebugUnitTest   # Mihon 适配层 + content.filter 调用链
./gradlew :app:testDebugUnitTest            # 市场索引/过滤/依赖闭包/HTTP 缓存与 sha256/明文域名
./gradlew :plugin-novel:testDebugUnitTest   # Legado 引擎与兼容性
```

CI 还有 `instrumented` job：使用 GitHub 免费 emulator runner 在 x86_64 API 35 上运行 `:app:connectedDebugAndroidTest`。

AVBox 遗留测试已清理，因此 `./gradlew test` 不再被旧测试阻断；日常仍优先跑定向单测。

---

## 5. ARM 本地构建：四个坑（已验证）

> 这台机器是 **aarch64**。之前有人误判"本地编译不可行"，实际可以，但要绕开以下四点。

### 坑 1：aapt2 架构不匹配 ⚠️ 最致命

AGP 从 Maven 拉的 `aapt2-9.4.1-15978811-linux` 是 **x86-64**，ARM 上直接报：

```
Cannot run program ".../aapt2": Exec failed, error: 2 (No such file or directory)
```

**解法**：

```bash
-Pandroid.aapt2FromMavenOverride=/root/Android/build-tools/36.0.0/aapt2
```

**关键细节**：
- SDK 里 **35.0.0 / 36.0.0 的 aapt2 是 aarch64** ✅
- **37.0.0 的 aapt2 是 x86-64** ❌ —— 别用
- **AGP 不校验 aapt2 版本号**。实测用的是小米 ROM 自带的 `2.19-OS3.0.3.0.VLHCNXM`（跟 AGP 期望的 9.4.1 完全不匹配），照样构建成功

### 坑 2：zipalign —— 虚惊一场

Termux 源里没有 zipalign，SDK 里那个是 x86-64。但**构建日志里 `zipalign` 出现 0 次**——AGP 9 已改用 apksigner v2/v3，签名自带对齐。产物 APK 里没有 v1 的 `.RSA/.SF`，确认走 v2/v3。**不用管。**

### 坑 3：d8 / apksigner 不是二进制

这俩是 shell 脚本 + jar（`lib/d8.jar`、`lib/apksigner.jar`），只要有 JDK 就能跑，不需要 aarch64 版本。**不用管。**

### 坑 4：内存

`gradle.properties` 里是 `-Xmx4096m`。Gradle 9 + AGP 9 + Kotlin 2.4 编译峰值约 3GB。

- 本机 11GB 内存 + 12GB swap 才稳过，构建中 `MemAvailable` 一度只剩 300MB
- **Termux 非 root 开不了 swap**，8GB 内存手机几乎必然被 LMK 杀掉

`build-local.sh` 会按可用内存自动定 Xmx（≥8GB→3072m，≥5.5GB→2560m，否则 2048m + 警告）。

### 环境依赖清单（本机已就绪）

| 项 | 路径/版本 |
|---|---|
| JDK 21 | `/usr/lib/jvm/java-21-openjdk-arm64`（21.0.12.1） |
| Android SDK | `/root/Android`（`sdk.dir` 写入 `local.properties`） |
| platform | `android-37.0`（`android.jar` 42MB）、`android-36`（27MB） |
| build-tools | `36.0.0`（aarch64 aapt2）、`35.0.0`（aarch64） |
| Gradle | wrapper 自带 `9.8.2` |

> **注意**：`android.aapt2FromMavenOverride` 是**本机专属路径**，绝不能写进 `gradle.properties` 提交。
> CI 是 x86-64，不需要这个参数。`build-local.sh` 用命令行 `-P` 传入，是对的。

---

## 6. 常见任务怎么做

### 6.1 新增一个主插件（模块）

1. 建模块 `plugin-xxx`，`build.gradle.kts` 用 `android.library`
2. 依赖内核用 `implementation`（内置）或 `compileOnly`（DEX 装载）
3. 实现 `HostPlugin`：

```kotlin
class XxxHostPlugin(
    private val appContext: Context,
    private val ctx: PluginContext,
) : HostPlugin {
    override val manifest = PluginManifest(
        id = "host.xxx",
        name = "XXX",
        version = "0.1.0",
        kind = PluginKind.HOST,
        contentType = ContentType.XXX,   // HOST 必须填
        entryClass = "com.sasa.box.plugin.xxx.XxxHostPlugin",
        engine = "builtin",
    )
    override val sourceFactories: List<SourceFactory> = listOf(XxxSourceFactory(appContext))
    override fun onInstall(context: PluginContext) { /* 注册源工厂 */ }
}
```

4. 在 `PluginBootstrap.kt` 的 `builtin` 列表里注册

### 6.2 新增一个子插件

同上，但 `kind = PluginKind.ADDON`，并且必须填 `parentId` + `extensionPointId`。

### 6.3 支持一个新生态的源（如 Legado / 洛雪 / CatVod）

**思路是「重建该生态的 API 包名」**，跟 `plugin-comic` 重建 `eu.kanade.tachiyomi.*` 完全一样：

| 生态 | 要重建的包 | 状态 |
|---|---|---|
| Mihon | `eu.kanade.tachiyomi.*` | ✅ 已完成，见 `plugin-comic` |
| Venera | QuickJS 运行 `ComicSource`（官方 `init.js` + DockBox 桥接） | ✅ 已完成，见 `plugin-comic/.../venera` |
| Legado（小说） | 完整规则引擎：Rhino JS、CSS/JSONPath/XPath/正则、变量、Cookie、多页目录/正文 | ✅ 已完成，见 `plugin-novel`（2.0.0，外部 `.sasap`） |
| 洛雪（音乐） | `musicSdk/{bd,kg,kw,mg,tx,wy}` 的 ES module | ⬜ 未开始 |
| CatVod（影视） | `Spider` 接口（`homeContent`/`categoryContent`/`detailContent`/`searchContent`/`playerContent`） | ⚠️ 曾实现过，清空 AVBox 时被删，需重建 |

CatVod 解析要点：`vod_play_from` / `vod_play_url` 用 `$$$` 分隔线路、`#` 分隔集；`chapterId` 编码成 `线路名||url`；`parse=1` 时退回 `ContentPayload.Web`。

---

## 7. 当前状态与下一步

### ✅ 已完成

| 项 | 状态 |
|---|---|
| `:sasa-kernel` 内核模块 | ✅ 10 个文件，编译通过 |
| 内核定向单测 `:sasa-kernel:testDebugUnitTest` | ✅ 17 个用例：清单校验、父子拓扑、嵌套扩展点、`maxBindings`、回滚、环检测 |
| 两阶段安装（预检 + 提交，失败回滚） | ✅ 单插件失败不污染其他插件 |
| App 内 SAF 导入 `.sasap` / `.zip` | ✅ 串行化导入 + 拒绝同 id 覆盖 + 失败清理 |
| DockBox 品牌化 | ✅ 应用名 / APK 名 / CI 产物 / 文档；包名 `com.sasa.box` 保持不变 |
| Compose 主题（工业纸张 + 锈红） | ✅ 去掉动态取色，衬线标题 + 等宽标签 |
| 树形插件模型（`parentId` + `extensionPointId`） | ✅ 含拓扑排序、级联卸载 |
| `DexPluginLoader` + `PluginInstaller` | ✅ 外部导入仅支持 `.sasap` / `.zip`（拒绝裸 `.dex` / `.apk`） |
| `plugin-comic` + Mihon 兼容层 | ✅ 编译与单测通过，**未用真实源 APK 真机验证** |
| Venera JS 源（QuickJS） | ✅ 宿主提供 `wang.harlon.quickjs:wrapper-android`；源仓库、登录、设置、图片按需解析/解密已接入，**未真机验证** |
| 源设置 / 登录 | ✅ Mihon ConfigurableSource 偏好持久化 + Venera 密码/Cookie/网页登录；Cookie 持久化 |
| 漫画阅读器 | ✅ 位于 `plugin-comic`（`HostContentViewProvider` + `ComposeView`）：纵向连续 / 左翻 / 右翻、双击与双指缩放、点击与音量键翻页、进度条、邻页预加载、章节切换 |
| 小说主插件 + 阅读器 | ✅ `plugin-novel` 2.0.0 完整 Legado 引擎（Rhino JS、JsonPath/XPath/正则、变量、Cookie、多页目录/正文）、原生 `NovelReaderView`、外部 `.sasap` 分发（CI 产出 `plugin-novel_*.sasap`）；JS 沙箱类白名单 + 8 秒超时；**未真机验证** |
| `plugin-test-filter`（APK 形态） | ✅ 产出，真机装载成功并挂载到 `host.comic/content.filter` |
| 真机 DEX 插件链路 | ✅ Android 15 / SDK 35 上验证通过，详见下方 |
| 清空 AVBox 业务代码 | ✅ 499 个 Kotlin 文件已删，备份在 `backup-avbox-full` |
| UI 骨架 | ✅ Compose 原生 Material 3 + Venera 交互：手机底部手柄/上拉抽屉 + 顶栏下拉抽屉，600/1300dp 三态自适应导航，折叠顶栏，全屏搜索态，封面双模式，平滑滚动条，Snackbar |
| 分仓库准备 | ✅ 内核可发 GitHub Packages，见 `docs/PluginRepo.md` |
| 自动发 Release | ✅ tag `nightly`，已验证 |
| ARM 本地构建 | ✅ `build-local.sh`，4m10s |
| 项目清理 | ✅ 移除 AVBox 遗留测试、空影视模块与仓库内签名材料 |

### ✅ 真机验证结果（2026-10-28）

Android 15 / SDK 35 真机冷启动无闪退，日志确认完整链路：

```text
扫描到 1 个外部插件
插件已装载：addon.video.testfilter v1.0.0 (ADDON) engine=dex
已挂载到 host.comic/content.filter
内核已启动，插件=[host.comic, addon.video.testfilter]
```

插件文件已释放到 `files/plugins/addon.video.testfilter/`，UI 同时显示
`host.comic`（HOST）与 `addon.video.testfilter`（ADDON）。

这证明「磁盘插件 → `DexClassLoader` → 内核安装 → 扩展点绑定」已经打通。
`content.filter` 已接入 `MihonSourceAdapter.content()`，并新增定向单测证明
`filterImages()` 会被实际调用；真实 Mihon 源运行中的过滤效果仍待验证。

### ✅ 内容过滤单元测试（2026-10-28）

`MihonSourceAdapter.content()` 会查询 `host.comic/content.filter` 上的
`StandardExtensions.ContentFilter`，并按绑定顺序执行 `filterImages()`。
单个过滤器抛异常时只记日志，保留当前图片列表，不中断取图主链路。

新增 `plugin-comic/src/test/.../MihonSourceAdapterFilterTest.kt`，用假源与假
`PluginContext` 覆盖真实适配器路径。运行：

```bash
./gradlew :plugin-comic:testDebugUnitTest \
  --no-daemon \
  -Pandroid.aapt2FromMavenOverride=/root/Android/build-tools/36.0.0/aapt2
```

结果：`BUILD SUCCESSFUL`。测试断言 `banner` 图片被剔除，并记录
`内容过滤完成：2 -> 1 张图片`。这只证明代码路径，不等同于真实 Mihon 源验证。

### ⬜ 未验证 / 待办（按优先级）

1. **🔴 用真实 Mihon 源 APK 验证兼容层** —— 现在"够不够用"只是推测
1.5. **批量安装** —— 插件市场已支持按依赖闭包批量下载/确认/安装（`importPreparedPackages`）；
   但单文件 SAF 导入仍是单插件，`.sasap` 多插件 `plugins[]` 数组尚未实现
2. **🔴 用真实 Mihon 源验证 `content.filter` 的运行效果** —— 内容路径已接入，
   `:plugin-comic:testDebugUnitTest` 已证明调用与过滤逻辑；尚未在真实源取图时观测
3. 影视主插件（`host.video` + `runtime-python`）已重建接入，但尚未用真实 hipy/CatVod 源验证
4. 真机验证小说插件：`.sasap` 导入、Legado 书源导入/恢复、Rhino `@js` 规则、内置阅读器；已知 `@webjs` / WebView 专属规则在无 WebView 时退回 Rhino/普通 HTTP，可能无法处理依赖 DOM 的书源
5. 音乐模块（洛雪 ES module）
6. 改名 `addon.video.testfilter` → `addon.comic.testfilter`（`parentId` 是 `host.comic`，语义不一致，不影响功能）

> **安全边界**：Legado 书源中的 `@js` / `jsLib` 会在宿主进程内通过 Rhino 执行（`plugin-novel` 外部 DEX）。实现已限制内部类白名单、禁止 `android.*` 与宿主/内核类访问，并限制单次 JS 执行 8 秒；但仍不应把来源不明的书源当作可信输入。

### P1 落地（2027-01-02，R1 执行包）

- **外部导入格式**：只接受 `.sasap` / `.zip`；`PluginInstaller` 与 `PluginBootstrap` 拒绝裸 `.dex` / `.apk`。自定义 Dock HOST 在插件控制台有「源管理」兜底入口；自定义 Dock / `HostCustomScreen` 的 View 可实现 `HostDockViewLifecycle.onRelease()`，宿主在 `AndroidView.onRelease` 回调释放 WebView/播放器等资源。
- **应用内插件市场**：`app/.../market/` 纯逻辑（索引解析/内核与 ABI 过滤/`parentId`+`dependsOn` 闭包拓扑/版本比较）+ `MarketRepository`（多索引、ETag/Last-Modified 缓存、回退旧缓存、强校验 `sha256` 下载）+ `ui/MarketPanel.kt`（推荐/全部/已装含更新、批量准备与确认、下载进度、未签名徽章）。默认索引 `https://raw.githubusercontent.com/TruE-aL/DockBox-plugins/main/market.json`，可在市场设置中增删。批量安装走 `PluginBootstrap.prepareDownloadedPackage` + `importPreparedPackages`（顺序即拓扑序，任一失败清理剩余临时包）。
- **签名与权限**：`PluginManifest` 新增 `permissions` / `signature` / `pubkeyId`（不升 `apiVersion`，Deserializer 已归一化）。`PluginSignature` 用 BouncyCastle（`bcprov-jdk18on`，minSdk 24）验 Ed25519：规范化摘要规则见 README / 05-plugins.md，`SIGNATURE` JSON 含 `algorithm/pubkeyId/publicKey(SPKI DER b64)/signature`。`pubkeyId` 默认取公钥指纹前 16 位（官方公钥 `618343aac77a05df`），轮换时可保持不变以触发 TOFU 二次确认；`tools/sign-sasap` 提供 `--pubkey-id`。未签名可装但风险提示；篡改/格式错误在 inspect/install 即拒绝。`PluginTrustStore` 做 TOFU（内置官方公钥 + SharedPreferences 记录其他公钥）；权限在安装/批量确认页图标+中文展示。R2 起为声明式软隔离：`PermissionScopedPluginContext` 校验 `http()`/`runtime("python")`，`HostViewPolicy` 校验自定义 View 中的 WebView；DEX 插件同进程，直接 `new OkHttpClient()`/反射可绕过，并非安全沙箱；真正硬隔离（独立进程）列为后续选项。
- **内核锁外生命周期**：`SasaKernel` 预检/拓扑/预留 id 在锁内，`provide/onInstall/onEnable/onUninstall` 在锁外；状态 `INSTALLING/INSTALLED/UNINSTALLING`；同一插件并发装卸被拒绝；查询不长时间阻塞；失败回滚语义保持。`sasa-kernel` 与 `app` 单测覆盖并发与启停。
- **数据保护**：`sasa-kernel/.../security/SecretBox.kt`（`AesGcmCipher` + AndroidKeyStore `SecretBox` + `EncryptedTextFile`）用于 `PersistentCookieJar`、`VeneraSourceStore`、`MihonCompatPrefs`（透明加密 SharedPreferences）与宿主 `source-configs/*.cfg`；旧明文读取时自动加密回写，失败保留明文并记日志。
- **明文 HTTP 收敛**：移除 `android:usesCleartextTraffic=true`，`res/xml/network_security_config.xml` 默认禁止明文（仅 localhost/127.0.0.1）。`CleartextAllowlist` 持久化待确认/已允许域名；源导入（含 Mihon APK dex/http 字符串扫描、URL、文本配置）发现 `http://` 时写入待确认并阻止导入，用户在「通用 → HTTP 明文白名单」允许后，`CleartextPlatformBridge`（Java，包装 OkHttp `Platform`，委托原 AndroidPlatform）仅对白名单域名放行。取舍：WebView / HttpURLConnection 仍受系统 NSC 禁止明文约束，需 HTTPS；这是 Android 静态 NSC 无法动态加域名的替代设计。
- **插件启停**：`PluginBootstrap.setPluginEnabled` 持久化到 `dockbox_plugins_state/disabled_plugin_ids`；禁用后 `SasaKernel` 隐藏该插件源、HOST 入口与扩展点绑定（含父插件禁用时子插件绑定暂停、子插件禁用时自身绑定暂停），重启仍禁用；控制台 `PluginCard` 开关可即时切换。
- 真机人工验证清单见 `docs/ManualVerification.md`。

### R2 落地（2027-01-02，P2 执行包）

- **R1 审查修正（任务 0）**：`PluginSignature.canonicalDigest` / `verifyPackage` / `PluginInstaller.inspectDetailed` / `unzip` 拒绝 zip 重复条目与路径规范化后的重复目标；`CleartextPlatformBridge.install` 失败会写 `Log.e(DockBox/Net)`、状态经 `CleartextAllowlist.bridgeErrorFlow` 显示在通用页，emulator instrumented 新增 `cleartextAllowlistBridgeBlocksAndAllowsByHost`；`EncryptedTextFile` 加密降级登记 `EncryptionHealth`，通用页列出文件并可「重试加密」；TOFU FirstUse 确认页/批量页补来源渠道引导文案。
- **permissions 声明式软隔离（任务 1）**：`PermissionScopedPluginContext` 包装每个插件 `onInstall` 传入的上下文：`http()` 需 `network`、`runtime("python")` 需 `runtime.python`，否则 `SecurityException`；`HostViewPolicy` 检查 `HostDockProvider`/`HostUiProvider` View 树是否含 `WebView`（需 `webview`）。边界：`pluginDataDir`/`cacheDir` 之外文件能力不做内核级承诺；同进程 DEX 插件直接 `new OkHttpClient()`/`androidContext()`/反射可绕过，不是安全沙箱；真正硬隔离（独立进程）是后续选项。
- **分仓库（任务 2）**：主仓 tag `v0.1.0` 发布 `com.sasa.box:sasa-kernel:0.1.0`（GitHub Packages）；`plugin-comic` / `plugin-novel` 迁至 `TruE-aL/DockBox-plugins`（来源 `DockBox@aeb3cda`），主仓 `settings.gradle.kts` 移除模块、build.yml 移除其任务；插件仓库 CI 用 Secret `DOCKBOX_PLUGIN_SIGNING_KEY` 签名并发布 `v1.0.0` Release、自动更新 `market.json`；内核 apiVersion=1 冻结规范见 §2.10。
- **stable 发布通道（任务 3）**：`build.yml` 支持 `push tags v*` 与 `workflow_dispatch(release=true, release_tag)`；正式 Release（非 prerelease，不覆盖 nightly）使用 `assembleRelease` 构建同版本、同签名的 `dockbox_<ver>_release.apk` 与 `dockbox_python_runtime_<ver>_release.apk`（`-PappVersionName=<tag>`），Release Notes 按 feat/fix/docs/其他分类。nightly 行为保持。
- **备份导出/恢复（任务 4）**：`app/.../backup/`（`BackupModels` / `BackupArchive` / `BackupManager`）与 `LibraryStore.exportBackup/importBackup/clearAll`；`.dockbox-backup`（zip）含书架/历史/进度（schemaVersion + 迁移钩子）、源配置密文文件与记录、插件清单与启停、市场索引源、UI 设置、TOFU 信任库；导入预览后选合并/覆盖，损坏/版本不兼容拒绝；明确不导出私钥与 Cookie/登录态明文。
- **downloader 扩展点消费（任务 5）**：`app/.../download/`（`OfflineDownloadStore` / `OfflineAwareContentSource` / `DefaultDownloader` / `DownloadCoordinator`）；`SourceRepository.sourcesOf/allSources/sourceById` 包装离线感知源；章节离线缓存（Images 通过 `resolveImage`+`ImagePage.loader`，Text 存正文）写入所属 HOST 插件数据目录 `plugin-data/<hostId>/downloads/`；详情页单章缓存/删除与占用、聚合页总占用与清除；优先使用绑定在 HOST `downloader` 扩展点的插件实现，否则回退内置默认实现。
- **国际化（任务 6）**：app 主要界面文案抽至 `res/values/strings.xml` / `res/values-en/strings.xml`；权限说明、通用设置、加密/备份、市场、安装/卸载确认、离线缓存等已接入 `stringResource`；市场索引支持可选 `i18n.<lang>` 与扁平 `xxxEn` 覆盖（向后兼容，缺省回退中文）；内核权限/签名状态用 `KernelStrings` 按系统 Locale 选择中/英文。`docs/ManualVerification.md` 已增补 R2 验证项。**未完成**：P0 内容页（源导入/发现/搜索/详情/插件控制台/侧边栏部分标签）仍为硬编码中文，英文未全覆盖；内核大部分日志/异常/清单校验文案仍为中文。
- **R2 交付结果**：主仓 `v0.2.0` 正式 Release 已发布（`dockbox_0.2.0_release.apk` + `dockbox_python_runtime_0.2.0_release.apk`，同版本同签名，非 prerelease，Release Notes 已按 feat/fix/docs 分类）；`DockBox-plugins` CI 已用 Secret 签名并更新 `v1.0.0` Release 与 `market.json`（`host.comic` 1.6.0 / `host.novel` 2.0.0）；内核 `v0.1.0` 已发布到 GitHub Packages（因 publish-kernel 触发所有 `v*` tag，`v0.2.0` 也同步发布了内核 0.2.0）。

### UI / 安全 / 升级 / 消费闭环改造（2027-01-01，main@d86454b）

- 顶层导航已从 `VerticalPager(userScrollEnabled=false)` + 顶栏下拉/底栏上滑，改为 **`HorizontalPager` 整页横向跟手翻页**（`beyondViewportPageCount=1`、页间距 56dp、松手吸附 `PagerSnapDistance.atMost(1)`、`snapPositionalThreshold=0.12f`）；`UiSettings.edgeOnlyPageSwipe` 为「仅左右边缘 24dp 切页」兜底模式（仅手机形态）。Phase B 起手机形态移除了侧边 `ModalNavigationDrawer`，改为顶栏下拉抽屉 `TopPullDrawer`（版本号移入「关于」）。
- `SasaBoxApp` 使用 `AppViewModel` + `AppUiState` 单向数据流；文件拆分：`ui/AppDestinations.kt`、`AppPanels.kt`、`PluginDashboard.kt`、`HostModule.kt`、`AppComponents.kt`、`AppDialogs.kt`、`AggregatePanel.kt`、`content/HostCommon.kt`、`HostDiscoverTab.kt`、`HostSearchTab.kt`、`HostSourcesTab.kt`、`HostDetail.kt`、`SourceImportDialogs.kt`、`SourceSettingsSections.kt`、`SourceWebLoginDialog.kt`、`ContentViewerPayloads.kt`（原 `HostContent.kt` 已删除；Phase B 新增 `TopPullDrawer.kt`、`AdaptiveNavigation.kt`、`DockChrome.kt`、`DockSearchBar.kt`、`DockScrollbar.kt`、`UiNotice.kt`、`AggregateSections.kt`，原 `Sidebar.kt` 已删除）。
- 新内核契约：`HostDockProvider.createDockView()` 整页自定义 Dock；`HostContentViewCallbacks.onProgress()` 上报进度；`PluginManifest.uiHint`（可选，不升 apiVersion）。`plugin-test-host` 已实现 `HostDockProvider` 示例。
- 插件数据目录与代码目录分离：`filesDir/plugin-data/<id>`（`AndroidPluginContext.pluginDataDir`，旧布局自动迁移非代码文件）。
- 插件原地升级：`PluginBootstrap.preparePackage` + `importPreparedPackage`；`PluginInstaller.inspect/backup/restoreBackup`；版本比较防降级、失败回滚旧版并保留数据/源配置；`DexPluginLoader.scan` 跳过 `.staging-*`/`.backup-*` 隐藏目录。
- 安全 L0/L1：导入前确认页（id/名称/版本/作者/来源/SHA-256 可选校验/风险提示）；`PluginInstaller` 限制包大小 256MB、条目 512、单文件 64MB、总解压 128MB；`importPreparedPackage(requireSha256=true)` 供市场渠道强制校验。
- 消费闭环：`LibraryStore`（SQLite，三表：`shelf_items` / `history_entries` / `progress_entries`）；`AggregatePanel` 提供聚合搜索（单源失败局部错误）+ 继续阅读 + 书架 + 历史；`ContentDetailDialog` 支持加入/移出书架与 `initialChapterId` 续读；`plugin-comic` 阅读器已接入 `onProgress`。
- 真实源兼容清单见 `docs/SourceCompatibility.md`；`app/src/androidTest/.../DockBoxSmokeTest.kt` 提供 instrumented 冒烟（内核启动 + 书架/历史/进度落盘），CI 已通过 GitHub emulator runner（x86_64 API 35）实际运行 `:app:connectedDebugAndroidTest`（见 P1 落地说明）。

### Material 3 + Venera 交互重做（2027-01-02，Phase A/B/C）

- 整体删除 `sasa-ui`（Calm 令牌/44 个组件/debug 画廊/Breeze 与 Mihon 许可证），主题回到 `MaterialTheme` + 动态取色/materialkolor；
  `CalmImageLoader` 迁为 `app/.../network/DockBoxImageLoader.kt`；`UiSettings` 去掉 density 与六种子，初始迁移旧备份字段；
  `tools/check-ui-colors.sh` 只扫描 `app/src/main/java/com/sasa/box/ui`。
- Phase B 新增 `TopPullDrawer`（手机顶栏下拉/☰、手势仲裁 1.5 倍 + 48dp、FlowRow 芯片、长按拖动 + 上下移兜底、打开禁用 Pager）、
  `AdaptiveNavigation`（600/1300dp 三态）、`DockChrome`（LargeTopAppBar 折叠 + HOST 顶部 ScrollableTabRow）、`DockSearchBar`（全屏搜索态，
  返回键先收起）、`DockScrollbar`（仅纵向拖拽，不抢横向翻页）、`UiNotice`（全局 Snackbar，无 Toast）；书架/发现封面统一
  `DockBoxCover` + `detailed/gallery` 双模式（`libraryLayout` 增加 `gallery`），设置页改分组 ListItem，版本号移入「关于」。
- UI 测试 7 旧 + 12 新（手势仲裁 5、导航三态 4、Tab 切换、搜索返回、封面双模式）；截图基线 8 屏 × 3 外观 × 手机/平板 = 48 张。
- Phase C 新增 `:plugin-ui-bridge`（只含 `com.sasa.box.ui.bridge.PluginThemeSnapshot` / `DockBoxPluginThemes`，零 Compose 依赖，
  `DockBoxTheme` 通过 `SideEffect` 写入 `MaterialTheme.colorScheme` 派生快照；文档 `docs/PluginUiBridge.md`）。
- 性能对比 `ead2ab0`：Pager 参数/手势路径未变，新增逻辑仅顶栏 `pointerInput`、滚动条纵向拖拽与 `SideEffect` 快照写入；
  真机冷启动与 `gfxinfo` 量化对比标注为人工观察（见 `docs/ManualVerification.md` §9）。

### 🔴 安全事项（最高优先级，仍未处理）

当前使用的 GitHub classic token（**完整值不写在这里**，去 `~/.git-credentials` 或 `~/.config/gh/hosts.yml` 查看）**权限极大**，包含 `admin:org`、`delete_repo`、`workflow`。

它已多次以明文形式散落在以下位置：

- git remote URL（`git remote -v` 能看到）
- `~/.git-credentials`
- `~/.config/gh/hosts.yml`
- 历史对话记录

**必须尽快到 GitHub → Settings → Developer settings → Tokens (classic) 撤销并重建**，然后：

```bash
git remote set-url origin https://<新token>@github.com/TruE-aL/DockBox.git
gh auth login
```

> 另：本仓库启用了 **Push Protection**，任何含明文 token 的 commit 都会被拒收（实测过）。
> 这也是为什么本节不再写完整 token —— 写文档时请勿贴密钥原文。

---

## 8. 交互与工作方式约定

这些是历次协作中定下的规矩，**请继续遵守**：

### 8.1 命令执行

- **前台命令超时绝不超过 60 秒**。长时间任务一律 `background=true` + 轮询。
- **轮询只看一次，不写 `while` 循环**。用 `sleep N && check` 单次形式。
- **下载与大构建全部后台**。
- **绝不用 `set -e` / `set -o errexit`** —— 会让终端会话直接退出并卡死。

### 8.2 网络

- 代理 `127.0.0.1:7890` 对 `api.github.com` 只有 **314 B/s**，**直连反而快**（21MB / 30 秒）
- 下载 GitHub 产物优先直连
- `gh` CLI 2.63.2 已装并登录

### 8.3 git

- 已配置 `credential.helper store`，token 在 remote URL 里，**push 不会再弹交互式认证**
- 若 push 卡住，多半是又弹了认证 —— `Ctrl+C` 后检查 remote

### 8.4 与用户沟通

- 用户表达极简、决策果断，用短句推进重大变更
- **不要长时间等待 CI**，用户明确说过"不等 Actions 结果，继续做别的修改"
- 大改动前**先备份分支**（参考清空 AVBox 时的 `backup-avbox-full`）
- 破坏性操作前说明清楚，用户会同意，但要先讲明白

### 8.5 已验证的 AGP 9 / Gradle 9.6+ 构建坑

| 坑 | 现象 | 解法 |
|---|---|---|
| `tasks.registering {}` | AGP 9 里从"弃用警告"升级为**编译错误** | 改 `tasks.register("name")` |
| `addGeneratedSourceDirectory` | 要求 `DirectoryProperty` 而非 `Provider<Directory>` | 直接把生成目录并入 `sourceSets.main.assets` |
| `mergeDebugAssets` | `onVariants` 回调时任务尚未注册，`tasks.named()` 抛 `UnknownTaskException` | 改 `tasks.matching {}.configureEach {}` |
| `material-icons-extended` | 版本目录里**没有 `version.ref`**，完全依赖 Compose BOM，漏了 BOM 就静默失效 | 加 `implementation(platform(libs.androidx.compose.bom))` |
| 跨模块可空属性 | 无法 smart cast | 改 `mapNotNull { manifest.contentType ?: return@mapNotNull null }` |
| Gson + Kotlin 默认值 | JSON 省略集合字段时，`Unsafe` 构造绕过默认值，运行时为 `null` | 统一使用 `PluginManifest.gson()`，并显式归一化可选字段 |

---

## 9. 参考文档

| 文档 | 内容 |
|---|---|
| `docs/PluginRepo.md` | 分仓库方案：仓库结构、`market.json` 示例、CI 配置、7 步迁移清单 |
| `docs/PluginUiBridge.md` | 插件主题快照桥接（`plugin-ui-bridge`，Material 3 `ColorScheme` 派生） |
| `docs/ManualVerification.md` | 真机人工验证清单（含 M3/Venera 宽屏导航、折叠顶栏、搜索态返回键、性能人工观察） |
| `docs/SourceCompatibility.md` | 真实源兼容清单 |
| `backup-avbox-full` 分支 | AVBox 完整代码（499 个 Kotlin 文件、jniLibs、Anime4K shader 等） |
| `https://github.com/TruE-aL/DockBox/releases/tag/nightly` | 最新构建产物 |

> `docs/PluginModel.md` 曾在清空 AVBox 时被误删；`docs/` 现有文档以本表为准。

---

## 10. 给接手者的三句话

1. **别信"本地编译不可行"的旧结论** —— 那是没找到 aarch64 aapt2。`./build-local.sh check` 一试便知。
2. **别把 AVBox 旧代码当架构参考** —— 它的分层约束（`skill/SKILL.md` 里那套）跟现在完全不同，现在只有「内核 / 主插件 / 子插件」三层。
3. **改代码别在原地构建** —— Termux 侧只改 + push，容器 `/root/work/avbox` 负责 pull + 构建，
   两边都以 `origin/main` 为准。
4. **下一步做真实源验证** —— DEX 装载、扩展点绑定和 `content.filter` 调用均已验证；现在最该验证的是真实 Mihon 源 APK 的二进制兼容性与运行效果。
# 05 · 内容插件

本文覆盖四个内容主插件与两个测试插件：

| 模块 | 插件 id | 类型 | 形态 | 内容类型 | 引擎 |
|---|---|---|---|---|---|
| `plugin-comic` | `host.comic` | HOST | 外部 `.sasap`（DEX） | `COMIC` | `dex` |
| `plugin-novel` | `host.novel` | HOST | 外部 `.sasap`（DEX，v2.0.0） | `NOVEL` | `dex` |
| `plugin-video-zero` | `host.video` | HOST | 内置（library，编译进 app） | `VIDEO` | `builtin` |
| `plugin-test-filter` | `addon.video.testfilter` | ADDON | 预置外部 DEX（打包进 assets） | —（挂 `host.comic/content.filter`） | `dex` |
| `plugin-test-host` | `host.test` | HOST | 预置外部 DEX（打包进 assets） | `MUSIC` | `dex` |

---

## 5.1 漫画主插件 `plugin-comic`（host.comic）

### 5.1.1 模块与清单

- 模块类型：`com.android.application`，`namespace/applicationId = com.sasa.box.plugin.comic`，代码仅编译为 DEX，不装到系统。
- `plugin.json` 与 `ComicHostPlugin.manifest` 一致：`id=host.comic`、`version=1.6.0`、`kind=HOST`、`contentType=COMIC`、`engine=dex`、`entryClass=com.sasa.box.plugin.comic.ComicHostPlugin`、`minKernel=1.0.0`。
- 依赖：`compileOnly(project(":sasa-kernel"))`（或 `sasaKernelFromRepo=true` 时 `compileOnly("com.sasa.box:sasa-kernel:<ver>")`）；`compileOnly` 的协程、OkHttp（排除其传递依赖）、Jsoup、androidx.preference、Compose BOM + ui/foundation/material3/material-icons-extended、`quickjs-wrapper-java`（宿主 classloader 已提供；QuickJS native 由 app 的 `quickjs-wrapper-android` 提供）；`implementation` 的 RxJava、kotlinx-serialization-json(-okio，排除 okio)、okhttp-brotli/logging（排除 OkHttp 核心），随 `.sasap` 打进插件 APK；另应用 `kotlin.compose` 编译插件内置阅读器。
- `packageSasap` 任务：`Zip` 打包 `outputs/apk/debug/*.apk` 重命名为 `plugin.apk`，加上 `plugin.json`，产出 `plugin-comic/build/outputs/sasap/plugin-comic.sasap`。

### 5.1.2 `ComicHostPlugin`

```kotlin
class ComicHostPlugin : HostPlugin, HostContentViewProvider {
    override val manifest = PluginManifest(
        id = "host.comic", name = "漫画", version = "1.6.0",
        kind = PluginKind.HOST, contentType = ContentType.COMIC,
        engine = "dex", entryClass = "...ComicHostPlugin", minKernel = "1.0.0",
        extensionPoints = StandardExtensions.ALL,   // 声明全部 7 个标准扩展点
    )

    override fun onInstall(context: PluginContext) {
        MihonInjektHolder.install(context.androidContext())
        val sourceRoot = File(context.cacheDir(), "mihon-sources")
        val loader = MihonSourceLoader(sourceRoot.absolutePath, context)
        factories = listOf(MihonSourceFactory(loader), VeneraSourceFactory(context))
        factories.forEach { context.registerSourceFactory(it) }
        ComicReaderSettings.attach(context)
    }
    override fun onUninstall() {
        mihonLoader?.closeAll(); veneraFactory?.closeAll(); factories = emptyList()
    }
    fun loadedMihonSources(): List<ContentSource>

    override fun createContentView(
        context: Context,
        request: HostContentViewRequest,
        callbacks: HostContentViewCallbacks,
    ): View? = createComicReaderView(context, request, callbacks)
}
```

注意：
- 入口类**无参构造**，由 `DexPluginLoader` 反射实例化；依赖通过 `onInstall` 注入。
- 当前注册两个源工厂：`MihonSourceFactory`（engine = `mihon`）与 `VeneraSourceFactory`（engine = `venera`）。Legado 漫画源仍未实现（小说侧才有 Legado 规则引擎）。
- 声明 `StandardExtensions.ALL` 后，子插件可以挂翻译/图片增强/内容过滤等扩展点；当前实际被消费的是 `content.filter`（Mihon 与 Venera 取图路径均会执行）。
- 实现 `HostContentViewProvider` 后，宿主打开漫画章节时直接嵌入插件内置阅读器；`ComicReaderSettings` 通过 `PluginContext.config` 保存阅读模式（`host.comic.reader_mode`）。
- 插件专属运行期库（RxJava、kotlinx-serialization、okhttp-brotli/logging）打包在 `.sasap` 内，通过插件 classloader 提供给 Mihon 扩展；QuickJS native 仍随宿主 APK（Android 10+ 无法从可写目录 `dlopen` 插件解压的 `.so`），宿主仅保留手机 ABI。

### 5.1.3 `MihonSourceLoader`：零格式转换加载 Mihon 源 APK

流程（`ComicHostPlugin.kt`）：

1. 校验 APK 存在，`setReadOnly()`。
2. 创建独立优化目录 `sourceRoot/dexopt/<apkName>`。
3. `DexClassLoader(apkFile, optDir, null, hostClassLoader)`，其中 `hostClassLoader` 来自 `MihonSourceFactory::class.java.classLoader`（漫画插件的 classloader，包含 `eu.kanade.tachiyomi.*` 兼容层）。
4. `dexClassNames(apk)`：用 `ZipFile` 读取所有 `classes\d*\.dex`，由 `DexStrings.classDescriptors()` 解析 dex 头部 `string_ids_size/off`，扫描字符串表取出 `L...;` 类型描述符转为类名（不引入 dexlib2，避免体积）。
5. 逐类 `cl.loadClass(name)`（失败忽略），然后：
   - **新式扩展（extensions-lib 1.6+）**：找非接口/非抽象且实现 `eu.kanade.tachiyomi.source.SourceFactory` 的类，无参实例化并调用 `createSources()`；
   - 若上面没产出源，则回退**旧式扩展**：找非接口/非抽象且实现 `Source` 的类，无参实例化。
6. `addSource(instance)`：按 `instance.id` 去重，`loaded["<apkName>:<id>"] = cl to instance`，包一层 `MihonSourceAdapter`。
7. `loadedSources()` 返回已加载源的适配器列表；`closeAll()` 清空缓存。

兼容性要点：
- 源 APK 中 `: HttpSource()`、`SManga`/`SChapter` 等父类型通过父 classloader 解析到本插件重建的兼容层。
- 若 `SourceFactory` 类构造/调用异常，会记录日志并继续尝试其他类。

### 5.1.4 `MihonSourceAdapter`：`Source` → 内核 `ContentSource`

| 属性/方法 | 实现 |
|---|---|
| `id` | `"mihon:${source.id}"` |
| `name` | `source.name` |
| `contentType` | `COMIC` |
| `capabilities` | `HOME`、`SEARCH`、`DETAIL`、`CHAPTERS`、`CONTENT`；`source.supportsLatest == true` 时增加 `CATEGORY` |
| `meta` | `SourceMeta(engine="mihon", iconUrl, lang, group=lang, extra={mihonId, supportsLatest})` |
| `home()` | `source.getPopularManga(1)` → `MediaItem` 列表；异常记录日志并交给 UI 错误态，取消异常原样重抛（其他源方法同样处理） |
| `category(categoryId, page, filter)` | `categoryId == "latest"` 走 `getLatestUpdates(page)`，否则 `getPopularManga(page)`；映射 `hasNextPage` |
| `search(query, page)` | 使用 `source.getFilterList()` 的默认筛选器调 `getSearchManga(page, query, filters)` |
| `detail(itemId)` | 以 `SManga.create().apply { url = itemId; title = itemId }` 为桩，调用 `getMangaUpdate(stub, emptyList(), true, true)` 一次拿详情与章节；`chapters` 直接返回（`chapters()` 仍保留直连查询）；`metadata` 写入作者/画师/类型/状态（中文状态映射） |
| `chapters(itemId)` | `getMangaUpdate(stub, emptyList(), false, true).chapters()`；`Chapter(id = ch.url, title = ch.name, order = index, group = scanlator, extra={chapterNumber, dateUpload, scanlator})` |
| `content(itemId, chapterId)` | 用 `SChapter.create().apply { url = chapterId }` 调 `getPageList(stub)`；图片 URL 优先级：`page.imageUrl` → `(source as? HttpSource)?.getImageUrl(page)` → `page.url`；请求头：旧扩展优先 `source.getImageRequest(stub)`，否则逐页反射调用 `HttpSource.imageRequest(page)` 取请求头，写入 `headers` 与每页 `imageHeaders`；最后经 `filterImages()` 执行 `host.comic/content.filter` 扩展点，返回 `ContentPayload.Images(urls, headers, needProxy, imageHeaders)` |
| `configFields()` / `saveConfigField()` | 若源实现 `ConfigurableSource`，用 `PreferenceManager` + 自定义 `PreferenceDataStore`（转发到源持久化 SharedPreferences）调用 `setupPreferenceScreen`，把 `EditTextPreference` / `TwoStatePreference` / `ListPreference` 映射为 `SourceField`；保存时触发 `callChangeListener` 并持久化 |
| `accountState()` / `completeWebLogin()` / `logout()` | 对 `HttpSource` 暴露网页登录入口（`baseUrl`）；成功后把 WebView Cookie 写入 `MihonCookieStore`（`PersistentCookieJar`）并记录 `_dockbox_logged_in`；退出登录删除该 URL 的 Cookie |
| `close()` | 空实现（网络资源由共享 client 管理） |
| 模型转换 | `SManga.toMediaItem()`：`id=url`、`title`、`cover=thumbnail_url`、`subtitle=author`、`description`、`tags=genres`（为空时解析 `genre`）、`extra={status}`、`sourceId=id` |

`filterImages(urls)`（`MihonSourceAdapter.kt`）：
- `pluginContext == null` 时直接返回原列表；
- 查询 `hostId="host.comic"`、扩展点 `content.filter`、契约 `StandardExtensions.ContentFilter` 的所有实现；
- 按绑定顺序依次调用 `filter(filterImages(result))`，单个插件异常时 `runCatching` 记录日志并保留当前结果；
- 完成后日志记录「内容过滤完成：N -> M 张图片」。

### 5.1.5 Mihon 兼容层（`plugin-comic/src/main/java/eu/kanade/tachiyomi/` 与 `uy/kohesive/injekt/`）

重建包名与类名，让 Mihon 源 APK **零修改**运行。核心文件：

| 文件 | 内容 |
|---|---|
| `source/Source.kt` | `Source` 接口（`id/name/lang/language/iconUrl/supportsLatest`、`getFilterList`、suspend 方法 `getPopularManga/getLatestUpdates/getSearchManga/getMangaDetails/getChapterList/getMangaUpdate/getPageList/getImageRequest`，以及旧版 `fetch*` Observable 方法默认抛 `UnsupportedOperationException`）；`CatalogueSource`（默认实现委托 `fetch*().awaitSingle()`，并 `supervisorScope` 并行取详情与章节）；`SourceFactory { createSources() }`；`ResolvableSource` |
| `source/online/HttpSource.kt` | 抽象基类，`network: NetworkHelper`、`baseUrl`、`id`（MD5 生成）、`headers`、`client`；旧式 `*Request`/`*Parse`（`protected open`，默认抛 `UnsupportedOperationException`）通过 `client.newCall(...).asObservableSuccess().map { parse(response) }` 串起；默认详情/章节请求按 Mihon 约定拼 `baseUrl + manga.url` / `baseUrl + chapter.url`（不额外补 `/`），解析详情后标记 `initialized = true`；`getImageUrl(page)`、`getImage(page, existingSize)`、`getImageRequest` 等辅助；`SChapter/SManga.setUrlWithoutDomain` 扩展 |
| `source/online/ParsedHttpSource.kt` | 解析型 HttpSource 抽象 |
| `source/model/Models.kt` | `SManga`、`SChapter` 为**接口**（`create()` 返回 `SMangaImpl`/`SChapterImpl`），字段对齐 Mihon extensions-lib 1.6/1.7 并保留 0.21.x 属性默认值；`Page`、`MangasPage`、`ChaptersPage`、`PagesPage`、`Filter<T>`、`FilterList`、`SMangaUpdate` 等 |
| `network/NetworkHelper.kt` | 共享 OkHttpClient：CookieJar、默认 UA、Cloudflare/UA 拦截器、日志等 |
| `network/OkHttpExtensions.kt` / `Requests.kt` / `ProgressListener.kt` / `HttpException.kt` | `awaitSingle()`、`awaitSuccess()`、`GET/POST` 构造、下载进度、异常类型 |
| `network/interceptor/*.kt` | `CloudflareInterceptor`、`NetworkInterceptors`、`UserAgentInterceptor` |
| `source/ConfigurableSource.kt` / `UnmeteredSource.kt` | 扩展常用可选接口 |
| `util/JsoupExtensions.kt` | Jsoup 扩展辅助 |
| `AppInfo.kt` | `AppInfo.versionName="1.0.0"` / `versionCode=1` |
| `uy/kohesive/injekt/Injekt.kt` + `api/InjektApi.kt` | `MihonInjektHolder` 保存宿主 `ApplicationContext` 与宽松 `Json`；`Injekt` scope 提供扩展所需的 `Injekt.get<Application>()` / `get<Json>()` 等绑定 |

二进制兼容红线（改动时必须保持）：
1. `*Request` / `*Parse` 的参数类型必须是 `okhttp3.Request` / `okhttp3.Response`（不能换成 `Any`）。
2. `SManga` 与 `SChapter` 是彼此独立的接口（不能改成谁继承谁），属性名/嵌套类型与 Mihon 一致。
3. 加载源 APK 的 `DexClassLoader` 父加载器必须是能解析兼容层的 classloader。

测试：
- `MihonSourceValidationTest.kt`（3 个用例）：端到端跑 home/search/detail/chapters/pages；验证 `HttpSource` 位于规范包 `eu.kanade.tachiyomi.source.online`；验证二进制兼容红线（`*Parse` 参数为 okhttp Response、`SManga`/`SChapter` 独立等）。
- `MihonSourceAdapterFilterTest.kt`（2 个用例）：用假源与假 `PluginContext` 验证 `content()` 会调用 `content.filter`、过滤 `banner` 图片并记录日志（2 -> 1）。

### 5.1.6 Venera JS 源引擎（`plugin-comic/.../venera/`）

| 文件 | 职责 |
|---|---|
| `VeneraJsEngine.kt` | 每个源一个 QuickJS 上下文与独立单线程执行器；负责 `init.js` 初始化、源脚本求值、`sendMessage` 原生桥、异步调用包装、图片解析/解密、账号与设置操作 |
| `VeneraJsInit.kt` | 内嵌压缩后的 Venera `init.js`（GPL-3.0，仅将 `setTimeout` 改为同步）+ `dockbox.js` 辅助函数；源码保留在 `plugin-comic/src/main/venera/` |
| `VeneraSourceStore.kt` | 按源 key 持久化 `<key>.json`（等价 Venera `.data`）：账号、token、settings、`_localStorage` 等 |
| `VeneraSourceAdapter.kt` | `ComicSource` → 内核 `ContentSource`：首页（first explore）、搜索、详情/章节、取图（`resolveImage` 按需解析 `onImageLoad`、`onResponse` / `modifyImage` / `onLoadFailed` 重试）；对 `chapters` 为空的单章/画廊型源（ehentai、hitomi、nhentai 等）合成入口章节并以 `epId=null` 调 `loadEp`、图片回调 eid 用 `"0"`；给图片请求补充源 CookieJar、规范化 `//` 地址、移除手写 `Accept-Encoding`；设置/登录委托 |
| `VeneraSourceFactory.kt` | `engine = "venera"`；从 JS 文本/URL 解析类名与 key（提取 key 后按 `^[A-Za-z0-9_]+$` 校验值，并以引擎实际 `meta.key` 为准），加载脚本并生成适配器；内置官方仓库 `venera-app/venera-configs` |

原生桥 `sendMessage` 同步实现：
- `http`：OkHttp（带每源 `PersistentCookieJar`），支持字符串/字节/JSON/表单 body 与自定义 headers；会移除源脚本手写的 `Accept-Encoding`，交由 OkHttp 自动协商并透明解压 gzip（避免 JS 侧拿到压缩字节导致解析失败）；源脚本显式设置的 `Cookie` 通过网络拦截器与 CookieJar 合并（手工值在前，且只作用于原始 host，与 Venera `CookieManagerSql` 一致）；
- `html`：基于 jsoup 的 `HtmlDocument` / `HtmlElement` / `HtmlNode`（querySelector、attributes、text、innerHTML、children、siblings、node 类型等）；`getText`/`node_text` 按 DOM `textContent` 语义返回（保留空白并包含 `<script>/<style>` 的 DataNode 内容，修复依赖内联脚本 JSON/变量的源）；`parent` 遇到 Document 返回 null 与 Dart 实现一致；
- `convert`：UTF-8/GBK/Base64、MD5/SHA1/SHA256/SHA512、HMAC、AES ECB/CBC/CFB/OFB、RSA；
- `load_data` / `save_data` / `delete_data` / `load_setting` / `isLogged` / `cookie` / `random` / `uuid` / `delay` / `compute` / `UI` / `getLocale` / `getPlatform` 等。
- `init()` 延迟到首次使用源时执行，避免启动恢复已安装源时被源脚本的初始化网络请求阻塞；包装层容忍源脚本自身未处理的 Promise 拒绝。
- 登录：密码 `account.login`、Cookie 字段 `account.loginWithCookies.validate`、WebView `checkStatus` / `onLoginSuccess`（`completeWebLogin` 同步 Cookie 与 localStorage 并写 `account="ok"`）；`logout` 调用源回调并清除账号标记。
- 解析兼容：`dockbox.js` 支持 `Map`/分组 `Map` 的 `chapters` 与 `Map` 标签，补齐旧 QuickJS 缺少的 `Array/String.prototype.at`、`replaceAll`、`flat/flatMap`；`multiPageComicList` 的 `loadNext(next)` 会缓存上一页 token（首屏传 `null`），`mixed` 的页参数按 1-based 传入（与 Venera `MultiPageLoadingState` 一致），搜索默认选项按 Venera `optionList` 规则生成；主上下文、`compute` 与 `modifyImage` 上下文均注入 `console.log/info/warn/error/debug` 转发到日志。

### 5.1.7 内置漫画阅读器（`plugin-comic/.../ui/ComicReader.kt`）

| 符号 | 职责 |
|---|---|
| `ComicReaderScreen` | 全屏阅读器：纵向连续 / 左翻 / 右翻、双击与双指缩放、点击区域翻页、音量键、进度条、邻页预加载、全屏控制栏 |
| `ComicReaderRoute` | 消费 `HostContentViewRequest`：拉取 `source.content`、章节切换、加载/失败重试，并转调 `ComicReaderScreen` |
| `createComicReaderView` | 返回 `ComposeView`（`DisposeOnDetachedFromWindowOrReleasedFromPool`），复用宿主 classloader 里的 Compose 运行时 |
| `ComicReaderSettings` | 通过 `PluginContext.config("host.comic.reader_mode")` 读写阅读模式 |
| `ReaderImageCache` | OkHttp + `LruCache<PageImage>`：支持 `imageHeaders`、`resolveImage`、`ImagePage.transform` / `onLoadFailed`（HTTP/解码失败最多重试 5 次）、`ImagePage.loader`（Mihon 走扩展自己的 `HttpSource.getImage(page)`，保证扩展 client 中的图片拦截器——如禁漫的切片还原——生效）与当前页 ±1/±2 预加载；下载时移除 `Accept-Encoding`、缺省补默认 User-Agent；长图用 `BitmapRegionDecoder` 切成约 4MB 竖向 strip（JPEG/PNG/WebP，其他格式回退整图切片），单页内存预算约 64MB、宽度上限 2048px，避免超过 GPU 最大纹理尺寸导致的白带/错位 |
| Venera `modifyImage` | `VeneraJsEngine.applyModifyImageScript` 在临时 QuickJS 上下文执行 `onImageLoad.modifyImage`（如 JMComic 的区块重排），实现 `Image.empty/copyRange/copyAndRotate90/fillImageAt/fillImageRangeAt` 与宽高查询，结果 PNG 编码回传；先执行 `onResponse` 再执行 `modifyImage` |
| 手势与绘制 | 页面用 `Canvas` 按 tile 只绘制可见区域并显式按宽高比占位；仅双指缩放或已放大时消费拖动，1x 单指拖动交给 `LazyColumn` / `Pager`，解决长条漫无法上滑；`peek` 让无 `resolveImage` 的源可直接用预加载结果占位 |

宿主 `ContentViewerDialog` 通过内核 `HostContentViewProvider` 拿到该原生 View 后全屏嵌入；未提供 Provider 的旧插件仍走宿主通用 `ImagesViewer` 兜底。

### 5.1.8 插件自定义 Dock 与进度上报（可选契约）

- `HostDockProvider.createDockView(context, pluginContext): View?`：返回非空原生 View 时整页替换该 HOST 的默认骨架（发现/搜索/源/设置 + 底栏隐藏）；返回 null 或抛异常回退默认骨架并记录日志。顶栏始终由宿主统一持有。自定义 Dock 需自管导航；源管理由宿主「插件控制台 → 该 HOST 源管理」入口兜底，始终可达。
- 资源释放：自定义 Dock / `HostCustomScreen` 返回的 View 可实现可选接口 `HostDockViewLifecycle.onRelease()`；宿主在 AndroidView `onRelease` 时调用（异常仅记日志），插件在此释放 WebView、播放器、线程池等资源。
- 手势约定：自定义 Dock 内的横向滚动组件（`HorizontalScrollView` / `ViewPager2` / `RecyclerView`）需自行消费横向触摸，避免与宿主顶层横向翻页冲突；`plugin-test-host` 示例包含横向滚动条供真机回归。
- `HostContentViewCallbacks.onProgress(chapterId, page, total)`：默认空实现，老插件无需改动；新插件在阅读器翻页时上报，宿主写入 `LibraryStore` 的进度/历史，供「聚合」页继续阅读。
- `PluginManifest.uiHint`（可选）：`accentColor`（`#RRGGBB`/`#AARRGGBB`）、`title`、`icon`，用于顶栏标题与底栏强调色；不升 `apiVersion`。

---

## 5.2 小说主插件 `plugin-novel`（host.novel）

### 5.2.1 模块与清单

- `com.android.application`（`applicationId/namespace = com.sasa.box.plugin.novel`），作为外部 `.sasap` 分发，不内置进主 App；`plugin.json` 与 `NovelHostPlugin.manifest` 一致：`id=host.novel`、`version=2.0.0`、`kind=HOST`、`contentType=NOVEL`、`engine=dex`、`entryClass=com.sasa.box.plugin.novel.NovelHostPlugin`。
- 依赖：`compileOnly` 内核、协程、Gson、Jsoup、OkHttp（宿主 classloader 提供）；`implementation` Rhino 1.8.1、JsonPath 3.0.0、JsoupXpath 2.5.5（排除 jsoup）、commons-lang3、antlr4-runtime、slf4j-api；启用 core library desugaring（`desugar_jdk_libs_nio`）兼容 minSdk 24/25 下 Rhino 的 `java.time` 引用。
- `packageSasap`：打包 `outputs/apk/debug/*.apk` 为 `plugin.apk` + `plugin.json`，产出 `plugin-novel/build/outputs/sasap/plugin-novel.sasap`；CI 产出并发布 `plugin-novel_<date>_<sha>.sasap`，同时运行 `:plugin-novel:testDebugUnitTest`。
- `NovelHostPlugin` 同时实现 `HostContentViewProvider`：`createContentView` 仅对 `ContentType.NOVEL` 返回 `NovelReaderView`，其他类型返回 `null`。
- 宿主移除 `:plugin-novel` 依赖与内置注册后，升级用户需手动导入 `.sasap`；历史 `host.novel` 书源记录保留，导入成功后由 `PluginBootstrap` 调用 `SourceRepository.onHostInstalled("host.novel")` 恢复。

### 5.2.2 `LegadoSourceFactory`（engine = `legado`）

- `create(config)`：`createAll(config.raw).firstOrNull()`。
- `createAll(raw)`（IO 线程）：
  1. `resolveText(raw)`：`http(s)://` 开头则用 `context.http().get(url)` 拉取订阅，否则视为原始文本；
  2. `JsonParser.parseString(text)` 解析，接受数组、`{ "bookSources": [...] }`、单个对象；
  3. 每项 `LegadoBookSource.parse(...)`，过滤 `enabled == true` 且 `searchUrl` 非空或 `exploreUrl` 非空的源；
  4. 生成 `LegadoNovelSource(source, context)`。
- `LegadoBookSource` 字段与 Legado JSON 对齐：`bookSourceUrl/Name/Group/Type`、`enabled`、`enabledExplore`、`enabledCookieJar`、`jsLib`、`header`、`exploreUrl`、`searchUrl`、`loginCheckJs`、`coverDecodeJs`、五套规则（`ruleExplore/Search/BookInfo/Toc/Content`）等。`LegadoNovelSource` 对同一书源的调用通过 `Mutex` 串行化，避免内部 HashMap 状态并发竞争。

### 5.2.3 Legado 引擎（`plugin-novel/.../legado/`）

| 文件 | 职责 |
|---|---|
| `LegadoJsEngine.kt` | Rhino 运行时：每个书源一个实例并串行 `eval`；`ClassShutter` + `WrapFactory` 白名单，只暴露 JS API 与数据模型；屏蔽 `android.*` / `com.sasa.box.*`（白名单外）/ 文件/反射/线程等；通过 `observeInstructionCount` 限制单次 JS 执行 8 秒 |
| `LegadoJsApi.kt` | 暴露给 JS 的 `java` 对象及 `cookie` / `cache` / `infoMap`：`ajax/connect/get/post`、编码/哈希/加解密（AES/DES/3DES/RSA/签名）、时间/URI/文件缓存等 |
| `LegadoAnalyzeUrl.kt` | URL 模板与 JS 求值、`{{}}`/分页 `<a,b>`、URL 后置 JSON 选项（method/body/headers/retry/bodyJs 等）、query/form 编码、Cookie 注入与重试 |
| `LegadoAnalyzeRule.kt` / `RuleAnalyzer.kt` | 规则切分与求值：CSS、`@XPath:`、`@Json:`/JSONPath、`@js:`/`<js>`、`@webjs:`（无 WebView 时回退 Rhino）、`@put/@get`、`{{}}`、`##regex##replacement###` 等 |
| `LegadoHtmlAnalyzer.kt` / `LegadoXPathAnalyzer.kt` / `LegadoJsonAnalyzer.kt` / `LegadoRegexAnalyzer.kt` | 对应解析器（Jsoup / JsoupXpath / JsonPath / 正则） |
| `LegadoCrypto.kt` | 纯 JVM Base64、编码/哈希/HMAC、对称/非对称加密、签名、JS URL 对象 |
| `LegadoWebBook.kt` | 发现/搜索/详情/多页目录/多页正文/子内容/标题与全文替换流程 |
| `LegadoRuntime.kt` | 单源运行期状态：变量、Cookie、缓存、infoMap、JS 引擎、HTTP 客户端；通过 `PluginContext.config` 持久化；文件操作限制在 cache/data 目录内 |
| `LegadoModels.kt` | 书源、规则、书籍/章节模型及 `LegadoUrls` 工具 |
| `LegadoHttp.kt` / `LegadoHtmlFormatter.kt` | OkHttp 请求与编码识别；正文/简介净化与 `<img>` 保留 |

### 5.2.4 `LegadoNovelSource`（`ContentSource`）

- `id = "legado:" + stableId(bookSourceUrl + bookSourceName)`（与原规则引擎保持 id 稳定）；`contentType = NOVEL`。
- `capabilities`：`SEARCH`、`DETAIL`、`CHAPTERS`、`CONTENT`；若 `explorable()` 则加 `HOME`、`CATEGORY`、`FILTER`。
- `home/category/search/detail/chapters/content/filters` 全部委托 `LegadoWebBook`；`content()` 返回 `ContentPayload.Text`。由于 `LegadoHtmlFormatter` 会剥离段落标签只保留文本换行与 `<img>`，适配层会在正文不含块级标签时把换行转为 `<br>`，保证阅读器与宿主 WebView 兜底都能正确分段。

### 5.2.5 内置小说阅读器（`NovelReader.kt`）

- `NovelReaderView` 是纯 Android framework View（`FrameLayout`），通过 `HostContentViewProvider` 交给宿主全屏嵌入，不依赖 Compose；随 `plugin-novel` 外部 DEX 插件一起分发。
- 正文：加载 `source.content(item.id, chapter.id)`；`ContentPayload.Text` 的 HTML 先移除 `<script>/<style>`，再用 `Html.fromHtml(..., FROM_HTML_MODE_LEGACY)` 渲染为 `TextView`；加载中/失败提供提示与点击重试。
- 章节：顶栏显示书名与当前章节，「返回」回调 `callbacks.onDismiss()`；「上一章 / 下一章」切换章节，「目录」用单选 `AlertDialog` 跳转；每章阅读位置在本次会话内记忆。
- 阅读设置：底部「Aa」打开设置面板，可调字号 14–30sp、切换白色 / 纸张 / 护眼 / 夜间主题；持久化到 `PluginContext.config` 的 `host.novel.reader_font_sp` / `host.novel.reader_theme`。
- 体验：底部显示章节进度与滚动百分比；内存 `LinkedHashMap` 缓存最多 12 章正文，加载后单协程依次预取相邻章节；`onDetachedFromWindow` 取消协程作用域。
- 回退：若 `HostContentViewProvider` 未返回 View（旧插件或异常），宿主 `ContentViewerDialog` 仍使用通用 `TextViewer`。

### 5.2.6 安全边界与已知限制

- **执行不可信 JS**：Legado 书源的 `@js` / `<js>` / `jsLib` 会在宿主进程经 Rhino 执行。沙箱采用内部类白名单（`LegadoJsApi`、`LegadoJsResponse`、`LegadoAnalyzeRule`、书籍/章节/规则模型、Cookie/Cache/加密 API 等），`LegadoSourceRuntime` 与 `PluginContext` 属性已改为私有，`android.*` 与内核/其他插件类不可见；单次求值 8 秒超时。但这仍不等于强隔离，来源不明的书源不应视为可信。
- **无真实 WebView**：`@webjs` 退回 Rhino 求值，依赖 DOM 的 JS 可能返回空；URL 选项 `webJs`、`loginUrl`/`loginUi`、`coverDecodeJs` 等尚未完整实现。`@js` 规则现已执行，旧版“刻意跳过 @js”的策略已改变。
- **其他**：Cookie 域名归一化为最后两段（`co.uk` 等后缀可能串域）；`LegadoSourceRuntime` 状态由适配层 Mutex 串行保护，但外部直接调用 runtime 并未完全线程安全。

### 5.2.7 测试

- `LegadoSourceValidationTest.kt`（6 个）：Legado 导入与全链路、`exploreUrl`、远程订阅、过滤非法源、畸形 JSON、`@js` 由 Rhino 执行。
- `LegadoEngineCompatibilityTest.kt`（10 个）：URL 选项 POST/bodyJs/JSONPath、表单编码与分页重试、GBK meta 解码、规则运算符/模板/替换、CSS/XPath/JSON/JS、变量与 Cookie、发现/详情/多页目录/多页正文/子内容/全文替换、书源变量持久化、错误处理，以及 JS 无法访问 host runtime/plugin context。

---

## 5.3 影视主插件 `plugin-video-zero`（host.video）

### 5.3.1 模块与清单

- `com.android.library`，编译进主 App。依赖：`:sasa-kernel`、`:runtime-python-api`、协程、Gson、OkHttp。
- `VideoHostPlugin`：`id=host.video`、`version=0.1.0`、`kind=HOST`、`contentType=VIDEO`、`engine=builtin`、`extensionPoints = StandardExtensions.ALL`。
- `onInstall(context)`：
  - `context.runtime(PythonRuntimeService.RUNTIME_ID) as? PythonRuntimeService ?: error("缺少内置 Python 运行时服务：python")`；
  - 创建 `ZeroSourceFactory(runtime, http)` 并 `context.registerSourceFactory(sourceFactory)`。
- `onEnable`/`onDisable`：只记日志（启动 Python 是重量级操作，首次导入源时惰性启动）。
- `onUninstall`：`runCatching { pythonRuntime?.clear() }`、清空工厂，不关闭宿主运行时服务。
- 提供 UI/调试辅助方法：
  - `selfCheck(): String`：调用 `runtime.start()` 并输出 Python 版本、端口、pyc/cache 目录、`t4_api`、`runtime.selfCheck()` 与最近 20 条 Python 日志。
  - `loadSource(key, ext?)`：确保 `runtime.start()` 成功 → `loadSpider` → `setRecentPyKey` → 注册到 factory。

### 5.3.2 `ZeroSourceFactory`（engine = `hipy`）

- `create(config)`：`key = config.extra["key"] ?: config.key`；`runtime.loadSpider(key)`（失败返回 null）；`setRecentPyKey(key)`；显示名 `loaded.data ?: config.name ?: key`；返回 `ZeroSource`。
- `createAll(raw)`（IO 线程）：
  - raw 以 `[` 开头：解析 JSON 数组 `[{key,name}]`；否则按换行分隔，忽略空行与 `#` 注释，每行 `key to key`。
  - 空条目返回空列表。
  - `runtime.start()`，失败抛 `IllegalStateException("Python 运行时启动失败：...")`（由上层展示给用户）。
  - 对每个 `(key, name)`：`runtime.loadSpider(key)`，失败抛 `check` 异常「加载源失败（key）」；`setRecentPyKey`；记录显示名；生成 `ZeroSource`。
- `register(key, name)` / `clear()`：维护 `discovered` 映射。

### 5.3.3 `ZeroSource`：CatVod 协议 ↔ 内核模型

- `id = key`、`name = displayName`、`contentType = VIDEO`。
- `capabilities = HOME, CATEGORY, SEARCH, DETAIL, CHAPTERS, CONTENT`。
- `meta = SourceMeta(engine="hipy", extra={key, t4_api=runtime.t4Api() ?: ""})`。

所有方法都通过 `runtime.invoke(key, method, ...args)` 调 Python 侧 Spider，再解析其返回的 CatVod JSON：

| 内核方法 | 调用 Python | 参数 | 解析要点 |
|---|---|---|---|
| `home()` | `homeContent` | `false` | `list[]` → `MediaItem` |
| `category(categoryId, page, filter)` | `categoryContent` | `categoryId, page.toString(), filter.isNotEmpty(), filter` | `list/page/pagecount`，`hasMore = page < pagecount` |
| `search(query, page)` | `searchContent` | `query, false, page.toString()` | 同上分页解析 |
| `detail(itemId)` | `detailContent` | `listOf(itemId)` | `list[0]` → `MediaDetail(item, chapters, metadata={director, actor, year, area, lang})` |
| `chapters(itemId)` | — | — | 直接复用 `detail(itemId)?.chapters` |
| `content(itemId, chapterId)` | `playerContent` | `flag, rawId, null` | `chapterId` 按 `\|` 拆成 `flag\|\|url`；解析 `playerContent` JSON |
| `filters()` | `homeContent` | `true` | 取 `filters[]`：`key/name/value[{v,n}]`（当前 UI 未直接使用 `filters()`） |

JSON 字段映射（`toMediaItem`）：
- `id`：`vod_id` 或 `id`；`title`：`vod_name` 或 `name`；
- `cover`：`vod_pic` 或 `pic`；`subtitle`：`vod_remarks` 或 `remarks`；
- `description`：`vod_content` 或 `desc`；`tags`：`vod_class` 按 `,` `/` 切分；
- `extra`：`year=vod_year`、`area=vod_area`、`typeName=type_name`；`sourceId = id`。

章节解析（`parseChapters`）：
- CatVod 约定：`vod_play_from = "线路1$$$线路2"`；`vod_play_url = "第1集$url1#第2集$url2$$$..."`。
- 按 `$$$` 拆线路、按 `#` 拆剧集、每条再按第一个 `$` 拆「标题/URL」。
- 生成的 `Chapter.id = "$lineName||$url"`、`title = 标题或"第N集"`、`order` 递增、`group = lineName`、`extra={flag, url}`。

播放解析（`parsePlayer`）：
- 读取 `header` 对象为 headers；`parse`（缺省 0）；`url = playUrl ?: url`。
- `parse == 1 && url 非空` → `ContentPayload.Web(url, headers)`（需要 WebView 嗅探）。
- 否则 `ContentPayload.Video(url, headers, line = flag.ifEmpty { null }, needProxy = headers.isNotEmpty())`。

---

## 5.4 测试子插件

### 5.4.1 `plugin-test-filter`（addon.video.testfilter）

- 模块：`com.android.application`，`compileOnly` 内核与协程；构建产物被主 App 的 `copyTestPluginAssets` 复制为 `assets/plugins/addon.video.testfilter/plugin.apk`，并动态生成 `plugin.json`。
- 清单（`TestFilterPlugin.manifest` 与构建脚本生成的 `plugin.json` 一致）：
  - `id = addon.video.testfilter`、`version = 1.0.0`、`kind = ADDON`；
  - `parentId = host.comic`、`extensionPointId = content.filter`；
  - `engine = dex`、`entryClass = com.sasa.box.plugin.testfilter.TestFilterPlugin`。
- 实现 `AddonPlugin.provide()` 返回 `FilterImpl : StandardExtensions.ContentFilter`：
  - `filterText`：剔除含「更多精彩请访问 / 本站域名 / 请记住本站」或 `【广告】` 开头的行；
  - `filterImages`：过滤 URL 含 `/ad/` 或 `banner` 的图片；
  - `filterPlayUrl`：把 `http://` 升级为 `https://`。
- 用途：端到端验证「磁盘 dex → `DexClassLoader` → `SasaPlugin` → 内核 `installAll` → 绑定到 `host.comic/content.filter` → `MihonSourceAdapter` 调用」。
- 已知命名问题：id 含 `video` 但父插件是 `host.comic`，语义不一致（不影响功能）。

### 5.4.2 `plugin-test-host`（host.test）

- 模块：`com.android.application`，`compileOnly` 内核与协程；`plugin.json` 随模块提交，构建时复制到 `assets/plugins/host.test/`；也支持 `:plugin-test-host:packageSasap` 产出 `.sasap`。
- 清单：`id=host.test`、`name=测试主插件`、`version=1.0.0`、`kind=HOST`、`contentType=MUSIC`、`engine=dex`、`entryClass=com.sasa.box.plugin.testhost.TestHostPlugin`、`minKernel=1.0.0`、`extensionPoints=StandardExtensions.ALL`。
- 同时实现 `HostPlugin` 与 `HostUiProvider`：
  - `onInstall` 注册 `TestHostSourceFactory`（engine=`testhost`）；
  - `TestHostSource`（`id=testhost:sample`，MUSIC，支持 HOME/SEARCH/DETAIL/CHAPTERS/CONTENT）返回示例数据；
  - `customScreens()` 返回一个 `HostCustomScreen(title="插件页")`，`createView` 构造原生 `LinearLayout`（两个 TextView + 一个计数按钮 + 显示 `pluginContext.pluginDataDir("host.test")`）。
- 用途：验证外部 DEX 主插件热插拔（安装后侧边栏即时出现新页面，卸载后页面与源一起清理）以及第二层原生 UI 扩展。

---

## 5.5 插件包签名与权限声明（P1）

### 5.5.1 清单字段

- `permissions`: `List<String>`，可选，取值范围 `network` / `storage` / `runtime.python` / `webview`；未知或重复项会被 `PluginManifest.validate()` 拒绝。用于安装确认页/批量确认页展示，并已接入**声明式软隔离**（R2）：内核 `PermissionScopedPluginContext` 对 `http()`（需 `network`）与 `runtime("python")`（需 `runtime.python`）抛 `SecurityException`；宿主 `HostViewPolicy` 对 `HostDockProvider`/`HostUiProvider` 返回的 View 树检测 `WebView`（需 `webview`）。
  **边界**：`pluginDataDir`/`cacheDir` 之外的文件能力不做内核级承诺；DEX 插件与宿主同进程，直接 `new OkHttpClient()` / `androidContext()` / 反射仍可绕过，不是安全沙箱。真正硬隔离是独立进程方案，留待后续。
- `signature` / `pubkeyId`: 可选元数据，不升 `apiVersion`。`pubkeyId` 若在清单中出现，必须与包内 `SIGNATURE` 的有效签名 `pubkeyId` 一致；清单声明 `pubkeyId` 但包未签名会被拒绝。

### 5.5.2 签名规范（可复现）

1. 取包内所有非目录条目，排除根目录 `SIGNATURE`，按条目路径 UTF-8 字节序升序排列。
2. 依次向 SHA-256 输入 `path_utf8 || 0x00 || uint64_be(content_length) || content_bytes`，得到 32 字节摘要。
3. 使用 Ed25519 对该 32 字节摘要签名（不是 Ed25519ph）。
4. `SIGNATURE` 为 UTF-8 JSON：`algorithm`（固定 `ed25519`）、`pubkeyId`、`publicKey`（SPKI DER Base64）、`signature`（64 字节签名 Base64）。
5. 验签使用 BouncyCastle lightweight API（`bcprov-jdk18on`），兼容 minSdk 24；`PluginSignature.verifyPackage` 会校验算法、Base64、SPKI DER 公钥与签名；任何失败/损坏在 `PluginInstaller.inspectDetailed` / `install` 直接拒绝。
6. 未签名包允许安装但确认页/市场显示「未签名」风险徽章；`pubkeyId` 官方默认公钥为 `618343aac77a05df`（公钥在 `DockBox-plugins/keys/plugin_signing_public.pem`，签名工具默认取公钥指纹前 16 位）。

### 5.5.3 信任库（TOFU）

- `PluginTrustStore`：内置官方默认公钥受信；其他 `pubkeyId` 首装成功时记录其 SPKI DER Base64 到 `dockbox_plugin_trust`；同一 `pubkeyId` 后续出现不同公钥时返回 `KeyChanged`，确认页必须勾选二次确认（`allowKeyChange=true`）才能安装并覆盖记录。
- 密钥轮换可用 `tools/sign-sasap --pubkey-id <旧id>` 保持 `pubkeyId` 不变；`PluginSignature` 校验签名本身，不强制 `pubkeyId` 等于当前公钥指纹（TOFU 负责绑定）。

### 5.5.4 签名工具

```bash
# 依赖 python3 + OpenSSL 3（支持 Ed25519）
tools/sign-sasap plugin_signing_private.pem plugin-comic.sasap -o plugin-comic.signed.sasap
# 指定 pubkeyId（密钥轮换测试）
tools/sign-sasap new_private.pem plugin-comic.sasap -o rotated.sasap --pubkey-id 618343aac77a05df
```

## 5.6 插件间协作与扩展点现状

- **已实际消费**：`host.comic` 的 `content.filter` ← `addon.video.testfilter`（`MihonSourceAdapter` / `VeneraSourceAdapter` 的取图路径）。
- **已声明未消费**：`translate`、`image.enhance`、`search.rank`、`downloader`、`payload.post`、`source.adapter`，各 HOST 通过 `StandardExtensions.ALL` 声明，供后续子插件挂载。
- **插件间通信规则**：只能 `PluginContext.extensionsOf(pluginId, pointId, cls)` 获取契约实现，或 `childrenOf`/`manifestOf` 读元数据；不能持有其他插件实例。

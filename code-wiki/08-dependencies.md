# 08 · 依赖关系、索引与已知限制

## 8.1 模块依赖矩阵

图例：**I** = `implementation`，**C** = `compileOnly`，**T** = `testImplementation`，**A** = `api`，**→** = 构建期复制产物/资源。

| 模块 | `sasa-kernel` | `runtime-python-api` | 其他模块 | 平台/三方依赖 |
|---|---|---|---|---|
| `sasa-kernel` | — | — | — | **A** `kotlinx-coroutines-android`、`gson`、`okhttp`；**I** `bouncycastle`（`bcprov-jdk18on` 1.78.1，Ed25519 验签）；**T** `junit` |
| `app` | **I** | **I** | **I** `plugin-video-zero`；构建期 → `plugin-test-filter`、`plugin-test-host` 的 APK | 协程、OkHttp、Gson、**okhttp-zstd**（含 zstd-kmp native，供 Mihon 扩展 `okhttp3.zstd.Zstd`）、Jsoup（同时经宿主 classloader 供漫画/小说插件）、androidx.preference（依赖宿主资源表）、quickjs-wrapper-android（QuickJS native，供漫画插件 Venera JS 源；`ndk.abiFilters` 为 arm64-v8a / armeabi-v7a / x86_64）、Media3(exoplayer/hls/datasource/ui)、core-ktx、activity-compose、materialkolor、Compose BOM + ui/foundation/material3/material-icons-extended、lifecycle compose、ui-tooling(-preview) |
| `runtime-python-api` | — | — | — | Gson |
| `runtime-python` | — | **I** | — | Chaquopy 17.1.0（CPython 3.11 + pip 包）、Gson、JUnit |
| `plugin-comic` | **C**（`sasaKernelFromRepo=true` 时远程 AAR）+ **T** | — | — | **C** 协程、OkHttp、Jsoup、androidx.preference、Compose BOM + ui/foundation/material3/material-icons-extended、quickjs-wrapper-java；**I** RxJava、kotlinx-serialization-json(-okio，排除 okio)、okhttp-brotli/logging（排除 OkHttp 核心）；**T** 同左 + JUnit |
| `plugin-novel` | **C**（`sasaKernelFromRepo=true` 时远程 AAR）+ **T** | — | — | **C** 协程、Gson、Jsoup、OkHttp；**I** Rhino 1.8.1、json-path 3.0.0、JsoupXpath 2.5.5（排除 jsoup）、commons-lang3 3.12.0、antlr4-runtime 4.7.2、slf4j-api 2.0.17；coreLibraryDesugaring `desugar_jdk_libs_nio` 2.1.5；**T** 同左 + JUnit |
| `plugin-video-zero` | **I** | **I** | — | 协程、Gson、OkHttp；**T** JUnit |
| `plugin-test-filter` | **C**（或远程 AAR） | — | — | **C** 协程 |
| `plugin-test-host` | **C** | — | — | **C** 协程 |
| `pyramid` | — | — | — | 仅作为 Python 源码/资源载体，被 `runtime-python` 的 Chaquopy `sourceSets` 引用 |

补充：
- 宿主 `ndk.abiFilters = [arm64-v8a, armeabi-v7a, x86_64]`：`quickjs-wrapper-android 3.2.3` 提供 arm64-v8a/armeabi-v7a/x86/x86_64，`zstd-kmp-android 0.4.0` 提供 arm64-v8a/armeabi-v7a/x86/x86_64，因此 CI 新增 emulator x86_64 API 35 运行 instrumented 冒烟（`:app:connectedDebugAndroidTest`）。
- `app` 通过 `implementation(project(":sasa-kernel"))` 引入内核；`kotlinx-coroutines-android` / `okhttp` / `gson` 在内核中是 `api`，会传递到 app；`bouncycastle` 为内核 `implementation`。
- `plugin-comic` 用 `compileOnly` 引用宿主 classloader 会提供的库：协程、OkHttp、Jsoup、androidx.preference、Compose 运行时、`quickjs-wrapper-java`；漫画专属的 RxJava、kotlinx-serialization、okhttp-brotli/logging 改为 `implementation` 随 `.sasap` 分发，并由插件 classloader 提供给 Mihon 扩展。QuickJS native 库（`wrapper-android`）仍由 app 打包提供（Android 10+ 不能从可写目录 `dlopen` 插件解压的 `.so`）；宿主 ABI 为 arm64-v8a / armeabi-v7a / x86_64（x86_64 供 CI emulator 冒烟）。
- `plugin-novel` 已改为外部 `.sasap`（`com.android.application`）：内核/协程/Gson/Jsoup/OkHttp 用 `compileOnly` 由宿主提供；Rhino、JsonPath、JsoupXpath、commons-lang3、antlr4-runtime、slf4j-api 随插件 APK 打包。开启 core library desugaring（`desugar_jdk_libs_nio`）以支持 minSdk 24/25 下 Rhino 的 `java.time` 引用；内置阅读器 `NovelReaderView` 只使用 framework View，不增加 Compose 依赖。
- AGP 9.4.1 + Gradle 9.8.2 + Kotlin 2.4.21；Chaquopy 插件仅在 `runtime-python` 中 `apply`（根 `build.gradle.kts` 声明 `apply false`）。

## 8.2 第三方依赖清单（按用途）

| 用途 | 依赖 | 使用位置 |
|---|---|---|
| 异步/协程 | Kotlin Coroutines | 全模块 |
| JSON | Gson | 内核、app、runtime、各插件 |
| JSON 序列化 | kotlinx-serialization-json / okio | `plugin-comic`（`implementation`，随 `.sasap` 分发） |
| HTTP | OkHttp 5.5.1（插件额外打包 brotli/logging 拦截器；zstd 已移除） | 内核 `PluginHttp`、app、各插件、Mihon 兼容层 |
| HTML 解析 | Jsoup 1.23.2（`plugin-novel` compileOnly，由宿主提供） | `plugin-novel` Legado 规则引擎、Mihon 兼容层、app（供宿主 classloader） |
| Legado 规则引擎 | Rhino 1.8.1、JsonPath 3.0.0、JsoupXpath 2.5.5、commons-lang3 3.12.0、antlr4-runtime 4.7.2、slf4j-api 2.0.17 | `plugin-novel`（`implementation`，随 `.sasap` 分发） |
| 响应式 | RxJava 1.3.8 | `plugin-comic`（`implementation`，Mihon 兼容层的 `Observable` fetch* 方法） |
| 媒体播放 | AndroidX Media3 1.11.1（exoplayer / exoplayer-hls / datasource / ui） | `ContentViewer.VideoPlayer` |
| UI | Jetpack Compose BOM `2026.09.00`、Material3 `1.5.0-alpha29`、material-icons-extended、foundation、ui | `app`；`plugin-comic` 以 `compileOnly` 复用运行时并内置漫画阅读器 |
| 动态取色 | materialkolor `5.0.1` | `SasaBoxTheme`（Android < 12 回退） |
| 生命周期 | lifecycle-runtime-compose / viewmodel-compose `2.11.0` | `app` |
| 偏好存储 | androidx.preference | app（同时在 classpath 提供给 Mihon 扩展）；plugin-comic compileOnly |
| JS 引擎 | `wang.harlon.quickjs:wrapper-android` `3.2.3`（宿主 native）/ `wrapper-java`（插件 compileOnly）；Rhino 1.8.1（`plugin-novel` 打包） | Venera JS 源（`VeneraJsEngine`，宿主 `QuickJSLoader.init()`）；Legado `@js`/`jsLib`/`@webjs` 回退（`LegadoJsEngine`） |
| 嵌入式 Python | Chaquopy `17.1.0` | 仅 `runtime-python` |
| Python pip 包 | `requests>=2.31,<2.33`、`urllib3>=2.0,<2.4`、`beautifulsoup4`、`lxml`、`pycryptodome`、`pyquery`、`cssselect<1.4.0`、`jsonpath-ng`、`cachetools<6.0.0` | `runtime-python`（实际由 `chaquopy.defaultConfig.pip.install` 安装） |
| Python 依赖清单差异 | `assets/python-assets/requirements.txt` 额外列出 `js2py`、`ujson`、`jsonpath`、`json5`、`jinja2`，但未写入 `runtime-python/build.gradle.kts` 的 `pip.install` 块；两处需保持对齐 | `runtime-python` |
| Ed25519 签名 | BouncyCastle `bcprov-jdk18on` 1.78.1 | `sasa-kernel`（`PluginSignature` 验签；minSdk 24 不能依赖 API 33+ 系统 Ed25519；`tools/sign-sasap` 在构建机用 OpenSSL 3 签名） |
| 测试 | JUnit 4.13.2 | 内核、插件、app（市场/明文域名/加密纯逻辑）JVM 单测 + instrumented 冒烟（GitHub emulator runner，x86_64） |

版本目录中还有不少未在模块依赖里使用的条目（如 nanohttpd、room、mmkv、coil、autosize、danmaku 等），应是历史遗留/预留；`quickjs-wrapper-android/java` 现已用于 Venera JS 源，不再是遗留条目。

## 8.3 关键类与函数索引

### 8.3.1 内核 `sasa-kernel`

| 符号 | 位置 | 说明 |
|---|---|---|
| `SasaKernel` | `SasaKernel.kt` | 注册中心；`installAll` / `uninstall` / `setEnabled` / `extensionsOf` / `firstExtensionOf` / `subtreeOf` / `childrenOf` / `hostsOf` / `roots` / `registerRuntime` / `runtime` / `runtimes` / `registerSourceFactory` / `sourceFactory` / `engines` / `registerSource` / `sourcesOf` / `source` / `removeSource` / `compareVersion` |
| `InstallReport` / `InstallFailure` | `SasaKernel.kt` | 安装结果模型 |
| `PluginManifest` | `plugin/Plugin.kt` | 清单数据类；`gson()`、`validate()`、`isRoot` |
| `PluginManifestDeserializer` | `plugin/Plugin.kt` | 显式归一化默认值的 Gson 反序列化器 |
| `PluginKind` / `ExtensionPointDecl` | `plugin/Plugin.kt` | 插件角色、扩展点声明（`id/name/description/contract/maxBindings/optional`） |
| `SasaPlugin` / `HostPlugin` / `AddonPlugin` | `plugin/Plugin.kt` | 生命周期与宿主/子插件接口 |
| `PluginContext` / `PluginHttp` | `plugin/Plugin.kt` | 插件能力上下文与最小 HTTP |
| `HostUiProvider` / `HostCustomScreen` | `plugin/HostUi.kt` | HOST 原生 View 页面扩展 |
| `HostContentViewProvider` / `HostContentViewRequest` / `HostContentViewCallbacks` | `plugin/HostUi.kt` | HOST 自定义内容消费界面（返回原生 View；漫画与小说插件分别用其内置阅读器） |
| `SasaKernel.contentViewProviderFor(sourceId)` | `SasaKernel.kt` | 按源归属查找 HOST 的内容 View Provider |
| `ContentSource` / `SourceMeta` | `source/ContentSource.kt` | 统一内容源 |
| `SourceFactory` / `SourceConfig` / `SourceRepository` | `source/ContentSource.kt` | 源工厂、配置、仓库描述 |
| `ContentType` / `Capability` / `MediaItem` / `Chapter` / `MediaDetail` / `PagedResult` / `Filter` / `FilterValue` / `Subtitle` | `model/Media.kt` | 类型中立模型 |
| `ContentPayload`（Video/Images/Text/Audio/Web/Empty） | `model/ContentPayload.kt` | 类型中立载荷 |
| `StandardExtensions` | `extension/StandardExtensions.kt` | 7 个扩展点契约与声明、`ALL` |
| `RuntimeService` | `runtime/RuntimeService.kt` | 运行时服务抽象 |
| `DexPluginLoader` | `loader/DexPluginLoader.kt` | `scan` / `load` / `loadAll` / `unload` / `loadedPlugins` / `sha256` |
| `PluginInstaller` | `loader/PluginInstaller.kt` | `inspect` / `inspectDetailed` / `install` / `uninstall` / `backup` / `restoreBackup` / `InstallError` |
| `PluginSignature` / `PluginPermission` | `security/PluginSignature.kt` / `PluginPermission.kt` | 规范化摘要、SIGNATURE 解析与 Ed25519 验签、权限枚举 |
| `SecretBox` / `AesGcmCipher` / `EncryptedTextFile` | `security/SecretBox.kt` | AndroidKeyStore AES/GCM、明文自动加密迁移 |
| `MarketIndexParser` / `MarketCatalog` / `MarketHttp` / `MarketRepository` / `MarketSettings` | `app/.../market/` | 市场索引解析、兼容与闭包、HTTP 缓存/下载、索引源配置 |
| `CleartextAllowlist` / `CleartextDomains` / `CleartextPlatformBridge` | `app/.../network/` | 明文白名单、域名扫描、OkHttp Platform 包装 |
| `PluginTrustStore` | `app/.../plugin/PluginTrustStore.kt` | 签名公钥 TOFU |
| `PluginLoader` / `InstalledPlugin` / `LoadedPlugin` / `PluginLoadError` | `loader/PluginLoader.kt` | 加载器抽象与错误类型 |

### 8.3.2 宿主 `app`

| 符号 | 位置 | 说明 |
|---|---|---|
| `SasaApp` | `base/SasaApp.kt` | Application，后台启动内核 |
| `PluginBootstrap` | `plugin/PluginBootstrap.kt` | `init` / `preparePackage` / `prepareDownloadedPackage` / `importPreparedPackage` / `importPreparedPackages` / `importPackage` / `uninstallPlugin` / `setPluginEnabled` / `state` / `kernel` / `installedLoader` / `pluginRoot` |
| `AndroidPluginContext` | `plugin/PluginBootstrap.kt` | `PluginContext` 的 Android 实现（`attach` 晚绑定内核） |
| `BuiltinPluginExtractor` | `plugin/PluginBootstrap.kt` | `extract(context, pluginRoot, removedIds)` |
| `OkHttpPluginHttp` | `plugin/PluginBootstrap.kt` | `PluginHttp` 的 OkHttp 实现 |
| `RemotePythonRuntime` | `runtime/python/RemotePythonRuntime.kt` | Python 运行时 Binder 客户端 |
| `SourceRepository`（UI 单例） | `ui/content/SourceRepository.kt` | `bind` / `factoriesOf` / `sourcesOf` / `importRaw` / `importFromUri` / `importFromUrl` / `importFromRepository` / `fetchExtensionRepo`（Mihon + Venera 索引）/ `remove` / `onHostInstalled` |
| `SasaBoxApp` | `ui/SasaBoxApp.kt` | 应用根 Composable、动态导航 |
| `HostDiscoverTab` / `HostSearchTab` / `HostSourcesTab` / `ContentDetailDialog` | `ui/content/HostContent.kt` | 通用内容发现/搜索/源管理/详情 |
| `ContentViewerDialog` / `CoverImage` | `ui/content/ContentViewer.kt` | 通用内容查看器与封面加载（支持封面 headers） |
| `ComicReaderScreen` / `ComicReaderRoute` / `createComicReaderView` / `ComicReaderSettings` / `ReaderImageCache` | `plugin-comic/.../ui/ComicReader.kt` | 漫画插件内置阅读器、模式持久化与图片缓存/预加载 |
| `SourceSettingsDialog` / `WebLoginDialog` | `ui/content/SourceSettingsDialog.kt` | 源设置、账号登录与 WebView 登录 |
| `SasaBoxTheme` / `UiSettings` | `ui/theme/*.kt` | 主题与界面开关（阅读模式已由 `ComicReaderSettings` 管） |

### 8.3.3 运行时与插件

| 符号 | 位置 | 说明 |
|---|---|---|
| `PythonRuntimeService` | `runtime-python-api/.../PythonRuntimeService.kt` | 运行时契约 |
| `PythonRuntimeProbe` | `runtime-python-api/.../PythonRuntimeProbe.kt` | `inspect(context)` 安装/版本/组件/签名探测 |
| `PythonRuntimeCodec` | `runtime-python-api/.../PythonRuntimeCodec.kt` | AIDL 字符串编解码 |
| `IPythonRuntime` | `runtime-python-api/.../IPythonRuntime.aidl` | Binder 接口 |
| `PythonRuntimeHostService` | `runtime-python/.../PythonRuntimeHostService.kt` | 运行时 APK 的 Service |
| `ChaquopyPythonRuntime` | `runtime-python/.../ChaquopyPythonRuntime.kt` | Chaquopy 实现（`start`/`loadSpider`/`invoke`/`proxyInvoke`/...） |
| `zero_bridge.py` | `runtime-python/src/main/python/zero_bridge.py` | Python 胶水：`setup`、`get_spider`、`invoke`、`proxy_invoke`、`t4_api`、`selfcheck` |
| `ComicHostPlugin` / `MihonSourceLoader` / `DexStrings` / `MihonSourceFactory` | `plugin-comic/.../ComicHostPlugin.kt` | 漫画 HOST 与 Mihon 源 APK 加载 |
| `MihonSourceAdapter` | `plugin-comic/.../MihonSourceAdapter.kt` | Mihon `Source` → 内核 `ContentSource`，含源设置/网页登录 |
| `VeneraJsEngine` / `VeneraJsInit` / `VeneraSourceStore` / `VeneraSourceAdapter` / `VeneraSourceFactory` | `plugin-comic/.../venera/` | Venera JS 源引擎、数据持久化、适配器与官方仓库 |
| `PersistentCookieJar` / `MihonCookieStore` / `MihonCookieJar` | `plugin-comic/.../network/PersistentCookieJar.kt` | Mihon 与 Venera 共用的持久 Cookie 存储 |
| `eu.kanade.tachiyomi.*` / `uy.kohesive.injekt.*` | `plugin-comic/src/main/java/...` | Mihon / Injekt 兼容层 |
| `NovelHostPlugin` / `LegadoSourceFactory` / `LegadoNovelSource` | `plugin-novel/.../NovelHostPlugin.kt` | 小说 HOST、源工厂与内核适配（`Mutex` 串行化、正文换行 `<br>` 归一化） |
| `LegadoJsEngine` / `LegadoJsApi` / `LegadoAnalyzeRule` / `LegadoAnalyzeUrl` / `LegadoWebBook` / `LegadoSourceRuntime` / `LegadoModels` / `LegadoHttp` / `LegadoCrypto` 等 | `plugin-novel/.../legado/` | 完整 Legado 规则引擎：Rhino 沙箱（白名单 + 8s 超时）、JS API、规则/URL/HTML/XPath/JSONPath 解析、变量/Cookie/缓存、多页目录/正文流程 |
| `NovelReaderView` | `plugin-novel/.../NovelReader.kt` | 小说插件内置阅读器（原生 View，`HostContentViewProvider` 返回） |
| `VideoHostPlugin` / `ZeroSourceFactory` / `ZeroSource` | `plugin-video-zero/...` | 影视 HOST 与 CatVod/hipy 适配 |
| `TestFilterPlugin` / `TestHostPlugin` | `plugin-test-filter` / `plugin-test-host` | DEX 链路与热插拔验证插件 |

## 8.4 R2 架构补充

- **分仓库与内核冻结**：主仓发布 tag `v0.1.0` -> GitHub Packages `com.sasa.box:sasa-kernel:0.1.0`；`DockBox-plugins` 通过 `compileOnly("com.sasa.box:sasa-kernel:0.1.0")` 构建 `plugin-comic`/`plugin-novel`，CI 签名 `.sasap`、发布 `v1.0.0` Release 并自动更新 `market.json`。`apiVersion=1` 兼容承诺与发版流程见 `AGENTS.md` 2.10。
- **新增 app 模块**：`backup/`（`.dockbox-backup` 归档与 Android 装配）、`download/`（离线下载存储、`OfflineAwareContentSource`、`DefaultDownloader`、`DownloadCoordinator`）、`market` 多语言字段、`res/values-en/strings.xml`。
- **权限软隔离**：`PermissionScopedPluginContext` + `HostViewPolicy`；明确不是安全沙箱（同进程可绕过），真正硬隔离（独立进程）列为后续选项。

## 8.5 已知限制与待办

> 以下均来自源码/配置/注释的可见事实，供接手者参考。

1. **漫画/小说插件已迁出主仓**：源码在独立仓库 `TruE-aL/DockBox-plugins`（来源 `DockBox@aeb3cda`），依赖 `com.sasa.box:sasa-kernel:0.1.0`（GitHub Packages）；主仓 `settings.gradle.kts` 不再包含这两个模块，应用内「市场」从 `market.json` 安装其 `.sasap`。
2. **`runtime-python/assets/python-assets` 缺少 hipy 资源**：当前仓库仅跟踪 `requirements.txt`；`zero_bridge.setup()` 依赖 `proxy_handler`、`spider_test` 等模块，缺失时运行时会启动失败。需在构建环境补齐（例如放入原版 pyc 资源），否则影视 Python 源不可用。
3. **本地代理未实现完整链路**：`base.localProxy` / `t4_api` 仅提供端口与地址约定；仓库内未发现实际 HTTP 代理服务实现，`needProxy` 字段在 `ContentViewer` 中未消费。
4. **Legado 引擎覆盖面**：现已支持 Rhino `@js`/`jsLib`、CSS/JSONPath/XPath/正则、变量、Cookie、多页目录/正文等；但无真实 WebView，`@webjs` 仅退回 Rhino（依赖 DOM 的脚本可能为空），`webJs`/`loginUrl`/`loginUi`/`coverDecodeJs` 等字段未完整实现；Cookie 域名归一化为最后两段；Legado 漫画源未实现（`host.comic` 注册 `mihon` 与 `venera` 两个工厂）。小说阅读器目前覆盖滚动阅读、章节 / 目录、字号 / 主题、进度与内存缓存 / 预取，分页、本地持久化缓存、书签与朗读尚未实现。
5. **Mihon 兼容层、Venera 源与小说插件未真机全面验证**：`AGENTS.md` 记录真机验证了 DEX 装载、扩展点绑定与 `content.filter` 调用，但真实 Mihon 源 APK 的二进制兼容与运行效果仍需验证；Venera QuickJS 桥接、`onImageLoad`/`onResponse`、密码/Cookie/WebView 登录与插件内置 `ComicReader` 手势/音量键/进度条目前只通过编译、单测与 Node 模拟验证；`plugin-novel` 的 `.sasap` 打包/加载、Rhino JS 规则、外部插件阅读器与书源恢复仅通过 JVM 单测与 CI 构建验证，仍需真机实测。
5.1 **QuickJS / zstd native 必须随已安装 APK 分发**：Android 10+ 不允许从可写应用数据目录 `dlopen` 插件解压的 `.so`，因此 QuickJS 原生库仍在宿主 `quickjs-wrapper-android` 中；`okhttp-zstd`（`zstd-kmp` native）同样保留在宿主 `app` 中，因为真实 Mihon 扩展（如 jinmantiantang）会直接引用 `okhttp3.zstd.Zstd`，移除会导致扩展 classloader 抛 `NoClassDefFoundError`。宿主 `ndk.abiFilters` 为 arm64-v8a / armeabi-v7a / x86_64（x86_64 用于 CI emulator 冒烟；原生库增量约 1.3MB）；若将来要彻底移出宿主，需要像 Python 运行时一样做独立侧载 runtime APK，而不是放进 `.sasap`。
6. **`plugin-test-filter` 命名语义不一致**：`addon.video.testfilter` 的 `parentId = host.comic`，建议改名 `addon.comic.testfilter`（`AGENTS.md` 待办）。
7. **批量导入**：市场已支持按依赖闭包批量下载/确认/安装（`PluginBootstrap.importPreparedPackages`）；SAF 单文件导入仍要求一个包一个 `plugin.json`，多插件 `plugins[]` 数组尚未实现。
8. **插件热替换/升级**：已支持同 id 原地升级（`preparePackage`/`importPreparedPackage`：防降级、备份回滚、保留数据与源配置）；但 Android 无法可靠卸载已加载 DEX 类，升级后仍建议重启进程确保旧 classloader 释放。
8.1 **明文 HTTP 动态白名单**：Android `networkSecurityConfig` 是静态 XML，无法运行时加域名；本实现保持系统默认禁止明文，仅由 OkHttp `CleartextPlatformBridge` 按用户确认的白名单 host 放行。WebView / HttpURLConnection 仍遵循系统策略（http:// 页面需 HTTPS）。能力权限硬隔离（按 `permissions` 拦截 http/runtime/webview）也尚未实施，本轮仅声明+展示+文档。
8.2 **OkHttp Platform 桥接升级警戒**：`CleartextPlatformBridge`（`app/.../network/CleartextPlatformBridge.java`）通过反射替换 OkHttp internal `okhttp3.internal.platform.Platform` 的静态字段 `platform`（失败时回退调用 `access$setPlatform$cp`），并委托原 AndroidPlatform 的 TLS/DNS/log 行为。**OkHttp 升级必须回归** `instrumented` 用例 `cleartextAllowlistBridgeBlocksAndAllowsByHost`，并确认日志 `DockBox/Net` 无「明文白名单桥接安装失败」、设置页「HTTP 明文白名单」未显示失败提示。ProGuard 已保留 `okhttp3.internal.platform.**`、`okhttp3.internal.tls.**`、`okhttp3.internal.ech.**`、`CleartextPlatformBridge`、`CleartextAllowlist`；release 构建需核对桥接日志显示「已生效」。
8.3 **加密降级可见性**：`EncryptedTextFile` 加密失败保留明文时登记 `EncryptionHealth`，通用页「敏感数据加密」列出文件名/原因并提供「重试加密」；成功加密后自动清除。
9. **测试覆盖**：`sasa-kernel`（含并发/签名/权限/启停/加密迁移）、`plugin-comic`、`plugin-novel`、`app`（市场解析/过滤/闭包/HTTP 缓存下载/明文域名）均有 JVM 单测；`plugin-video-zero` 与 `runtime-python` Kotlin 侧仍缺单测。
10. **`build-local.sh` 只构建 `:app`**：不产出 `runtime-python` APK 与 `plugin-comic.sasap`，ARM 本地构建时需要额外命令。
11. **宽屏/平板布局**：当前 UI 采用抽屉 + 横向 Pager + HOST 底栏，无独立 NavigationRail 实现（`AGENTS.md` 中提到的宽屏 NavigationRail 在当前代码中未找到）。
12. **聚合页占位**：`AggregatePanel` 明确提示聚合功能尚未实现。
13. **扩展点多数未消费**：`translate`、`image.enhance`、`search.rank`、`downloader`、`payload.post`、`source.adapter` 已声明但尚无调用方。
14. **`VideoHostPlugin.selfCheck()` / `loadSource()` 未见 UI 调用入口**：属于可复用调试 API，当前控制台「自检」按钮未在 `SasaBoxApp` 中接入（运行时卡片仅展示 `PythonRuntimeProbe` 状态）。
15. **`RemotePythonRuntime` 全部是同步阻塞调用**：经 Binder 通信，必须在后台线程调用；主线程调用会直接返回不可用（避免 ANR）。

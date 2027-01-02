# DockBox

> UI 使用 **Compose 原生 Material 3 + 动态取色**，交互范式参考 **Venera-Next（GPL-3.0）**：
> 手机顶部下拉抽屉 + 底部上拉抽屉/常驻手柄、600/1300dp 三态自适应导航、滚动折叠顶栏、全屏搜索态、封面详情/画廊双模式；
> 主题只保留「跟随壁纸 / 自定义颜色」，支持 AMOLED 纯黑。

**Android 插件宿主。** 内核不认识任何具体内容类型 —— 视频、漫画、小说、音乐
全都是插件。装一个插件，多一个内容入口；不装，它就是一个干净的插件控制台。

> 仓库原名 `sasaBox`，现已更名 `DockBox`。
> 包名 `com.sasa.box` 保持不变，这是兼容性决定，不是漏改。

---

## 一句话架构

> 内核只认 `ContentSource` 接口。内容类型（`VIDEO` / `COMIC` / `NOVEL` / `MUSIC` / `LIVE`）
> 由**主插件（HOST）**声明；给主插件加能力的是**子插件（ADDON）**。任意插件都能
> 声明自己的扩展点，所以「子插件的子插件」天然成立。

```
app（宿主） ──→ sasa-kernel（内核）
外部 HOST / ADDON 插件（.sasap） ──compileOnly──→ sasa-kernel
```

| 模块 | 角色 |
|---|---|
| `sasa-kernel` | 插件内核：清单协议、插件树、扩展点、DEX 加载器。不依赖 app，可独立发布 AAR |
| `plugin-ui-bridge` | 插件主题快照：只含由宿主 `MaterialTheme.colorScheme` 派生的不可变 ARGB 快照（零 Compose 依赖） |
| `app` | 宿主：单 Activity + Compose Material 3，导入 / 安装 / 启停插件，导航由已装 HOST 动态生成 |
| `runtime-python-api` | Python 运行时轻量契约：`PythonRuntimeService` 接口 + AIDL + JSON 编解码 |
| `runtime-python` | **独立侧载运行时 APK**：唯一应用 Chaquopy 的模块（CPython 3.11 + pyc），通过 AIDL Service 向主 App 提供能力 |
| `DockBox-plugins`（独立仓库） | 漫画 `host.comic` 与小说 `host.novel` 源码/CI/Release/`market.json`（本仓仅保留历史；插件 `compileOnly` 拉 `com.sasa.box:sasa-kernel:0.1.0`） |
| `plugin-video-zero` | 影视主插件（HOST），CatVod / hipy Python 源适配；依赖内置 Python 运行时服务 |
| `pyramid` | 归零box Python 层的明文重建源码，供 `runtime-python` 通过 Chaquopy 引入 |
| `plugin-test-filter` | 子插件（ADDON），验证 DEX 跨 classloader 装载 |

---

## 界面与交互（Compose Material 3）

- **主题**：`DockBoxTheme` 直接包 `MaterialTheme`；`wallpaper` 在 Android 12+ 用系统动态取色、低版本回落 M3 默认方案；`custom` 用 materialkolor 从用户色派生；「纯黑背景」走 AMOLED 方案。不再有自定义色板/形状/密度令牌，`Color(0x...)` 由 `tools/check-ui-colors.sh` 门禁拦截。
- **导航**：`<600dp` 手机无底栏，底部常驻手柄 `BottomNavHandle`（点按或上拉打开底部抽屉），顶栏下拉或 ☰ 打开顶部下拉抽屉（两者共享同一套目的地芯片网格与编辑态长按拖动排序、互斥打开）；`600–1300dp` 左侧收起 `NavigationRail`；`≥1300dp` 左侧展开导航。手机支持整页横向跟手翻页（可设仅边缘 24dp 切页），宽屏点击切换。
- **内容**：顶栏随滚动折叠；HOST 四子 Tab 位于顶部 `ScrollableTabRow`；搜索为全屏搜索态（返回键先收起搜索态）；书架/历史/发现/搜索结果统一 `DockBoxCover` 并提供「详细 / 画廊 / 列表」显示模式；长列表右侧有可拖拽滚动条。
- **反馈**：全局 Snackbar（无 Toast），危险操作使用 `AlertDialog` 确认。
- 设计参考：交互与信息架构借鉴 [Venera-Next](https://github.com/CyrilPeng/Venera-Next)（GPL-3.0），不复制其 Dart 源码。

---

## 主插件热插拔（HOST）

外部 DEX 插件也可以声明 `kind: HOST`，安装后自动出现在导航入口（手机底部抽屉 / 顶栏下拉抽屉，宽屏侧栏），卸载后即时消失：

- 入口类必须无参构造，依赖通过 `onInstall(context)` 的 `PluginContext` 获取（如 `context.runtime("python")`）。
- 内核记录 `Source` / `SourceFactory` 归属：卸载 HOST 时自动注销工厂、移除并 `close()` 名下所有源。
- HOST 支持可选界面扩展 [HostUiProvider](sasa-kernel/src/main/java/com/sasa/box/kernel/plugin/HostUi.kt)：返回原生 Android `View` 页面，宿主以原生 View 容器嵌入，避免动态插件与 Compose 运行时 ABI 耦合；原生 View 插件可读取 `plugin-ui-bridge` 的主题快照（见 [docs/PluginUiBridge.md](docs/PluginUiBridge.md)）。
- HOST 还可实现 `HostDockProvider`：`createDockView()` 返回非空原生 `View` 时整页替换该 HOST 的默认四 Tab 骨架（顶栏仍由宿主统一持有，底栏隐藏）；返回 null 或异常自动回退默认骨架。插件清单可声明可选 `uiHint`（标题 / 强调色）做轻度换肤。
- 阅读器可通过 `HostContentViewCallbacks.onProgress(chapterId, page, total)` 上报进度，宿主写入本地书架 / 历史 / 进度并在「聚合」页提供继续阅读与跨源聚合搜索。
- 插件同 id 可原地升级：版本比较防降级、升级前备份旧目录、失败回滚并保留 `plugin-data/<id>` 与源配置；安装前展示确认页（id / 名称 / 版本 / 作者 / 来源 / SHA-256 可选校验），zip 解压限制条目数 / 单文件 / 总大小。
- 示例插件：`:plugin-test-host`（`host.test`，`contentType=MUSIC`）。构建产物：
  - `plugin-test-host/build/outputs/sasap/plugin-test-host.sasap` 可手动 SAF 导入
  - APK 构建时也会把该示例打进 `assets/plugins/host.test/`，启动即作为外部 DEX 主插件加载，方便验证卸载/重装

> 说明：随 assets 分发的预置插件（如 `host.test`、`addon.video.testfilter`）被用户卸载后会记录墓碑，重启不再自动释放；重新导入同 id 插件会清除墓碑。真正内置插件转 DEX 化与完整“进程内热替换”仍在后续阶段。

---

## 运行时服务（独立侧载 APK）

Python 运行时既不是插件，也不再打进主 APK，而是拆成独立侧载的运行时 APK：

```text
runtime-python-api（接口 + AIDL + JSON codec，轻量）
        ↑                    ↑
   app（RemotePythonRuntime / Binder 客户端）
        ↑
   runtime-python APK（Chaquopy + CPython 3.11 + pyc + AIDL Service）
```

- 主 App 不再应用 Chaquopy、不再打包 `libpython3.11.so`/pyc，也不再限制 ABI；体积从约 53 MB 降到约 26 MB。
- `runtime-python` 是独立 `applicationId = com.sasa.box.runtime.python` 的 APK，只含 arm64-v8a，通过
  `PythonRuntimeHostService`（签名权限 `com.sasa.box.permission.PYTHON_RUNTIME`）暴露 JSON/AIDL 接口。
- `kernel.registerRuntime(RemotePythonRuntime(appContext))` 注册服务客户端；`PluginContext.runtime("python")` 返回同一
  `PythonRuntimeService`，`host.video` 无感知进程边界。
- 未安装运行时 APK 时注册仍成功，首次需要 Python 源时才绑定，失败返回明确错误，不影响漫画/小说等其它 HOST。
- 主 App 通过 `PythonRuntimeProbe.inspect(context)` 识别运行时组件：检查包是否安装、versionCode、服务组件是否存在、
  以及 `PackageManager.checkSignatures` 是否与主程序同签名；控制台「运行时服务」会展示状态，未安装/不兼容时提供「打开下载页」和「重新检测」。
- 两个 APK 必须是**同一次构建/同一签名**（CI 同时产出 `dockbox_*_debug.apk` 与 `dockbox_python_runtime_*_debug.apk`），
  否则签名权限校验会失败。

---

## 插件模型

### 角色与层级

```kotlin
enum class PluginKind { HOST, ADDON }
```

`PluginKind` **只决定是不是 UI 顶层入口**，跟层级无关。层级完全由清单里的两个字段表达：

```kotlin
val parentId: String?         // 父插件 id；null = 根插件
val extensionPointId: String? // 挂在父插件的哪个扩展点上
```

```
host.comic                              HOST   提供漫画入口
 ├─ addon.comic.translate              ADDON  挂 translate，自己又声明 backend
 │    └─ addon.translate.baidu         ADDON  挂 backend
 └─ addon.comic.filter                 ADDON  挂 content.filter
host.video                              HOST
```

### 父插件如何识别子插件

插件之间**不共享实例、不跨 classloader 强转**。父插件通过 `PluginContext` 查询：

| 方法 | 用途 |
|---|---|
| `childrenOf(pluginId)` | 拿到挂在**自己**身上的直接子插件 id |
| `manifestOf(pluginId)` | 读任意已装插件的清单（元信息） |
| `parentManifestOf(pluginId)` | 子插件读父插件清单 |
| `extensionsOf(providerId, pointId, cls)` | 取某个扩展点上的**实现对象**（唯一的跨插件调用方式） |

内核在安装时做完整校验，任何一条不通过就只拒绝对应插件，其他插件照常安装：

- 父插件必须已安装（或在本批次的安装集合里）
- 父插件必须真的声明了该 `extensionPointId`
- 扩展点的 `contract` 必须能在宿主 classloader 里解析、且是**接口**
- 子插件 `provide()` 的返回值必须实现该契约
- 同一扩展点的绑定数不能超过 `maxBindings`
- `dependsOn` 声明的依赖必须存在（与父子关系正交）
- 安装批次内 id 重复 → 全部拒绝；已安装过的 id → 拒绝并要求先卸载
- `onInstall()` 抛异常 → 回滚树边与绑定，不留半安装状态

---

## 插件包格式

外部导入只接受 `.sasap` 与 `.zip`（二者都是 zip 容器，包根目录必须包含 `plugin.json` 与插件代码/资源），用 SAF 选择器导入，内核串行处理、失败自动清理。不再直接导入裸 `.dex` 或完整 `.apk`。

| 扩展名 | 内容 |
|---|---|
| `.sasap` | `plugin.json` + `plugin.apk` / `classes.dex` + 资源 |
| `.zip` | 与 `.sasap` 等价的 zip 容器，按相同规则解包校验 |

`plugin.json` 最小示例（子插件）：

```json
{
  "id": "addon.comic.filter",
  "name": "去广告",
  "version": "1.0.0",
  "apiVersion": 1,
  "kind": "ADDON",
  "parentId": "host.comic",
  "extensionPointId": "content.filter",
  "engine": "dex",
  "entryClass": "com.example.filter.FilterPlugin",
  "minKernel": "1.0.0"
}
```

| 字段 | 必填 | 说明 |
|---|---|---|
| `id` | ✅ | 1–128 位字母数字点下划线连字符，全局唯一 |
| `name` / `version` | ✅ | 展示名与插件自身版本 |
| `apiVersion` | — | 清单协议版本，默认 `1`；超出内核支持范围直接拒绝 |
| `kind` | ✅ | `HOST` / `ADDON` |
| `contentType` | HOST 必填 | `VIDEO` `COMIC` `NOVEL` `MUSIC` `LIVE` |
| `parentId` | ADDON 必填 | 父插件 id |
| `extensionPointId` | ADDON 必填 | 父插件声明的扩展点名 |
| `extensionPoints` | — | 本插件声明给下层挂载的扩展点，可多层嵌套 |
| `dependsOn` | — | 纯依赖，与父子关系正交 |
| `minKernel` | — | 最低内核版本，默认 `1.0.0` |
| `engine` | — | `dex` / `builtin` / `js`，默认 `dex` |
| `entryClass` | dex 必填 | 全限定类名，反射实例化 |
| `permissions` | — | 可选权限声明：`network` / `storage` / `runtime.python` / `webview`；确认页展示，并对 `http()` / `runtime("python")` / 自定义 View 中的 WebView 做声明式软隔离（非安全沙箱，同进程可绕过） |
| `pubkeyId` | — | 可选签名公钥标识；若声明必须与包内 `SIGNATURE` 一致 |
| `signature` | — | 可选签名元数据（市场索引/展示）；实际完整性以 `SIGNATURE` 文件为准 |

### 插件签名（Ed25519）

- 签名规范：对 zip 内所有非目录条目（排除根目录 `SIGNATURE`）按路径 UTF-8 字节序排序，依次计算 `SHA-256(path || 0x00 || uint64_be(len) || content)`，再用 Ed25519 对 32 字节摘要签名。
- 包根目录 `SIGNATURE` 为 JSON：`algorithm=ed25519`、`pubkeyId`、`publicKey`（SPKI DER Base64）、`signature`（64 字节签名 Base64）。
- 校验使用 BouncyCastle lightweight API（minSdk 24 不支持系统 Ed25519）；损坏/篡改包会被内核在 `inspect`/`install` 拒绝；未签名插件允许安装但确认页与市场显示「未签名」风险徽章。
- 签名工具：`tools/sign-sasap <private-key.pem> <input.sasap> [-o out.sasap] [--pubkey-id <id>]`（需 Python3 + OpenSSL 3）。
- TOFU：默认官方公钥 `pubkeyId=618343aac77a05df`；其它公钥首次安装记录到 `dockbox_plugin_trust`，同 `pubkeyId` 更换公钥需在确认页勾选二次确认。

### 应用内插件市场

- 默认索引：`https://raw.githubusercontent.com/TruE-aL/DockBox-plugins/main/market.json`（已发布 `v1.0.0` 已签名 `host.comic` 1.6.0 与 `host.novel` 2.0.0）；「市场」页右上角可增删索引源、刷新（OkHttp ETag/Last-Modified 缓存，失败回退缓存并显示局部错误）。
- 视图：推荐 / 全部 / 已装（含更新）；按 `minKernel` 与设备 ABI 过滤不兼容项；未签名显示风险徽章。
- 选中插件解析 `parentId` + `dependsOn` 闭包，按拓扑顺序一次确认批量安装；下载显示进度并强制校验 `sha256`（失败清理临时文件），升级复用 P0 原地升级（防降级/备份回滚/保留数据）。

### 数据保护与明文 HTTP

- Cookie（`mihon-cookies.json`）、Venera 源数据、Mihon 源偏好字符串、宿主源配置文件使用 AndroidKeyStore AES/GCM（`SecretBox`）加密落盘；启动/首次读取检测旧明文并自动加密写回，加密失败保留明文并记日志，避免丢失登录态。
- 已移除全局 `usesCleartextTraffic=true`，改为 `networkSecurityConfig` 默认禁止明文；源导入检测到 `http://` 域名时进入「通用 → HTTP 明文白名单」待确认列表，用户允许后由 OkHttp `CleartextPlatformBridge` 按域名精确放行（WebView/HttpURLConnection 仍遵循系统禁止明文策略）。

扩展点声明：

```json
{
  "id": "content.filter",
  "name": "内容过滤",
  "contract": "com.sasa.box.kernel.extension.StandardExtensions$ContentFilter",
  "maxBindings": 8,
  "optional": true
}
```

### 外部导入的安全边界

- 导入即视为用户明确授权：插件运行在宿主进程内，等价于安装了一个 APK 的代码。
- **不同 id 的插件不能互相覆盖**，同名 id 必须先在控制台卸载。
- 导入过程串行化，任一步失败会清理已释放的文件，不会留下半个插件目录。
- 插件只能通过 `PluginContext` 拿能力（私有目录、HTTP、配置、扩展点查询），拿不到其他插件实例。
- 当前导入是**单插件安装**：HOST 可以直接导入；子插件必须在父插件装好之后再导入。应用内插件市场支持选择插件后解析依赖闭包批量安装。

---

## 构建

### 本地改代码 → 容器里构建（推荐）

Android 构建吃内存和 aarch64 工具链，所以流程是「**轻的地方改，重的地方编**」：

```bash
# 1. 在 Termux / ZeroTermux 侧改代码（不构建）
git add -A && git commit -m "feat: ..." && git push origin main

# 2. 进 Operit Ubuntu 容器拉取并构建 / 跑测试
ssh operit 'cd /root/work/avbox && git pull --ff-only && ./gradlew   :sasa-kernel:testDebugUnitTest :plugin-comic:testDebugUnitTest :app:assembleDebug   --no-daemon -Pandroid.aapt2FromMavenOverride=/root/Android/build-tools/36.0.0/aapt2'
```

> 容器里的 `-Pandroid.aapt2FromMavenOverride` 是**本机专属路径**，不要写进
> `gradle.properties`；CI 是 x86-64，不需要它，Maven 自带的 aapt2 就能跑。

### 云端 CI 与发布通道

- **nightly（保持现状）**：推送 `main` 或普通 `workflow_dispatch` 自动构建 debug APK 与 Python 运行时 APK，更新 tag `nightly` 的预发布：  
  `https://github.com/TruE-aL/DockBox/releases/tag/nightly`
- **stable 正式发布**：推送 `v*` tag（首个应用版本建议 `v0.2.0`；或在 Actions 中手动触发 `release=true` + `release_tag`）构建**同版本、同签名**的 release 主 APK 与 `runtime-python` APK，发布正式 Release（`prerelease=false`，不覆盖 nightly），Release Notes 按 `feat` / `fix` / `docs` / 其他自动分类。
- **内核发布**：推送 `v*` tag 也会触发 `publish-kernel.yml`，将 `com.sasa.box:sasa-kernel:<tag>` 发布到 GitHub Packages；当前冻结版本 `v0.1.0`。插件仓库 `DockBox-plugins` 独立 CI 构建、签名 `.sasap`、发布 Release 并自动更新 `market.json`。

### Termux 原生构建

`./build-local.sh check` 先自检；够了再 `./build-local.sh [debug|release|clean]`，
实测冷构建约 4 分钟，产物会复制到 `/sdcard/Download/DockBox/`。

---

## 测试

```bash
# 内核：清单/签名/权限、父子拓扑、并发锁外生命周期、启停、失败回滚
./gradlew :sasa-kernel:testDebugUnitTest

# 漫画插件的 Mihon 适配层（含 content.filter 调用链）
./gradlew :plugin-comic:testDebugUnitTest

# 宿主 JVM 单测：市场索引解析/过滤/依赖闭包/HTTP 缓存与 sha256/明文域名白名单
./gradlew :app:testDebugUnitTest

# 小说插件 Legado 引擎
./gradlew :plugin-novel:testDebugUnitTest
```

CI 另外包含 GitHub 免费 emulator runner 运行 `:app:connectedDebugAndroidTest`
（`QuickJS` 与 `zstd-kmp` 均提供 x86_64，宿主 `abiFilters` 已含 `x86_64`）。
真机手工验证按 [docs/ManualVerification.md](docs/ManualVerification.md) 执行。

AVBox 时代的遗留测试已清理。优先按上面的模块粒度运行；需要检查全量
Gradle 测试配置时，也可以运行 `./gradlew test`。

---

## 目录结构

```
DockBox/
├── sasa-kernel/          内核（可独立发布 AAR）
│   └── src/main/java/com/sasa/box/kernel/
│       ├── model/            类型中立的内容模型
│       ├── source/           ContentSource + SourceFactory
│       ├── plugin/           PluginManifest / 生命周期 / 树形模型
│       ├── extension/        标准扩展点（含 ContentFilter）
│       ├── loader/           DexPluginLoader / PluginInstaller
│       └── SasaKernel.kt     注册中心：拓扑安装、扩展点查询、级联卸载
├── app/                  宿主：Compose UI + 插件市场 + 签名/权限确认 + PluginBootstrap + LibraryStore
│   └── src/main/java/com/sasa/box/
│       ├── market/            市场索引解析/过滤/闭包/HTTP 缓存与下载
│       ├── network/           明文 HTTP 白名单与 OkHttp Platform 桥接
│       └── plugin/            插件引导、信任库（TOFU）
├── plugin-ui-bridge/     插件主题桥接：MaterialTheme.colorScheme 派生的不可变快照（零 Compose 依赖）
├── sasa-kernel/.../security/  权限枚举、Ed25519 签名校验、AndroidKeyStore SecretBox
├── runtime-python/       内置运行时服务：Chaquopy CPython 3.11 + pyc + Python 桥接
├── pyramid/              归零box Python 明文重建源码
├── plugin-video-zero/    影视主插件（CatVod / hipy，依赖内置 Python 运行时服务）
├── plugin-test-filter/   示例子插件（APK 形态的 DEX 插件）
├── plugin-test-host/     示例主插件（DEX HOST 热插拔 + 自定义 Dock）
├── plugin-comic/ plugin-novel/ 已迁至独立仓库 TruE-aL/DockBox-plugins（主仓不再包含源码）
├── docs/PluginRepo.md    分仓库 / 插件市场方案
├── docs/PluginUiBridge.md 插件主题快照桥接说明
├── docs/ManualVerification.md 真机人工验证清单
├── tools/sign-sasap      插件包 Ed25519 签名脚本
├── build-local.sh        Termux 原生构建脚本
└── .github/workflows/    build.yml / publish-kernel.yml
```

---

## 路线图

- ✅ 内核：插件树、扩展点、契约校验、失败回滚
- ✅ DEX 插件真机装载（Android 15 / SDK 35）
- ✅ 内容过滤扩展点接入 Mihon 取图链路
- ✅ App 内 SAF 导入 `.sasap` / `.zip`
- ✅ 内容消费层：发现 / 搜索 / 源导入 / 详情 / 图片·文本·视频·Web 查看器
- ✅ 内置运行时服务：Chaquopy CPython 独立为 `runtime-python`，供 `host.video` 使用
- ✅ Venera JS 源引擎：QuickJS + 官方源仓库（`venera-configs`）、源设置与登录（密码 / Cookie / 网页）
- ✅ Mihon 源设置偏好持久化 + 网页登录 Cookie 同步（`MihonCookieStore`）
- ✅ 漫画阅读器迁入 `plugin-comic`：纵向 / 左翻 / 右翻、缩放、点击与音量键翻页、进度条、邻页预加载、章节切换
- ✅ 小说插件完整 Legado 引擎（Rhino `@js`、JSONPath/XPath/正则、变量、Cookie、多页目录/正文）+ 内置阅读器，外置 `.sasap` 分发
- ✅ 顶层 Dock 页整页横向跟手翻页（含边缘手势兜底模式）+ 插件 `HostDockProvider` 自定义整页 + `uiHint` 换肤
- ✅ UI 重做：Compose 原生 Material 3 + 动态取色，交互范式参考 Venera-Next（顶栏下拉抽屉、600/1300dp 三态导航、折叠顶栏、全屏搜索态、封面双模式、平滑滚动条、Snackbar）；删除 `sasa-ui`，新增 `plugin-ui-bridge` 主题快照
- ✅ UI 拆分与 ViewModel 单向数据流（原巨型文件全部 ≤ 500 行）
- ✅ 插件原地升级（防降级 / 备份回滚 / 保留数据与源配置）
- ✅ 安全 L0/L1：安装确认页、可选/强制 SHA-256 校验、zip 条目与体积上限
- ✅ 消费闭环最小集：书架、阅读历史、章节进度持久化、继续阅读、跨源聚合搜索
- ✅ 应用内插件市场：多索引缓存、内核/ABI 过滤、依赖闭包批量安装、强制 SHA-256、更新检查
- ✅ Ed25519 签名校验 + 权限声明展示 + TOFU 信任库 + 签名工具
- ✅ 内核生命周期回调移出锁外 + 安装/卸载并发保护
- ✅ AndroidKeyStore 加密 Cookie/登录态/源配置 + 明文 HTTP 白名单收敛
- ✅ 插件启停持久化（禁用隐藏源/扩展点/HOST 入口，重启保持）
- ✅ instrumented 冒烟接入 GitHub emulator runner（x86_64）
- ⬜ 真实 Mihon 源 APK / Venera 源 / Legado 书源真机验证（见 `docs/SourceCompatibility.md`）
- ⬜ 多插件打包 `.sasap`（`plugins[]` 数组）—— 市场批量安装已支持依赖闭包
- ⬜ 影视主插件真实源验证（CatVod / hipy）
- ⬜ 音乐（洛雪 ES module）

---

### R2 新功能（2027-01-02）

- **分仓库**：`plugin-comic` / `plugin-novel` 迁至 `TruE-aL/DockBox-plugins`，主仓不再包含其源码/构建；插件仓库 CI 用 Secret `DOCKBOX_PLUGIN_SIGNING_KEY` 签名并自动更新 `market.json`。
- **权限声明式软隔离**：`PermissionScopedPluginContext` 对 `http()`（需 `network`）与 `runtime("python")`（需 `runtime.python`）抛 `SecurityException`；`HostViewPolicy` 校验自定义 View 中的 WebView（需 `webview`）。不是安全沙箱，DEX 插件同进程可直接绕过。
- **备份与恢复**：通用页导出/导入单个 `.dockbox-backup`（zip），含书架/历史/进度、源配置密文、插件清单与启停、索引源、UI 设置、TOFU 信任库；导入预览后可选合并/覆盖。不导出私钥与 Cookie/登录态明文。
- **downloader 扩展点消费**：书架条目的章节可离线缓存（漫画图片 / 小说文本）到所属 HOST 插件数据目录 `downloads/`，离线阅读优先命中本地缓存；聚合页与详情页展示占用、提供单章/全部删除。
- **国际化**：通用设置、市场、安装/卸载确认、备份、离线缓存、权限说明等主要界面及 R2 新增界面已抽至 `values/strings.xml` 与 `values-en/strings.xml`；市场索引支持 `i18n.<lang>` 或 `userTitleEn` 等可选英文覆盖（向后兼容，缺省回退中文）；内核权限/签名状态使用 `KernelStrings` 按 Locale 输出中/英文。部分 P0 内容页（源导入/发现/搜索/详情/插件控制台等）尚未完成英文抽取，见 R2 未完成项说明。
- **R1 审查修正**：zip 重复条目拒绝；明文桥接失败日志/UI/instrumented 断言；加密降级文件在通用页可见并可重试；TOFU 首用引导文案。

---

## 许可证

AGPL-3.0，见 `LICENSE`。

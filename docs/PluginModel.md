# sasaBox 插件模型

## 一、为什么不用「万物皆插件」

DSH 那种「连 UI 都是插件」在 Web/Electron 上成立，在 Android 上代价极高：
`@Composable` 可以跨 classloader 渲染，但 Activity 必须预声明、资源不能走 `R.`、
Compose 编译器版本必须与宿主完全一致。收益（少几个页面）远小于成本（调试地狱）。

所以 sasaBox 只做**能力插件化**，不做 UI 插件化：

| 内容 | 是否插件化 | 方式 |
|---|---|---|
| 内容源（视频/漫画/小说/音乐） | ✅ | 主插件提供源引擎 |
| 源能力扩展（翻译、去广告、下载、弹幕） | ✅ | 子插件挂扩展点 |
| 内容模块本身（影视/漫画/小说/音乐） | ✅ | 主插件，可下载安装 |
| 页面与导航 | ❌ | 编译进内核 |

## 二、核心概念

### 2.1 三个角色

```
SasaPlugin                 所有插件的基类：manifest + 生命周期
├── HostPlugin             主插件：提供一种 ContentType，带 UI 入口，提供源工厂
└── AddonPlugin            子插件：挂到某个扩展点，provide() 一个契约实现
```

`PluginKind` 只区分「是不是 UI 顶层入口」，**不限制嵌套层级**。

### 2.2 层级不是两级，而是一棵树

层级由 `PluginManifest.parentId` 决定。任意插件都可以声明 `extensionPoints`，
因此任意插件都可以被更下层的插件挂载 —— **子插件自然可以有子插件**。

```
host.video                                  HOST
 ├─ addon.video.danmaku                     挂 danmaku 扩展点
 └─ addon.video.parse                      挂 content.parse，同时声明 backend 扩展点
     ├─ addon.parse.ali                    挂 backend
     └─ addon.parse.qq                     挂 backend

host.comic                                  HOST
 └─ addon.comic.translate                  挂 translate，同时声明 backend 扩展点
     ├─ addon.translate.baidu              挂 backend
     └─ addon.translate.youdao             挂 backend
```

这样设计的好处：
- **一套加载逻辑**：装主插件和装孙插件走同一个 `installAll`
- **职责收敛**：中间层（如 translate）只负责「路由与降级」，具体实现由叶子插件提供
- **卸载安全**：卸 `addon.comic.translate` 会级联带走两个翻译后端

### 2.3 为什么中间层有价值

以翻译为例。漫画模块需要「翻译能力」，但它不该关心翻译用哪家 API。

```
host.comic 只依赖一个接口：
  interface Translator { suspend fun translate(text, lang): String? }

addon.comic.translate 提供 Translator 实现：
  - 读用户配置（选百度还是有道）
  - 做缓存
  - 失败时按顺序降级到下一个 backend
  - 长文本切分、并发控制

addon.translate.baidu 只负责一件事：
  suspend fun translate(text, lang) = 调百度 API
```

如果没有中间层，`host.comic` 就得自己写「选哪家、怎么降级、怎么缓存」，
而这些逻辑小说模块、字幕翻译也需要 —— 每个模块抄一遍。

## 三、扩展点

### 3.1 声明与实现

```kotlin
// 提供方：声明扩展点
val manifest = PluginManifest(
    id = "host.comic",
    kind = PluginKind.HOST,
    extensionPoints = listOf(
        ExtensionPointDecl(
            id = "translate",
            name = "翻译",
            contract = Translator::class.java.name,  // 全限定名，跨 classloader 校验
            maxBindings = 1,
            optional = true,
        ),
    ),
)

// 实现方：挂上去
val manifest = PluginManifest(
    id = "addon.comic.translate.baidu",
    kind = PluginKind.ADDON,
    parentId = "host.comic",
    extensionPointId = "translate",
)
```

### 3.2 标准扩展点清单

| id | 契约 | 说明 | 典型层级 |
|---|---|---|---|
| `translate` | `Translator` | 正文/对白/字幕翻译 | 中间层 |
| `image.enhance` | `ImageEnhancer` | 漫画超分、去噪、长图切分 | 叶子 |
| `content.filter` | `ContentFilter` | 去广告、换失效域名、洗正文 | 叶子 |
| `search.rank` | `SearchRanker` | 多源搜索结果合并排序 | 叶子 |
| `downloader` | `Downloader` | 接管离线下载 | 叶子 |
| `payload.post` | `PayloadPostProcessor` | 内容交给 UI 前统一加工 | 叶子 |
| `source.adapter` | `SourceAdapter` | 新增源格式（Mihon/Legado/CatVod） | 中间层 |

### 3.3 调用约定

插件之间**不允许互相持有实例**，只能通过内核查询：

```kotlin
val translators = kernel.extensionsOf("host.comic", "translate", Translator::class.java)
val t = translators.firstOrNull()
val result = t?.translate("こんにちは", "zh-CN") ?: fallback
```

类型不匹配的实现会被静默跳过，不会让宿主崩溃。

## 四、内核职责边界

内核**不认识任何媒体语义**，只做四件事：

1. **装载**：清单自检 → 拓扑排序（依赖 + 父子）→ 逐个 `onInstall` → 统一 `bindAll`
2. **路由**：按 `Capability` 分发到源；按 `engine` 名分发到 `SourceFactory`
3. **装配**：把子插件 `provide()` 的实例挂到父插件的扩展点槽位
4. **隔离**：插件失败只记日志，不影响内核与其他插件

内核**不做**的事：解析具体格式（交给引擎）、画界面（交给 app）、存数据（交给模块）。

## 五、内容类型中立

四类内容走同一套抽象：

```
ContentSource.content(itemId, chapterId): ContentPayload

ContentPayload.Video   → 影视模块交给播放器
ContentPayload.Images  → 漫画模块交给图片浏览器
ContentPayload.Text    → 小说模块交给阅读器
ContentPayload.Audio   → 音乐模块交给音频播放器
ContentPayload.Web     → 兜底，交给 WebView
```

新增内容类型（比如「图集」「播客」）只需加一个 `ContentType` 分支和对应的
`ContentPayload` 子类，内核其余部分零改动。

## 六、源引擎与生态兼容

「零格式转换」的关键认识：**每个生态的源不是同一种东西**。

| 生态 | 源的形态 | 接入方式 |
|---|---|---|
| CatVod / TVBox | JSON 配置 + jar/js/py Spider | `CatVodSourceFactory`（已实现）|
| Mihon / Tachiyomi | **编译好的 Kotlin APK 扩展** | 模块内置 `eu.kanade.tachiyomi.source.Source` API，用 `DexClassLoader` 加载三方源 APK |
| Legado | JSON 规则（`BookSource` 40+ 字段） | 模块内置规则引擎，直接读原 JSON |
| 洛雪 | ES module JS（`musicSdk/{bd,kg,...}`） | 模块内置 JS 运行时，直接跑原 JS |

所以「装漫画模块 → 模块内直接 import Mihon 源」成立的前提是：
**Mihon 的 Source API 被打进漫画模块**，而不是在内核里做格式转换。

## 七、插件市场格式

```json
{
  "schema": 2,
  "updatedAt": "2026-10-28T00:00:00Z",
  "plugins": [
    {
      "id": "host.comic",
      "name": "漫画模块",
      "kind": "HOST",
      "contentType": "COMIC",
      "version": "1.0.0",
      "engine": "dex",
      "url": "https://github.com/.../host-comic-1.0.0.dex",
      "size": 1843200,
      "sha256": "...",
      "minKernel": "1.0.0",
      "parentId": null,
      "extensionPointId": null,
      "dependsOn": [],
      "extensionPoints": [
        { "id": "translate", "contract": "com.sasa.box.kernel.extension.StandardExtensions$Translator" }
      ],
      "userTitle": "看漫画",
      "userBenefit": "装上后可以直接导入 Mihon 和 Legado 的漫画源",
      "userSteps": "1. 安装 2. 打开漫画标签 3. 导入源",
      "userNeed": "不需要另外配置",
      "group": "recommend"
    }
  ]
}
```

`minKernel` 是关键字段：内核升级后据此拒绝加载不兼容的旧插件。
`userTitle/userBenefit/userSteps/userNeed` 四个「说人话」字段抄自归零box，
是插件市场体验的核心 —— 用户不关心 `engine` 是什么。

## 八、已实现 / 待实现

| 能力 | 状态 |
|---|---|
| `:sasa-kernel` 独立模块 | ✅ |
| 数据模型 + `ContentPayload` | ✅ |
| 任意层级插件树装载与卸载 | ✅ |
| 扩展点声明、绑定、查询 | ✅ |
| 影视主插件 + CatVod 源适配 | ✅ |
| DEX 插件 `DexClassLoader` 加载器 | ⬜ |
| 插件市场下载/校验/安装 | ⬜ |
| 漫画主插件（Mihon + Legado 引擎） | ⬜ |
| 小说主插件（Legado 规则引擎） | ⬜ |
| 音乐主插件（洛雪 JS 引擎） | ⬜ |
| 子插件示例（翻译 / 去广告） | ⬜ |
package com.sasa.box.kernel.plugin

import com.sasa.box.kernel.model.ContentType

/**
 * 插件类型。
 *
 * 只有两级，刻意保持简单：
 * - [HOST] 主插件：提供一种完整的内容能力（影视 / 漫画 / 小说 / 音乐），自带 UI 与源引擎
 * - [ADDON] 子插件：挂在某个主插件的扩展点上，增强而不替代
 */
enum class PluginKind {
    HOST,
    ADDON,
}

/**
 * 插件清单。主插件与子插件共用。
 */
data class PluginManifest(
    /** 全局唯一 id，建议 domain 风格：host.video / addon.comic.translate */
    val id: String,
    val name: String,
    val version: String,
    val kind: PluginKind,

    /** 主插件必填：本插件服务的内容类型 */
    val contentType: ContentType? = null,

    /** 主插件必填：本插件声明哪些扩展点，子插件才能挂上来 */
    val extensionPoints: List<ExtensionPointDecl> = emptyList(),

    /** 子插件必填：挂到哪个主插件上（对应主插件 id） */
    val hostId: String? = null,

    /** 子插件必填：挂到哪个扩展点（对应 [ExtensionPointDecl.id]） */
    val extensionPointId: String? = null,

    /** 依赖的其他插件 id，加载前会校验 */
    val dependsOn: List<String> = emptyList(),

    /** 最低内核版本 */
    val minKernel: String = "1.0.0",

    /** 作者 / 描述 / 图标等展示信息 */
    val author: String? = null,
    val description: String? = null,
    val icon: String? = null,

    /** 入口类名：DEX 插件必填，用全限定名反射实例化 */
    val entryClass: String? = null,

    /** 运行时类型：dex / js / builtin / 资源包 */
    val engine: String = "dex",
)

/**
 * 扩展点声明。由主插件提供，子插件实现。
 *
 * 例子：
 * ```
 * 主插件 comic 声明：
 *   ExtensionPointDecl("translate", "翻译", "对章节文本/图片做翻译")
 *   ExtensionPointDecl("source.adapter", "源适配器", "接入新的漫画源格式")
 *
 * 子插件 comic-translate-baidu 声明：
 *   hostId = "host.comic"
 *   extensionPointId = "translate"
 * ```
 */
data class ExtensionPointDecl(
    /** 扩展点 id，在主插件内唯一 */
    val id: String,
    val name: String,
    val description: String? = null,
    /** 该扩展点期望的接口契约名，用于运行时校验，避免类型错配 */
    val contract: String,
    /** 同一扩展点允许多少个子插件同时生效 */
    val maxBindings: Int = Int.MAX_VALUE,
)

/**
 * 所有插件的基类。
 */
interface SasaPlugin {
    val manifest: PluginManifest

    /**
     * 安装时机：插件注册到内核时调用一次。
     * 此时不应做耗时操作。
     */
    fun onInstall(context: PluginContext)

    /**
     * 启用：用户打开开关时调用。
     */
    fun onEnable() {}

    /**
     * 停用：用户关闭开关时调用。
     */
    fun onDisable() {}

    /**
     * 卸载前调用，用于释放资源。
     */
    fun onUninstall() {}
}

/**
 * 主插件接口。除 [SasaPlugin] 外，还要能提供源工厂。
 */
interface HostPlugin : SasaPlugin {
    /**
     * 本插件支持的源引擎。内核在解析源配置时按 engine 名路由。
     */
    val sourceFactories: List<com.sasa.box.kernel.source.SourceFactory>
}

/**
 * 子插件接口。
 */
interface AddonPlugin : SasaPlugin {
    /**
     * 子插件实际提供的实现对象，由主插件按 [PluginManifest.extensionPointId]
     * 对应的 contract 接口强转后使用。
     */
    fun provide(): Any
}

/**
 * 插件运行时上下文：内核暴露给插件的能力。
 * 插件只能通过它访问系统能力，避免直接依赖 app 模块。
 */
interface PluginContext {
    /** 插件私有目录，卸载时会被清空 */
    fun pluginDataDir(pluginId: String): String

    /** 全局缓存目录 */
    fun cacheDir(): String

    /** 日志 */
    fun log(pluginId: String, message: String)

    /** 统一 HTTP（带 Cookie / 代理 / UA 管理） */
    fun http(): PluginHttp

    /** 读取宿主提供的配置值 */
    fun config(key: String): String?

    /** 写入宿主配置 */
    fun putConfig(key: String, value: String?)

    /** 注册一个源工厂（主插件在 onInstall 中调用） */
    fun registerSourceFactory(factory: com.sasa.box.kernel.source.SourceFactory)

    /** 订阅扩展点（内核在绑定子插件时内部使用） */
    fun <T : Any> bindExtension(
        hostId: String,
        pointId: String,
        contract: Class<T>,
        impl: T,
    )
}

/**
 * 最小 HTTP 抽象，避免插件直接依赖 OkHttp 版本。
 */
interface PluginHttp {
    suspend fun get(url: String, headers: Map<String, String> = emptyMap()): String?
    suspend fun post(
        url: String,
        body: String,
        headers: Map<String, String> = emptyMap(),
        contentType: String = "application/json",
    ): String?

    suspend fun getBytes(url: String, headers: Map<String, String> = emptyMap()): ByteArray?
}
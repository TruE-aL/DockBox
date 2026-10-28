package com.sasa.box.kernel.plugin

import com.sasa.box.kernel.model.ContentType
import com.sasa.box.kernel.source.SourceFactory

/**
 * 插件角色。注意：这只区分「顶层入口」，不限制嵌套层级。
 *
 * 层级关系由 [PluginManifest.parentId] 决定，与角色无关：
 * - 任意插件都可以声明 [PluginManifest.extensionPoints]，也就可以被别的插件挂载
 * - 任意插件都可以通过 [PluginManifest.parentId] 挂到其他插件的扩展点上
 *
 * 所以「子插件的子插件」天然成立：
 * ```
 * host.comic                       (HOST, 提供漫画入口)
 *  └─ addon.comic.translate        (ADDON, 挂 translate 点)
 *       └─ addon.translate.baidu   (ADDON, 挂 addon.comic.translate 的 backend 点)
 * ```
 */
enum class PluginKind {
    /** 主插件：提供一种内容类型，是 UI 顶层入口 */
    HOST,

    /** 子插件：挂在某个扩展点上，增强宿主能力 */
    ADDON,
}

/**
 * 插件清单。所有插件共用这一个结构，无论层级多深。
 */
data class PluginManifest(
    /** 全局唯一 id，建议 domain 风格：host.video / addon.comic.translate.baidu */
    val id: String,
    val name: String,
    val version: String,
    val kind: PluginKind,

    /** 主插件必填：本插件服务的内容类型 */
    val contentType: ContentType? = null,

    /**
     * 本插件声明的扩展点。
     *
     * 不限角色——子插件也可以声明扩展点，从而被更下层的插件挂载。
     * 例：addon.comic.translate 声明 "backend" 扩展点，
     * 让 addon.translate.baidu / addon.translate.youdao 挂上来做具体后端实现。
     */
    val extensionPoints: List<ExtensionPointDecl> = emptyList(),

    /**
     * 父插件 id。为空表示顶层插件（通常是 HOST）。
     * 这条边构成插件树。
     */
    val parentId: String? = null,

    /**
     * 挂到父插件的哪个扩展点。有 [parentId] 时必填。
     */
    val extensionPointId: String? = null,

    /** 依赖的其他插件 id（与父子关系正交，用于纯依赖） */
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
) {
    /** 是否为顶层插件 */
    val isRoot: Boolean get() = parentId == null

    /** 校验清单自身是否自洽 */
    fun validate(): List<String> {
        val errors = mutableListOf<String>()
        if (id.isBlank()) errors += "id 不能为空"
        if (version.isBlank()) errors += "version 不能为空"

        if (kind == PluginKind.HOST && contentType == null) {
            errors += "主插件必须声明 contentType"
        }
        if (parentId == null && extensionPointId != null) {
            errors += "顶层插件不应声明 extensionPointId"
        }
        if (parentId != null && extensionPointId == null) {
            errors += "子插件必须声明 extensionPointId（挂到父插件的哪个扩展点）"
        }
        if (parentId == id) {
            errors += "parentId 不能指向自己"
        }
        if (extensionPoints.map { it.id }.distinct().size != extensionPoints.size) {
            errors += "extensionPoints 的 id 有重复"
        }
        if (engine == "dex" && entryClass.isNullOrBlank()) {
            errors += "dex 插件必须声明 entryClass"
        }
        return errors
    }
}

/**
 * 扩展点声明。由任意插件提供，子插件实现。
 *
 * 例子：
 * ```
 * 主插件 comic 声明：
 *   ExtensionPointDecl("translate", "翻译", contract = Translator)
 *   ExtensionPointDecl("source.adapter", "源适配器", contract = SourceAdapter)
 *
 * 子插件 comic-translate 声明（它既挂别人，也被别人挂）：
 *   parentId = "host.comic", extensionPointId = "translate"
 *   extensionPoints = [ExtensionPointDecl("backend", "翻译后端", contract = TranslateBackend)]
 *
 * 孙插件 百度翻译：
 *   parentId = "addon.comic.translate", extensionPointId = "backend"
 * ```
 */
data class ExtensionPointDecl(
    /** 扩展点 id，在所属插件内唯一 */
    val id: String,
    val name: String,
    val description: String? = null,
    /** 该扩展点期望的接口契约全限定名，用于运行时校验，避免类型错配 */
    val contract: String,
    /** 同一扩展点允许多少个子插件同时生效 */
    val maxBindings: Int = Int.MAX_VALUE,
    /** 是否为可选扩展点：没有子插件时宿主应降级而不是报错 */
    val optional: Boolean = true,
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
 * 主插件。除 [SasaPlugin] 外，还要能提供源工厂。
 * 只有主插件有独立 UI 入口与内容类型。
 */
interface HostPlugin : SasaPlugin {
    /**
     * 本插件支持的源引擎。内核在解析源配置时按 engine 名路由。
     */
    val sourceFactories: List<SourceFactory>
}

/**
 * 子插件。
 *
 * [provide] 返回的对象必须实现父插件声明的扩展点契约接口。
 * 若子插件自己还声明了扩展点，它同样可以被更下层的插件挂载。
 */
interface AddonPlugin : SasaPlugin {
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
    fun registerSourceFactory(factory: SourceFactory)

    /**
     * 查询往指定插件的指定扩展点上的所有实现。
     * 这是插件间纵向调用的唯一方式——不允许直接持有其他插件的实例。
     */
    fun <T : Any> extensionsOf(pluginId: String, pointId: String, cls: Class<T>): List<T>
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
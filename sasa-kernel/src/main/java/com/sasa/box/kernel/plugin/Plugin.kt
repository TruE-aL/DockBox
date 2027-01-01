package com.sasa.box.kernel.plugin

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonDeserializationContext
import com.google.gson.JsonDeserializer
import com.google.gson.JsonElement
import com.google.gson.JsonParseException
import com.sasa.box.kernel.model.ContentType
import com.sasa.box.kernel.security.PluginPermission
import com.sasa.box.kernel.runtime.RuntimeService
import com.sasa.box.kernel.source.SourceFactory
import java.lang.reflect.Type

/** 当前宿主支持的插件清单协议版本。 */
const val PLUGIN_API_VERSION = 1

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

    /** 清单协议版本，与插件自身 version 无关。 */
    val apiVersion: Int = PLUGIN_API_VERSION,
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

    /**
     * 可选权限声明。当前阶段用于安装确认页展示与签名/市场索引提示，
     * 取值见 [PluginPermission.id]；能力硬隔离（按白名单拦截）在后续版本接入。
     */
    val permissions: List<String> = emptyList(),

    /**
     * 可选签名元数据。实际包完整性以 `.sasap` 内 `SIGNATURE` 文件为准；
     * 这里仅用于市场索引/展示，若声明了 [pubkeyId] 则必须与签名文件一致。
     */
    val signature: String? = null,
    val pubkeyId: String? = null,

    /** 可选：宿主顶栏/底栏的轻度定制（标题、强调色等） */
    val uiHint: PluginUiHint? = null,
) {
    companion object {
        private val ID_PATTERN = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,127}")

        /**
         * Gson 通过 Unsafe 构造 Kotlin data class，会绕过构造器默认值。
         * 因此可选项必须在反序列化后显式归一化，否则插件省略的字段会是 null。
         */
        fun gson(): Gson = GsonBuilder()
            .setLenient()
            .registerTypeAdapter(PluginManifest::class.java, PluginManifestDeserializer)
            .create()
    }

    /** 是否为顶层插件 */
    val isRoot: Boolean get() = parentId == null


    /** 校验清单自身是否自洽。跨插件关系由 [com.sasa.box.kernel.SasaKernel] 校验。 */
    fun validate(): List<String> {
        val errors = mutableListOf<String>()
        if (!ID_PATTERN.matches(id)) {
            errors += "id 必须是 1-128 位字母、数字、点、下划线或连字符，且以字母或数字开头"
        }
        if (name.isBlank()) errors += "name 不能为空"
        if (version.isBlank()) errors += "version 不能为空"
        if (apiVersion !in 1..PLUGIN_API_VERSION) {
            errors += "apiVersion=$apiVersion 不受支持，当前支持 1..$PLUGIN_API_VERSION"
        }
        if (engine.isBlank()) errors += "engine 不能为空"

        when (kind) {
            PluginKind.HOST -> {
                if (contentType == null) errors += "主插件必须声明 contentType"
                if (parentId != null) errors += "HOST 必须是根插件，不能声明 parentId"
            }
            PluginKind.ADDON -> {
                if (parentId == null) errors += "ADDON 必须声明 parentId"
            }
        }

        if (parentId == null && extensionPointId != null) {
            errors += "根插件不应声明 extensionPointId"
        }
        if (parentId != null && extensionPointId.isNullOrBlank()) {
            errors += "子插件必须声明 extensionPointId（挂到父插件的哪个扩展点）"
        }
        if (parentId == id) {
            errors += "parentId 不能指向自己"
        }
        if (parentId != null && parentId.isNotBlank() && !ID_PATTERN.matches(parentId)) {
            errors += "parentId 格式非法：$parentId"
        }
        if (dependsOn.any { it.isBlank() }) {
            errors += "dependsOn 不能包含空 id"
        }
        if (dependsOn.any { !ID_PATTERN.matches(it) }) {
            errors += "dependsOn 包含格式非法的插件 id"
        }
        if (dependsOn.any { it == id }) {
            errors += "dependsOn 不能依赖自己"
        }
        if (dependsOn.distinct().size != dependsOn.size) {
            errors += "dependsOn 有重复项"
        }
        if (minKernel.isBlank()) errors += "minKernel 不能为空"

        val pointIds = extensionPoints.map { it.id }
        if (pointIds.distinct().size != pointIds.size) {
            errors += "extensionPoints 的 id 有重复"
        }
        extensionPoints.forEach { point ->
            if (!ID_PATTERN.matches(point.id)) {
                errors += "扩展点 id 非法：${point.id}"
            }
            if (point.name.isBlank()) errors += "扩展点 ${point.id} 的 name 不能为空"
            if (point.contract.isBlank()) errors += "扩展点 ${point.id} 的 contract 不能为空"
            if (point.maxBindings <= 0) {
                errors += "扩展点 ${point.id} 的 maxBindings 必须大于 0"
            }
        }

        if (engine == "dex" && entryClass.isNullOrBlank()) {
            errors += "dex 插件必须声明 entryClass"
        }
        val unknownPermissions = permissions.filter { PluginPermission.fromId(it) == null }
        if (unknownPermissions.isNotEmpty()) {
            errors += "未知权限声明：${unknownPermissions.joinToString()}"
        }
        if (permissions.distinct().size != permissions.size) {
            errors += "permissions 有重复项"
        }
        uiHint?.let { errors += it.validate() }
        return errors
    }
}

/** 插件清单里的可选界面提示；不改变 apiVersion。 */
data class PluginUiHint(
    /** #RRGGBB 或 #AARRGGBB */
    val accentColor: String? = null,
    /** 宿主顶栏展示的标题，优先级高于 name */
    val title: String? = null,
    val icon: String? = null,
) {
    fun validate(): List<String> {
        val list = mutableListOf<String>()
        accentColor?.takeIf { it.isNotBlank() }?.let { value ->
            if (!Regex("#[0-9A-Fa-f]{6}([0-9A-Fa-f]{2})?").matches(value)) {
                list += "uiHint.accentColor 必须是 #RRGGBB 或 #AARRGGBB"
            }
        }
        return list
    }
}

private object PluginManifestDeserializer : JsonDeserializer<PluginManifest> {
    override fun deserialize(
        json: JsonElement,
        typeOfT: Type,
        context: JsonDeserializationContext,
    ): PluginManifest {
        if (!json.isJsonObject) throw JsonParseException("plugin.json 必须是 JSON 对象")
        val obj = json.asJsonObject

        fun requiredString(name: String): String =
            obj.get(name)?.takeUnless { it.isJsonNull }?.asString
                ?: throw JsonParseException("plugin.json 缺少必填字段：$name")

        fun optionalString(name: String): String? =
            obj.get(name)?.takeUnless { it.isJsonNull }?.asString

        fun optionalInt(name: String, default: Int): Int {
            val element = obj.get(name)?.takeUnless { it.isJsonNull } ?: return default
            return runCatching { element.asInt }.getOrElse {
                throw JsonParseException("plugin.json 的 $name 必须是整数")
            }
        }

        fun optionalArray(name: String) =
            obj.get(name)?.takeUnless { it.isJsonNull }?.let { element ->
                if (!element.isJsonArray) {
                    throw JsonParseException("plugin.json 的 $name 必须是数组")
                }
                element.asJsonArray
            }

        fun stringList(name: String): List<String> =
            optionalArray(name)
                ?.mapNotNull { it.takeUnless(JsonElement::isJsonNull)?.asString }
                ?: emptyList()

        fun extensionPoints(): List<ExtensionPointDecl> =
            optionalArray("extensionPoints")
                ?.mapNotNull { element ->
                    element.takeUnless(JsonElement::isJsonNull)?.let {
                        if (!it.isJsonObject) {
                            throw JsonParseException("extensionPoints 的每一项必须是对象")
                        }
                        it.asJsonObject
                    }?.let { point ->
                        val id = point.get("id")?.takeUnless { it.isJsonNull }?.asString
                            ?: throw JsonParseException("extensionPoints 项缺少 id")
                        val name = point.get("name")?.takeUnless { it.isJsonNull }?.asString
                            ?: id
                        val contract = point.get("contract")?.takeUnless { it.isJsonNull }?.asString
                            ?: ""
                        ExtensionPointDecl(
                            id = id,
                            name = name,
                            description = point.get("description")?.takeUnless { it.isJsonNull }?.asString,
                            contract = contract,
                            maxBindings = point.get("maxBindings")
                                ?.takeUnless { it.isJsonNull }
                                ?.let { runCatching { it.asInt }.getOrElse { Int.MIN_VALUE } }
                                ?: Int.MAX_VALUE,
                            optional = point.get("optional")?.takeUnless { it.isJsonNull }?.asBoolean
                                ?: true,
                        )
                    }
                }
                ?: emptyList()

        fun uiHint(): PluginUiHint? {
            val element = obj.get("uiHint")?.takeUnless { it.isJsonNull } ?: return null
            if (!element.isJsonObject) {
                throw JsonParseException("plugin.json 的 uiHint 必须是对象")
            }
            val hint = element.asJsonObject
            return PluginUiHint(
                accentColor = hint.get("accentColor")?.takeUnless { it.isJsonNull }?.asString,
                title = hint.get("title")?.takeUnless { it.isJsonNull }?.asString,
                icon = hint.get("icon")?.takeUnless { it.isJsonNull }?.asString,
            )
        }

        val kind = runCatching {
            PluginKind.valueOf(requiredString("kind").uppercase())
        }.getOrElse {
            throw JsonParseException("plugin.json 的 kind 无效：${obj.get("kind")}")
        }

        return PluginManifest(
            id = requiredString("id"),
            name = requiredString("name"),
            version = requiredString("version"),
            apiVersion = optionalInt("apiVersion", PLUGIN_API_VERSION),
            kind = kind,
            contentType = optionalString("contentType")?.let {
                runCatching { ContentType.valueOf(it.uppercase()) }.getOrElse {
                    throw JsonParseException("plugin.json 的 contentType 无效：$it")
                }
            },
            extensionPoints = extensionPoints(),
            parentId = optionalString("parentId"),
            extensionPointId = optionalString("extensionPointId"),
            dependsOn = stringList("dependsOn"),
            minKernel = optionalString("minKernel") ?: "1.0.0",
            author = optionalString("author"),
            description = optionalString("description"),
            icon = optionalString("icon"),
            entryClass = optionalString("entryClass"),
            engine = optionalString("engine") ?: "dex",
            permissions = stringList("permissions"),
            signature = optionalString("signature"),
            pubkeyId = optionalString("pubkeyId"),
            uiHint = uiHint(),
        )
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

    /**
     * 查询某插件的直接子插件 id。父插件据此识别并调用挂载在自己身上的子插件。
     */
    fun childrenOf(pluginId: String): List<String>

    /**
     * 查询某插件的父插件清单。子插件只能读取清单，不能拿到父插件实例，
     * 以免跨 classloader 强转失败。
     */
    fun parentManifestOf(pluginId: String): PluginManifest?

    /**
     * 按 id 查询任意已安装插件的清单。
     * 父插件可配合 [childrenOf] 读取直接子插件的元信息，但仍拿不到实例。
     */
    fun manifestOf(pluginId: String): PluginManifest?

    /**
     * 查询宿主内置的运行时服务（如 Python 运行时）。没有注册时返回 null。
     * 运行时服务不参与插件树，也不能被插件卸载。
     */
    fun runtime(id: String): RuntimeService? = null

    /**
     * 宿主 Android Application Context，供需要 Context 的扩展兼容层使用
     * （例如 Mihon 扩展里的 Injekt.get<Application>() / SharedPreferences）。
     * 非 Android 环境或测试环境返回 null。
     */
    fun androidContext(): android.content.Context? = null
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
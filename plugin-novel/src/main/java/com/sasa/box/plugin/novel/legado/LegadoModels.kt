package com.sasa.box.plugin.novel.legado

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.net.URLEncoder
import java.util.Locale

/** Legado 书源的数据模型，字段名与 Legado 书源 JSON 保持一致。 */
data class LegadoBookSource(
    val bookSourceUrl: String = "",
    val bookSourceName: String = "",
    val bookSourceGroup: String? = null,
    /** 0 文本 1 音频 2 图片 3 文件 4 视频 */
    val bookSourceType: Int = 0,
    val bookUrlPattern: String? = null,
    val customOrder: Int = 0,
    val enabled: Boolean = true,
    val enabledExplore: Boolean = true,
    val enabledCookieJar: Boolean? = true,
    val jsLib: String? = null,
    val concurrentRate: String? = null,
    val header: String? = null,
    val loginUrl: String? = null,
    val loginUi: String? = null,
    val loginCheckJs: String? = null,
    val coverDecodeJs: String? = null,
    val bookSourceComment: String? = null,
    val variableComment: String? = null,
    val exploreUrl: String? = null,
    val exploreScreen: String? = null,
    val ruleExplore: LegadoExploreRule = LegadoExploreRule(),
    val searchUrl: String? = null,
    val ruleSearch: LegadoSearchRule = LegadoSearchRule(),
    val ruleBookInfo: LegadoBookInfoRule = LegadoBookInfoRule(),
    val ruleToc: LegadoTocRule = LegadoTocRule(),
    val ruleContent: LegadoContentRule = LegadoContentRule(),
) {
    val parsedHeaders: Map<String, String> by lazy { parseHeaderMap(header) }

    fun getKey(): String = bookSourceUrl

    fun getTag(): String = bookSourceName

    fun getHeaderMap(): Map<String, String> = parsedHeaders

    fun isEnabledCookieJar(): Boolean = enabledCookieJar != false

    fun searchable(): Boolean = searchUrl?.isNotBlank() == true

    fun explorable(): Boolean = enabledExplore && !exploreUrl.isNullOrBlank()

    companion object {
        fun parse(obj: JsonObject): LegadoBookSource {
            fun str(vararg keys: String): String {
                for (key in keys) {
                    val element = obj.get(key) ?: continue
                    if (element.isJsonNull) continue
                    if (element.isJsonPrimitive) return element.asString
                    return element.toString()
                }
                return ""
            }

            fun opt(key: String): String? = obj.get(key)
                ?.takeUnless(JsonElement::isJsonNull)
                ?.let { if (it.isJsonPrimitive) it.asString else it.toString() }

            val baseUrl = str("bookSourceUrl", "sourceUrl").trim()
            val name = str("bookSourceName", "name").ifBlank { "未命名书源" }
            return LegadoBookSource(
                bookSourceUrl = baseUrl,
                bookSourceName = name,
                bookSourceGroup = opt("bookSourceGroup"),
                bookSourceType = obj.get("bookSourceType")
                    ?.takeUnless(JsonElement::isJsonNull)
                    ?.let { runCatching { it.asInt }.getOrNull() } ?: 0,
                bookUrlPattern = opt("bookUrlPattern")?.takeIf { it.isNotBlank() },
                customOrder = obj.get("customOrder")
                    ?.takeUnless(JsonElement::isJsonNull)
                    ?.let { runCatching { it.asInt }.getOrNull() } ?: 0,
                enabled = obj.get("enabled")
                    ?.takeUnless(JsonElement::isJsonNull)
                    ?.let { runCatching { it.asBoolean }.getOrNull() } ?: true,
                enabledExplore = obj.get("enabledExplore")
                    ?.takeUnless(JsonElement::isJsonNull)
                    ?.let { runCatching { it.asBoolean }.getOrNull() } ?: true,
                enabledCookieJar = obj.get("enabledCookieJar")
                    ?.takeUnless(JsonElement::isJsonNull)
                    ?.let { runCatching { it.asBoolean }.getOrNull() } ?: true,
                jsLib = opt("jsLib"),
                concurrentRate = opt("concurrentRate"),
                header = obj.get("header")
                    ?.takeUnless(JsonElement::isJsonNull)
                    ?.let { if (it.isJsonPrimitive) it.asString else it.toString() },
                loginUrl = opt("loginUrl"),
                loginUi = opt("loginUi"),
                loginCheckJs = opt("loginCheckJs"),
                coverDecodeJs = opt("coverDecodeJs"),
                bookSourceComment = opt("bookSourceComment"),
                variableComment = opt("variableComment"),
                exploreUrl = obj.get("exploreUrl")
                    ?.takeUnless(JsonElement::isJsonNull)
                    ?.let { if (it.isJsonPrimitive) it.asString else it.toString() },
                exploreScreen = opt("exploreScreen"),
                ruleExplore = LegadoExploreRule.parse(obj.get("ruleExplore")),
                searchUrl = obj.get("searchUrl")
                    ?.takeUnless(JsonElement::isJsonNull)
                    ?.let { if (it.isJsonPrimitive) it.asString else it.toString() },
                ruleSearch = LegadoSearchRule.parse(obj.get("ruleSearch")),
                ruleBookInfo = LegadoBookInfoRule.parse(obj.get("ruleBookInfo")),
                ruleToc = LegadoTocRule.parse(obj.get("ruleToc")),
                ruleContent = LegadoContentRule.parse(obj.get("ruleContent")),
            )
        }

        fun parseHeaderMap(raw: String?): Map<String, String> {
            if (raw.isNullOrBlank()) return emptyMap()
            val trimmed = raw.trim()
            if (!trimmed.startsWith("{")) return emptyMap()
            return runCatching {
                JsonParser.parseString(trimmed).asJsonObject.entrySet().associate { (key, value) ->
                    key to value.takeUnless(JsonElement::isJsonNull)?.let {
                        if (it.isJsonPrimitive) it.asString else it.toString()
                    }.orEmpty()
                }
            }.getOrDefault(emptyMap()).filterKeys { it.isNotBlank() }
        }
    }
}

data class LegadoSearchRule(
    var checkKeyWord: String? = null,
    var bookList: String? = null,
    var name: String? = null,
    var author: String? = null,
    var intro: String? = null,
    var kind: String? = null,
    var lastChapter: String? = null,
    var updateTime: String? = null,
    var bookUrl: String? = null,
    var coverUrl: String? = null,
    var wordCount: String? = null,
) {
    companion object {
        fun parse(element: JsonElement?): LegadoSearchRule {
            val obj = asObject(element) ?: return LegadoSearchRule()
            return LegadoSearchRule(
                checkKeyWord = obj.str("checkKeyWord"),
                bookList = obj.str("bookList"),
                name = obj.str("name"),
                author = obj.str("author"),
                intro = obj.str("intro"),
                kind = obj.str("kind"),
                lastChapter = obj.str("lastChapter"),
                updateTime = obj.str("updateTime"),
                bookUrl = obj.str("bookUrl"),
                coverUrl = obj.str("coverUrl"),
                wordCount = obj.str("wordCount"),
            )
        }
    }
}

data class LegadoExploreRule(
    var bookList: String? = null,
    var name: String? = null,
    var author: String? = null,
    var intro: String? = null,
    var kind: String? = null,
    var lastChapter: String? = null,
    var updateTime: String? = null,
    var bookUrl: String? = null,
    var coverUrl: String? = null,
    var wordCount: String? = null,
    var pageParam: String? = null,
) {
    companion object {
        fun parse(element: JsonElement?): LegadoExploreRule {
            val obj = asObject(element) ?: return LegadoExploreRule()
            return LegadoExploreRule(
                bookList = obj.str("bookList"),
                name = obj.str("name"),
                author = obj.str("author"),
                intro = obj.str("intro"),
                kind = obj.str("kind"),
                lastChapter = obj.str("lastChapter"),
                updateTime = obj.str("updateTime"),
                bookUrl = obj.str("bookUrl"),
                coverUrl = obj.str("coverUrl"),
                wordCount = obj.str("wordCount"),
                pageParam = obj.str("pageParam"),
            )
        }
    }
}

data class LegadoBookInfoRule(
    var init: String? = null,
    var name: String? = null,
    var author: String? = null,
    var intro: String? = null,
    var kind: String? = null,
    var lastChapter: String? = null,
    var updateTime: String? = null,
    var coverUrl: String? = null,
    var tocUrl: String? = null,
    var wordCount: String? = null,
    var canReName: String? = null,
    var downloadUrls: String? = null,
    var relatedBooks: String? = null,
) {
    companion object {
        fun parse(element: JsonElement?): LegadoBookInfoRule {
            val obj = asObject(element) ?: return LegadoBookInfoRule()
            return LegadoBookInfoRule(
                init = obj.str("init"),
                name = obj.str("name"),
                author = obj.str("author"),
                intro = obj.str("intro"),
                kind = obj.str("kind"),
                lastChapter = obj.str("lastChapter"),
                updateTime = obj.str("updateTime"),
                coverUrl = obj.str("coverUrl"),
                tocUrl = obj.str("tocUrl"),
                wordCount = obj.str("wordCount"),
                canReName = obj.str("canReName"),
                downloadUrls = obj.str("downloadUrls"),
                relatedBooks = obj.str("relatedBooks"),
            )
        }
    }
}

data class LegadoTocRule(
    var preUpdateJs: String? = null,
    var chapterList: String? = null,
    var chapterName: String? = null,
    var chapterUrl: String? = null,
    var formatJs: String? = null,
    var isVolume: String? = null,
    var isVip: String? = null,
    var isPay: String? = null,
    var updateTime: String? = null,
    var nextTocUrl: String? = null,
) {
    companion object {
        fun parse(element: JsonElement?): LegadoTocRule {
            val obj = asObject(element) ?: return LegadoTocRule()
            return LegadoTocRule(
                preUpdateJs = obj.str("preUpdateJs"),
                chapterList = obj.str("chapterList"),
                chapterName = obj.str("chapterName"),
                chapterUrl = obj.str("chapterUrl"),
                formatJs = obj.str("formatJs"),
                isVolume = obj.str("isVolume"),
                isVip = obj.str("isVip"),
                isPay = obj.str("isPay"),
                updateTime = obj.str("updateTime"),
                nextTocUrl = obj.str("nextTocUrl"),
            )
        }
    }
}

data class LegadoContentRule(
    var content: String? = null,
    var subContent: String? = null,
    var title: String? = null,
    var nextContentUrl: String? = null,
    var webJs: String? = null,
    var sourceRegex: String? = null,
    var replaceRegex: String? = null,
    var imageStyle: String? = null,
    var imageDecode: String? = null,
    var payAction: String? = null,
    var callBackJs: String? = null,
) {
    companion object {
        fun parse(element: JsonElement?): LegadoContentRule {
            val obj = asObject(element) ?: return LegadoContentRule()
            return LegadoContentRule(
                content = obj.str("content"),
                subContent = obj.str("subContent"),
                title = obj.str("title"),
                nextContentUrl = obj.str("nextContentUrl"),
                webJs = obj.str("webJs"),
                sourceRegex = obj.str("sourceRegex"),
                replaceRegex = obj.str("replaceRegex"),
                imageStyle = obj.str("imageStyle"),
                imageDecode = obj.str("imageDecode"),
                payAction = obj.str("payAction"),
                callBackJs = obj.str("callBackJs"),
            )
        }
    }
}

data class LegadoExploreKind(
    val title: String = "",
    val url: String? = null,
    val type: String = TYPE_URL,
    val action: String? = null,
    val chars: List<String> = emptyList(),
    val default: String? = null,
    val viewName: String? = null,
) {
    companion object {
        const val TYPE_URL = "url"
        const val TYPE_TEXT = "text"
        const val TYPE_BUTTON = "button"
        const val TYPE_TOGGLE = "toggle"
        const val TYPE_SELECT = "select"

        fun parse(obj: JsonObject): LegadoExploreKind {
            return LegadoExploreKind(
                title = obj.str("title").orEmpty(),
                url = obj.str("url"),
                type = obj.str("type")?.takeIf { it.isNotBlank() } ?: TYPE_URL,
                action = obj.str("action"),
                chars = obj.get("chars")?.takeIf { it.isJsonArray }?.asJsonArray?.mapNotNull {
                    it.takeUnless(JsonElement::isJsonNull)?.let { v ->
                        if (v.isJsonPrimitive) v.asString else v.toString()
                    }
                }.orEmpty(),
                default = obj.str("default"),
                viewName = obj.str("viewName"),
            )
        }
    }
}

interface LegadoRuleData {
    val variableMap: MutableMap<String, String>

    fun putVariable(key: String, value: String?): Boolean {
        val existed = variableMap.containsKey(key)
        if (value == null) {
            variableMap.remove(key)
        } else {
            variableMap[key] = value
        }
        return existed
    }

    fun getVariable(key: String): String = variableMap[key].orEmpty()
}

class LegadoRuleDataImpl : LegadoRuleData {
    override val variableMap: MutableMap<String, String> = hashMapOf()
}

/** 运行期书籍数据（承载 book 变量、详情与目录缓存）。 */
class LegadoBook : LegadoRuleData {
    var bookUrl: String = ""
    var name: String = ""
    var author: String = ""
    var kind: String = ""
    var intro: String = ""
    var coverUrl: String? = null
    var wordCount: String = ""
    var latestChapterTitle: String = ""
    var tocUrl: String = ""
    var tocHtml: String? = null
    var origin: String = ""
    var originName: String = ""
    var type: Int = 0
    var customOrder: Int = 0

    override val variableMap: MutableMap<String, String> = hashMapOf()
    var onVariableChange: (() -> Unit)? = null

    override fun putVariable(key: String, value: String?): Boolean {
        val r = super<LegadoRuleData>.putVariable(key, value)
        onVariableChange?.invoke()
        return r
    }
}

class LegadoChapter(val bookUrl: String = "", var baseUrl: String = "") : LegadoRuleData {
    var title: String = ""
    var url: String = ""
    var index: Int = 0
    var isVolume: Boolean = false
    var isVip: Boolean = false
    var isPay: Boolean = false
    var tag: String = ""
    var updateTime: String = ""

    override val variableMap: MutableMap<String, String> = hashMapOf()
    var onVariableChange: (() -> Unit)? = null

    override fun putVariable(key: String, value: String?): Boolean {
        val r = super<LegadoRuleData>.putVariable(key, value)
        onVariableChange?.invoke()
        return r
    }

    fun getAbsoluteURL(): String = LegadoUrls.absolute(baseUrl, url)
}

internal fun asObject(element: JsonElement?): JsonObject? {
    if (element == null || element.isJsonNull) return null
    if (element.isJsonObject) return element.asJsonObject
    if (element.isJsonPrimitive) {
        val text = element.asString.trim()
        if (text.startsWith("{")) {
            return runCatching { JsonParser.parseString(text).asJsonObject }.getOrNull()
        }
    }
    return null
}

internal fun JsonObject.str(key: String): String? {
    val element = get(key) ?: return null
    if (element.isJsonNull) return null
    return if (element.isJsonPrimitive) element.asString else element.toString()
}

internal object LegadoUrls {
    private val schemeRegex = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://.*")
    private val jsSchemeRegex = Regex("^(javascript|data):.*", RegexOption.IGNORE_CASE)

    fun isAbsolute(url: String): Boolean = schemeRegex.matches(url.trim())

    fun isData(url: String): Boolean = url.trim().startsWith("data:", true)

    fun isJavascript(url: String): Boolean = url.trim().startsWith("javascript", true)

    fun absolute(baseUrl: String?, relative: String?): String {
        val rel = relative?.trim().orEmpty()
        if (rel.isEmpty()) return ""
        if (baseUrl.isNullOrBlank()) return rel
        if (isAbsolute(rel) || isData(rel)) return rel
        if (isJavascript(rel)) return ""
        return runCatching {
            val base = java.net.URL(baseUrl.substringBefore(","))
            java.net.URL(base, rel).toString()
        }.getOrDefault(rel)
    }

    fun baseUrl(url: String): String? {
        return runCatching {
            val u = java.net.URL(url)
            val port = if (u.port > 0) ":${u.port}" else ""
            "${u.protocol}://${u.host}$port/"
        }.getOrNull()
    }

    fun host(url: String): String = runCatching {
        java.net.URL(url).host
    }.getOrDefault(url)

    fun encodeUri(str: String, charset: String = "UTF-8"): String =
        runCatching { URLEncoder.encode(str, charset) }.getOrDefault("")

    fun isHex(str: String): Boolean =
        str.isNotEmpty() && str.length % 2 == 0 && str.all { it in '0'..'9' || it.lowercaseChar() in 'a'..'f' }

    fun lowercaseKey(value: String): String = value.lowercase(Locale.ROOT)
}

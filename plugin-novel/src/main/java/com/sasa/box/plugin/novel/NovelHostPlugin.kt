package com.sasa.box.plugin.novel

import android.content.Context
import android.view.View
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.sasa.box.kernel.extension.StandardExtensions
import com.sasa.box.kernel.model.Capability
import com.sasa.box.kernel.model.Chapter
import com.sasa.box.kernel.model.ContentPayload
import com.sasa.box.kernel.model.ContentType
import com.sasa.box.kernel.model.MediaDetail
import com.sasa.box.kernel.model.MediaItem
import com.sasa.box.kernel.model.PagedResult
import com.sasa.box.kernel.plugin.HostContentViewCallbacks
import com.sasa.box.kernel.plugin.HostContentViewProvider
import com.sasa.box.kernel.plugin.HostContentViewRequest
import com.sasa.box.kernel.plugin.HostPlugin
import com.sasa.box.kernel.plugin.PluginContext
import com.sasa.box.kernel.plugin.PluginKind
import com.sasa.box.kernel.plugin.PluginManifest
import com.sasa.box.kernel.source.ContentSource
import com.sasa.box.kernel.source.SourceConfig
import com.sasa.box.kernel.source.SourceFactory
import com.sasa.box.kernel.source.SourceMeta
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale

class NovelHostPlugin : HostPlugin, HostContentViewProvider {
    override val manifest = PluginManifest(
        id = "host.novel",
        name = "小说",
        version = "1.1.0",
        kind = PluginKind.HOST,
        contentType = ContentType.NOVEL,
        description = "小说阅读。支持 Legado 书源 JSON 的搜索、详情、目录与正文规则，内置小说阅读器。",
        author = "DockBox",
        engine = "builtin",
        extensionPoints = StandardExtensions.ALL,
    )

    private var factories: List<SourceFactory> = emptyList()
    private var pluginContext: PluginContext? = null

    override val sourceFactories: List<SourceFactory> get() = factories

    override fun onInstall(context: PluginContext) {
        pluginContext = context
        val factory = LegadoSourceFactory(context)
        factories = listOf(factory)
        context.registerSourceFactory(factory)
        context.log(manifest.id, "小说主插件已安装")
    }

    override fun onUninstall() {
        factories = emptyList()
        pluginContext = null
    }

    /** 宿主打开小说章节时，使用插件内置阅读器；不支持的场景交回宿主通用 TextViewer */
    override fun createContentView(
        context: Context,
        request: HostContentViewRequest,
        callbacks: HostContentViewCallbacks,
    ): View? {
        if (request.source.contentType != ContentType.NOVEL) return null
        return NovelReaderView(context, request, callbacks, pluginContext)
    }
}

/**
 * Legado 书源适配器。目标是覆盖常见的 CSS/正则规则，而不是一次性兼容全部 JS 规则。
 * 遇到 @js 规则时保留原文或跳过，避免错误地执行不可信脚本。
 */
class LegadoSourceFactory(
    private val context: PluginContext,
) : SourceFactory {
    override val engine: String = "legado"

    override suspend fun create(config: SourceConfig): ContentSource? =
        createAll(config.raw).firstOrNull()

    override suspend fun createAll(raw: String): List<ContentSource> = withContext(Dispatchers.IO) {
        val text = resolveText(raw) ?: return@withContext emptyList()
        val root = runCatching { JsonParser.parseString(text) }.getOrNull()
            ?: return@withContext emptyList()
        val objects = when {
            root.isJsonArray -> root.asJsonArray.toList()
            root.isJsonObject && root.asJsonObject.has("bookSources") ->
                root.asJsonObject.getAsJsonArray("bookSources").toList()
            root.isJsonObject -> listOf(root)
            else -> emptyList()
        }
        objects.mapNotNull { element ->
            runCatching { LegadoBookSource.parse(element.asJsonObject) }.getOrNull()
                ?.takeIf { it.enabled && it.searchUrl.isNotBlank() }
                ?.let { LegadoNovelSource(it, context) }
        }
    }

    private suspend fun resolveText(raw: String): String? {
        val trimmed = raw.trim()
        if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) return trimmed
        return context.http().get(trimmed)
    }
}

private data class LegadoBookSource(
    val name: String,
    val baseUrl: String,
    val searchUrl: String,
    val exploreUrl: String,
    val enabled: Boolean,
    val headers: Map<String, String>,
    val searchRule: LegadoRuleSet,
    val infoRule: LegadoRuleSet,
    val tocRule: LegadoRuleSet,
    val contentRule: LegadoRuleSet,
) {
    companion object {
        fun parse(obj: JsonObject): LegadoBookSource {
            fun str(key: String): String = obj.get(key)?.takeUnless(JsonElement::isJsonNull)?.asString.orEmpty()
            val name = str("bookSourceName").ifBlank { str("name").ifBlank { "未命名书源" } }
            val baseUrl = str("bookSourceUrl").ifBlank { str("sourceUrl") }
            val headers = parseHeaders(obj.get("header"))
            return LegadoBookSource(
                name = name,
                baseUrl = baseUrl,
                searchUrl = str("searchUrl"),
                exploreUrl = str("exploreUrl"),
                enabled = obj.get("enabled")?.takeUnless(JsonElement::isJsonNull)?.asBoolean ?: true,
                headers = headers,
                searchRule = LegadoRuleSet.parse(obj.get("ruleSearch")),
                infoRule = LegadoRuleSet.parse(obj.get("ruleBookInfo")),
                tocRule = LegadoRuleSet.parse(obj.get("ruleToc")),
                contentRule = LegadoRuleSet.parse(obj.get("ruleContent")),
            )
        }

        private fun parseHeaders(element: JsonElement?): Map<String, String> {
            if (element == null || element.isJsonNull) return emptyMap()
            if (element.isJsonObject) {
                return element.asJsonObject.entrySet().associate { (key, value) ->
                    key to value.takeUnless(JsonElement::isJsonNull)?.asString.orEmpty()
                }
            }
            val text = element.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
            if (text.isBlank()) return emptyMap()
            return runCatching {
                JsonParser.parseString(text).asJsonObject.entrySet().associate { (key, value) ->
                    key to value.takeUnless(JsonElement::isJsonNull)?.asString.orEmpty()
                }
            }.getOrDefault(emptyMap())
        }
    }
}

private data class LegadoRuleSet(
    val fields: Map<String, String>,
) {
    operator fun get(key: String): String = fields[key].orEmpty()

    companion object {
        fun parse(element: JsonElement?): LegadoRuleSet {
            if (element == null || element.isJsonNull) return LegadoRuleSet(emptyMap())
            if (element.isJsonObject) {
                return LegadoRuleSet(
                    element.asJsonObject.entrySet().associate { (key, value) ->
                        key to value.takeUnless(JsonElement::isJsonNull)?.asString.orEmpty()
                    },
                )
            }
            return LegadoRuleSet(emptyMap())
        }
    }
}

private class LegadoNovelSource(
    private val config: LegadoBookSource,
    private val pluginContext: PluginContext,
) : ContentSource {
    override val id: String = "legado:" + stableId(config.baseUrl + config.name)
    override val name: String = config.name
    override val contentType: ContentType = ContentType.NOVEL
    override val capabilities: Set<Capability> = buildSet {
        add(Capability.SEARCH)
        add(Capability.DETAIL)
        add(Capability.CHAPTERS)
        add(Capability.CONTENT)
        if (config.exploreUrl.isNotBlank()) add(Capability.HOME)
    }
    override val meta: SourceMeta = SourceMeta(
        author = "Legado",
        engine = "legado",
        group = "小说",
        extra = mapOf("baseUrl" to config.baseUrl),
    )

    override suspend fun home(): List<MediaItem> = withContext(Dispatchers.IO) {
        val first = parseExplore(config.exploreUrl).firstOrNull() ?: return@withContext emptyList()
        fetchList(first.second, 1).items
    }

    override suspend fun search(query: String, page: Int): PagedResult<MediaItem> =
        withContext(Dispatchers.IO) {
            val rule = config.searchRule
            val request = buildRequest(config.searchUrl, query, page) ?: return@withContext emptyPage(page)
            val doc = fetchDocument(request.first, request.second, request.third)
                ?: return@withContext emptyPage(page)
            val bookListRule = rule["bookList"].ifBlank { "body" }
            val books = LegadoRuleEngine.select(doc, bookListRule)
            val items = books.mapNotNull { element ->
                val title = LegadoRuleEngine.extract(element, rule["name"], doc.baseUri())
                if (title.isBlank()) return@mapNotNull null
                val url = LegadoRuleEngine.extract(element, rule["bookUrl"], doc.baseUri())
                MediaItem(
                    id = url.ifBlank { title },
                    title = title,
                    cover = LegadoRuleEngine.extract(element, rule["coverUrl"], doc.baseUri())
                        .ifBlank { null },
                    subtitle = LegadoRuleEngine.extract(element, rule["author"], doc.baseUri())
                        .ifBlank { null },
                    description = LegadoRuleEngine.extract(element, rule["intro"], doc.baseUri())
                        .ifBlank { null },
                    tags = LegadoRuleEngine.extract(element, rule["kind"], doc.baseUri())
                        .split(',', '，', '/', ' ')
                        .map(String::trim)
                        .filter(String::isNotBlank),
                    sourceId = id,
                )
            }
            PagedResult(items, page, items.isNotEmpty())
        }

    override suspend fun detail(itemId: String): MediaDetail? = withContext(Dispatchers.IO) {
        val doc = fetchDocument(itemId, emptyMap(), null) ?: return@withContext null
        val rule = config.infoRule
        fun value(key: String): String = LegadoRuleEngine.extract(doc, rule[key], doc.baseUri())
        val title = value("name").ifBlank { doc.title().ifBlank { itemId } }
        val item = MediaItem(
            id = itemId,
            title = title,
            cover = value("coverUrl").ifBlank { null },
            subtitle = value("author").ifBlank { null },
            description = value("intro").ifBlank { null },
            tags = value("kind").split(',', '，', '/').map(String::trim).filter(String::isNotBlank),
            sourceId = id,
        )
        MediaDetail(
            item = item,
            metadata = buildMap {
                value("author").takeIf(String::isNotBlank)?.let { put("作者", it) }
                value("kind").takeIf(String::isNotBlank)?.let { put("类型", it) }
                value("lastChapter").takeIf(String::isNotBlank)?.let { put("最新", it) }
            },
        )
    }

    override suspend fun chapters(itemId: String): List<Chapter> = withContext(Dispatchers.IO) {
        val doc = fetchDocument(itemId, emptyMap(), null) ?: return@withContext emptyList()
        val rule = config.tocRule
        val listRule = rule["chapterList"].ifBlank { return@withContext emptyList() }
        val tocDoc = run {
            val tocUrl = LegadoRuleEngine.extract(doc, rule["tocUrl"], doc.baseUri())
            if (tocUrl.isBlank() || tocUrl == itemId) doc
            else fetchDocument(tocUrl, emptyMap(), null) ?: doc
        }
        LegadoRuleEngine.select(tocDoc, listRule).mapIndexedNotNull { index, element ->
            val name = LegadoRuleEngine.extract(element, rule["chapterName"], tocDoc.baseUri())
            val url = LegadoRuleEngine.extract(element, rule["chapterUrl"], tocDoc.baseUri())
            if (name.isBlank() || url.isBlank()) null else Chapter(
                id = url,
                title = name,
                order = index,
                extra = mapOf("baseUrl" to tocDoc.baseUri()),
            )
        }
    }

    override suspend fun content(itemId: String, chapterId: String): ContentPayload =
        withContext(Dispatchers.IO) {
            val doc = fetchDocument(chapterId, emptyMap(), null) ?: return@withContext ContentPayload.Empty
            val html = LegadoRuleEngine.extract(doc, config.contentRule["content"], doc.baseUri())
            if (html.isBlank()) ContentPayload.Empty
            else ContentPayload.Text(content = html, isHtml = true)
        }

    private suspend fun fetchList(url: String, page: Int): PagedResult<MediaItem> {
        val doc = fetchDocument(url, emptyMap(), null) ?: return emptyPage(page)
        val rule = config.searchRule
        val items = LegadoRuleEngine.select(doc, rule["bookList"].ifBlank { "body" }).mapNotNull {
            val title = LegadoRuleEngine.extract(it, rule["name"], doc.baseUri())
            if (title.isBlank()) null else MediaItem(
                id = LegadoRuleEngine.extract(it, rule["bookUrl"], doc.baseUri()).ifBlank { title },
                title = title,
                cover = LegadoRuleEngine.extract(it, rule["coverUrl"], doc.baseUri()).ifBlank { null },
                subtitle = LegadoRuleEngine.extract(it, rule["author"], doc.baseUri()).ifBlank { null },
                sourceId = id,
            )
        }
        return PagedResult(items, page, items.isNotEmpty())
    }

    private suspend fun fetchDocument(
        url: String,
        extraHeaders: Map<String, String>,
        body: String?,
    ): Document? {
        val absolute = resolve(config.baseUrl, url)
        val headers = config.headers + extraHeaders
        val html = if (body == null) {
            pluginContext.http().get(absolute, headers)
        } else {
            pluginContext.http().post(absolute, body, headers, "application/x-www-form-urlencoded")
        } ?: return null
        return runCatching { Jsoup.parse(html, absolute) }.getOrNull()
    }

    private fun buildRequest(
        template: String,
        query: String,
        page: Int,
    ): Triple<String, Map<String, String>, String?>? {
        if (template.isBlank()) return null
        val parts = template.split(",", limit = 2)
        val url = replaceVariables(parts[0], query, page)
        if (parts.size == 1) return Triple(url, emptyMap(), null)
        val options = runCatching { JsonParser.parseString(parts[1]).asJsonObject }.getOrNull()
            ?: return Triple(url, emptyMap(), null)
        val method = options.get("method")?.takeUnless(JsonElement::isJsonNull)?.asString ?: "GET"
        val body = options.get("body")?.takeUnless(JsonElement::isJsonNull)?.asString
            ?.let { replaceVariables(it, query, page) }
        val headers = options.get("headers")?.let { element ->
            runCatching {
                element.asJsonObject.entrySet().associate { (k, v) -> k to v.asString }
            }.getOrDefault(emptyMap())
        }.orEmpty()
        return Triple(
            url,
            headers,
            if (method.equals("POST", true)) body.orEmpty() else null,
        )
    }

    private fun replaceVariables(text: String, query: String, page: Int): String =
        text.replace("{{key}}", encode(query))
            .replace("{{searchKey}}", encode(query))
            .replace("{{page}}", page.toString())
            .replace("{{searchPage}}", page.toString())
            .replace("{{baseUrl}}", config.baseUrl)

    private fun parseExplore(raw: String): List<Pair<String, String>> =
        raw.split('\n', ',', ';')
            .map(String::trim)
            .filter(String::isNotBlank)
            .mapNotNull { line ->
                val pieces = line.split("::", limit = 2)
                when {
                    pieces.size == 2 -> pieces[0] to pieces[1]
                    line.startsWith("http") -> "发现" to line
                    else -> null
                }
            }

    private fun emptyPage(page: Int) = PagedResult<MediaItem>(emptyList(), page, false)

    private fun resolve(base: String, url: String): String {
        if (url.startsWith("http://") || url.startsWith("https://")) return url
        if (url.isBlank()) return base
        return runCatching { java.net.URI(base).resolve(url).toString() }.getOrDefault(url)
    }

    private fun encode(value: String): String =
        URLEncoder.encode(value, StandardCharsets.UTF_8.toString())

    private fun stableId(value: String): String =
        value.lowercase(Locale.ROOT).hashCode().toUInt().toString(16)
}

private object LegadoRuleEngine {
    private val extractTokens = setOf(
        "text", "ownText", "html", "outerHtml", "href", "src", "content", "title", "value",
    )

    fun select(root: Element, rule: String): List<Element> {
        val cleaned = rule.substringBefore("##").trim()
        if (cleaned.isBlank() || cleaned == "body") return listOf(root)
        var current = listOf(root)
        cleaned.split('@').filter(String::isNotBlank).forEach { token ->
            if (token in extractTokens || token.startsWith("@js:")) return@forEach
            val selector = normalizeSelector(token)
            current = current.flatMap { element -> runCatching { element.select(selector) }.getOrDefault(emptyList()) }
        }
        return current
    }

    fun select(doc: Document, rule: String): List<Element> {
        val cleaned = rule.substringBefore("##").trim()
        if (cleaned.isBlank() || cleaned == "body") return listOf(doc.body() ?: doc)
        val first = cleaned.split('@').firstOrNull().orEmpty()
        val selector = normalizeSelector(first)
        return runCatching { doc.select(selector) }.getOrDefault(emptyList())
    }

    fun extract(root: Element, rawRule: String, baseUrl: String): String {
        if (rawRule.isBlank()) return ""
        val regexParts = rawRule.split("##")
        var value = extractOnce(root, regexParts.first(), baseUrl)
        if (regexParts.size >= 2) {
            val pattern = runCatching { Regex(regexParts[1]) }.getOrNull()
            if (pattern != null) value = pattern.replace(value, regexParts.getOrElse(2) { "" })
        }
        return value.trim()
    }

    private fun extractOnce(root: Element, rule: String, baseUrl: String): String {
        if (rule.startsWith("@js:")) return ""
        val tokens = rule.split('@').filter(String::isNotBlank)
        if (tokens.isEmpty()) return ""
        var current: Element? = root
        var extract: String? = null
        tokens.forEach { token ->
            when {
                token in extractTokens -> extract = token
                token.startsWith("tag.") -> current = current?.selectFirst(token.removePrefix("tag."))
                token.startsWith("class.") -> current = current?.selectFirst("." + token.removePrefix("class."))
                token.startsWith("id.") -> current = current?.selectFirst("#" + token.removePrefix("id."))
                else -> if (extract == null) {
                    current = current?.selectFirst(normalizeSelector(token))
                }
            }
        }
        val element = current ?: return ""
        return when (extract) {
            "html", "outerHtml" -> element.html()
            "ownText" -> element.ownText()
            "href" -> element.absUrl("href").ifBlank { element.attr("href") }
            "src" -> element.absUrl("src").ifBlank { element.attr("src") }
            "content" -> element.attr("content")
            "title" -> element.attr("title").ifBlank { element.text() }
            "value" -> element.`val`()
            else -> element.text()
        }.ifBlank { if (extract == null) element.text() else "" }
    }

    private fun normalizeSelector(token: String): String {
        val raw = token.removePrefix("@css:").trim()
        return when {
            raw.startsWith("class.") -> "." + raw.removePrefix("class.")
            raw.startsWith("id.") -> "#" + raw.removePrefix("id.")
            raw.startsWith("tag.") -> raw.removePrefix("tag.")
            else -> raw
        }
    }
}

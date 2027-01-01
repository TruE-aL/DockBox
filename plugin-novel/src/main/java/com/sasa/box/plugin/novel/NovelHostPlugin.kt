package com.sasa.box.plugin.novel

import android.content.Context
import android.view.View
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.sasa.box.kernel.extension.StandardExtensions
import com.sasa.box.kernel.model.Capability
import com.sasa.box.kernel.model.Chapter
import com.sasa.box.kernel.model.ContentPayload
import com.sasa.box.kernel.model.ContentType
import com.sasa.box.kernel.model.Filter
import com.sasa.box.kernel.model.FilterValue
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
import com.sasa.box.plugin.novel.legado.LegadoBookSource
import com.sasa.box.plugin.novel.legado.LegadoExploreKind
import com.sasa.box.plugin.novel.legado.LegadoSourceRuntime
import com.sasa.box.plugin.novel.legado.LegadoWebBook
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Locale

private val CONTENT_BLOCK_TAG = Regex("(?i)<(?:br|p|div|h[1-6]|li|ul|ol|tr|td|section|article)\\b")
private val CONTENT_LINE_BREAK = Regex("\\r?\\n")

class NovelHostPlugin : HostPlugin, HostContentViewProvider {
    override val manifest = PluginManifest(
        id = "host.novel",
        name = "小说",
        version = "2.0.0",
        kind = PluginKind.HOST,
        contentType = ContentType.NOVEL,
        description = "小说阅读。兼容 Legado 书源：Rhino JS、CSS/JSONPath/XPath/正则、变量、Cookie、多页目录与正文，内置阅读器。",
        author = "DockBox",
        engine = "dex",
        entryClass = "com.sasa.box.plugin.novel.NovelHostPlugin",
        minKernel = "1.0.0",
        permissions = listOf("network", "webview"),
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
 * Legado 书源适配器：解析书源 JSON / 订阅地址，构造完整的 Legado 规则引擎源。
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
        val objects: List<JsonObject> = when {
            root.isJsonArray -> root.asJsonArray.mapNotNull {
                it.takeIf { e -> e.isJsonObject }?.asJsonObject
            }

            root.isJsonObject && root.asJsonObject.has("bookSources") -> {
                val list = root.asJsonObject.get("bookSources")
                if (list.isJsonArray) {
                    list.asJsonArray.mapNotNull {
                        it.takeIf { e -> e.isJsonObject }?.asJsonObject
                    }
                } else {
                    emptyList()
                }
            }

            root.isJsonObject -> listOf(root.asJsonObject)
            else -> emptyList()
        }
        objects.mapNotNull { obj ->
            runCatching { LegadoBookSource.parse(obj) }.getOrNull()
                ?.takeIf { source ->
                    source.enabled &&
                        (source.searchUrl?.isNotBlank() == true || !source.exploreUrl.isNullOrBlank())
                }
                ?.let { source -> LegadoNovelSource(source, context) }
        }
    }

    private suspend fun resolveText(raw: String): String? {
        val trimmed = raw.trim()
        if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) return trimmed
        return context.http().get(trimmed)
    }
}

private class LegadoNovelSource(
    private val config: LegadoBookSource,
    pluginContext: PluginContext,
) : ContentSource {
    private val runtime = LegadoSourceRuntime(pluginContext, config)
    private val webBook = LegadoWebBook(runtime)
    // LegadoSourceRuntime 内部使用多个 HashMap 保存书籍/章节/缓存状态，单源调用需要串行化
    private val lock = Mutex()

    override val id: String = "legado:" + stableId(config.bookSourceUrl + config.bookSourceName)
    override val name: String = config.bookSourceName
    override val contentType: ContentType = ContentType.NOVEL
    override val capabilities: Set<Capability> = buildSet {
        add(Capability.SEARCH)
        add(Capability.DETAIL)
        add(Capability.CHAPTERS)
        add(Capability.CONTENT)
        if (config.explorable()) {
            add(Capability.HOME)
            add(Capability.CATEGORY)
            add(Capability.FILTER)
        }
    }
    override val meta: SourceMeta = SourceMeta(
        author = "Legado",
        engine = "legado",
        group = config.bookSourceGroup?.takeIf { it.isNotBlank() } ?: "小说",
        extra = buildMap {
            put("baseUrl", config.bookSourceUrl)
            put("sourceName", config.bookSourceName)
            put("bookSourceType", config.bookSourceType.toString())
            config.bookSourceComment?.takeIf { it.isNotBlank() }?.let { put("comment", it) }
        },
    )

    override suspend fun home(): List<MediaItem> = withContext(Dispatchers.IO) {
        lock.withLock { webBook.homeItems().map { it.copy(sourceId = id) } }
    }

    override suspend fun category(
        categoryId: String,
        page: Int,
        filter: Map<String, String>,
    ): PagedResult<MediaItem> = withContext(Dispatchers.IO) {
        lock.withLock {
            val items = webBook.exploreById(categoryId, page, filter)
                .map { it.copy(sourceId = id) }
            PagedResult(items, page, items.isNotEmpty())
        }
    }

    override suspend fun filters(): List<Filter> = withContext(Dispatchers.IO) {
        lock.withLock {
            webBook.exploreKinds()
                .filter {
                    it.type.equals(LegadoExploreKind.TYPE_TEXT, true) ||
                        it.type.equals(LegadoExploreKind.TYPE_SELECT, true) ||
                        it.type.equals(LegadoExploreKind.TYPE_TOGGLE, true)
                }
                .map { kind ->
                    val values = if (kind.chars.isEmpty()) {
                        listOfNotNull(
                            kind.default?.takeIf { it.isNotBlank() }?.let { FilterValue(it, it) },
                        )
                    } else {
                        kind.chars.map { raw -> FilterValue(value = raw, name = raw) }
                    }
                    Filter(key = kind.title, name = kind.title, values = values)
                }
        }
    }

    override suspend fun search(query: String, page: Int): PagedResult<MediaItem> =
        withContext(Dispatchers.IO) {
            lock.withLock {
                val (items, hasMore) = webBook.search(query, page)
                PagedResult(
                    items = items.map { it.copy(sourceId = id) },
                    page = page,
                    hasMore = hasMore,
                )
            }
        }

    override suspend fun detail(itemId: String): MediaDetail? = withContext(Dispatchers.IO) {
        lock.withLock {
            val book = webBook.detail(itemId) ?: return@withLock null
            val title = book.name.ifBlank { book.bookUrl }
            if (title.isBlank()) return@withLock null
            val item = MediaItem(
                id = book.bookUrl,
                title = title,
                cover = book.coverUrl?.takeIf { it.isNotBlank() },
                subtitle = book.author.takeIf { it.isNotBlank() },
                description = book.intro.takeIf { it.isNotBlank() },
                tags = splitTags(book.kind),
                sourceId = id,
            )
            MediaDetail(
                item = item,
                metadata = buildMap {
                    if (book.author.isNotBlank()) put("作者", book.author)
                    if (book.kind.isNotBlank()) put("类型", book.kind)
                    if (book.latestChapterTitle.isNotBlank()) put("最新章节", book.latestChapterTitle)
                    if (book.wordCount.isNotBlank()) put("字数", book.wordCount)
                    if (config.bookSourceName.isNotBlank()) put("书源", config.bookSourceName)
                },
            )
        }
    }

    override suspend fun chapters(itemId: String): List<Chapter> = withContext(Dispatchers.IO) {
        lock.withLock {
            val list = webBook.chapters(itemId)
            var currentGroup: String? = null
            list.mapNotNull { chapter ->
                if (chapter.isVolume) {
                    currentGroup = chapter.title
                    return@mapNotNull null
                }
                Chapter(
                    id = chapter.url,
                    title = chapter.title,
                    order = chapter.index,
                    group = currentGroup,
                    extra = buildMap {
                        if (chapter.tag.isNotBlank()) put("tag", chapter.tag)
                        if (chapter.isVip) put("vip", "true")
                        if (chapter.isPay) put("pay", "true")
                    },
                )
            }
        }
    }

    override suspend fun content(itemId: String, chapterId: String): ContentPayload =
        withContext(Dispatchers.IO) {
            lock.withLock {
                val result = webBook.content(itemId, chapterId)
                if (result.content.isBlank()) {
                    ContentPayload.Empty
                } else {
                    // Legado 正文经 HtmlFormatter 去标签后只保留文本换行与 <img>，
                    // 直接当 HTML 渲染会把换行折叠，需要显式转成 <br>。
                    val content = if (CONTENT_BLOCK_TAG.containsMatchIn(result.content)) {
                        result.content
                    } else {
                        result.content.replace(CONTENT_LINE_BREAK, "<br>")
                    }
                    ContentPayload.Text(content = content, isHtml = true)
                }
            }
        }

    override fun close() {
        // OkHttp 客户端由运行时持有，连接池会自动回收
    }

    private fun splitTags(kind: String): List<String> =
        kind.split(',', '，', '/', ' ').map { it.trim() }.filter { it.isNotEmpty() }

    private fun stableId(value: String): String =
        value.lowercase(Locale.ROOT).hashCode().toUInt().toString(16)
}

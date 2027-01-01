package com.sasa.box.plugin.comic.venera

import com.sasa.box.kernel.extension.StandardExtensions
import com.sasa.box.kernel.model.Capability
import com.sasa.box.kernel.model.Chapter
import com.sasa.box.kernel.model.ContentPayload
import com.sasa.box.kernel.model.ContentType
import com.sasa.box.kernel.model.ImagePage
import com.sasa.box.kernel.model.MediaDetail
import com.sasa.box.kernel.model.MediaItem
import com.sasa.box.kernel.model.PagedResult
import com.sasa.box.kernel.plugin.PluginContext
import com.sasa.box.kernel.source.ContentSource
import com.sasa.box.kernel.source.SourceAccountState
import com.sasa.box.kernel.source.SourceField
import com.sasa.box.kernel.source.SourceMeta
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * 把 Venera ComicSource 适配成内核的 [ContentSource]。
 */
class VeneraSourceAdapter(
    private val engine: VeneraJsEngine,
    private val sourceMeta: VeneraSourceMeta,
    private val hostId: String = "host.comic",
    private val pluginContext: PluginContext? = null,
) : ContentSource {

    override val id: String = "venera:${sourceMeta.key}"
    override val name: String = sourceMeta.name
    override val contentType: ContentType = ContentType.COMIC

    override val capabilities: Set<Capability> = buildSet {
        add(Capability.DETAIL)
        add(Capability.CHAPTERS)
        add(Capability.CONTENT)
        if (sourceMeta.explore.isNotEmpty()) {
            add(Capability.HOME)
            add(Capability.CATEGORY)
        }
        if (sourceMeta.hasSearch) add(Capability.SEARCH)
        if (sourceMeta.account != null) add(Capability.LOGIN)
    }

    override val meta: SourceMeta = SourceMeta(
        author = "Venera",
        version = sourceMeta.version,
        iconUrl = null,
        lang = null,
        group = "Venera",
        engine = "venera",
        extra = buildMap {
            put("sourceKey", sourceMeta.key)
            if (sourceMeta.url.isNotBlank()) put("sourceUrl", sourceMeta.url)
            if (sourceMeta.account != null) put("hasAccount", "true")
        },
    )

    @Volatile
    private var cachedDetailId: String? = null

    @Volatile
    private var cachedDetail: VeneraDetail? = null

    override suspend fun home(): List<MediaItem> = withContext(Dispatchers.IO) {
        if (sourceMeta.explore.isEmpty()) return@withContext emptyList()
        logged("发现") { engine.loadExplore(0, 1) }
            .comics
            .map { it.toMediaItem() }
    }

    override suspend fun category(
        categoryId: String,
        page: Int,
        filter: Map<String, String>,
    ): PagedResult<MediaItem> = withContext(Dispatchers.IO) {
        val index = when {
            categoryId.startsWith("explore:") -> categoryId.removePrefix("explore:").toIntOrNull()
            categoryId.startsWith("explore") && categoryId.length > "explore".length ->
                categoryId.removePrefix("explore").toIntOrNull()
            else -> null
        } ?: return@withContext PagedResult(emptyList(), page, false)
        if (index !in sourceMeta.explore.indices) {
            return@withContext PagedResult(emptyList(), page, false)
        }
        val result = logged("分类") { engine.loadExplore(index, page) }
        PagedResult(
            items = result.comics.map { it.toMediaItem() },
            page = page,
            hasMore = pageHasMore(result.maxPage, page),
        )
    }

    override suspend fun search(query: String, page: Int): PagedResult<MediaItem> =
        withContext(Dispatchers.IO) {
            val result = logged("搜索") { engine.search(query, page) }
            PagedResult(
                items = result.comics.map { it.toMediaItem() },
                page = page,
                hasMore = pageHasMore(result.maxPage, page),
            )
        }

    override suspend fun detail(itemId: String): MediaDetail? = withContext(Dispatchers.IO) {
        val detail = logged("详情") { engine.loadDetail(itemId) }
        cachedDetailId = itemId
        cachedDetail = detail
        MediaDetail(
            item = detail.comic.toMediaItem(),
            chapters = toChapters(detail),
            chaptersReversed = false,
            metadata = buildMap {
                detail.tagMap.forEach { (namespace, values) ->
                    if (namespace.isNotBlank() && values.isNotEmpty()) {
                        put(namespace, values.joinToString(" / "))
                    }
                }
            },
        )
    }

    override suspend fun chapters(itemId: String): List<Chapter> = withContext(Dispatchers.IO) {
        val detail = cachedDetail.takeIf { cachedDetailId == itemId }
            ?: logged("章节") { engine.loadDetail(itemId) }
        cachedDetailId = itemId
        cachedDetail = detail
        toChapters(detail)
    }

    /**
     * Venera 允许单章/画廊型源不返回 chapters（仅提供 loadEp + maxPage/thumbnails，
     * 如 ehentai、hitomi、nhentai 等）。这类源由 Venera 阅读器直接以 epId=null 调用 loadEp；
     * 这里合成一个入口章节，保证 UI 能进入阅读。
     */
    private fun toChapters(detail: VeneraDetail): List<Chapter> {
        if (detail.chapters.isNotEmpty()) {
            return detail.chapters.mapIndexed { index, chapter ->
                Chapter(
                    id = chapter.id,
                    title = chapter.title,
                    order = index,
                    group = chapter.group,
                )
            }
        }
        return listOf(
            Chapter(
                id = SINGLE_CHAPTER_ID,
                title = "阅读全部",
                order = 0,
                group = null,
            ),
        )
    }

    override suspend fun content(itemId: String, chapterId: String): ContentPayload =
        withContext(Dispatchers.IO) {
            // 单章源：loadEp 要收到 null（与 Venera 一致），图片回调里的 eid 用 "0"
            val pageEpId: String? = chapterId.takeUnless { it == SINGLE_CHAPTER_ID }
            val imageEpId = pageEpId ?: "0"
            val pages = logged("章节图片") { engine.loadPages(itemId, pageEpId) }
            if (pages.urls.isEmpty() && pages.keys.isEmpty()) {
                return@withContext ContentPayload.Images(emptyList())
            }
            if (!pages.hasImageLoader) {
                val filtered = filterImages(pages.urls)
                val headersList = filtered.map { url -> imageHeadersFor(url, emptyMap()) }
                ContentPayload.Images(
                    urls = filtered,
                    headers = emptyMap(),
                    needProxy = false,
                    imageHeaders = headersList,
                )
            } else {
                val keys = if (pages.keys.size == pages.urls.size && pages.keys.any { it.isNotEmpty() }) {
                    pages.keys
                } else {
                    pages.urls
                }
                val fallbackUrls = pages.urls
                val resolvedCache = ConcurrentHashMap<String, VeneraResolvedImage>()

                fun buildPage(resolved: VeneraResolvedImage, rawKey: String): ImagePage {
                    val resolvedUrl = normalizeImageUrl(resolved.url)
                    val transform: (suspend (ByteArray) -> ByteArray?)? =
                        if (resolved.hasTransform || !resolved.modifyImage.isNullOrBlank()) {
                            { bytes ->
                                engine.applyImageTransform(
                                    imageKey = rawKey,
                                    bytes = bytes,
                                    applyOnResponse = resolved.hasTransform,
                                    modifyImageScript = resolved.modifyImage,
                                )
                            }
                        } else {
                            null
                        }
                    val fallback: (suspend () -> ImagePage?)? =
                        if (resolved.hasFallback) {
                            val retry: suspend () -> ImagePage? = {
                                val next = logged("图片重试") {
                                    engine.resolveImageFallback(itemId, imageEpId, rawKey)
                                }
                                buildPage(next, rawKey)
                            }
                            retry
                        } else {
                            null
                        }
                    return ImagePage(
                        url = resolvedUrl,
                        headers = imageHeadersFor(resolvedUrl, resolved.headers),
                        transform = transform,
                        onLoadFailed = fallback,
                    )
                }

                val resolve: suspend (Int) -> ImagePage? = { index ->
                    val rawKey = keys.getOrNull(index) ?: fallbackUrls.getOrNull(index)
                    if (rawKey.isNullOrEmpty()) {
                        null
                    } else {
                        val resolved = resolvedCache[rawKey]
                            ?: logged("图片配置") {
                                engine.resolveImage(itemId, imageEpId, rawKey)
                            }.also {
                                resolvedCache[rawKey] = it
                            }
                        buildPage(resolved, rawKey)
                    }
                }
                ContentPayload.Images(
                    urls = keys,
                    headers = emptyMap(),
                    needProxy = false,
                    resolveImage = resolve,
                )
            }
        }

    private fun normalizeImageUrl(url: String): String = when {
        url.startsWith("//") -> "https:$url"
        else -> url
    }

    private fun imageHeadersFor(url: String, base: Map<String, String>): Map<String, String> {
        val headers = LinkedHashMap<String, String>()
        base.forEach { (key, value) ->
            if (!key.equals("Accept-Encoding", ignoreCase = true)) {
                headers[key] = value
            }
        }
        if (headers.keys.none { it.equals("Cookie", ignoreCase = true) }) {
            engine.cookieHeader(url)?.takeIf { it.isNotBlank() }?.let { headers["Cookie"] = it }
        }
        return headers
    }

    /** 执行引擎调用：失败时记录日志并把真实错误抛给 UI，而不是伪装成「没有内容」。 */
    private inline fun <T> logged(what: String, block: () -> T): T =
        try {
            block()
        } catch (t: Throwable) {
            runCatching { pluginContext?.log(hostId, "Venera ${sourceMeta.name} $what 失败：${t.message}") }
            throw t
        }

    override suspend fun configFields(): List<SourceField> = withContext(Dispatchers.IO) {
        runCatching { engine.configFields() }.getOrDefault(emptyList())
    }

    override suspend fun saveConfigField(key: String, value: String): Boolean =
        withContext(Dispatchers.IO) {
            runCatching { engine.saveConfigField(key, value) }.getOrDefault(false)
        }

    override suspend fun accountState(): SourceAccountState? = withContext(Dispatchers.IO) {
        runCatching { engine.accountState() }.getOrNull()
    }

    override suspend fun login(username: String, password: String): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching { engine.login(username, password) }.getOrElse { Result.failure(it) }
        }

    override suspend fun loginWithCookies(values: Map<String, String>): Result<String> =
        withContext(Dispatchers.IO) {
            val fields = sourceMeta.account?.cookieFields.orEmpty()
            if (fields.isEmpty()) {
                return@withContext Result.failure(IllegalStateException("该源没有声明 Cookie 登录字段"))
            }
            val ordered = fields.map { values[it] ?: "" }
            runCatching { engine.loginWithCookies(ordered) }.getOrElse { Result.failure(it) }
        }

    override suspend fun logout(): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching { engine.logout() }.getOrElse { Result.failure(it) }
    }

    override suspend fun checkWebLogin(url: String, title: String): Boolean =
        withContext(Dispatchers.IO) {
            runCatching { engine.checkWebLogin(url, title) }.getOrDefault(false)
        }

    override suspend fun completeWebLogin(
        url: String,
        cookies: List<Pair<String, String>>,
        localStorage: Map<String, String>,
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching { engine.completeWebLogin(url, cookies, localStorage) }
            .getOrElse { Result.failure(it) }
    }

    override fun close() {
        engine.close()
    }

    private fun VeneraComic.toMediaItem(): MediaItem = MediaItem(
        id = id,
        title = title,
        cover = cover,
        subtitle = subtitle,
        description = description,
        tags = tags,
        extra = buildMap {
            maxPage?.let { put("maxPage", it.toString()) }
        },
        sourceId = this@VeneraSourceAdapter.id,
        coverHeaders = coverHeaders,
    )

    private fun pageHasMore(maxPage: Any?, page: Int): Boolean = when (maxPage) {
        is Number -> page < maxPage.toInt()
        is String -> {
            val parsed = maxPage.toIntOrNull()
            parsed != null && page < parsed
        }
        else -> false
    }

    private suspend fun filterImages(urls: List<String>): List<String> {
        val context = pluginContext ?: return urls
        val filters = context.extensionsOf(
            hostId,
            StandardExtensions.CONTENT_FILTER.id,
            StandardExtensions.ContentFilter::class.java,
        )
        if (filters.isEmpty()) return urls
        var result = urls
        filters.forEach { filter ->
            result = try {
                filter.filterImages(result)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                context.log(hostId, "内容过滤 ${filter.displayName} 失败：${t.message}")
                result
            }
        }
        return result
    }

    private companion object {
        const val SINGLE_CHAPTER_ID = "__dockbox_single_chapter__"
    }
}

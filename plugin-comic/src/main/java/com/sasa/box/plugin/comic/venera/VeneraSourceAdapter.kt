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
        runCatching { engine.loadExplore(0, 1) }
            .getOrNull()
            ?.comics
            ?.map { it.toMediaItem() }
            .orEmpty()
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
        runCatching {
            val result = engine.loadExplore(index, page)
            PagedResult(
                items = result.comics.map { it.toMediaItem() },
                page = page,
                hasMore = pageHasMore(result.maxPage, page),
            )
        }.getOrDefault(PagedResult(emptyList(), page, false))
    }

    override suspend fun search(query: String, page: Int): PagedResult<MediaItem> =
        withContext(Dispatchers.IO) {
            runCatching {
                val result = engine.search(query, page)
                PagedResult(
                    items = result.comics.map { it.toMediaItem() },
                    page = page,
                    hasMore = pageHasMore(result.maxPage, page),
                )
            }.getOrDefault(PagedResult(emptyList(), page, false))
        }

    override suspend fun detail(itemId: String): MediaDetail? = withContext(Dispatchers.IO) {
        runCatching {
            val detail = engine.loadDetail(itemId)
            cachedDetailId = itemId
            cachedDetail = detail
            MediaDetail(
                item = detail.comic.toMediaItem(),
                chapters = detail.chapters.mapIndexed { index, chapter ->
                    Chapter(
                        id = chapter.id,
                        title = chapter.title,
                        order = index,
                        group = chapter.group,
                    )
                },
                chaptersReversed = false,
                metadata = buildMap {
                    detail.tagMap.forEach { (namespace, values) ->
                        if (namespace.isNotBlank() && values.isNotEmpty()) {
                            put(namespace, values.joinToString(" / "))
                        }
                    }
                },
            )
        }.getOrNull()
    }

    override suspend fun chapters(itemId: String): List<Chapter> = withContext(Dispatchers.IO) {
        runCatching {
            val detail = cachedDetail.takeIf { cachedDetailId == itemId } ?: engine.loadDetail(itemId)
            cachedDetailId = itemId
            cachedDetail = detail
            detail.chapters.mapIndexed { index, chapter ->
                Chapter(
                    id = chapter.id,
                    title = chapter.title,
                    order = index,
                    group = chapter.group,
                )
            }
        }.getOrDefault(emptyList())
    }

    override suspend fun content(itemId: String, chapterId: String): ContentPayload =
        withContext(Dispatchers.IO) {
            runCatching {
                val pages = engine.loadPages(itemId, chapterId)
                if (pages.urls.isEmpty() && pages.keys.isEmpty()) {
                    return@runCatching ContentPayload.Images(emptyList())
                }
                if (!pages.hasImageLoader) {
                    ContentPayload.Images(
                        urls = filterImages(pages.urls),
                        headers = emptyMap(),
                        needProxy = false,
                    )
                } else {
                    val keys = if (pages.keys.size == pages.urls.size && pages.keys.any { it.isNotEmpty() }) {
                        pages.keys
                    } else {
                        pages.urls
                    }
                    val fallbackUrls = pages.urls
                    val resolvedCache = ConcurrentHashMap<String, VeneraResolvedImage>()
                    val resolve: suspend (Int) -> ImagePage? = { index ->
                        val rawKey = keys.getOrNull(index) ?: fallbackUrls.getOrNull(index)
                        if (rawKey.isNullOrEmpty()) {
                            null
                        } else {
                            val resolved = resolvedCache[rawKey]
                                ?: engine.resolveImage(itemId, chapterId, rawKey).also {
                                    resolvedCache[rawKey] = it
                                }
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
                            ImagePage(
                                url = resolved.url,
                                headers = resolved.headers,
                                transform = transform,
                            )
                        }
                    }
                    ContentPayload.Images(
                        urls = keys,
                        headers = emptyMap(),
                        needProxy = false,
                        resolveImage = resolve,
                    )
                }
            }.getOrElse { ContentPayload.Images(emptyList()) }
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
            result = runCatching { filter.filterImages(result) }
                .onFailure { context.log(hostId, "内容过滤 ${filter.displayName} 失败：${it.message}") }
                .getOrDefault(result)
        }
        return result
    }
}

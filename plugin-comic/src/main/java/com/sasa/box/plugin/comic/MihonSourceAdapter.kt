package com.sasa.box.plugin.comic

import com.sasa.box.kernel.extension.StandardExtensions
import com.sasa.box.kernel.model.Capability
import com.sasa.box.kernel.model.Chapter
import com.sasa.box.kernel.model.ContentPayload
import com.sasa.box.kernel.model.ContentType
import com.sasa.box.kernel.model.MediaDetail
import com.sasa.box.kernel.model.MediaItem
import com.sasa.box.kernel.model.PagedResult
import com.sasa.box.kernel.plugin.PluginContext
import com.sasa.box.kernel.source.ContentSource
import com.sasa.box.kernel.source.SourceMeta
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource
import okhttp3.Request

/**
 * 把 Mihon 的 [Source] 适配成内核的 [ContentSource]。
 *
 * 这是「零格式转换」的核心实现：
 * Mihon 源 APK 原封不动被 DexClassLoader 加载，
 * 我们只是在外面包一层，把 SManga / SChapter / Page
 * 翻译成内核的 MediaItem / Chapter / ContentPayload。
 *
 * 注意两者语义差异：
 * - Mihon 的 SManga.url 是**相对路径**，需要拼 baseUrl
 * - Mihon 的章节 url 同理
 * - Mihon 的 Page 只给 url，请求头要从 getImageRequest 拿
 */
class MihonSourceAdapter(
    private val source: Source,
    /** 该源所属的漫画模块 id，用于扩展点查询 */
    private val hostId: String = "host.comic",
    /** 用于查询 host.comic/content.filter 上的子插件；为 null 时跳过过滤 */
    private val pluginContext: PluginContext? = null,
) : ContentSource {

    override val id: String = "mihon:${source.id}"
    override val name: String = source.name
    override val contentType: ContentType = ContentType.COMIC

    override val capabilities: Set<Capability> = buildSet {
        add(Capability.HOME)
        add(Capability.SEARCH)
        add(Capability.DETAIL)
        add(Capability.CHAPTERS)
        add(Capability.CONTENT)
        if (source.supportsLatest) add(Capability.CATEGORY)
    }

    override val meta: SourceMeta = SourceMeta(
        author = null,
        version = "1.0",
        iconUrl = source.iconUrl.takeIf { it.isNotBlank() },
        lang = source.lang,
        group = source.lang,
        engine = "mihon",
        extra = mapOf(
            "mihonId" to source.id.toString(),
            "supportsLatest" to source.supportsLatest.toString(),
        ),
    )

    // ────────────────────────────────────────────────
    // 内核接口
    // ────────────────────────────────────────────────

    override suspend fun home(): List<MediaItem> = runCatching {
        val page = source.getPopularManga(1)
        page.mangas.map { it.toMediaItem() }
    }.getOrDefault(emptyList())

    override suspend fun category(
        categoryId: String,
        page: Int,
        filter: Map<String, String>,
    ): PagedResult<MediaItem> = runCatching {
        // categoryId 用 "popular" / "latest" 区分
        val result = when (categoryId) {
            "latest" -> source.getLatestUpdates(page)
            else -> source.getPopularManga(page)
        }
        PagedResult(
            items = result.mangas.map { it.toMediaItem() },
            page = page,
            hasMore = result.hasNextPage,
        )
    }.getOrDefault(PagedResult(emptyList(), page, false))

    override suspend fun search(query: String, page: Int): PagedResult<MediaItem> = runCatching {
        val result = source.getSearchManga(page, query, FilterList())
        PagedResult(
            items = result.mangas.map { it.toMediaItem() },
            page = page,
            hasMore = result.hasNextPage,
        )
    }.getOrDefault(PagedResult(emptyList(), page, false))

    override suspend fun detail(itemId: String): MediaDetail? = runCatching {
        val stub = SManga.create().apply {
            url = itemId
            title = itemId
        }
        val manga = source.getMangaUpdate(stub, emptyList(), true, false).manga()

        MediaDetail(
            item = manga.toMediaItem(),
            chapters = emptyList(), // 章节单独拉，见 chapters()
            chaptersReversed = false,
            metadata = buildMap {
                manga.author?.takeIf { it.isNotBlank() }?.let { put("作者", it) }
                manga.artist?.takeIf { it.isNotBlank() }?.let { put("画师", it) }
                val genreText = manga.genre ?: manga.genres.joinToString(", ")
                genreText.takeIf { it.isNotBlank() }?.let { put("类型", it) }
                manga.status.takeIf { it != SManga.UNKNOWN }?.let {
                    put("状态", statusText(it))
                }
            },
        )
    }.getOrNull()

    override suspend fun chapters(itemId: String): List<Chapter> = runCatching {
        val stub = SManga.create().apply {
            url = itemId
            title = itemId
        }
        source.getMangaUpdate(stub, emptyList(), false, true).chapters()
            .mapIndexed { index, ch ->
                Chapter(
                    // 章节 id 直接用 Mihon 的 url，content() 时还原
                    id = ch.url,
                    title = ch.name,
                    order = index,
                    group = ch.scanlator,
                    extra = buildMap {
                        put("chapterNumber", ch.chapter_number.toString())
                        put("dateUpload", ch.date_upload.toString())
                        ch.scanlator?.let { put("scanlator", it) }
                    },
                )
            }
    }.getOrDefault(emptyList())

    override suspend fun content(itemId: String, chapterId: String): ContentPayload =
        runCatching {
            val stub = SChapter.create().apply {
                url = chapterId
                name = chapterId
            }
            val pages = source.getPageList(stub)
            if (pages.isEmpty()) return@runCatching ContentPayload.Images(emptyList())

            val imageUrls = pages.map { page ->
                page.imageUrl?.takeIf { it.isNotBlank() }
                    ?: runCatching { (source as? HttpSource)?.getImageUrl(page) }.getOrNull()
                        ?.takeIf { it.isNotBlank() }
                    ?: page.url
            }

            // 请求头：优先旧接口，其次反射调用 HttpSource.imageRequest(page)，用于防盗链
            val headers = runCatching {
                val request = source.getImageRequest(stub)
                    ?: pages.firstOrNull()?.let { resolveImageRequest(it) }
                request?.let { req ->
                    req.headers.names().associateWith { req.header(it) ?: "" }
                }
            }.getOrNull() ?: emptyMap()

            ContentPayload.Images(
                urls = filterImages(imageUrls),
                headers = headers,
                needProxy = headers.isNotEmpty(),
            )
        }.getOrElse { ContentPayload.Images(emptyList()) }

    private fun resolveImageRequest(page: Page): Request? = runCatching {
        val method = HttpSource::class.java.getDeclaredMethod("imageRequest", Page::class.java)
        method.isAccessible = true
        method.invoke(source, page) as? Request
    }.getOrNull()

    /**
     * 依次执行 host.comic/content.filter 上已绑定的子插件。
     * 单个插件失败只记录日志并保留当前结果，不影响取图主链路。
     */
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
        context.log(hostId, "内容过滤完成：${urls.size} -> ${result.size} 张图片")
        return result
    }

    override fun close() {
        // Mihon Source 没有 close 方法，网络资源由共享 client 管理
    }

    // ────────────────────────────────────────────────
    // 模型转换
    // ────────────────────────────────────────────────

    private fun SManga.toMediaItem(): MediaItem = MediaItem(
        id = url,
        title = title,
        cover = thumbnail_url?.takeIf { it.isNotBlank() },
        subtitle = author?.takeIf { it.isNotBlank() },
        description = description?.takeIf { it.isNotBlank() },
        tags = genres.ifEmpty {
            genre?.split(',', '，', '/')
                ?.map { it.trim() }
                ?.filter { it.isNotBlank() }
                ?: emptyList()
        },
        extra = mapOf("status" to status.toString()),
        sourceId = id,
    )

    private fun statusText(status: Int): String = when (status) {
        SManga.ONGOING -> "连载中"
        SManga.COMPLETED -> "已完结"
        SManga.LICENSED -> "已授权"
        SManga.PUBLISHING_FINISHED -> "出版完结"
        SManga.CANCELLED -> "已取消"
        SManga.ON_HIATUS -> "休刊中"
        SManga.DROPPED -> "已弃坑"
        SManga.UPCOMING -> "即将连载"
        else -> "未知"
    }
}
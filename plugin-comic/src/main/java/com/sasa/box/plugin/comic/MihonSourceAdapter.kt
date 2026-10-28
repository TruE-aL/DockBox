package com.sasa.box.plugin.comic

import com.sasa.box.kernel.model.Capability
import com.sasa.box.kernel.model.Chapter
import com.sasa.box.kernel.model.ContentPayload
import com.sasa.box.kernel.model.ContentType
import com.sasa.box.kernel.model.MediaDetail
import com.sasa.box.kernel.model.MediaItem
import com.sasa.box.kernel.model.PagedResult
import com.sasa.box.kernel.source.ContentSource
import com.sasa.box.kernel.source.SourceMeta
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga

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
        val manga = source.getMangaDetails(stub)

        MediaDetail(
            item = manga.toMediaItem(),
            chapters = emptyList(), // 章节单独拉，见 chapters()
            chaptersReversed = false,
            metadata = buildMap {
                manga.author?.takeIf { it.isNotBlank() }?.let { put("作者", it) }
                manga.artist?.takeIf { it.isNotBlank() }?.let { put("画师", it) }
                manga.genre?.takeIf { it.isNotBlank() }?.let { put("类型", it) }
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
        source.getChapterList(stub)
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

            // 请求头：从源拿，用于防盗链
            val headers = runCatching {
                source.getImageRequest(stub)?.let { req ->
                    req.headers.names().associateWith { req.header(it) ?: "" }
                }
            }.getOrNull() ?: emptyMap()

            ContentPayload.Images(
                urls = pages.map { it.imageUrl ?: it.url },
                headers = headers,
                needProxy = headers.isNotEmpty(),
            )
        }.getOrElse { ContentPayload.Images(emptyList()) }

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
        tags = genre?.split(',', '，', '/')
            ?.map { it.trim() }
            ?.filter { it.isNotBlank() }
            ?: emptyList(),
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
        else -> "未知"
    }
}
package eu.kanade.tachiyomi.source

import eu.kanade.tachiyomi.network.awaitSingle
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.model.SMangaUpdate
import kotlinx.coroutines.async
import kotlinx.coroutines.supervisorScope
import okhttp3.Request
import rx.Observable

/**
 * Mihon / Tachiyomi 源接口兼容层。
 *
 * 对齐 Mihon source-api（extensions-lib 1.6+）：
 * - 新扩展直接实现 suspend 方法（getPopularManga / getMangaUpdate / getPageList 等）
 * - 旧扩展仍可覆写 getMangaDetails / getChapterList 与 fetch* Observable 方法
 * - 签名不能改，否则第三方 APK 会 AbstractMethodError / NoSuchMethodError
 */
interface Source {

    val id: Long

    val name: String

    val lang: String
        get() = ""

    val language: String
        get() = when (lang) {
            "all" -> "mul"
            "", "other" -> "und"
            else -> lang
        }

    val iconUrl: String
        get() = ""

    val supportsLatest: Boolean
        get() = false

    fun getFilterList(): FilterList = FilterList()

    suspend fun getPopularManga(page: Int): MangasPage = MangasPage(emptyList(), false)

    suspend fun getLatestUpdates(page: Int): MangasPage = getPopularManga(page)

    suspend fun getSearchManga(page: Int, query: String, filters: FilterList): MangasPage =
        MangasPage(emptyList(), false)

    suspend fun getMangaDetails(manga: SManga): SManga = manga

    suspend fun getChapterList(manga: SManga): List<SChapter> = emptyList()

    suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val updatedManga = if (fetchDetails) getMangaDetails(manga) else manga
        val updatedChapters = if (fetchChapters) getChapterList(manga) else chapters
        return SMangaUpdate(updatedManga, updatedChapters)
    }

    suspend fun getPageList(chapter: SChapter): List<Page> = emptyList()

    /** 旧版兼容：单张图片请求头。新扩展使用 HttpSource.imageRequest。 */
    fun getImageRequest(chapter: SChapter): Request? = null

    fun fetchMangaDetails(manga: SManga): Observable<SManga> = throw UnsupportedOperationException()

    fun fetchChapterList(manga: SManga): Observable<List<SChapter>> = throw UnsupportedOperationException()

    fun fetchPageList(chapter: SChapter): Observable<List<Page>> = throw UnsupportedOperationException()

    companion object {
        fun generateId(name: String, lang: String): Long =
            (name.hashCode().toLong() shl 32) or lang.hashCode().toLong()
    }
}

interface CatalogueSource : Source {

    override val lang: String

    override val supportsLatest: Boolean
        get() = true

    override suspend fun getPopularManga(page: Int): MangasPage =
        fetchPopularManga(page).awaitSingle()

    override suspend fun getLatestUpdates(page: Int): MangasPage =
        fetchLatestUpdates(page).awaitSingle()

    override suspend fun getSearchManga(
        page: Int,
        query: String,
        filters: FilterList,
    ): MangasPage = fetchSearchManga(page, query, filters).awaitSingle()

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate = supervisorScope {
        val asyncManga = if (fetchDetails) async { fetchMangaDetails(manga).awaitSingle() } else null
        val asyncChapters = if (fetchChapters) async { fetchChapterList(manga).awaitSingle() } else null
        SMangaUpdate(asyncManga?.await() ?: manga, asyncChapters?.await() ?: chapters)
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> =
        fetchPageList(chapter).awaitSingle()

    fun fetchPopularManga(page: Int): Observable<MangasPage> = throw UnsupportedOperationException()

    fun fetchSearchManga(
        page: Int,
        query: String,
        filters: FilterList,
    ): Observable<MangasPage> = throw UnsupportedOperationException()

    fun fetchLatestUpdates(page: Int): Observable<MangasPage> = throw UnsupportedOperationException()
}

interface SourceFactory {
    fun createSources(): List<Source>
}

interface ResolvableSource : Source

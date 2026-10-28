package eu.kanade.tachiyomi.source

import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import okhttp3.Request
import okhttp3.Response

/**
 * Mihon 源接口兼容层。
 *
 * 签名严格对齐 mihon 的
 * `source-api/src/main/kotlin/eu/kanade/tachiyomi/source/Source.kt`。
 * 第三方源 APK 会 `: Source` 或 `: CatalogueSource`，
 * 所以方法名、参数类型、返回类型一个都不能改 —— 改了就是
 * `NoSuchMethodError` / `AbstractMethodError`。
 */
interface Source {

    /** 源 id。Mihon 用 (name.hashCode() shl 32) or lang.hashCode() 生成 */
    val id: Long

    val name: String

    /** 语言代码，如 "zh" / "en" / "all" */
    val lang: String

    val iconUrl: String

    suspend fun getLatestUpdates(page: Int): MangasPage

    suspend fun getSearchManga(page: Int, query: String, filters: FilterList): MangasPage

    suspend fun getPopularManga(page: Int): MangasPage

    suspend fun getMangaDetails(manga: SManga): SManga

    suspend fun getChapterList(manga: SManga): List<SChapter>

    suspend fun getPageList(chapter: SChapter): List<Page>

    fun getImageRequest(chapter: SChapter): Request? = null

    suspend fun getMangaByUrlAndName(url: String, name: String): SManga? = null

    val supportsLatest: Boolean get() = false

    val requiresLogin: Boolean get() = false

    companion object {
        fun generateId(name: String, lang: String): Long =
            (name.hashCode().toLong() shl 32) or lang.hashCode().toLong()
    }
}

/**
 * 可浏览分类的源。
 */
interface CatalogueSource : Source {

    suspend fun getHome(): List<Any> = emptyList()

    suspend fun getMangaList(
        page: Int,
        category: Any,
        filters: FilterList,
    ): MangasPage = MangasPage(emptyList(), false)

    fun getFilterList(): FilterList = FilterList()

    val supportsFilter: Boolean get() = true
}

/**
 * 在线源基类。绝大多数 Mihon 源都 `: HttpSource()`。
 *
 * 真实 Mihon 的 HttpSource 有几十个方法。这里只保留第三方源
 * 实际会覆写的那几个，其余用 `open` 提供默认实现。
 *
 * 关键点：`popularMangaRequest` 等返回 **okhttp3.Request**，
 * `*Parse` 接收 **okhttp3.Response**。这两个类型必须是真实的 OkHttp 类，
 * 因为第三方源里写的就是这两个类型。
 */
abstract class HttpSource : CatalogueSource {

    /** 源站点根地址 */
    abstract val baseUrl: String

    /** 该源要求的请求头 */
    open val headers: okhttp3.Headers get() = okhttp3.Headers.Builder().build()

    override val supportsLatest: Boolean get() = true

    /** 网络客户端。第三方源通过它发请求 */
    protected open val client: okhttp3.OkHttpClient
        get() = NetworkHelper.client

    // ────────────────────────────────────────────────
    // 列表
    // ────────────────────────────────────────────────

    protected abstract fun popularMangaRequest(page: Int): Request

    protected abstract fun popularMangaParse(response: Response): MangasPage

    protected open fun latestUpdatesRequest(page: Int): Request = popularMangaRequest(page)

    protected open fun latestUpdatesParse(response: Response): MangasPage =
        popularMangaParse(response)

    protected abstract fun searchMangaRequest(page: Int, query: String, filters: FilterList): Request

    protected abstract fun searchMangaParse(response: Response): MangasPage

    // ────────────────────────────────────────────────
    // 详情与章节
    // ────────────────────────────────────────────────

    protected abstract fun mangaDetailsRequest(manga: SManga): Request

    protected abstract fun mangaDetailsParse(response: Response): SManga

    protected abstract fun chapterListRequest(manga: SManga): Request

    protected abstract fun chapterListParse(response: Response): List<SChapter>

    // ────────────────────────────────────────────────
    // 图片
    // ────────────────────────────────────────────────

    protected abstract fun pageListRequest(chapter: SChapter): Request

    protected abstract fun pageListParse(response: Response): List<Page>

    protected open fun imageUrlRequest(page: Page): Request =
        Request.Builder().url(page.url).build()

    protected open fun imageUrlParse(response: Response): String = ""

    // ────────────────────────────────────────────────
    // 以下为 Source 接口的默认实现，转发到 *Request / *Parse
    // ────────────────────────────────────────────────

    override suspend fun getPopularManga(page: Int): MangasPage =
        popularMangaParse(execute(popularMangaRequest(page)))

    override suspend fun getLatestUpdates(page: Int): MangasPage =
        latestUpdatesParse(execute(latestUpdatesRequest(page)))

    override suspend fun getSearchManga(
        page: Int,
        query: String,
        filters: FilterList,
    ): MangasPage = searchMangaParse(execute(searchMangaRequest(page, query, filters)))

    override suspend fun getMangaDetails(manga: SManga): SManga =
        mangaDetailsParse(execute(mangaDetailsRequest(manga)))

    override suspend fun getChapterList(manga: SManga): List<SChapter> =
        chapterListParse(execute(chapterListRequest(manga)))

    override suspend fun getPageList(chapter: SChapter): List<Page> =
        pageListParse(execute(pageListRequest(chapter)))

    /**
     * 执行请求。第三方源可能自己覆写，所以声明为 open。
     */
    protected open fun execute(request: Request): Response =
        client.newCall(request).execute()
}
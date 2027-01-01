package eu.kanade.tachiyomi.source.online

import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.source.CatalogueSource
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import okhttp3.Request
import okhttp3.Response

/**
 * 在线源基类。绝大多数 Mihon 源都 `: HttpSource()`。
 *
 * 包名必须是 `eu.kanade.tachiyomi.source.online.HttpSource`：
 * 真实 Mihon / Keiyoushi 源 APK 的 `import` 与父类描述符都是这个包名。
 * 早期兼容层误放在 `eu.kanade.tachiyomi.source.HttpSource`，
 * 会导致真实源 APK 加载时 NoClassDefFoundError。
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

    /** 新版 Mihon 源可能通过 `network.client` 取网络客户端 */
    val network: NetworkHelper get() = NetworkHelper

    /** 构造请求头 */
    open fun headersBuilder(): okhttp3.Headers.Builder = headers.newBuilder()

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

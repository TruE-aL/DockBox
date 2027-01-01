package com.sasa.box.plugin.comic

import com.sasa.box.kernel.model.Capability
import com.sasa.box.kernel.model.ContentPayload
import com.sasa.box.kernel.plugin.PluginContext
import com.sasa.box.kernel.plugin.PluginHttp
import com.sasa.box.kernel.plugin.PluginManifest
import com.sasa.box.kernel.source.SourceFactory
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.lang.reflect.Modifier
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLEncoder
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Mihon 兼容层与适配器的本地验证。
 *
 * 用本地 HttpServer 驱动一个按旧版 `HttpSource` 协议实现的本地源，
 * 覆盖 首页 / 搜索 / 详情 / 章节 / 取图请求头 的完整适配链路；
 * 同时用反射锁定二进制兼容红线（包名、参数类型、接口化模型）。
 *
 * 兼容层已升级为 Mihon source-api 的接口化模型（SManga / SChapter 为接口 +
 * Impl，Filter 嵌套类，SourceFactory 入口），以支持 extensionLib 1.6+ 扩展。
 */
class MihonSourceValidationTest {

    private lateinit var serverSocket: ServerSocket
    private lateinit var acceptThread: Thread
    private lateinit var baseUrl: String
    private val requests = CopyOnWriteArrayList<String>()

    @Before
    fun setUp() {
        serverSocket = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        baseUrl = "http://127.0.0.1:${serverSocket.localPort}"
        acceptThread = Thread {
            while (!serverSocket.isClosed) {
                val socket = runCatching { serverSocket.accept() }.getOrNull() ?: break
                runCatching { serve(socket) }
            }
        }.apply {
            isDaemon = true
            start()
        }
    }

    @After
    fun tearDown() {
        runCatching { serverSocket.close() }
        acceptThread.interrupt()
    }

    private fun serve(socket: Socket) {
        socket.use { client ->
            val reader = client.getInputStream().bufferedReader(Charsets.UTF_8)
            val requestLine = reader.readLine() ?: return
            while (true) {
                val header = reader.readLine() ?: break
                if (header.isEmpty()) break
            }
            val fullPath = requestLine.split(' ').getOrNull(1) ?: "/"
            requests += fullPath
            val path = fullPath.substringBefore('?')
            val body = when (path) {
                "/popular" -> POPULAR_HTML
                "/search" -> SEARCH_HTML
                "/manga/1" -> DETAIL_HTML
                "/manga/1/chapters" -> CHAPTERS_HTML
                "/chapter/1" -> "$baseUrl/p/1.jpg\n$baseUrl/p/2.jpg"
                "/p/1.jpg" -> "IMG-1"
                "/p/2.jpg" -> "IMG-2"
                else -> null
            }
            if (body == null) {
                respond(client, 404, "not found")
            } else {
                respond(client, 200, body)
            }
        }
    }

    private fun respond(socket: Socket, status: Int, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val head = buildString {
            append("HTTP/1.1 $status ${if (status == 200) "OK" else "Not Found"}\r\n")
            append("Content-Type: text/html; charset=utf-8\r\n")
            append("Content-Length: ${bytes.size}\r\n")
            append("Connection: close\r\n\r\n")
        }
        socket.getOutputStream().apply {
            write(head.toByteArray(Charsets.US_ASCII))
            write(bytes)
            flush()
        }
    }

    @Test
    fun `adapter runs home search detail chapters and pages end to end`() = runBlocking {
        val source = LocalMihonSource(baseUrl)
        val adapter = MihonSourceAdapter(source, pluginContext = FakePluginContext())

        assertEquals(ContentCapabilities, adapter.capabilities)

        val home = adapter.home()
        assertEquals(1, home.size)
        assertEquals("海贼王", home.single().title)
        assertEquals("尾田荣一郎", home.single().subtitle)
        assertEquals("$baseUrl/cover/1.jpg", home.single().cover)
        assertTrue(requests.any { it == "/popular?page=1" })

        val search = adapter.search("海贼", 1)
        assertEquals(1, search.items.size)
        assertEquals("搜索结果：海贼", search.items.single().title)
        assertTrue(search.hasMore)
        assertTrue(
            requests.any { it.startsWith("/search?") && it.contains("q=%E6%B5%B7%E8%B4%BC") },
        )

        val detail = adapter.detail("1")
        assertNotNull(detail)
        assertEquals("海贼王", detail!!.item.title)
        assertEquals("尾田荣一郎", detail.metadata["作者"])
        assertEquals("连载中", detail.metadata["状态"])

        val chapters = adapter.chapters("1")
        assertEquals(2, chapters.size)
        assertEquals("第一话", chapters[0].title)
        assertEquals("1", chapters[0].id)
        assertEquals("汉化组", chapters[0].group)

        val payload = adapter.content("1", "1") as ContentPayload.Images
        assertEquals(listOf("$baseUrl/p/1.jpg", "$baseUrl/p/2.jpg"), payload.urls)
        assertEquals(
            "$baseUrl/",
            payload.headers.entries.firstOrNull { it.key.equals("Referer", ignoreCase = true) }?.value,
        )
        assertTrue(payload.needProxy)

        // 图片字节必须经扩展自己的 client（HttpSource.getImage）获取，
        // 这样扩展挂在 client 上的图片拦截器（如禁漫的图片切片还原）才会生效。
        val resolved = payload.resolveImage?.invoke(0)
        assertNotNull(resolved)
        assertEquals("$baseUrl/p/1.jpg", resolved!!.url)
        val loader = resolved.loader
        assertNotNull(loader)
        assertEquals("1-GMI", String(loader!!()!!, Charsets.UTF_8))
    }

    @Test
    fun `http source lives in canonical mihon online package`() {
        assertEquals(
            "eu.kanade.tachiyomi.source.online.HttpSource",
            HttpSource::class.java.name,
        )
        assertTrue(Source::class.java.isAssignableFrom(HttpSource::class.java))
        assertTrue(ConfigurableSource::class.java.isInterface)
    }

    @Test
    fun `binary compatibility red lines hold`() {
        // SManga 与 SChapter 必须平级，不能互相继承
        assertFalse(SChapter::class.java.isAssignableFrom(SManga::class.java))
        assertFalse(SManga::class.java.isAssignableFrom(SChapter::class.java))

        // *Parse 参数必须是 okhttp3.Response
        val parseMethods = listOf(
            "popularMangaParse",
            "searchMangaParse",
            "mangaDetailsParse",
            "chapterListParse",
            "pageListParse",
        )
        parseMethods.forEach { name ->
            val method = HttpSource::class.java.getDeclaredMethod(name, Response::class.java)
            assertEquals(Response::class.java, method.parameterTypes.single())
            assertFalse(Modifier.isFinal(method.modifiers))
        }

        // *Request 返回 okhttp3.Request
        val requestMethod = HttpSource::class.java.getDeclaredMethod("popularMangaRequest", Int::class.java)
        assertEquals(Request::class.java, requestMethod.returnType)

        // 模型字段语义
        val manga = SManga.create().apply {
            url = "1"
            title = "标题"
            author = "作者"
        }
        assertEquals("1", manga.url)
        assertEquals("标题", manga.title)
        assertEquals("作者", manga.author)
        assertEquals(0, SManga.UNKNOWN)
        assertEquals(1, SManga.ONGOING)
    }

    private class LocalMihonSource(private val base: String) : HttpSource() {
        override val id: Long = Source.generateId("本地Mihon源", "zh")
        override val name: String = "本地Mihon源"
        override val lang: String = "zh"
        override val iconUrl: String = ""
        override val baseUrl: String = base

        /** 模拟扩展在 client 上挂的图片拦截器（如 Mihon 的图片解扰拦截器）。 */
        override val client: OkHttpClient by lazy {
            network.client.newBuilder()
                .addInterceptor { chain ->
                    val request = chain.request()
                    val response = chain.proceed(request)
                    if (request.url.encodedPath.startsWith("/p/")) {
                        val original = response.body.bytes()
                        response.newBuilder()
                            .body(original.reversedArray().toResponseBody("image/jpeg".toMediaType()))
                            .build()
                    } else {
                        response
                    }
                }
                .build()
        }

        override fun popularMangaRequest(page: Int): Request =
            Request.Builder().url("$baseUrl/popular?page=$page").build()

        override fun popularMangaParse(response: Response): MangasPage {
            val body = response.body.string()
            return MangasPage(parseMangaList(body), body.contains("MORE"))
        }

        override fun searchMangaRequest(page: Int, query: String, filters: FilterList): Request {
            val encoded = URLEncoder.encode(query, "UTF-8")
            return Request.Builder().url("$baseUrl/search?q=$encoded&page=$page").build()
        }

        override fun searchMangaParse(response: Response): MangasPage {
            val body = response.body.string()
            return MangasPage(parseMangaList(body), body.contains("MORE"))
        }

        override fun mangaDetailsRequest(manga: SManga): Request =
            Request.Builder().url("$baseUrl/manga/${manga.url}").build()

        override fun mangaDetailsParse(response: Response): SManga {
            val body = response.body.string()
            return SManga.create().apply {
                url = "1"
                title = tagText(body, "h1", "title") ?: ""
                author = tagText(body, "span", "author")
                artist = tagText(body, "span", "artist")
                genre = tagText(body, "span", "genre")
                description = tagText(body, "div", "desc")
                thumbnail_url = "/cover/1.jpg"
                status = SManga.ONGOING
            }
        }

        override fun chapterListRequest(manga: SManga): Request =
            Request.Builder().url("$baseUrl/manga/${manga.url}/chapters").build()

        override fun chapterListParse(response: Response): List<SChapter> =
            response.body.string().lineSequence()
                .map(String::trim)
                .filter(String::isNotBlank)
                .map { line ->
                    val parts = line.split('|')
                    SChapter.create().apply {
                        url = parts[0]
                        name = parts[1]
                        scanlator = parts[2]
                        chapter_number = parts[1].hashCode().toFloat()
                    }
                }
                .toList()

        override fun pageListRequest(chapter: SChapter): Request =
            Request.Builder().url("$baseUrl/chapter/${chapter.url}").build()

        override fun pageListParse(response: Response): List<Page> =
            response.body.string().lineSequence()
                .map(String::trim)
                .filter(String::isNotBlank)
                .mapIndexed { index, url -> Page(index = index, url = url) }
                .toList()

        override fun getImageRequest(chapter: SChapter): Request =
            Request.Builder()
                .url("$baseUrl/chapter/${chapter.url}")
                .header("Referer", "$baseUrl/")
                .build()

        private fun parseMangaList(body: String): List<SManga> {
            val result = mutableListOf<SManga>()
            val regex = Regex("""<a class="title" href="([^"]+)">([^<]+)</a>""")
            regex.findAll(body).forEach { match ->
                result += SManga.create().apply {
                    url = match.groupValues[1]
                    title = match.groupValues[2]
                    author = tagText(body, "span", "author")
                    thumbnail_url = "$baseUrl/cover/1.jpg"
                }
            }
            return result
        }

        private fun tagText(body: String, tag: String, cls: String): String? =
            Regex("""<$tag class="$cls">([^<]*)</$tag>""")
                .find(body)
                ?.groupValues
                ?.get(1)
                ?.takeIf { it.isNotBlank() }
    }

    private class FakePluginContext : PluginContext {
        override fun pluginDataDir(pluginId: String): String = "/tmp/plugins/$pluginId"

        override fun cacheDir(): String = "/tmp/cache"

        override fun log(pluginId: String, message: String) = Unit

        override fun http(): PluginHttp = object : PluginHttp {
            override suspend fun get(url: String, headers: Map<String, String>): String? = null
            override suspend fun post(
                url: String,
                body: String,
                headers: Map<String, String>,
                contentType: String,
            ): String? = null

            override suspend fun getBytes(url: String, headers: Map<String, String>): ByteArray? = null
        }

        override fun config(key: String): String? = null

        override fun putConfig(key: String, value: String?) = Unit

        override fun registerSourceFactory(factory: SourceFactory) = Unit

        override fun <T : Any> extensionsOf(
            pluginId: String,
            pointId: String,
            cls: Class<T>,
        ): List<T> = emptyList()

        override fun childrenOf(pluginId: String): List<String> = emptyList()

        override fun parentManifestOf(pluginId: String): PluginManifest? = null

        override fun manifestOf(pluginId: String): PluginManifest? = null
    }

    companion object {
        private val ContentCapabilities = setOf(
            Capability.HOME,
            Capability.SEARCH,
            Capability.DETAIL,
            Capability.CHAPTERS,
            Capability.CONTENT,
            Capability.CATEGORY,
        )

        private const val POPULAR_HTML = """
            <html><body>
              <a class="title" href="1">海贼王</a>
              <span class="author">尾田荣一郎</span>
              MORE
            </body></html>
        """

        private const val SEARCH_HTML = """
            <html><body>
              <a class="title" href="1">搜索结果：海贼</a>
              <span class="author">尾田荣一郎</span>
              MORE
            </body></html>
        """

        private const val DETAIL_HTML = """
            <html><body>
              <h1 class="title">海贼王</h1>
              <span class="author">尾田荣一郎</span>
              <span class="artist">尾田荣一郎</span>
              <span class="genre">冒险,热血</span>
              <div class="desc">简介</div>
            </body></html>
        """

        private const val CHAPTERS_HTML = """
            1|第一话|汉化组
            2|第二话|汉化组
        """
    }
}

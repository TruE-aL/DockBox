package com.sasa.box.plugin.novel

import com.sasa.box.kernel.model.Capability
import com.sasa.box.kernel.model.ContentPayload
import com.sasa.box.kernel.plugin.PluginContext
import com.sasa.box.kernel.plugin.PluginHttp
import com.sasa.box.kernel.plugin.PluginManifest
import com.sasa.box.kernel.source.SourceFactory
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URI
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Legado 书源规则引擎的真实验证。
 *
 * 用本地 HttpServer 模拟书源站点，覆盖：
 * - JSON 文件 / 订阅 URL 两种导入方式
 * - 搜索 → 详情 → 目录 → 正文 全链路
 * - CSS / class / id / 属性 / @html 规则与相对地址解析
 * - enabled=false / 缺少 searchUrl 的源过滤
 * - `@js:` 规则由 Rhino 执行
 */
class LegadoSourceValidationTest {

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

    private fun serve(socket: java.net.Socket) {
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
            val (status, body) = when (path) {
                "/search" -> 200 to SEARCH_HTML
                "/explore" -> 200 to EXPLORE_HTML
                "/book/1" -> 200 to DETAIL_HTML.replace("{{BASE}}", baseUrl)
                "/chapter/1" -> 200 to CHAPTER_HTML
                "/sources.json" -> 200 to sourceJson(includeExplore = false)
                else -> 404 to "not found"
            }
            respond(client, status, body)
        }
    }

    private fun respond(socket: java.net.Socket, status: Int, body: String) {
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
    fun `imports realistic css rule source and runs full chain`() = runBlocking {
        val source = LegadoSourceFactory(FakePluginContext())
            .createAll(sourceJson())
            .single()

        assertEquals("本地测试源", source.name)
        assertTrue(source.capabilities.containsAll(
            listOf(
                Capability.SEARCH,
                Capability.DETAIL,
                Capability.CHAPTERS,
                Capability.CONTENT,
                Capability.HOME,
            ),
        ))

        val page = source.search("剑来", 1)
        assertEquals(1, page.items.size)
        val item = page.items.single()
        assertEquals("剑来", item.title)
        assertEquals("烽火戏诸侯", item.subtitle)
        assertEquals("$baseUrl/img/1.jpg", item.cover)
        assertEquals("$baseUrl/book/1", item.id)
        assertTrue(requests.any { it.startsWith("/search?key=") && it.contains("page=1") })

        val detail = source.detail(item.id)
        assertNotNull(detail)
        assertEquals("剑来", detail!!.item.title)
        assertEquals("烽火戏诸侯", detail.metadata["作者"])
        assertEquals("$baseUrl/img/1.jpg", detail.item.cover)

        val chapters = source.chapters(item.id)
        assertEquals(2, chapters.size)
        assertEquals("第一章", chapters[0].title)
        assertEquals("$baseUrl/chapter/1", chapters[0].id)

        val payload = source.content(item.id, chapters[0].id)
        assertTrue(payload is ContentPayload.Text)
        val text = payload as ContentPayload.Text
        assertTrue(text.isHtml)
        assertTrue(text.content.contains("正文一"))
        assertTrue(text.content.contains("第二段"))
    }

    @Test
    fun `home uses explore url and fills list with search rules`() = runBlocking {
        val source = LegadoSourceFactory(FakePluginContext())
            .createAll(sourceJson())
            .single()

        val items = source.home()
        assertEquals(1, items.size)
        assertEquals("首页推荐书", items.single().title)
        assertEquals("$baseUrl/book/1", items.single().id)
        assertTrue(requests.any { it.startsWith("/explore") })
    }

    @Test
    fun `supports remote subscription url as raw input`() = runBlocking {
        val sources = LegadoSourceFactory(FakePluginContext())
            .createAll("$baseUrl/sources.json")
        assertEquals(1, sources.size)
        assertEquals("本地测试源", sources.single().name)
    }

    @Test
    fun `filters disabled source and source without search url`() = runBlocking {
        val raw = """
            [
              {"bookSourceName":"禁用源","bookSourceUrl":"$baseUrl","enabled":false,"searchUrl":"/search?key={{key}}"},
              {"bookSourceName":"无搜索","bookSourceUrl":"$baseUrl","enabled":true,"searchUrl":""},
              {"bookSourceName":"启用源","bookSourceUrl":"$baseUrl","enabled":true,"searchUrl":"/search?key={{key}}"}
            ]
        """.trimIndent()

        val sources = LegadoSourceFactory(FakePluginContext()).createAll(raw)
        assertEquals(1, sources.size)
        assertEquals("启用源", sources.single().name)
    }

    @Test
    fun `malformed subscription returns empty instead of throwing`() = runBlocking {
        val sources = LegadoSourceFactory(FakePluginContext()).createAll("{not valid json")
        assertTrue(sources.isEmpty())
    }

    @Test
    fun `executes js rules with rhino`() = runBlocking {
        val raw = """
            {
              "bookSourceName": "JS 源",
              "bookSourceUrl": "$baseUrl",
              "enabled": true,
              "searchUrl": "/search?key={{key}}",
              "ruleSearch": {"bookList": ".book-item", "name": ".book-name@text", "bookUrl": "a.book-name@href"},
              "ruleToc": {"chapterList": "ul.chapters li", "chapterName": "a@text", "chapterUrl": "a@href"},
              "ruleContent": {"content": "@js:java.getString('//div')"}
            }
        """.trimIndent()

        val source = LegadoSourceFactory(FakePluginContext()).createAll(raw).single()
        val item = source.search("剑来", 1).items.single()
        val chapter = source.chapters(item.id).first()

        val payload = source.content(item.id, chapter.id)
        assertTrue(payload is ContentPayload.Text)
        val text = payload as ContentPayload.Text
        assertTrue(text.content.contains("正文一"))
    }

    private fun sourceJson(includeExplore: Boolean = true): String {
        val explore = if (includeExplore) """, "exploreUrl": "推荐::/explore?page=1"""" else ""
        return """
            {
              "bookSourceName": "本地测试源",
              "bookSourceUrl": "$baseUrl",
              "enabled": true,
              "searchUrl": "/search?key={{key}}&page={{page}}",
              "header": "{\"User-Agent\":\"LegadoTest\"}"$explore,
              "ruleSearch": {
                "bookList": ".book-item",
                "name": ".book-name@text",
                "author": ".author@text",
                "coverUrl": "img.cover@src",
                "intro": ".intro@text",
                "bookUrl": "a.book-name@href"
              },
              "ruleBookInfo": {
                "name": "h1.title@text",
                "author": ".author@text",
                "intro": ".intro@text",
                "coverUrl": "meta[property=og:image]@content"
              },
              "ruleToc": {
                "chapterList": "ul.chapters li",
                "chapterName": "a@text",
                "chapterUrl": "a@href"
              },
              "ruleContent": {
                "content": "#content@html"
              }
            }
        """.trimIndent()
    }

    private class FakePluginContext : PluginContext {
        private val http = object : PluginHttp {
            override suspend fun get(url: String, headers: Map<String, String>): String? =
                request(url, headers)

            override suspend fun post(
                url: String,
                body: String,
                headers: Map<String, String>,
                contentType: String,
            ): String? = request(url, headers)

            override suspend fun getBytes(
                url: String,
                headers: Map<String, String>,
            ): ByteArray? = request(url, headers)?.toByteArray(Charsets.UTF_8)

            private fun request(url: String, headers: Map<String, String>): String? = runCatching {
                val connection = URI(url).toURL().openConnection() as HttpURLConnection
                connection.requestMethod = "GET"
                connection.connectTimeout = 3000
                connection.readTimeout = 3000
                headers.forEach { (key, value) -> connection.setRequestProperty(key, value) }
                try {
                    if (connection.responseCode !in 200..299) return@runCatching null
                    connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                } finally {
                    connection.disconnect()
                }
            }.getOrNull()
        }

        override fun pluginDataDir(pluginId: String): String = "/tmp/plugins/$pluginId"

        override fun cacheDir(): String = "/tmp/cache"

        override fun log(pluginId: String, message: String) = Unit

        override fun http(): PluginHttp = http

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
        private const val SEARCH_HTML = """
            <html><body>
              <div class="book-item">
                <a class="book-name" href="/book/1">剑来</a>
                <span class="author">烽火戏诸侯</span>
                <img class="cover" src="/img/1.jpg">
                <p class="intro">简介A</p>
              </div>
            </body></html>
        """

        private const val EXPLORE_HTML = """
            <html><body>
              <div class="book-item">
                <a class="book-name" href="/book/1">首页推荐书</a>
                <span class="author">作者B</span>
              </div>
            </body></html>
        """

        private const val DETAIL_HTML = """
            <html><head>
              <meta property="og:image" content="{{BASE}}/img/1.jpg">
            </head><body>
              <h1 class="title">剑来</h1>
              <span class="author">烽火戏诸侯</span>
              <div class="intro">简介A</div>
              <ul class="chapters">
                <li><a href="/chapter/1">第一章</a></li>
                <li><a href="/chapter/2">第二章</a></li>
              </ul>
            </body></html>
        """

        private const val CHAPTER_HTML = """
            <html><body>
              <div id="content">正文一<br>第二段</div>
            </body></html>
        """
    }
}

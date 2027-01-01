package com.sasa.box.plugin.novel

import com.google.gson.Gson
import com.sasa.box.kernel.model.ContentPayload
import com.sasa.box.kernel.plugin.PluginContext
import com.sasa.box.kernel.plugin.PluginHttp
import com.sasa.box.kernel.plugin.PluginManifest
import com.sasa.box.kernel.source.SourceFactory
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.Charset
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/**
 * Legado 规则引擎兼容性测试：覆盖 URL 选项、编码、规则模式、JS 引擎、变量、
 * 发现页、详情初始化、多页目录、多页正文、子内容与全文替换。
 */
class LegadoEngineCompatibilityTest {

    private lateinit var server: TestServer
    private lateinit var baseUrl: String

    @Before
    fun setUp() {
        baseUrl = ""
    }

    @After
    fun tearDown() {
        if (::server.isInitialized) server.close()
    }

    private fun start(handler: (TestServer.Request) -> TestServer.Response) {
        server = TestServer(handler)
        baseUrl = server.baseUrl
    }

    private fun sourceJson(
        name: String = "兼容测试源",
        searchUrl: String? = null,
        exploreUrl: String? = null,
        ruleSearch: Map<String, String> = emptyMap(),
        ruleExplore: Map<String, String> = emptyMap(),
        ruleBookInfo: Map<String, String> = emptyMap(),
        ruleToc: Map<String, String> = emptyMap(),
        ruleContent: Map<String, String> = emptyMap(),
        extra: Map<String, Any?> = emptyMap(),
    ): String {
        val root = LinkedHashMap<String, Any?>()
        root["bookSourceName"] = name
        root["bookSourceUrl"] = baseUrl
        root["enabled"] = true
        searchUrl?.let { root["searchUrl"] = it }
        exploreUrl?.let { root["exploreUrl"] = it }
        if (ruleSearch.isNotEmpty()) root["ruleSearch"] = ruleSearch
        if (ruleExplore.isNotEmpty()) root["ruleExplore"] = ruleExplore
        if (ruleBookInfo.isNotEmpty()) root["ruleBookInfo"] = ruleBookInfo
        if (ruleToc.isNotEmpty()) root["ruleToc"] = ruleToc
        if (ruleContent.isNotEmpty()) root["ruleContent"] = ruleContent
        root.putAll(extra)
        return Gson().toJson(root)
    }

    private fun decodeQuery(target: String): Map<String, String> {
        val query = target.substringAfter('?', "")
        if (query.isEmpty()) return emptyMap()
        return query.split('&').associate { pair ->
            val kv = pair.split('=', limit = 2)
            kv[0] to runCatching { URLDecoder.decode(kv.getOrElse(1) { "" }, "UTF-8") }
                .getOrDefault(kv.getOrElse(1) { "" })
        }
    }

    @Test
    fun `url options post json headers bodyJs and jsonpath rules`() = runBlocking {
        start { req ->
            if (req.path == "/api/search") {
                TestServer.Response(
                    body = """MAGIC:{"list":[{"name":"书A","author":"作者A","url":"/book/1"}]}""",
                    contentType = "application/json; charset=utf-8",
                )
            } else {
                TestServer.Response(404, "not found")
            }
        }
        val searchUrl = "/api/search," + """{"method":"POST","headers":{"Content-Type":"application/json","X-Token":"abc"},"body":{"key":"{{key}}","page":"{{page}}"},"bodyJs":"result.replace('MAGIC:','')"}"""
        val raw = sourceJson(
            searchUrl = searchUrl,
            ruleSearch = mapOf(
                "bookList" to "$.list",
                "name" to "$.name",
                "author" to "$.author",
                "bookUrl" to "$.url",
            ),
        )
        val source = LegadoSourceFactory(FakePluginContext()).createAll(raw).single()
        val page = source.search("剑来", 1)
        assertEquals(1, page.items.size)
        val item = page.items.single()
        assertEquals("书A", item.title)
        assertEquals("作者A", item.subtitle)
        assertEquals("$baseUrl/book/1", item.id)

        val req = server.requests.last { it.path.startsWith("/api/search") }
        assertEquals("POST", req.method)
        assertEquals("abc", req.headers["x-token"])
        assertTrue(req.headers["content-type"]!!.contains("application/json"))
        assertTrue(req.body.contains("剑来"))
        assertTrue(req.body.contains("\"page\":\"1\""))
    }

    @Test
    fun `url form post encodes params and page range and retry`() = runBlocking {
        val retryCount = AtomicInteger(0)
        start { req ->
            when {
                req.path.startsWith("/form") -> TestServer.Response(
                    body = """<div class="book-item"><a class="book-name" href="/book/1">表单书</a></div>""",
                )

                req.path.startsWith("/retry") -> {
                    if (retryCount.incrementAndGet() == 1) {
                        TestServer.Response(500, "err")
                    } else {
                        TestServer.Response(
                            body = """<div class="book-item"><a class="book-name" href="/book/2">重试书</a></div>""",
                        )
                    }
                }

                else -> TestServer.Response(404, "not found")
            }
        }
        val rules = mapOf(
            "bookList" to ".book-item",
            "name" to ".book-name@text",
            "bookUrl" to "a.book-name@href",
        )
        val formRaw = sourceJson(
            searchUrl = "/form?p=<1,2>,{\"method\":\"POST\",\"body\":\"key={{key}}&page={{page}}\"}",
            ruleSearch = rules,
        )
        val formSource = LegadoSourceFactory(FakePluginContext()).createAll(formRaw).single()
        val formPage = formSource.search("剑来", 2)
        assertEquals("表单书", formPage.items.single().title)
        val formReq = server.requests.last { it.path.startsWith("/form") }
        assertEquals("POST", formReq.method)
        assertEquals("/form?p=2", formReq.path)
        assertEquals(
            "key=${URLEncoder.encode("剑来", "UTF-8")}&page=2",
            formReq.body,
        )
        assertTrue(formReq.headers["content-type"]!!.contains("application/x-www-form-urlencoded"))

        val retryRaw = sourceJson(
            searchUrl = "/retry,{\"retry\":1}",
            ruleSearch = rules,
        )
        val retrySource = LegadoSourceFactory(FakePluginContext()).createAll(retryRaw).single()
        val retryPage = retrySource.search("x", 1)
        assertEquals("重试书", retryPage.items.single().title)
        assertEquals(2, retryCount.get())
    }

    @Test
    fun `decodes gbk response via meta charset`() = runBlocking {
        val html = """<html><head><meta charset="gbk"></head><body>
            <div class="book-item"><a class="book-name" href="/book/1">中文书名</a></div>
            </body></html>"""
        val gbk = Charset.forName("GBK")
        start { req ->
            if (req.path.startsWith("/gbk")) {
                TestServer.Response(
                    body = "",
                    bytes = html.toByteArray(gbk),
                    contentType = "text/html",
                )
            } else {
                TestServer.Response(404, "not found")
            }
        }
        val raw = sourceJson(
            searchUrl = "/gbk",
            ruleSearch = mapOf(
                "bookList" to ".book-item",
                "name" to ".book-name@text",
                "bookUrl" to "a.book-name@href",
            ),
        )
        val source = LegadoSourceFactory(FakePluginContext()).createAll(raw).single()
        assertEquals("中文书名", source.search("x", 1).items.single().title)
    }

    @Test
    fun `rule operators put get template and replaceRegex`() = runBlocking {
        start { req ->
            when {
                req.path.startsWith("/search") -> TestServer.Response(
                    body = """
                        <div class="book-item">
                          <a class="book-name" href="/book/1">第一章 剑来</a>
                          <span class="author">作者甲</span>
                          <span class="k1">玄幻</span><span class="k2">修真</span>
                          <img class="cover" src="/img/c.jpg">
                          <p class="intro">简介</p>
                        </div>
                    """.trimIndent(),
                )

                req.path.startsWith("/book/1") -> TestServer.Response(
                    body = """
                        <h1>剑来</h1>
                        <ul class="chapters"><li><a href="/chapter/1">第一章</a></li></ul>
                    """.trimIndent(),
                )

                req.path.startsWith("/chapter/1") -> TestServer.Response(
                    body = """<div id="content">无关正文</div>""",
                )

                else -> TestServer.Response(404, "not found")
            }
        }
        val raw = sourceJson(
            searchUrl = "/search",
            ruleSearch = mapOf(
                "bookList" to ".book-item",
                "name" to """.book-name@text##^第.章\s*##@put:{"bid":".book-name@text"}""",
                "author" to "span.missing@text&&span.author@text",
                "kind" to "span.k1@text%%span.k2@text",
                "coverUrl" to "img.none@src||img.cover@src",
                "intro" to "{{1+1}}后缀",
                "bookUrl" to "a.book-name@href",
            ),
            ruleToc = mapOf(
                "chapterList" to "ul.chapters li",
                "chapterName" to "a@text",
                "chapterUrl" to "a@href",
            ),
            ruleContent = mapOf("content" to "@js:java.get('bid')"),
        )
        val source = LegadoSourceFactory(FakePluginContext()).createAll(raw).single()
        val item = source.search("剑来", 1).items.single()
        assertEquals("剑来", item.title)
        assertEquals("作者甲", item.subtitle)
        assertEquals("$baseUrl/img/c.jpg", item.cover)
        assertEquals("2后缀", item.description)
        assertTrue(item.tags.containsAll(listOf("玄幻", "修真")))

        val chapter = source.chapters(item.id).single()
        val payload = source.content(item.id, chapter.id) as ContentPayload.Text
        assertTrue(payload.content.contains("第一章 剑来"))
    }

    @Test
    fun `js lib url url template ajax base64 md5 aes and hex`() = runBlocking {
        fun md5Of(value: String): String = MessageDigest.getInstance("MD5")
            .digest(value.toByteArray())
            .joinToString("") { "%02x".format(it) }
        val md5Key = md5Of("剑来")
        val md5Content = md5Of("中文")
        start { req ->
            when {
                req.path.startsWith("/js-search") -> TestServer.Response(
                    body = """<div class="book-item"><a class="book-name" href="/book/1">abc</a><span class="author">u</span></div>""",
                )

                req.path == "/lib.js" -> TestServer.Response(
                    body = "function bang(s) { return s.toUpperCase(); }",
                    contentType = "application/javascript; charset=utf-8",
                )

                req.path.startsWith("/book/1") -> TestServer.Response(
                    body = """<ul class="chapters"><li><a href="/chapter/1">第一章</a></li></ul>""",
                )

                req.path.startsWith("/chapter/1") -> TestServer.Response(
                    body = """<div id="content"><span class="secret">5Lit5paH</span></div>""",
                )

                req.path == "/extra" -> TestServer.Response(body = "远程内容")

                else -> TestServer.Response(404, "not found")
            }
        }
        val contentJs = """
            @js:(function(){
              var dec = java.base64Decode(java.getString('.secret@text'));
              var c = java.createSymmetricCrypto('AES/ECB/PKCS5Padding','1234567890123456');
              var e = c.encryptBase64(dec);
              var d = c.decryptStr(e);
              var remote = java.ajax(source.bookSourceUrl + '/extra');
              return dec + '|' + remote + '|' + java.md5Encode(d) + '|' + java.hexEncodeToString(d) + '|' + java.encodeURI(d) + '|' + java.htmlFormat('<p>' + d + '</p>');
            })()
        """.trimIndent()
        val raw = sourceJson(
            searchUrl = "<js>'/js-search?q=' + java.md5Encode(key) + '&u=' + encodeURIComponent(bang('abc'))</js>",
            ruleSearch = mapOf(
                "bookList" to ".book-item",
                "name" to "@js:bang(java.getString('.book-name@text'))",
                "author" to "span.author@text",
                "bookUrl" to "a.book-name@href",
            ),
            ruleToc = mapOf(
                "chapterList" to "ul.chapters li",
                "chapterName" to "a@text",
                "chapterUrl" to "a@href",
            ),
            ruleContent = mapOf("content" to contentJs),
            extra = mapOf("jsLib" to """{"main":"$baseUrl/lib.js"}"""),
        )
        val source = LegadoSourceFactory(FakePluginContext()).createAll(raw).single()
        val item = source.search("剑来", 1).items.single()
        assertEquals("ABC", item.title)
        val searchReq = server.requests.first { it.path.startsWith("/js-search") }
        val query = decodeQuery(searchReq.path)
        assertEquals(md5Key, query["q"])
        assertEquals("ABC", query["u"])

        val chapter = source.chapters(item.id).single()
        val payload = source.content(item.id, chapter.id) as ContentPayload.Text
        assertTrue(payload.content.contains("中文"))
        assertTrue(payload.content.contains("远程内容"))
        assertTrue(payload.content.contains(md5Content))
        assertTrue(payload.content.contains("e4b8ade69687"))
        assertTrue(payload.content.contains("%E4%B8%AD%E6%96%87"))
    }

    @Test
    fun `explore js kinds category paging info init multipage toc and content`() = runBlocking {
        start { req ->
            when {
                req.path.startsWith("/explore") -> {
                    val query = decodeQuery(req.path)
                    val title = if (query["cat"] == "new" && query["page"] == "2") {
                        "分类第二页"
                    } else {
                        "推荐书"
                    }
                    TestServer.Response(
                        body = """<div class="book-item"><a class="book-name" href="/book/1">$title</a></div>""",
                    )
                }

                req.path.startsWith("/book/1") -> TestServer.Response(
                    body = """
                        <div class="wrap">
                          <h1>书籍一</h1>
                          <span class="au">作者X</span>
                          <a class="toc" href="/toc">目录</a>
                        </div>
                    """.trimIndent(),
                )

                req.path.startsWith("/toc2") -> TestServer.Response(
                    body = """<ul class="ch"><li><a href="/chapter/3">三章</a></li></ul>""",
                )

                req.path.startsWith("/toc") -> TestServer.Response(
                    body = """
                        <ul class="ch">
                          <li><a href="/chapter/1">初章</a></li>
                          <li><a href="/chapter/2">二章</a></li>
                        </ul>
                        <a class="next" href="/toc2">下一页</a>
                    """.trimIndent(),
                )

                req.path.startsWith("/chapter/1/2") -> TestServer.Response(
                    body = """<div id="content">正文乙</div>""",
                )

                req.path.startsWith("/chapter/1") -> TestServer.Response(
                    body = """
                        <h1>页标题</h1>
                        <div id="content">正文甲<br>坏词</div>
                        <div class="aft">后记内容</div>
                        <a class="next" href="/chapter/1/2">下一页</a>
                    """.trimIndent(),
                )

                else -> TestServer.Response(404, "not found")
            }
        }
        val raw = sourceJson(
            searchUrl = "/search?key={{key}}",
            exploreUrl = """@js:JSON.stringify([{title:'推荐',url:'/explore?page=1'},{title:'新书',url:'/explore?cat=new&page=1'}])""",
            ruleSearch = mapOf(
                "bookList" to ".book-item",
                "name" to ".book-name@text",
                "bookUrl" to "a.book-name@href",
            ),
            ruleExplore = mapOf(
                "bookList" to ".book-item",
                "name" to ".book-name@text",
                "bookUrl" to "a.book-name@href",
            ),
            ruleBookInfo = mapOf(
                "init" to ".wrap",
                "name" to "h1@text",
                "author" to ".au@text",
                "tocUrl" to "a.toc@href",
            ),
            ruleToc = mapOf(
                "chapterList" to "ul.ch li",
                "chapterName" to "a@text",
                "chapterUrl" to "a@href",
                "nextTocUrl" to "a.next@href",
                "formatJs" to "'第' + index + '章 ' + title",
            ),
            ruleContent = mapOf(
                "content" to "#content@html",
                "subContent" to ".aft@text",
                "nextContentUrl" to "a.next@href",
                "replaceRegex" to "##坏词##",
            ),
        )
        val source = LegadoSourceFactory(FakePluginContext()).createAll(raw).single()
        assertEquals("推荐书", source.home().single().title)
        val category = source.category("新书", 2, emptyMap())
        assertEquals("分类第二页", category.items.single().title)
        val categoryReq = server.requests.last { it.path.startsWith("/explore") }
        val categoryQuery = decodeQuery(categoryReq.path)
        assertEquals("new", categoryQuery["cat"])
        assertEquals("2", categoryQuery["page"])

        val detail = source.detail("$baseUrl/book/1")
        assertNotNull(detail)
        assertEquals("书籍一", detail!!.item.title)
        assertEquals("作者X", detail.metadata["作者"])

        val chapters = source.chapters("$baseUrl/book/1")
        assertEquals(listOf("第1章 初章", "第2章 二章", "第3章 三章"), chapters.map { it.title })
        assertEquals(
            listOf("$baseUrl/chapter/1", "$baseUrl/chapter/2", "$baseUrl/chapter/3"),
            chapters.map { it.id },
        )
        assertTrue(server.requests.any { it.path.startsWith("/toc2") })

        val payload = source.content("$baseUrl/book/1", "$baseUrl/chapter/1")
        assertTrue(payload is ContentPayload.Text)
        val text = (payload as ContentPayload.Text).content
        assertTrue(text.contains("正文甲"))
        assertTrue(text.contains("正文乙"))
        assertTrue(text.contains("后记内容"))
        assertFalse(text.contains("坏词"))
        assertTrue(text.indexOf("正文甲") < text.indexOf("正文乙"))
        assertTrue(text.indexOf("正文乙") < text.indexOf("后记内容"))
    }

    @Test
    fun `bookUrlPattern treats search result as detail page`() = runBlocking {
        start { req ->
            when {
                req.path.startsWith("/s") -> TestServer.Response(
                    body = """<h1 class="nm">直搜书</h1><span class="au">直搜作者</span>""",
                )

                else -> TestServer.Response(404, "not found")
            }
        }
        val raw = sourceJson(
            searchUrl = "/s?k={{key}}",
            ruleSearch = mapOf("bookList" to ".none", "name" to ".none@text"),
            ruleBookInfo = mapOf("name" to ".nm@text", "author" to ".au@text"),
            extra = mapOf("bookUrlPattern" to ".*/s.*"),
        )
        val source = LegadoSourceFactory(FakePluginContext()).createAll(raw).single()
        val item = source.search("x", 1).items.single()
        assertEquals("直搜书", item.title)
        assertEquals("直搜作者", item.subtitle)
        assertTrue(item.id.startsWith("$baseUrl/s?k="))
    }

    @Test
    fun `xpath css prefix json inner rule replaceFirst and url js expression`() = runBlocking {
        start { req ->
            when {
                req.path.startsWith("/x") -> TestServer.Response(
                    body = """<div class="book-item"><span class="t">X书</span><a class="u" href="/book/1">link</a></div>""",
                )

                req.path.startsWith("/json") -> TestServer.Response(
                    body = """{"title":"JSON书","url":"/book/1"}""",
                    contentType = "application/json; charset=utf-8",
                )

                req.path.startsWith("/book/1") -> TestServer.Response(
                    body = """<ul class="ch"><li><a href="/chapter/1">章一</a></li></ul>""",
                )

                req.path.startsWith("/chapter/1") -> TestServer.Response(
                    body = """<div id="content">甲甲甲</div>""",
                )

                else -> TestServer.Response(404, "not found")
            }
        }
        val jsonRaw = sourceJson(
            searchUrl = "/json",
            ruleSearch = mapOf(
                "bookList" to "$",
                "name" to "@Json:{$.title}",
                "bookUrl" to "$.url",
            ),
        )
        val jsonSource = LegadoSourceFactory(FakePluginContext()).createAll(jsonRaw).single()
        assertEquals("JSON书", jsonSource.search("x", 1).items.single().title)

        val xRaw = sourceJson(
            searchUrl = "/x?n={{page*2}}",
            ruleSearch = mapOf(
                "bookList" to "@CSS:div.book-item",
                "name" to "@XPath://span[@class='t']/text()",
                "bookUrl" to "a.u@href",
            ),
            ruleToc = mapOf(
                "chapterList" to "ul.ch li",
                "chapterName" to "a@text",
                "chapterUrl" to "a@href",
            ),
            ruleContent = mapOf("content" to "#content@text##甲##乙###"),
        )
        val xSource = LegadoSourceFactory(FakePluginContext()).createAll(xRaw).single()
        val item = xSource.search("x", 3).items.single()
        assertEquals("X书", item.title)
        assertTrue(server.requests.any { it.path.startsWith("/x?n=6") })
        val chapter = xSource.chapters(item.id).single()
        val content = (xSource.content(item.id, chapter.id) as ContentPayload.Text).content
        assertTrue(content.contains("乙甲甲"))
        assertFalse(content.contains("乙乙"))
    }

    @Test
    fun `cookies saved from response are sent later and readable from js`() = runBlocking {
        start { req ->
            when {
                req.path.startsWith("/book/1") -> TestServer.Response(
                    body = """<ul class="ch"><li><a href="/chapter/1">章一</a></li></ul>""",
                    headers = mapOf("Set-Cookie" to "sid=abc; Path=/"),
                )

                req.path.startsWith("/chapter/1") -> TestServer.Response(
                    body = """<div id="content">正文</div>""",
                )

                else -> TestServer.Response(404, "not found")
            }
        }
        val raw = sourceJson(
            searchUrl = "/s?k={{key}}",
            ruleToc = mapOf(
                "chapterList" to "ul.ch li",
                "chapterName" to "a@text",
                "chapterUrl" to "a@href",
            ),
            ruleContent = mapOf("content" to "@js:java.getCookie(source.bookSourceUrl)"),
        )
        val source = LegadoSourceFactory(FakePluginContext()).createAll(raw).single()
        val chapters = source.chapters("$baseUrl/book/1")
        val payload = source.content("$baseUrl/book/1", chapters.single().id) as ContentPayload.Text
        assertTrue(payload.content.contains("sid=abc"))
        val req = server.requests.last { it.path.startsWith("/chapter/1") }
        assertTrue(req.headers["cookie"].orEmpty().contains("sid=abc"))
    }

    @Test
    fun `js cannot access host runtime or plugin context`() = runBlocking {
        start { req ->
            when {
                req.path.startsWith("/chapter/1") -> TestServer.Response(
                    body = """<div id="content">正常正文</div>""",
                )

                else -> TestServer.Response(404, "not found")
            }
        }
        val raw = sourceJson(
            searchUrl = "/s?k={{key}}",
            ruleToc = mapOf(
                "chapterList" to "ul.ch li",
                "chapterName" to "a@text",
                "chapterUrl" to "a@href",
            ),
            ruleContent = mapOf(
                "content" to "@js:'' + java.setContent('x').getRuntime()",
            ),
        )
        val source = LegadoSourceFactory(FakePluginContext()).createAll(raw).single()
        val payload = source.content("$baseUrl/book/1", "$baseUrl/chapter/1")
        assertTrue(payload == ContentPayload.Empty)
    }

    // ---------------- 测试 HTTP 服务 ----------------

    private class TestServer(private val handler: (Request) -> Response) {
        data class Request(
            val method: String,
            val path: String,
            val headers: Map<String, String>,
            val body: String,
        )

        data class Response(
            val status: Int = 200,
            val body: String = "",
            val bytes: ByteArray? = null,
            val contentType: String = "text/html; charset=utf-8",
            val headers: Map<String, String> = emptyMap(),
        )

        private val serverSocket = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        val baseUrl = "http://127.0.0.1:${serverSocket.localPort}"
        val requests = CopyOnWriteArrayList<Request>()
        private val thread = Thread {
            while (!serverSocket.isClosed) {
                val socket = runCatching { serverSocket.accept() }.getOrNull() ?: break
                runCatching { serve(socket) }
            }
        }.apply {
            isDaemon = true
            start()
        }

        private fun serve(socket: java.net.Socket) {
            socket.use { client ->
                val input = client.getInputStream()
                val requestLine = readLine(input) ?: return
                val headers = LinkedHashMap<String, String>()
                while (true) {
                    val line = readLine(input) ?: break
                    if (line.isEmpty()) break
                    val idx = line.indexOf(':')
                    if (idx > 0) {
                        headers[line.substring(0, idx).trim().lowercase()] =
                            line.substring(idx + 1).trim()
                    }
                }
                val contentLength = headers["content-length"]?.toIntOrNull() ?: 0
                val bodyBytes = if (contentLength > 0) input.readNBytes(contentLength) else ByteArray(0)
                val parts = requestLine.split(' ')
                val method = parts.getOrNull(0) ?: "GET"
                val target = parts.getOrNull(1) ?: "/"
                val request = Request(method, target, headers, String(bodyBytes, Charsets.UTF_8))
                requests.add(request)
                val response = runCatching { handler(request) }
                    .getOrElse { Response(500, it.stackTraceToString()) }
                val outBytes = response.bytes ?: response.body.toByteArray(Charsets.UTF_8)
                val head = buildString {
                    append("HTTP/1.1 ${response.status} ${if (response.status == 200) "OK" else "ERR"}\r\n")
                    append("Content-Type: ${response.contentType}\r\n")
                    append("Content-Length: ${outBytes.size}\r\n")
                    response.headers.forEach { (k, v) -> append("$k: $v\r\n") }
                    append("Connection: close\r\n\r\n")
                }
                client.getOutputStream().apply {
                    write(head.toByteArray(Charsets.US_ASCII))
                    write(outBytes)
                    flush()
                }
            }
        }

        private fun readLine(input: InputStream): String? {
            val out = ByteArrayOutputStream()
            while (true) {
                val b = input.read()
                if (b == -1) return if (out.size() == 0) null else out.toString("UTF-8")
                if (b == '\n'.code) {
                    val bytes = out.toByteArray()
                    val len = if (bytes.isNotEmpty() && bytes.last() == '\r'.code.toByte()) bytes.size - 1 else bytes.size
                    return String(bytes, 0, len, Charsets.UTF_8)
                }
                out.write(b)
            }
        }

        fun close() {
            runCatching { serverSocket.close() }
            thread.interrupt()
        }
    }

    private class FakePluginContext : PluginContext {
        private val config = HashMap<String, String>()
        private val http = object : PluginHttp {
            override suspend fun get(url: String, headers: Map<String, String>): String? = null
            override suspend fun post(
                url: String,
                body: String,
                headers: Map<String, String>,
                contentType: String,
            ): String? = null

            override suspend fun getBytes(url: String, headers: Map<String, String>): ByteArray? = null
        }

        override fun pluginDataDir(pluginId: String): String = "/tmp/plugins/$pluginId"
        override fun cacheDir(): String = "/tmp/cache"
        override fun log(pluginId: String, message: String) = Unit
        override fun http(): PluginHttp = http
        override fun config(key: String): String? = config[key]
        override fun putConfig(key: String, value: String?) {
            if (value == null) config.remove(key) else config[key] = value
        }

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
}

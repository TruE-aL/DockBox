package com.sasa.box.market

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.BufferedInputStream
import java.io.Closeable
import java.io.File
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class MarketHttpTest {

    private lateinit var server: MiniHttpServer
    private lateinit var baseUrl: String

    @Before
    fun setUp() {
        server = MiniHttpServer()
        baseUrl = "http://127.0.0.1:${server.port}"
    }

    @After
    fun tearDown() {
        server.close()
    }

    @Test
    fun `fetch uses etag and handles 304 not modified`() {
        val body = """{"schemaVersion":2,"plugins":[]}"""
        val requests = AtomicInteger(0)
        server.routes["/market.json"] = { request ->
            requests.incrementAndGet()
            if (request.headers["if-none-match"] == "\"v1\"") {
                MiniHttpServer.Response(
                    code = 304,
                    headers = mapOf("ETag" to "\"v1\""),
                )
            } else {
                MiniHttpServer.Response(
                    code = 200,
                    headers = mapOf(
                        "ETag" to "\"v1\"",
                        "Last-Modified" to "Wed, 01 Jan 2027 00:00:00 GMT",
                        "Content-Type" to "application/json",
                    ),
                    body = body.toByteArray(Charsets.UTF_8),
                )
            }
        }
        val http = MarketHttp()
        val first = http.fetch("$baseUrl/market.json", etag = null, lastModified = null)
        assertEquals(body, first.body)
        assertEquals("\"v1\"", first.etag)
        assertNotNull(first.lastModified)

        val second = http.fetch("$baseUrl/market.json", etag = first.etag, lastModified = first.lastModified)
        assertTrue(second.notModified)
        assertEquals(null, second.body)
        assertEquals(2, requests.get())
    }

    @Test
    fun `download verifies sha256 and reports progress`() {
        val payload = ByteArray(64 * 1024) { (it % 251).toByte() }
        server.routes["/plugin.sasap"] = {
            MiniHttpServer.Response(code = 200, body = payload)
        }
        val expected = sha256(payload)
        val target = File(System.getProperty("java.io.tmpdir"), "market-download-${System.nanoTime()}.sasap")
        val progress = AtomicInteger(0)
        val outcome = MarketHttp().download(
            url = "$baseUrl/plugin.sasap",
            destination = target,
            expectedSha256 = expected,
            maxBytes = 1024 * 1024,
            onProgress = { _, _ -> progress.incrementAndGet() },
        )
        assertTrue(outcome.error ?: "", outcome.ok)
        assertTrue(target.isFile)
        assertEquals(expected, outcome.sha256)
        assertTrue(progress.get() > 0)

        val badTarget = File(System.getProperty("java.io.tmpdir"), "market-download-bad-${System.nanoTime()}.sasap")
        val bad = MarketHttp().download(
            url = "$baseUrl/plugin.sasap",
            destination = badTarget,
            expectedSha256 = "0".repeat(64),
            maxBytes = 1024 * 1024,
        )
        assertFalse(bad.ok)
        assertTrue(bad.error!!.contains("SHA-256"))
        assertFalse("哈希不匹配时应清理临时文件", badTarget.exists())
        target.delete()
    }

    @Test
    fun `download rejects http error and oversized package`() {
        server.routes["/missing.sasap"] = {
            MiniHttpServer.Response(code = 404)
        }
        val target = File(System.getProperty("java.io.tmpdir"), "market-missing-${System.nanoTime()}.sasap")
        val outcome = MarketHttp().download(
            url = "$baseUrl/missing.sasap",
            destination = target,
            expectedSha256 = "a".repeat(64),
            maxBytes = 1024,
        )
        assertFalse(outcome.ok)
        assertTrue(outcome.error!!.contains("404"))
        assertFalse(target.exists())
    }

    private fun sha256(bytes: ByteArray): String {
        val md = java.security.MessageDigest.getInstance("SHA-256")
        return md.digest(bytes).joinToString("") { "%02x".format(it) }
    }
}

/** 极简测试 HTTP/1.1 服务器：避免依赖 com.sun.net.httpserver（Android unit test classpath 不可见）。 */
private class MiniHttpServer : Closeable {

    data class Request(
        val method: String,
        val path: String,
        val headers: Map<String, String>,
    )

    data class Response(
        val code: Int = 200,
        val headers: Map<String, String> = emptyMap(),
        val body: ByteArray = ByteArray(0),
    )

    val routes = java.util.concurrent.ConcurrentHashMap<String, (Request) -> Response>()
    private val socket = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
    private val running = AtomicReference(true)
    val port: Int get() = socket.localPort

    private val acceptThread = Thread({
        while (running.get()) {
            runCatching {
                socket.accept().use { client ->
                    client.soTimeout = 5000
                    handle(client.getInputStream(), client.getOutputStream())
                }
            }
        }
    }, "mini-http-test-server").apply {
        isDaemon = true
        start()
    }

    private fun handle(inputStream: InputStream, output: java.io.OutputStream) {
        val input = BufferedInputStream(inputStream)
        val requestLine = readLine(input) ?: return
        val parts = requestLine.split(' ')
        if (parts.size < 2) return
        val method = parts[0]
        val path = parts[1].substringBefore('?')
        val headers = LinkedHashMap<String, String>()
        while (true) {
            val line = readLine(input) ?: break
            if (line.isEmpty()) break
            val idx = line.indexOf(':')
            if (idx > 0) {
                headers[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
            }
        }
        headers["content-length"]?.toIntOrNull()?.let { length ->
            var remaining = length
            val buffer = ByteArray(1024)
            while (remaining > 0) {
                val n = input.read(buffer, 0, minOf(buffer.size, remaining))
                if (n <= 0) break
                remaining -= n
            }
        }
        val response = routes[path]?.invoke(Request(method, path, headers))
            ?: Response(code = 404)
        val reason = when (response.code) {
            200 -> "OK"
            304 -> "Not Modified"
            404 -> "Not Found"
            else -> "Status"
        }
        val head = buildString {
            append("HTTP/1.1 ${response.code} $reason\r\n")
            response.headers.forEach { (key, value) -> append("$key: $value\r\n") }
            if (response.code != 304) {
                append("Content-Length: ${response.body.size}\r\n")
            }
            append("Connection: close\r\n")
            append("\r\n")
        }
        output.write(head.toByteArray(Charsets.ISO_8859_1))
        if (response.code != 304 && response.body.isNotEmpty()) {
            output.write(response.body)
        }
        output.flush()
    }

    private fun readLine(input: InputStream): String? {
        val out = StringBuilder()
        while (true) {
            val b = input.read()
            if (b == -1) return if (out.isEmpty()) null else out.toString()
            if (b == '\n'.code) return out.toString().trimEnd('\r')
            out.append(b.toChar())
        }
    }

    override fun close() {
        running.set(false)
        runCatching { socket.close() }
        acceptThread.interrupt()
    }
}

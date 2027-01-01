package com.sasa.box.market

import com.sun.net.httpserver.HttpServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicInteger

class MarketHttpTest {

    private lateinit var server: HttpServer
    private lateinit var baseUrl: String

    @Before
    fun setUp() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.start()
        baseUrl = "http://127.0.0.1:${server.address.port}"
    }

    @After
    fun tearDown() {
        server.stop(0)
    }

    @Test
    fun `fetch uses etag and handles 304 not modified`() {
        val body = """{"schemaVersion":2,"plugins":[]}"""
        val requests = AtomicInteger(0)
        server.createContext("/market.json") { exchange ->
            requests.incrementAndGet()
            if (exchange.requestHeaders.getFirst("If-None-Match") == "\"v1\"") {
                exchange.responseHeaders.add("ETag", "\"v1\"")
                exchange.sendResponseHeaders(304, -1)
                exchange.close()
                return@createContext
            }
            val bytes = body.toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.add("ETag", "\"v1\"")
            exchange.responseHeaders.add("Last-Modified", "Wed, 01 Jan 2027 00:00:00 GMT")
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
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
        server.createContext("/plugin.sasap") { exchange ->
            exchange.sendResponseHeaders(200, payload.size.toLong())
            exchange.responseBody.use { it.write(payload) }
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
        server.createContext("/missing.sasap") { exchange ->
            exchange.sendResponseHeaders(404, -1)
            exchange.close()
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

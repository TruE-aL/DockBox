package com.sasa.box.network

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.colorspace.ColorSpace
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.Call
import okhttp3.EventListener
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class DockBoxImageLoaderTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var coverDir: File
    private lateinit var originalDecoder: DockBoxImageLoader.Decoder

    private val fixtureBytes = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 1, 2, 3, 4)

    private class FakeImageBitmap(
        override val width: Int,
        override val height: Int,
    ) : ImageBitmap {
        override val colorSpace: ColorSpace = ColorSpaces.Srgb
        override val hasAlpha: Boolean = true
        override val config: ImageBitmapConfig = ImageBitmapConfig.Argb8888

        override fun readPixels(
            buffer: IntArray,
            startX: Int,
            startY: Int,
            width: Int,
            height: Int,
            bufferOffset: Int,
            stride: Int,
        ) = Unit

        override fun prepareToDraw() = Unit
    }

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        coverDir = tempFolder.newFolder("covers")
        originalDecoder = DockBoxImageLoader.decoder
        DockBoxImageLoader.decoder = DockBoxImageLoader.Decoder { FakeImageBitmap(4, 4) }
        DockBoxImageLoader.clearCache()
    }

    @After
    fun tearDown() {
        DockBoxImageLoader.clearCache()
        DockBoxImageLoader.decoder = originalDecoder
        server.shutdown()
    }

    private fun enqueueImage() {
        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "image/png")
                .setBody(Buffer().write(fixtureBytes)),
        )
    }

    @Test
    fun `same url concurrent ten times hits network once`() = runBlocking {
        DockBoxImageLoader.init(OkHttpClient.Builder().build(), coverDir)
        enqueueImage()
        val url = server.url("/cover.png").toString()
        val results = coroutineScope {
            List(10) {
                async(Dispatchers.Default) { DockBoxImageLoader.load(url, mapOf("Referer" to "https://example.com")) }
            }.awaitAll()
        }
        assertEquals(10, results.size)
        assertEquals(1, server.requestCount)
        assertNotNull(DockBoxImageLoader.cached(url, mapOf("Referer" to "https://example.com")))
    }

    @Test
    fun `second load after memory eviction is served from disk without network`() = runBlocking {
        DockBoxImageLoader.init(OkHttpClient.Builder().build(), coverDir)
        enqueueImage()
        val url = server.url("/disk.png").toString()
        val first = DockBoxImageLoader.load(url)
        assertEquals(1, server.requestCount)
        DockBoxImageLoader.clearMemoryCacheForTest()
        val second = DockBoxImageLoader.load(url)
        assertEquals(1, server.requestCount)
        assertEquals(first.width, second.width)
        assertEquals(first.height, second.height)
    }

    @Test
    fun `cancelling the initiating coroutine cancels okhttp call`() = runBlocking {
        val cancelled = AtomicBoolean(false)
        val eventListener = object : EventListener() {
            override fun canceled(call: Call) {
                cancelled.set(true)
            }
        }
        DockBoxImageLoader.init(OkHttpClient.Builder().eventListener(eventListener).build(), coverDir)
        server.enqueue(
            MockResponse()
                .setHeadersDelay(1, TimeUnit.SECONDS)
                .setBody(Buffer().write(fixtureBytes)),
        )
        val url = server.url("/slow.png").toString()
        val job = launch(Dispatchers.Default) {
            runCatching { DockBoxImageLoader.load(url) }
        }
        assertNotNull("请求应到达服务器", server.takeRequest(2, TimeUnit.SECONDS))
        job.cancelAndJoin()
        val deadline = System.currentTimeMillis() + 2000
        while (!cancelled.get() && System.currentTimeMillis() < deadline) {
            delay(20)
        }
        assertTrue("取消发起协程后应 cancel OkHttp Call", cancelled.get())
    }

    @Test
    fun `initiator cancellation does not fail other waiters`() = runBlocking {
        DockBoxImageLoader.init(OkHttpClient.Builder().build(), coverDir)
        server.enqueue(
            MockResponse()
                .setHeadersDelay(250, TimeUnit.MILLISECONDS)
                .setBody(Buffer().write(fixtureBytes)),
        )
        val url = server.url("/shared.png").toString()
        val first = launch(Dispatchers.Default) {
            runCatching { DockBoxImageLoader.load(url) }
        }
        // 等第一个请求真正发起后再加入另一个等待者
        assertNotNull(server.takeRequest(2, TimeUnit.SECONDS))
        val second = async(Dispatchers.Default, start = CoroutineStart.UNDISPATCHED) { DockBoxImageLoader.load(url) }
        first.cancelAndJoin()
        assertNotNull(second.await())
        assertEquals(1, server.requestCount)
    }
}

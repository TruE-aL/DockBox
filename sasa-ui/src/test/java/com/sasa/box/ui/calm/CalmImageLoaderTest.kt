package com.sasa.box.ui.calm

import android.util.Base64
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
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CalmImageLoaderTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var coverDir: File

    // 4x4 RGBA PNG（合法 CRC，供 BitmapFactory 解码）
    private val pngBytes: ByteArray = Base64.decode(
        "iVBORw0KGgoAAAANSUhEUgAAAAQAAAAECAYAAACp8Z5+AAAAEklEQVR42mP4z8DwHxkzkC4AADxAH+Ea86VIAAAAAElFTkSuQmCC",
        Base64.DEFAULT,
    )

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        coverDir = tempFolder.newFolder("covers")
        CalmImageLoader.clearCache()
    }

    @After
    fun tearDown() {
        CalmImageLoader.clearCache()
        server.shutdown()
    }

    private fun enqueuePng() {
        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "image/png")
                .setBody(Buffer().write(pngBytes)),
        )
    }

    @Test
    fun `same url concurrent ten times hits network once`() = runBlocking {
        CalmImageLoader.init(OkHttpClient.Builder().build(), coverDir)
        enqueuePng()
        val url = server.url("/cover.png").toString()
        val results = coroutineScope {
            List(10) {
                async(Dispatchers.Default) { CalmImageLoader.load(url, mapOf("Referer" to "https://example.com")) }
            }.awaitAll()
        }
        assertEquals(10, results.size)
        assertEquals(1, server.requestCount)
        assertNotNull(CalmImageLoader.cached(url, mapOf("Referer" to "https://example.com")))
    }

    @Test
    fun `second load after memory eviction is served from disk without network`() = runBlocking {
        CalmImageLoader.init(OkHttpClient.Builder().build(), coverDir)
        enqueuePng()
        val url = server.url("/disk.png").toString()
        val first = CalmImageLoader.load(url)
        assertEquals(1, server.requestCount)
        CalmImageLoader.clearMemoryCacheForTest()
        val second = CalmImageLoader.load(url)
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
        CalmImageLoader.init(OkHttpClient.Builder().eventListener(eventListener).build(), coverDir)
        server.enqueue(
            MockResponse()
                .setHeadersDelay(1, TimeUnit.SECONDS)
                .setBody(Buffer().write(pngBytes)),
        )
        val url = server.url("/slow.png").toString()
        val job = launch(Dispatchers.Default) {
            runCatching { CalmImageLoader.load(url) }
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
        CalmImageLoader.init(OkHttpClient.Builder().build(), coverDir)
        server.enqueue(
            MockResponse()
                .setHeadersDelay(250, TimeUnit.MILLISECONDS)
                .setBody(Buffer().write(pngBytes)),
        )
        val url = server.url("/shared.png").toString()
        val first = launch(Dispatchers.Default) {
            runCatching { CalmImageLoader.load(url) }
        }
        // 等第一个请求真正发起后再加入另一个等待者
        assertNotNull(server.takeRequest(2, TimeUnit.SECONDS))
        val second = async(Dispatchers.Default, start = CoroutineStart.UNDISPATCHED) { CalmImageLoader.load(url) }
        first.cancelAndJoin()
        assertNotNull(second.await())
        assertEquals(1, server.requestCount)
    }
}

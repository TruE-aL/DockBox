package com.sasa.box.ui.calm

import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * 共享的封面/图片加载器：沿用宿主现有 OkHttp + BitmapFactory 路径，
 * 保留请求头（MediaItem.coverHeaders 需原样传给源站），并做内存 LRU 缓存与并发去重，
 * 避免网格滚动/重组时对同一封面重复下载。
 */
object CalmImageLoader {

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    private val maxCacheKb: Int
        get() = ((Runtime.getRuntime().maxMemory() / 1024L) / 8L)
            .coerceIn(8L * 1024L, 64L * 1024L)
            .toInt()

    /** 简易 LRU：LruCache 依赖 android.util，直接按图片字节数计大小。 */
    private val cache = object : android.util.LruCache<String, ImageBitmap>(maxCacheKb) {
        override fun sizeOf(key: String, value: ImageBitmap): Int =
            (value.width.toLong() * value.height.toLong() * 4L / 1024L).toInt().coerceAtLeast(1)
    }

    private val inFlight = ConcurrentHashMap<String, CompletableDeferred<ImageBitmap>>()

    fun cacheKey(url: String, headers: Map<String, String>): String {
        if (headers.isEmpty()) return url
        val headerPart = headers.entries
            .sortedBy { it.key.lowercase() }
            .joinToString("|") { "${it.key.lowercase()}=${it.value}" }
        return "$url#$headerPart"
    }

    fun cached(url: String, headers: Map<String, String>): ImageBitmap? =
        cache.get(cacheKey(url, headers))

    suspend fun load(url: String, headers: Map<String, String> = emptyMap()): ImageBitmap {
        val key = cacheKey(url, headers)
        cache.get(key)?.let { return it }
        val mine = CompletableDeferred<ImageBitmap>()
        val existing = inFlight.putIfAbsent(key, mine)
        if (existing != null) return existing.await()
        try {
            val bitmap = withContext(Dispatchers.IO) { fetch(url, headers) }
            cache.put(key, bitmap)
            mine.complete(bitmap)
            return bitmap
        } catch (t: Throwable) {
            mine.completeExceptionally(t)
            throw t
        } finally {
            inFlight.remove(key, mine)
        }
    }

    private fun fetch(url: String, headers: Map<String, String>): ImageBitmap {
        val builder = Request.Builder().url(url)
        headers.forEach { (key, value) ->
            if (key.isNotBlank()) builder.header(key, value)
        }
        client.newCall(builder.build()).execute().use { response ->
            if (!response.isSuccessful) error("HTTP ${response.code}")
            val bytes = response.body.bytes()
            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                ?: error("图片解码失败")
            return bitmap.asImageBitmap()
        }
    }

    fun clearCache() {
        cache.evictAll()
        inFlight.clear()
    }
}

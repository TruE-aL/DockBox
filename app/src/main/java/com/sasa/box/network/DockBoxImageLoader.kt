package com.sasa.box.network

import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * 共享的封面/图片加载器（沿用宿主 OkHttp + BitmapFactory，不引入 Coil）：
 *
 * - OkHttpClient 由 app 注入（SasaApp 在明文白名单桥接安装后创建），本模块不自行 new client；
 * - 请求保留 MediaItem.coverHeaders；
 * - 内存 LRU + 磁盘缓存（app 注入 cacheDir/covers，默认上限 64MB，按 lastModified LRU 清理）；
 *   缓存 key 为 url + 请求头摘要（SHA-256），不把 Referer/Cookie 原文暴露在文件名/日志中；
 * - OkHttp enqueue + suspendCancellableCoroutine，取消时 call.cancel()；
 * - 并发去重带引用计数：首个请求协程被取消但仍有其他等待者时不会取消网络请求/让条目失败。
 */
object DockBoxImageLoader {

    private const val DEFAULT_DISK_LIMIT_BYTES = 64L * 1024L * 1024L

    @Volatile
    private var client: OkHttpClient? = null

    @Volatile
    private var diskDir: File? = null

    @Volatile
    private var diskLimitBytes: Long = DEFAULT_DISK_LIMIT_BYTES

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private val inFlight = HashMap<String, InFlight>()

    private class InFlight(
        val deferred: CompletableDeferred<ImageBitmap>,
        val call: AtomicReference<Call?> = AtomicReference(null),
        var waiters: Int = 0,
        @Volatile var cancelled: Boolean = false,
    )

    private val maxMemoryCacheKb: Int
        get() = ((Runtime.getRuntime().maxMemory() / 1024L) / 8L)
            .coerceIn(8L * 1024L, 64L * 1024L)
            .toInt()

    private val memory = MemoryLruCache(maxMemoryCacheKb) { bitmap ->
        (bitmap.width.toLong() * bitmap.height.toLong() * 4L / 1024L).toInt().coerceAtLeast(1)
    }

    /** 解码入口：生产默认使用 BitmapFactory，测试可注入轻量实现避免依赖 Android 运行时。 */
    internal fun interface Decoder {
        fun decode(bytes: ByteArray): ImageBitmap?
    }

    internal var decoder: Decoder = Decoder { bytes ->
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
    }

    private class MemoryLruCache(
        private val maxSizeKb: Int,
        private val sizeOf: (ImageBitmap) -> Int,
    ) {
        private val map = object : LinkedHashMap<String, ImageBitmap>(16, 0.75f, true) {}
        private var sizeKb = 0

        @Synchronized
        fun get(key: String): ImageBitmap? = map[key]

        @Synchronized
        fun put(key: String, value: ImageBitmap) {
            map.remove(key)?.let { sizeKb -= sizeOf(it) }
            map[key] = value
            sizeKb += sizeOf(value)
            val iterator = map.entries.iterator()
            while (sizeKb > maxSizeKb && iterator.hasNext()) {
                val entry = iterator.next()
                sizeKb -= sizeOf(entry.value)
                iterator.remove()
            }
        }

        @Synchronized
        fun evictAll() {
            map.clear()
            sizeKb = 0
        }
    }

    /** 由 app 在 Application.onCreate 中注入共享 client 与封面缓存目录。 */
    fun init(
        httpClient: OkHttpClient,
        diskCacheDir: File? = null,
        diskLimitBytes: Long = DEFAULT_DISK_LIMIT_BYTES,
    ) {
        client = httpClient
        diskDir = diskCacheDir?.apply { mkdirs() }
        this.diskLimitBytes = diskLimitBytes.coerceAtLeast(1024L * 1024L)
    }

    fun isInitialized(): Boolean = client != null

    fun cacheKey(url: String, headers: Map<String, String>): String {
        if (headers.isEmpty()) return url
        val headerDigest = sha256Hex(
            headers.entries
                .filter { it.key.isNotBlank() }
                .sortedBy { it.key.lowercase() }
                .joinToString("\n") { "${it.key.lowercase()}:${it.value}" },
        )
        return "$url#h=$headerDigest"
    }

    fun cached(url: String, headers: Map<String, String>): ImageBitmap? =
        memory.get(cacheKey(url, headers))

    suspend fun load(url: String, headers: Map<String, String> = emptyMap()): ImageBitmap {
        val key = cacheKey(url, headers)
        memory.get(key)?.let { return it }
        val entry = synchronized(lock) {
            val existing = inFlight[key]
            if (existing != null) {
                existing.waiters++
                existing
            } else {
                InFlight(CompletableDeferred(), waiters = 1).also {
                    inFlight[key] = it
                    startFetchLocked(key, url, headers, it)
                }
            }
        }
        return try {
            entry.deferred.await()
        } finally {
            synchronized(lock) {
                entry.waiters--
                if (entry.waiters <= 0 && !entry.deferred.isCompleted) {
                    entry.cancelled = true
                    if (inFlight[key] === entry) inFlight.remove(key)
                    entry.call.get()?.cancel()
                }
            }
        }
    }

    private fun startFetchLocked(
        key: String,
        url: String,
        headers: Map<String, String>,
        entry: InFlight,
    ) {
        scope.launch {
            try {
                val bitmap = loadFromDisk(key) ?: run {
                    val httpClient = client
                        ?: error("DockBoxImageLoader is not initialized; inject an OkHttpClient in Application")
                    val builder = Request.Builder().url(url)
                    headers.forEach { (name, value) ->
                        if (name.isNotBlank()) builder.header(name, value)
                    }
                    val call = httpClient.newCall(builder.build())
                    entry.call.set(call)
                    if (entry.cancelled) call.cancel()
                    val bytes = fetchBytesCancellable(call)
                    writeToDisk(key, bytes)
                    decode(bytes)
                }
                memory.put(key, bitmap)
                entry.deferred.complete(bitmap)
            } catch (t: Throwable) {
                entry.deferred.completeExceptionally(t)
            } finally {
                synchronized(lock) {
                    if (inFlight[key] === entry) inFlight.remove(key)
                }
            }
        }
    }

    private suspend fun fetchBytesCancellable(call: Call): ByteArray =
        suspendCancellableCoroutine { continuation ->
            continuation.invokeOnCancellation { runCatching { call.cancel() } }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: java.io.IOException) {
                    if (continuation.isActive) continuation.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    response.use { resp ->
                        try {
                            if (!resp.isSuccessful) error("HTTP ${resp.code}")
                            val bytes = resp.body.bytes()
                            if (continuation.isActive) continuation.resume(bytes)
                        } catch (t: Throwable) {
                            if (continuation.isActive) continuation.resumeWithException(t)
                        }
                    }
                }
            })
        }

    private fun decode(bytes: ByteArray): ImageBitmap =
        decoder.decode(bytes) ?: error("Image decode failed")

    private fun diskFile(key: String): File? {
        val dir = diskDir ?: return null
        return File(dir, "${sha256Hex(key)}.img")
    }

    private fun loadFromDisk(key: String): ImageBitmap? {
        val file = diskFile(key)?.takeIf { it.isFile } ?: return null
        return runCatching {
            val bytes = file.readBytes()
            decode(bytes).also { runCatching { file.setLastModified(System.currentTimeMillis()) } }
        }.getOrNull() ?: run {
            runCatching { file.delete() }
            null
        }
    }

    private fun writeToDisk(key: String, bytes: ByteArray) {
        val dir = diskDir ?: return
        runCatching {
            dir.mkdirs()
            val target = diskFile(key) ?: return
            val temp = File(dir, "${target.name}.tmp")
            temp.writeBytes(bytes)
            if (target.exists()) target.delete()
            if (!temp.renameTo(target)) {
                temp.copyTo(target, overwrite = true)
                temp.delete()
            }
            trimDiskCache(dir)
        }
    }

    private fun trimDiskCache(dir: File) {
        val files = dir.listFiles()
            ?.filter { it.isFile && (it.name.endsWith(".img") || it.name.endsWith(".tmp")) }
            ?.sortedBy { it.lastModified() }
            ?: return
        var total = files.sumOf { it.length() }
        var index = 0
        while (total > diskLimitBytes && index < files.size) {
            val victim = files[index++]
            val length = victim.length()
            if (victim.delete()) total -= length
        }
    }

    internal fun clearMemoryCacheForTest() {
        memory.evictAll()
    }

    fun clearCache() {
        memory.evictAll()
        synchronized(lock) {
            inFlight.values.forEach { entry ->
                entry.cancelled = true
                entry.call.get()?.cancel()
            }
            inFlight.clear()
        }
        runCatching {
            diskDir?.listFiles()?.forEach { it.delete() }
        }
    }

    private fun sha256Hex(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}

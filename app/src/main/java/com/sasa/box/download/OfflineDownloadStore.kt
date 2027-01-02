package com.sasa.box.download

import android.content.Context
import com.google.gson.Gson
import com.sasa.box.diagnostics.Diagnostics
import com.sasa.box.diagnostics.ExceptionFormatter
import com.sasa.box.kernel.SasaKernel
import com.sasa.box.kernel.extension.StandardExtensions
import com.sasa.box.kernel.model.Chapter
import com.sasa.box.kernel.model.ContentPayload
import com.sasa.box.kernel.model.ContentType
import com.sasa.box.kernel.model.ImagePage
import com.sasa.box.kernel.model.MediaItem
import com.sasa.box.kernel.source.ContentSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/** 离线章节元数据（存于插件数据目录 downloads/<source>/<item>/<chapter>/meta.json）。 */
data class OfflineMeta(
    val sourceId: String = "",
    val sourceName: String = "",
    val itemId: String = "",
    val itemTitle: String = "",
    val contentType: String = "COMIC",
    val chapterId: String = "",
    val chapterTitle: String = "",
    val kind: String = "",
    val isHtml: Boolean = false,
    val nextId: String? = null,
    val captions: List<String> = emptyList(),
    val pageFiles: List<String> = emptyList(),
)

/**
 * 离线下载存储：缓存文件落在所属 HOST 的插件数据目录 `plugin-data/<hostId>/downloads/` 下。
 *
 * 仅支持漫画图片（Images）与小说文本（Text）；其他载荷返回失败。
 * 读取离线内容时通过 [OfflineAwareContentSource] 包装源，在不改变插件契约的前提下
 * 让内置/外部阅读器优先读取本地缓存。
 */
object OfflineDownloadStore {

    private const val DIR_NAME = "downloads"
    private const val META_NAME = "meta.json"
    private const val TEXT_NAME = "text.txt"
    private val gson = Gson()

    private val httpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(40, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    private val _revision = MutableStateFlow(0L)
    val revision: StateFlow<Long> = _revision.asStateFlow()

    fun bump() {
        _revision.value += 1
    }

    /** 归属 HOST：优先按 (contentType, engine) 匹配，匹配不到回退命名。 */
    fun ownerHostId(kernel: SasaKernel, source: ContentSource): String {
        val matched = kernel.hostsOf(source.contentType).firstOrNull { host ->
            host.sourceFactories.any { it.engine == source.meta.engine }
        }
        return matched?.manifest?.id ?: "host.${source.contentType.name.lowercase()}"
    }

    fun sourceRoot(context: Context, kernel: SasaKernel, source: ContentSource): File =
        File(kernel.pluginContext.pluginDataDir(ownerHostId(kernel, source)), DIR_NAME)

    fun itemDir(context: Context, kernel: SasaKernel, source: ContentSource, itemId: String): File =
        File(File(sourceRoot(context, kernel, source), safe(source.id)), safe(itemId))

    fun chapterDir(
        context: Context,
        kernel: SasaKernel,
        source: ContentSource,
        itemId: String,
        chapterId: String,
    ): File = File(itemDir(context, kernel, source, itemId), safe(chapterId))

    fun isChapterDownloaded(
        context: Context,
        kernel: SasaKernel,
        source: ContentSource,
        itemId: String,
        chapterId: String,
    ): Boolean = File(chapterDir(context, kernel, source, itemId, chapterId), META_NAME).isFile

    fun downloadedChapterIds(
        context: Context,
        kernel: SasaKernel,
        source: ContentSource,
        itemId: String,
    ): Set<String> {
        val dir = itemDir(context, kernel, source, itemId)
        if (!dir.isDirectory) return emptySet()
        return dir.listFiles()
            ?.filter { it.isDirectory }
            ?.mapNotNull { readMeta(it)?.chapterId }
            ?.toSet()
            ?: emptySet()
    }

    fun itemSizeBytes(
        context: Context,
        kernel: SasaKernel,
        source: ContentSource,
        itemId: String,
    ): Long = dirSize(itemDir(context, kernel, source, itemId))

    /** 全局离线缓存占用（所有 plugin-data/<host>/downloads）。 */
    fun totalSizeBytes(context: Context): Long {
        val root = File(context.filesDir, "plugin-data")
        if (!root.isDirectory) return 0L
        return root.listFiles()
            ?.filter { it.isDirectory }
            ?.map { File(it, DIR_NAME) }
            ?.filter { it.isDirectory }
            ?.sumOf { dirSize(it) }
            ?: 0L
    }

    fun deleteChapter(
        context: Context,
        kernel: SasaKernel,
        source: ContentSource,
        itemId: String,
        chapterId: String,
    ): Boolean {
        val ok = File(chapterDir(context, kernel, source, itemId, chapterId).absolutePath)
            .deleteRecursively()
        bump()
        return ok
    }

    fun deleteItem(
        context: Context,
        kernel: SasaKernel,
        source: ContentSource,
        itemId: String,
    ): Boolean {
        val dir = itemDir(context, kernel, source, itemId)
        val ok = if (dir.exists()) dir.deleteRecursively() else false
        if (ok) bump()
        return ok
    }

    fun clearAll(context: Context): Long {
        val root = File(context.filesDir, "plugin-data")
        var freed = 0L
        root.listFiles()?.filter { it.isDirectory }?.forEach { hostDir ->
            val downloads = File(hostDir, DIR_NAME)
            if (downloads.isDirectory) {
                freed += dirSize(downloads)
                downloads.deleteRecursively()
            }
        }
        bump()
        return freed
    }

    suspend fun downloadChapter(
        context: Context,
        kernel: SasaKernel,
        source: ContentSource,
        item: MediaItem,
        chapter: Chapter,
    ): Boolean = withContext(Dispatchers.IO) {
        val itemDir = itemDir(context, kernel, source, item.id).apply { mkdirs() }
        val target = chapterDir(context, kernel, source, item.id, chapter.id)
        val temp = File(itemDir, ".tmp-${safe(chapter.id)}-${System.currentTimeMillis()}")
        temp.mkdirs()
        try {
            val payload = source.content(item.id, chapter.id)
            val meta = when (payload) {
                is ContentPayload.Text -> {
                    File(temp, TEXT_NAME).writeText(payload.content)
                    OfflineMeta(
                        sourceId = source.id,
                        sourceName = source.name,
                        itemId = item.id,
                        itemTitle = item.title,
                        contentType = source.contentType.name,
                        chapterId = chapter.id,
                        chapterTitle = chapter.title,
                        kind = "text",
                        isHtml = payload.isHtml,
                        nextId = payload.nextId,
                    )
                }
                is ContentPayload.Images -> {
                    val pageCount = payload.urls.size
                    if (pageCount == 0) error("源没有返回可下载的图片页")
                    val pageFiles = ArrayList<String>()
                    for (index in 0 until pageCount) {
                        val page = payload.resolveImage?.invoke(index) ?: ImagePage(
                            url = payload.urls[index],
                            headers = payload.imageHeaders.getOrElse(index) { payload.headers },
                        )
                        val fetched = fetchPageBytes(page)
                        val bytes = fetched.bytes
                        if (bytes == null) {
                            val host = fetched.host ?: hostOf(page.url) ?: "unknown"
                            val summary = fetched.error?.let { ExceptionFormatter.summary(it) }
                                ?: "未知错误"
                            val message = "第 ${index + 1}/$pageCount 页图片下载失败（host=$host）：$summary"
                            Diagnostics.error(
                                "download",
                                "page",
                                message,
                                fetched.error,
                                pluginId = source.id,
                            )
                            throw IllegalStateException(message, fetched.error)
                        }
                        val name = "page-$index.img"
                        File(temp, name).writeBytes(bytes)
                        pageFiles += name
                    }
                    OfflineMeta(
                        sourceId = source.id,
                        sourceName = source.name,
                        itemId = item.id,
                        itemTitle = item.title,
                        contentType = source.contentType.name,
                        chapterId = chapter.id,
                        chapterTitle = chapter.title,
                        kind = "images",
                        captions = payload.captions,
                        pageFiles = pageFiles,
                    )
                }
                else -> error("当前仅支持缓存漫画图片与小说文本章节")
            }
            File(temp, META_NAME).writeText(gson.toJson(meta))
            if (target.exists()) target.deleteRecursively()
            if (!temp.renameTo(target)) {
                temp.copyRecursively(target, overwrite = true)
                temp.deleteRecursively()
            }
            bump()
            true
        } catch (ce: CancellationException) {
            runCatching { temp.deleteRecursively() }
            throw ce
        } catch (e: Throwable) {
            runCatching { temp.deleteRecursively() }
            val causeSummary = e.cause?.let { ExceptionFormatter.summary(it) }
            val detail = buildString {
                append(e.message?.takeIf { it.isNotBlank() } ?: ExceptionFormatter.summary(e))
                if (causeSummary != null && !contains(causeSummary)) {
                    append("；根因=")
                    append(causeSummary)
                }
            }
            Diagnostics.error(
                "download",
                "cache",
                "离线缓存章节失败：$detail",
                e,
                pluginId = source.id,
            )
            false
        }
    }

    fun loadCachedPayload(
        context: Context,
        kernel: SasaKernel,
        source: ContentSource,
        itemId: String,
        chapterId: String,
    ): ContentPayload? {
        val dir = chapterDir(context, kernel, source, itemId, chapterId)
        val meta = readMeta(dir) ?: return null
        if (meta.chapterId != chapterId) return null
        return when (meta.kind) {
            "text" -> {
                val textFile = File(dir, TEXT_NAME)
                if (!textFile.isFile) return null
                ContentPayload.Text(
                    content = runCatching { textFile.readText() }.getOrNull() ?: return null,
                    isHtml = meta.isHtml,
                    nextId = meta.nextId,
                )
            }
            "images" -> {
                val files = meta.pageFiles.map { File(dir, it) }.filter { it.isFile }
                if (files.isEmpty()) return null
                val captions = meta.captions
                ContentPayload.Images(
                    urls = files.map { "offline://${it.name}" },
                    captions = captions,
                    resolveImage = { index ->
                        files.getOrNull(index)?.let { file ->
                            ImagePage(
                                url = "",
                                loader = { runCatching { file.readBytes() }.getOrNull() },
                            )
                        }
                    },
                )
            }
            else -> null
        }
    }

    private data class PageFetchResult(
        val bytes: ByteArray?,
        val error: Throwable?,
        val host: String?,
    )

    private suspend fun fetchPageBytes(initial: ImagePage): PageFetchResult {
        var page: ImagePage? = initial
        var attempts = 0
        var lastError: Throwable? = null
        var lastHost: String? = hostOf(initial.url)
        while (page != null && attempts < 5) {
            val current = page
            lastHost = hostOf(current.url) ?: lastHost
            val raw = try {
                current.loader?.invoke() ?: downloadBytes(current.url, current.headers)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                lastError = t
                null
            }
            if (raw != null && raw.isNotEmpty()) {
                val transform = current.transform
                if (transform != null) {
                    val transformed = try {
                        transform(raw)
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (t: Throwable) {
                        lastError = t
                        null
                    }
                    if (transformed != null && transformed.isNotEmpty()) {
                        return PageFetchResult(transformed, null, lastHost)
                    }
                    if (transformed != null) {
                        lastError = IllegalStateException("图片转换返回空内容")
                    }
                } else {
                    return PageFetchResult(raw, null, lastHost)
                }
            } else if (raw != null) {
                lastError = IllegalStateException("图片下载返回空内容")
            }
            page = try {
                current.onLoadFailed?.invoke()
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                if (lastError == null) lastError = t
                null
            }
            attempts++
        }
        return PageFetchResult(null, lastError, lastHost)
    }

    private fun hostOf(url: String): String? {
        if (url.isBlank()) return null
        return url.toHttpUrlOrNull()?.host
            ?: runCatching { java.net.URI(url).host }.getOrNull()
    }

    private fun downloadBytes(url: String, headers: Map<String, String>): ByteArray {
        if (url.isBlank()) throw IllegalStateException("图片地址为空")
        val builder = Request.Builder().url(url)
        headers.forEach { (key, value) ->
            if (!key.equals("Accept-Encoding", ignoreCase = true)) {
                builder.header(key, value)
            }
        }
        return httpClient.newCall(builder.build()).execute().use { response ->
            if (!response.isSuccessful) error("HTTP ${response.code}")
            val bytes = response.body.bytes()
            if (bytes.isEmpty()) error("图片响应为空")
            bytes
        }
    }

    private fun readMeta(dir: File): OfflineMeta? {
        val file = File(dir, META_NAME)
        if (!file.isFile) return null
        return runCatching {
            file.readText(Charsets.UTF_8).let { gson.fromJson(it, OfflineMeta::class.java) }
        }.getOrNull()
    }

    private fun dirSize(dir: File): Long {
        if (!dir.exists()) return 0L
        var total = 0L
        dir.walkTopDown().forEach { if (it.isFile) total += it.length() }
        return total
    }

    fun safe(name: String): String =
        name.replace(Regex("[^A-Za-z0-9._-]"), "_").take(120).ifEmpty { "_" }

    fun formatBytes(bytes: Long): String = when {
        bytes >= 1024L * 1024 * 1024 -> "%.2f GB".format(bytes / 1024.0 / 1024.0 / 1024.0)
        bytes >= 1024L * 1024 -> "%.2f MB".format(bytes / 1024.0 / 1024.0)
        bytes >= 1024L -> "%.1f KB".format(bytes / 1024.0)
        else -> "$bytes B"
    }
}

/** 包装 ContentSource：优先返回离线缓存，未命中再访问真实源。 */
class OfflineAwareContentSource(
    private val delegate: ContentSource,
    private val context: Context,
    private val kernel: SasaKernel,
) : ContentSource by delegate {
    override suspend fun content(itemId: String, chapterId: String): ContentPayload =
        OfflineDownloadStore.loadCachedPayload(context, kernel, delegate, itemId, chapterId)
            ?: delegate.content(itemId, chapterId)
}

/** 宿主内置默认 Downloader 实现（downloader 扩展点无插件实现时的兜底）。 */
class DefaultDownloader(
    private val context: Context,
    private val kernel: SasaKernel,
) : StandardExtensions.Downloader {
    override val displayName: String = "内置离线下载"

    override suspend fun download(item: MediaItem, chapters: List<Chapter>): Boolean {
        val source = DownloadCoordinator.findSource(kernel, item.sourceId) ?: return false
        if (chapters.isEmpty()) return false
        var allOk = true
        chapters.forEach { chapter ->
            if (!OfflineDownloadStore.downloadChapter(context, kernel, source, item, chapter)) {
                allOk = false
            }
        }
        return allOk
    }
}

/** downloader 扩展点消费方：优先使用挂在 HOST 上的插件实现，否则回退宿主默认实现。 */
object DownloadCoordinator {
    suspend fun download(
        context: Context,
        kernel: SasaKernel,
        item: MediaItem,
        chapters: List<Chapter>,
    ): Pair<Boolean, String> {
        val source = DownloadCoordinator.findSource(kernel, item.sourceId)
            ?: return Pair(false, "找不到内容源：${item.sourceId}")
        val hostId = OfflineDownloadStore.ownerHostId(kernel, source)
        val pluginDownloader = kernel.extensionsOf(
            hostId,
            StandardExtensions.DOWNLOADER.id,
            StandardExtensions.Downloader::class.java,
        ).firstOrNull()
        val downloader = pluginDownloader ?: DefaultDownloader(context, kernel)
        val ok = runCatching { downloader.download(item, chapters) }
            .onFailure { error ->
                if (error is CancellationException) throw error
                Diagnostics.error(
                    "download",
                    "task",
                    "下载任务失败：${item.title}：${ExceptionFormatter.summary(error)}",
                    error,
                    pluginId = hostId,
                )
            }
            .getOrDefault(false)
        return ok to downloader.displayName
    }

    fun findSource(kernel: SasaKernel, sourceId: String?): ContentSource? {
        if (sourceId.isNullOrBlank()) return null
        ContentType.entries.forEach { type ->
            kernel.sourcesOf(type).firstOrNull { it.id == sourceId }?.let { return it }
        }
        return null
    }
}

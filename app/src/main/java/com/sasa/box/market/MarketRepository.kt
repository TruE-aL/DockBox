package com.sasa.box.market

import android.content.Context
import android.util.Log
import com.sasa.box.diagnostics.DiagnosticLevel
import com.sasa.box.diagnostics.Diagnostics
import com.sasa.box.diagnostics.ExceptionFormatter
import com.sasa.box.kernel.loader.PluginInstaller
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

/**
 * 应用内插件市场数据层：多索引抓取、ETag/Last-Modified 缓存、插件包下载（强制 SHA-256）。
 *
 * 索引源配置存于 [MarketSettings]；缓存放 `cacheDir/market-cache/`，
 * 抓取失败时若存在旧缓存则回退缓存并给出 warning。
 */
object MarketRepository {

    private const val TAG = "DockBox/Market"
    private const val MAX_PACKAGE_BYTES = PluginInstaller.MAX_PACKAGE_BYTES

    private val http by lazy { MarketHttp() }

    data class CachedIndex(
        val body: String,
        val etag: String?,
        val lastModified: String?,
        val fromCache: Boolean,
    )

    suspend fun load(
        context: Context,
        forceRefresh: Boolean = false,
    ): MarketLoadResult = withContext(Dispatchers.IO) {
        val urls = MarketSettings.indexUrls(context)
        val allPlugins = mutableListOf<MarketPlugin>()
        val warnings = mutableListOf<String>()
        val sourceErrors = mutableListOf<String>()
        var anyFromCache = false
        urls.forEach { url ->
            val result = fetchSource(context, url, forceRefresh)
            if (result.body != null) {
                runCatching { MarketIndexParser.parse(result.body, url) }
                    .onSuccess { parsed ->
                        if (result.fromCache) anyFromCache = true
                        warnings += parsed.warnings.map { "[$url] $it" }
                        allPlugins += parsed.index.plugins
                    }
                    .onFailure { error ->
                        val summary = ExceptionFormatter.summary(error)
                        sourceErrors += "$url：$summary"
                        Diagnostics.error("market", "parse-index", "解析市场索引失败：$url", error)
                    }
            } else {
                val message = result.error ?: "加载失败"
                sourceErrors += "$url：$message"
                Diagnostics.log(
                    DiagnosticLevel.WARN,
                    "market",
                    "fetch-index",
                    "抓取市场索引失败：$url：$message",
                )
            }
        }
        val seen = mutableSetOf<String>()
        val dedup = allPlugins.filter { seen.add(it.id) }
        MarketLoadResult(
            plugins = dedup,
            warnings = warnings,
            sourceErrors = sourceErrors,
            fromCache = anyFromCache,
        )
    }

    private data class SourceFetch(
        val body: String? = null,
        val fromCache: Boolean = false,
        val error: String? = null,
    )

    private fun fetchSource(context: Context, url: String, forceRefresh: Boolean): SourceFetch {
        val cache = cacheFiles(context, url)
        val cachedBody = if (cache.json.isFile) runCatching { cache.json.readText() }.getOrNull() else null
        val meta = readMeta(context, cache.metaKey)
        val outcome = http.fetch(
            url = url,
            etag = if (forceRefresh) null else meta?.first,
            lastModified = if (forceRefresh) null else meta?.second,
        )
        if (outcome.notModified) {
            return if (cachedBody != null) {
                SourceFetch(body = cachedBody, fromCache = true)
            } else {
                SourceFetch(error = "服务器返回 304 但本地没有缓存")
            }
        }
        if (outcome.error != null) {
            return if (cachedBody != null) {
                Log.w(TAG, "索引 $url 抓取失败，使用缓存：${outcome.error}")
                SourceFetch(body = cachedBody, fromCache = true)
            } else {
                SourceFetch(error = outcome.error)
            }
        }
        val body = outcome.body.orEmpty()
        runCatching {
            cache.json.parentFile?.mkdirs()
            cache.json.writeText(body)
            writeMeta(context, cache.metaKey, outcome.etag, outcome.lastModified)
        }.onFailure { Log.w(TAG, "写入市场缓存失败：${it.message}") }
        return SourceFetch(body = body)
    }

    /** 下载一个市场插件包到临时目录，并强制校验 sha256。 */
    suspend fun downloadPackage(
        context: Context,
        plugin: MarketPlugin,
        onProgress: (downloaded: Long, total: Long) -> Unit = { _, _ -> },
    ): Result<File> = withContext(Dispatchers.IO) {
        if (plugin.sha256.isBlank()) {
            return@withContext Result.failure(IllegalStateException("市场条目缺少 sha256"))
        }
        if (!plugin.url.startsWith("https://") && !plugin.url.startsWith("http://")) {
            return@withContext Result.failure(IllegalStateException("插件下载地址无效：${plugin.url}"))
        }
        val dir = File(context.cacheDir, "market-downloads").apply { mkdirs() }
        val safeName = plugin.id.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val target = File(dir, "$safeName-${plugin.version}-${System.currentTimeMillis()}.sasap")
        val outcome = http.download(
            url = plugin.url,
            destination = target,
            expectedSha256 = plugin.sha256,
            maxBytes = MAX_PACKAGE_BYTES,
            onProgress = onProgress,
        )
        if (outcome.ok && outcome.file != null) {
            Result.success(outcome.file)
        } else {
            val message = outcome.error ?: "下载失败"
            Diagnostics.log(
                DiagnosticLevel.ERROR,
                "market",
                "download",
                "下载插件包失败 ${plugin.id} v${plugin.version}：$message",
                pluginId = plugin.id,
                pluginVersion = plugin.version,
            )
            Result.failure(IllegalStateException(message))
        }
    }

    private data class CacheFiles(val json: File, val metaKey: String)

    private fun cacheFiles(context: Context, url: String): CacheFiles {
        val hash = MessageDigest.getInstance("SHA-256")
            .digest(url.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
            .take(24)
        val dir = File(context.cacheDir, "market-cache").apply { mkdirs() }
        return CacheFiles(File(dir, "$hash.json"), "meta:$hash")
    }

    private fun readMeta(context: Context, key: String): Pair<String?, String?>? {
        val prefs = context.getSharedPreferences("dockbox_market_cache", Context.MODE_PRIVATE)
        val etag = prefs.getString("$key:etag", null)
        val lastModified = prefs.getString("$key:last-modified", null)
        if (etag == null && lastModified == null) return null
        return etag to lastModified
    }

    private fun writeMeta(context: Context, key: String, etag: String?, lastModified: String?) {
        context.getSharedPreferences("dockbox_market_cache", Context.MODE_PRIVATE)
            .edit()
            .putString("$key:etag", etag)
            .putString("$key:last-modified", lastModified)
            .apply()
    }
}

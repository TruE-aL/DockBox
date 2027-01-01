package com.sasa.box.market

import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/** 市场索引 HTTP 抓取与插件包下载（纯 JVM + OkHttp，可用本地 HTTP 服务单测）。 */
class MarketHttp(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .build(),
) {

    data class FetchOutcome(
        val body: String? = null,
        val etag: String? = null,
        val lastModified: String? = null,
        val notModified: Boolean = false,
        val error: String? = null,
    )

    data class DownloadOutcome(
        val file: File? = null,
        val sha256: String? = null,
        val error: String? = null,
    ) {
        val ok: Boolean get() = file != null
    }

    /** 带 ETag / Last-Modified 条件请求拉取索引文本。 */
    fun fetch(url: String, etag: String?, lastModified: String?): FetchOutcome {
        return runCatching {
            val builder = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .header("Accept", "application/json, text/plain, */*")
            if (!etag.isNullOrBlank()) builder.header("If-None-Match", etag)
            if (!lastModified.isNullOrBlank()) builder.header("If-Modified-Since", lastModified)
            client.newCall(builder.build()).execute().use { response ->
                when {
                    response.code == 304 -> FetchOutcome(
                        notModified = true,
                        etag = response.header("ETag") ?: etag,
                        lastModified = response.header("Last-Modified") ?: lastModified,
                    )
                    !response.isSuccessful -> FetchOutcome(error = "HTTP ${response.code}")
                    else -> FetchOutcome(
                        body = response.body.string(),
                        etag = response.header("ETag"),
                        lastModified = response.header("Last-Modified"),
                    )
                }
            }
        }.getOrElse { error ->
            FetchOutcome(error = "请求失败：${error.message ?: error.javaClass.simpleName}")
        }
    }

    /**
     * 下载插件包到 [destination]，强制校验 SHA-256。
     * 失败或哈希不匹配时会删除半成品文件。
     */
    fun download(
        url: String,
        destination: File,
        expectedSha256: String,
        maxBytes: Long,
        onProgress: (downloaded: Long, total: Long) -> Unit = { _, _ -> },
    ): DownloadOutcome {
        if (expectedSha256.isBlank()) {
            return DownloadOutcome(error = "市场插件缺少 sha256，拒绝下载")
        }
        return runCatching {
            destination.parentFile?.mkdirs()
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .build()
            var total = -1L
            var downloaded = 0L
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return DownloadOutcome(error = "下载失败：HTTP ${response.code}")
                }
                response.header("Content-Length")?.toLongOrNull()?.let { total = it }
                if (total > maxBytes) {
                    return DownloadOutcome(error = "插件包超过大小上限（${maxBytes / 1024 / 1024}MB）")
                }
                response.body.byteStream().use { input ->
                    destination.outputStream().use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val n = input.read(buffer)
                            if (n <= 0) break
                            downloaded += n
                            if (downloaded > maxBytes) {
                                return DownloadOutcome(error = "插件包超过大小上限（${maxBytes / 1024 / 1024}MB）")
                            }
                            output.write(buffer, 0, n)
                            onProgress(downloaded, total)
                        }
                    }
                }
            }
            val actual = sha256File(destination)
            if (!actual.equals(expectedSha256.trim(), ignoreCase = true)) {
                destination.delete()
                DownloadOutcome(error = "SHA-256 校验失败：期望 $expectedSha256，实际 $actual")
            } else {
                DownloadOutcome(file = destination, sha256 = actual)
            }
        }.getOrElse { error ->
            runCatching { destination.delete() }
            DownloadOutcome(error = "下载失败：${error.message ?: error.javaClass.simpleName}")
        }
    }

    companion object {
        const val USER_AGENT = "DockBox/0.1 PluginMarket"

        fun sha256File(file: File): String {
            val md = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(8192)
                while (true) {
                    val n = input.read(buffer)
                    if (n <= 0) break
                    md.update(buffer, 0, n)
                }
            }
            return md.digest().joinToString("") { "%02x".format(it) }
        }
    }
}

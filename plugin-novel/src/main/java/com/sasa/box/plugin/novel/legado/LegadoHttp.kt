package com.sasa.box.plugin.novel.legado

import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.nio.charset.Charset
import java.util.concurrent.TimeUnit

data class LegadoHttpResult(
    val url: String,
    val body: String,
    val bytes: ByteArray,
    val code: Int,
    val headers: Map<String, String>,
    val headerList: List<Pair<String, String>>,
)

internal class LegadoHttpClient(
    private val onCookies: (host: String, cookies: List<String>) -> Unit,
) {
    private val cookieJar = object : CookieJar {
        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            if (cookies.isNotEmpty()) {
                onCookies(url.host, cookies.map { "${it.name}=${it.value}" })
            }
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> = emptyList()
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .cookieJar(cookieJar)
        .build()

    fun execute(
        method: String,
        url: String,
        headers: Map<String, String>,
        bodyBytes: ByteArray?,
        bodyMediaType: String?,
        optionCharset: String?,
        timeoutMs: Long?,
        followRedirects: Boolean = true,
    ): LegadoHttpResult {
        val builder = Request.Builder().url(url)
        var hasUserAgent = false
        for ((key, value) in headers) {
            if (key.equals("proxy", true)) continue
            if (key.equals("User-Agent", true)) hasUserAgent = true
            builder.header(key, value)
        }
        if (!hasUserAgent) builder.header("User-Agent", LegadoJsApi.DEFAULT_UA)

        val upperMethod = method.uppercase()
        when (upperMethod) {
            "POST" -> {
                val bytes = bodyBytes ?: ByteArray(0)
                val mediaType = bodyMediaType ?: "application/octet-stream"
                builder.post(bytes.toRequestBody(mediaType.toMediaTypeOrNull()))
            }

            "HEAD" -> builder.head()
            else -> builder.get()
        }

        val request = builder.build()
        val timeoutClient = if ((timeoutMs != null && timeoutMs > 0) || !followRedirects) {
            client.newBuilder().apply {
                if (timeoutMs != null && timeoutMs > 0) {
                    callTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                    readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                }
                if (!followRedirects) {
                    followRedirects(false)
                    followSslRedirects(false)
                }
            }.build()
        } else {
            client
        }
        timeoutClient.newCall(request).execute().use { response ->
            val bytes = response.body.bytes()
            val headerList = ArrayList<Pair<String, String>>()
            val headerMap = LinkedHashMap<String, String>()
            for (name in response.headers.names()) {
                val values = response.headers.values(name)
                if (values.isNotEmpty()) {
                    headerMap[name] = values.joinToString("; ")
                }
                values.forEach { headerList.add(name to it) }
            }
            val contentType = response.header("Content-Type")
            val charset = resolveCharset(optionCharset, contentType, bytes)
            val body = String(bytes, charset)
            return LegadoHttpResult(
                url = response.request.url.toString(),
                body = body,
                bytes = bytes,
                code = response.code,
                headers = headerMap,
                headerList = headerList,
            )
        }
    }

    private fun resolveCharset(optionCharset: String?, contentType: String?, bytes: ByteArray): Charset {
        val fromOption = optionCharset?.trim()?.takeIf { it.isNotEmpty() && !it.equals("escape", true) }
        val fromHeader = contentType?.let {
            Regex("charset\\s*=\\s*([^;\\s]+)", RegexOption.IGNORE_CASE)
                .find(it)?.groupValues?.get(1)?.trim('"', '\'')
        }
        val fromMeta = detectHtmlMetaCharset(bytes)
        for (name in listOf(fromOption, fromHeader, fromMeta)) {
            if (name.isNullOrBlank()) continue
            val normalized = if (name.equals("gb2312", true)) "GBK" else name
            val charset = runCatching { Charset.forName(normalized) }.getOrNull()
            if (charset != null) return charset
        }
        return Charsets.UTF_8
    }

    private fun detectHtmlMetaCharset(bytes: ByteArray): String? {
        val limit = minOf(bytes.size, 4096)
        val head = String(bytes, 0, limit, Charsets.ISO_8859_1).lowercase()
        if (!head.contains("<meta") && !head.contains("<?xml")) return null
        Regex("charset\\s*=\\s*[\"']?\\s*([a-z0-9_\\-]+)").find(head)?.let {
            return it.groupValues[1]
        }
        return null
    }

    companion object {
        fun isNetworkError(e: Throwable): Boolean = e is IOException
    }
}

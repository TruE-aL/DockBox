package com.sasa.box.plugin.novel.legado

import com.google.gson.JsonParser
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.SimpleTimeZone
import java.util.TimeZone
import java.util.UUID

/** 对齐 Legado StrResponse，同时暴露属性与方法的写法。 */
class LegadoJsResponse(
    val url: String,
    val body: String?,
    val code: Int = 200,
    val headerMap: Map<String, String> = emptyMap(),
) {
    @Suppress("unused")
    val statusCode: Int get() = code
    @Suppress("unused")
    val responseBody: String? get() = body

    fun url(): String = url
    fun body(): String? = body
    fun code(): Int = code
    fun status(): Int = code
    fun statusCode(): Int = code
    fun message(): String = if (code in 200..299) "OK" else "HTTP $code"
    fun isSuccessful(): Boolean = code in 200..299
    fun headers(): Map<String, String> = headerMap
    fun header(name: String): String? =
        headerMap.entries.firstOrNull { it.key.equals(name, true) }?.value

    fun cookies(): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        val setCookie = headerMap.entries.firstOrNull { it.key.equals("Set-Cookie", true) }?.value
        if (!setCookie.isNullOrBlank()) {
            setCookie.split(';').forEach { part ->
                val kv = part.trim().split('=', limit = 2)
                if (kv.size == 2 && kv[0].isNotBlank()) result[kv[0].trim()] = kv[1]
            }
        }
        return result
    }

    override fun toString(): String = "Response(url=$url, code=$code)"
}

class LegadoCookieApi(private val runtime: LegadoSourceRuntime) {
    fun getCookie(tag: String): String = runtime.getCookie(tag)
    fun getCookie(tag: String, key: String?): String =
        if (key != null) runtime.getCookieKey(tag, key) else runtime.getCookie(tag)

    fun setCookie(url: String, cookie: String?) = runtime.setCookie(url, cookie)
    fun replaceCookie(url: String, cookie: String) = runtime.replaceCookie(url, cookie)
    fun removeCookie(url: String) = runtime.removeCookie(url)
    fun clear() = runtime.clearCookies()
    fun cookieToMap(cookie: String): MutableMap<String, String> = runtime.cookieToMap(cookie)
    fun mapToCookie(cookieMap: Map<String, String>?): String? = runtime.mapToCookie(cookieMap)
}

class LegadoCacheApi(private val runtime: LegadoSourceRuntime) {
    fun get(key: String): String? = runtime.cacheGet(key)
    fun put(key: String, value: Any?) = runtime.cachePut(key, value?.toString().orEmpty(), 0)
    fun put(key: String, value: Any?, saveTime: Int) =
        runtime.cachePut(key, value?.toString().orEmpty(), saveTime)

    fun delete(key: String) = runtime.cacheDelete(key)
    fun getInt(key: String): Int? = runtime.cacheGet(key)?.toIntOrNull()
    fun getLong(key: String): Long? = runtime.cacheGet(key)?.toLongOrNull()
    fun getDouble(key: String): Double? = runtime.cacheGet(key)?.toDoubleOrNull()
}

class LegadoInfoMap(private val runtime: LegadoSourceRuntime) {
    private val map: MutableMap<String, String> = runtime.infoMapStore()
    private var saveTime = 0

    fun get(): MutableMap<String, String> = map
    fun get(key: String): String? = map[key]
    fun put(key: String, value: String?): String? = map.put(key, value.orEmpty())
    fun remove(key: String): String? = map.remove(key)
    fun clear() = map.clear()
    fun set(value: Map<String, String>) {
        map.clear()
        map.putAll(value)
    }

    fun save() = save(0, true)
    fun save(time: Int) = save(time, true)
    fun save(time: Int, need: Boolean) {
        saveTime = time
        if (need) runtime.saveInfoMap()
    }

    fun saveNow() {
        runtime.saveInfoMap()
    }
}

/**
 * 暴露给 JS 的 `java` 对象。所有会被脚本调用的方法都显式声明重载，
 * 因为 Kotlin 默认参数不会生成 Java 可见的 overload 方法。
 */
class LegadoJsApi(
    private val rule: LegadoAnalyzeRule,
    private val runtime: LegadoSourceRuntime,
) {
    fun getString(ruleStr: String): String = rule.getString(ruleStr)
    fun getString(ruleStr: String, content: Any?): String = rule.getString(ruleStr, content)
    fun getStringList(ruleStr: String): List<String>? = rule.getStringList(ruleStr)
    fun getStringList(ruleStr: String, content: Any?): List<String>? =
        rule.getStringList(ruleStr, content)

    fun getElement(ruleStr: String): Any? = rule.getElement(ruleStr)
    fun getElements(ruleStr: String): List<Any> = rule.getElements(ruleStr)
    fun setContent(content: Any?): LegadoAnalyzeRule {
        rule.setContent(content)
        return rule
    }

    fun setContent(content: Any?, baseUrl: String?): LegadoAnalyzeRule {
        rule.setContent(content, baseUrl)
        return rule
    }

    fun setBaseUrl(baseUrl: String?): LegadoAnalyzeRule {
        rule.setBaseUrl(baseUrl)
        return rule
    }

    fun get(key: String): String = rule.get(key)
    fun put(key: String, value: Any?): String = rule.put(key, value?.toString().orEmpty())

    fun getSource(): LegadoBookSource? = rule.source
    fun getTag(): String? = rule.getTag()

    // ---------------- 网络 ----------------

    fun ajax(url: Any): String? = ajax(url, null)

    fun ajax(url: Any, callTimeout: Any?): String? {
        val urlStr = if (url is List<*>) url.firstOrNull()?.toString().orEmpty() else url.toString()
        return runtime.ajax(urlStr, rule, toLong(callTimeout))
    }

    fun ajaxAll(urlList: Any): Array<LegadoJsResponse> = ajaxAll(urlList, false)

    fun ajaxAll(urlList: Any, skipRateLimit: Boolean): Array<LegadoJsResponse> =
        runtime.ajaxAll(toStringList(urlList))

    fun ajaxTestAll(urlList: Any, timeout: Int): Array<LegadoJsResponse> =
        ajaxTestAll(urlList, timeout, false)

    fun ajaxTestAll(urlList: Any, timeout: Int, skipRateLimit: Boolean): Array<LegadoJsResponse> =
        runtime.ajaxAll(toStringList(urlList), timeout.toLong())

    fun connect(urlStr: String): LegadoJsResponse = runtime.connect(urlStr, null, null)

    fun connect(urlStr: String, header: String?): LegadoJsResponse =
        connect(urlStr, header, null)

    fun connect(urlStr: String, header: String?, callTimeout: Long?): LegadoJsResponse =
        runtime.connect(urlStr, parseHeaderText(header), callTimeout)

    fun get(urlStr: String, headers: Any?): LegadoJsResponse =
        runtime.jsRequest(urlStr, "GET", null, toHeaderMap(headers), null)

    fun get(urlStr: String, headers: Any?, timeout: Int?): LegadoJsResponse =
        runtime.jsRequest(urlStr, "GET", null, toHeaderMap(headers), timeout)

    fun head(urlStr: String, headers: Any?): LegadoJsResponse =
        runtime.jsRequest(urlStr, "HEAD", null, toHeaderMap(headers), null)

    fun head(urlStr: String, headers: Any?, timeout: Int?): LegadoJsResponse =
        runtime.jsRequest(urlStr, "HEAD", null, toHeaderMap(headers), timeout)

    fun post(urlStr: String, body: String, headers: Any?): LegadoJsResponse =
        runtime.jsRequest(urlStr, "POST", body, toHeaderMap(headers), null)

    fun post(urlStr: String, body: String, headers: Any?, timeout: Int?): LegadoJsResponse =
        runtime.jsRequest(urlStr, "POST", body, toHeaderMap(headers), timeout)

    fun webView(html: String?, url: String?, js: String?): String? {
        runtime.log("webView 在当前环境不可用，已退回普通请求")
        return null
    }

    fun webView(html: String?, url: String?, js: String?, cacheFirst: Boolean): String? =
        webView(html, url, js)

    fun webViewGetSource(
        html: String?,
        url: String?,
        js: String?,
        sourceRegex: String,
    ): String? = webView(html, url, js)

    fun startBrowser(url: String, title: String) {
        runtime.log("startBrowser 不可用: $title $url")
    }

    fun startBrowser(url: String, title: String, html: String?) {
        runtime.log("startBrowser 不可用: $title $url")
    }

    fun importScript(path: String): String = runtime.importScript(path)

    fun cacheFile(urlStr: String): String = runtime.cacheFile(urlStr, 0)
    fun cacheFile(urlStr: String, saveTime: Int): String = runtime.cacheFile(urlStr, saveTime)

    fun downloadFile(url: String): String = runtime.downloadFile(url)

    fun readTxtFile(path: String): String = runtime.readTxtFile(path, null)
    fun readTxtFile(path: String, charsetName: String): String = runtime.readTxtFile(path, charsetName)

    fun deleteFile(path: String): Boolean = runtime.deleteFile(path)

    fun getCookie(tag: String): String = runtime.getCookie(tag)
    fun getCookie(tag: String, key: String?): String =
        if (key != null) runtime.getCookieKey(tag, key) else runtime.getCookie(tag)

    // ---------------- 编码 / 字符串 ----------------

    fun strToBytes(str: String): ByteArray = str.toByteArray(Charsets.UTF_8)
    fun strToBytes(str: String, charset: String): ByteArray = str.toByteArray(charset(charset))
    fun bytesToStr(bytes: ByteArray): String = String(bytes, Charsets.UTF_8)
    fun bytesToStr(bytes: ByteArray, charset: String): String = String(bytes, charset(charset))

    fun base64Decode(str: String): String = LegadoEncoding.base64Decode(str)
    fun base64Decode(str: String?, charset: String): String =
        if (str == null) "" else LegadoEncoding.base64Decode(str, charset)

    fun base64Decode(str: String, flags: Int): String = LegadoEncoding.base64Decode(str, flags)
    fun base64Encode(str: String): String = LegadoEncoding.base64Encode(str)
    fun base64Encode(str: String, flags: Int): String = LegadoEncoding.base64Encode(str, flags)
    fun base64Encode(bytes: ByteArray): String = LegadoEncoding.base64Encode(bytes)
    fun base64Encode(bytes: ByteArray, flags: Int): String = LegadoEncoding.base64Encode(bytes, flags)

    fun base64DecodeToByteArray(str: String): ByteArray? =
        runCatching { LegadoBase64.decode(str) }.getOrNull()

    fun base64DecodeToByteArray(str: String, flags: Int): ByteArray? =
        runCatching { LegadoBase64.decode(str, flags) }.getOrNull()

    fun hexEncodeToString(utf8: String): String = LegadoEncoding.toHex(utf8.toByteArray())
    fun hexDecodeToString(hex: String): String =
        runCatching { String(LegadoEncoding.fromHex(hex), Charsets.UTF_8) }.getOrDefault(hex)

    fun hexDecodeToByteArray(hex: String): ByteArray? =
        runCatching { LegadoEncoding.fromHex(hex) }.getOrNull()

    fun encodeURI(str: String): String = LegadoEncoding.encodeURI(str)
    fun encodeURI(str: String, enc: String): String = LegadoEncoding.encodeURI(str, enc)

    fun md5Encode(str: String): String = LegadoEncoding.md5(str)
    fun md5Encode16(str: String): String = LegadoEncoding.md5_16(str)

    fun digestHex(data: String, algorithm: String): String =
        LegadoEncoding.toHex(LegadoEncoding.digest(algorithm, data.toByteArray()))

    fun digestBase64Str(data: String, algorithm: String): String =
        LegadoBase64.encode(LegadoEncoding.digest(algorithm, data.toByteArray()))

    fun HMacHex(data: String, algorithm: String, key: String): String =
        LegadoEncoding.toHex(LegadoEncoding.hmac(algorithm, key.toByteArray(), data.toByteArray()))

    fun HMacBase64(data: String, algorithm: String, key: String): String =
        LegadoBase64.encode(LegadoEncoding.hmac(algorithm, key.toByteArray(), data.toByteArray()))

    // ---------------- 加解密 ----------------

    fun createSymmetricCrypto(
        transformation: String,
        key: ByteArray,
    ): LegadoSymmetricCrypto = LegadoSymmetricCrypto(transformation, key)

    fun createSymmetricCrypto(
        transformation: String,
        key: ByteArray?,
        iv: ByteArray?,
    ): LegadoSymmetricCrypto {
        val crypto = LegadoSymmetricCrypto(transformation, key)
        return if (iv != null && iv.isNotEmpty()) crypto.setIv(iv) else crypto
    }

    fun createSymmetricCrypto(
        transformation: String,
        key: String,
    ): LegadoSymmetricCrypto = LegadoSymmetricCrypto(transformation, key.toByteArray())

    fun createSymmetricCrypto(
        transformation: String,
        key: String,
        iv: String?,
    ): LegadoSymmetricCrypto =
        createSymmetricCrypto(transformation, key.toByteArray(), iv?.toByteArray())

    fun createAsymmetricCrypto(transformation: String): LegadoAsymmetricCrypto =
        LegadoAsymmetricCrypto(transformation)

    fun createSign(algorithm: String): LegadoSign = LegadoSign(algorithm)

    fun aesDecodeToString(str: String, key: String, transformation: String, iv: String): String? =
        runCatching { createSymmetricCrypto(transformation, key, iv).decryptStr(str) }.getOrNull()

    fun aesDecodeToByteArray(
        str: String,
        key: String,
        transformation: String,
        iv: String,
    ): ByteArray? = runCatching { createSymmetricCrypto(transformation, key, iv).decrypt(str) }
        .getOrNull()

    fun aesEncodeToString(
        data: String,
        key: String,
        transformation: String,
        iv: String,
    ): String? = runCatching {
        String(createSymmetricCrypto(transformation, key, iv).encrypt(data))
    }.getOrNull()

    fun aesEncodeToByteArray(
        data: String,
        key: String,
        transformation: String,
        iv: String,
    ): ByteArray? = runCatching { createSymmetricCrypto(transformation, key, iv).encrypt(data) }
        .getOrNull()

    fun aesEncodeToBase64String(
        data: String,
        key: String,
        transformation: String,
        iv: String,
    ): String? = runCatching { createSymmetricCrypto(transformation, key, iv).encryptBase64(data) }
        .getOrNull()

    fun aesEncodeArgsBase64Str(
        data: String,
        key: String,
        mode: String,
        padding: String,
        iv: String,
    ): String? = runCatching {
        LegadoSymmetricCrypto("AES/$mode/$padding", key.toByteArray()).apply {
            if (iv.isNotEmpty()) setIv(iv.toByteArray())
        }.encryptBase64(data)
    }.getOrNull()

    fun aesDecodeArgsBase64Str(
        data: String,
        key: String,
        mode: String,
        padding: String,
        iv: String,
    ): String? = runCatching {
        LegadoSymmetricCrypto("AES/$mode/$padding", LegadoBase64.decode(key)).apply {
            if (iv.isNotEmpty()) setIv(LegadoBase64.decode(iv))
        }.decryptStr(data)
    }.getOrNull()

    fun desDecodeToString(data: String, key: String, transformation: String, iv: String): String? =
        runCatching { createSymmetricCrypto(transformation, key, iv).decryptStr(data) }.getOrNull()

    fun desEncodeToString(data: String, key: String, transformation: String, iv: String): String? =
        runCatching { String(createSymmetricCrypto(transformation, key, iv).encrypt(data)) }
            .getOrNull()

    fun desEncodeToBase64String(
        data: String,
        key: String,
        transformation: String,
        iv: String,
    ): String? = runCatching { createSymmetricCrypto(transformation, key, iv).encryptBase64(data) }
        .getOrNull()

    fun tripleDESDecodeStr(
        data: String,
        key: String,
        mode: String,
        padding: String,
        iv: String,
    ): String? = runCatching {
        createSymmetricCrypto("DESede/$mode/$padding", key, iv).decryptStr(data)
    }.getOrNull()

    fun tripleDESEncodeBase64Str(
        data: String,
        key: String,
        mode: String,
        padding: String,
        iv: String,
    ): String? = runCatching {
        createSymmetricCrypto("DESede/$mode/$padding", key, iv).encryptBase64(data)
    }.getOrNull()

    // ---------------- 时间 / 杂项 ----------------

    fun timeFormat(time: Long): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(time))

    fun timeFormatUTC(time: Long, pattern: String, sh: Int): String? =
        SimpleDateFormat(pattern, Locale.getDefault()).run {
            timeZone = SimpleTimeZone(sh, "UTC")
            format(Date(time))
        }

    fun htmlFormat(str: String): String = LegadoHtmlFormatter.formatKeepImg(str)

    fun randomUUID(): String = UUID.randomUUID().toString()

    fun androidId(): String = "dockbox"

    fun getWebViewUA(): String = DEFAULT_UA

    fun toURL(urlStr: String): LegadoJsUrl = LegadoJsUrl(urlStr)

    fun toURL(url: String, baseUrl: String?): LegadoJsUrl = LegadoJsUrl(url, baseUrl)

    fun log(msg: Any?): Any? {
        runtime.log(msg.toString())
        return msg
    }

    fun logType(any: Any?) {
        runtime.log(any?.javaClass?.name ?: "null")
    }

    fun toast(msg: Any?) {
        runtime.log(msg.toString())
    }

    fun longToast(msg: Any?) {
        runtime.log(msg.toString())
    }

    fun getThemeMode(): String = "light"

    fun getReadBookConfig(): String = "{}"

    fun toNumChapter(s: String?): String? {
        if (s == null) return null
        val match = Regex("(第)(.+?)(章)").find(s) ?: return s
        return match.groupValues[1] + match.groupValues[2] + match.groupValues[3]
    }

    private fun charset(name: String): java.nio.charset.Charset =
        runCatching { java.nio.charset.Charset.forName(name) }.getOrDefault(Charsets.UTF_8)

    private fun toLong(value: Any?): Long? = when (value) {
        null -> null
        is Number -> value.toLong()
        else -> value.toString().toLongOrNull()
    }

    private fun toStringList(value: Any?): List<String> = when (value) {
        is Array<*> -> value.mapNotNull { it?.toString() }
        is Iterable<*> -> value.mapNotNull { it?.toString() }
        else -> emptyList()
    }

    private fun toHeaderMap(value: Any?): Map<String, String>? = when (value) {
        null -> null
        is Map<*, *> -> value.entries.associate { (k, v) -> k.toString() to v.toString() }
        is String -> parseHeaderText(value)
        else -> null
    }

    private fun parseHeaderText(value: String?): Map<String, String>? {
        if (value.isNullOrBlank()) return null
        return runCatching {
            JsonParser.parseString(value).asJsonObject.entrySet().associate { (k, v) ->
                k to v.takeUnless { it.isJsonNull }?.asString.orEmpty()
            }
        }.getOrNull()
    }

    companion object {
        const val DEFAULT_UA =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/120.0.0.0 Mobile Safari/537.36"
    }
}

package com.sasa.box.plugin.novel.legado

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.sasa.box.kernel.plugin.PluginContext
import java.io.File
import java.nio.charset.Charset

/**
 * 单个书源的运行期状态：变量、Cookie、缓存、infoMap、JS 引擎与 HTTP 客户端。
 * 通过 [PluginContext] 配置键做轻量持久化，重启后恢复书源变量 / Cookie / 缓存 / 发现页状态。
 */
class LegadoSourceRuntime(
    private val pluginContext: PluginContext,
    val source: LegadoBookSource,
) {
    private val hash: String = LegadoEncoding.md5(source.bookSourceUrl + "|" + source.bookSourceName)

    val js = LegadoJsEngine(this)
    val cookieApi = LegadoCookieApi(this)
    val cacheApi = LegadoCacheApi(this)
    val infoMapBinding by lazy { LegadoInfoMap(this) }

    internal val httpClient = LegadoHttpClient { host, cookies ->
        mergeCookiesFromJar(host, cookies)
    }

    private val sourceVariables: MutableMap<String, String> = loadStringMap(configKey("vars"))
    private val bookVariables: MutableMap<String, MutableMap<String, String>> = loadNestedMap(configKey("bookvars"))
    private val chapterVariables: MutableMap<String, MutableMap<String, String>> = loadNestedMap(configKey("chaptervars"))
    private val cookies: MutableMap<String, String> = loadStringMap(configKey("cookies"))
    private val cacheStore: MutableMap<String, CacheEntry> = loadCache(configKey("cache"))
    private val infoStore: MutableMap<String, String> = loadStringMap(configKey("info"))

    private val books: MutableMap<String, LegadoBook> = HashMap()
    private val chapters: MutableMap<String, LegadoChapter> = HashMap()
    private val chapterLists: MutableMap<String, MutableList<LegadoChapter>> = HashMap()

    var onRefreshBookInfo: ((LegadoBook) -> Unit)? = null

    private data class CacheEntry(val value: String, val expireAt: Long)

    // ---------------- 变量 ----------------

    fun putSourceVariable(key: String, value: String) {
        sourceVariables[key] = value
        saveStringMap(configKey("vars"), sourceVariables)
    }

    fun getSourceVariable(key: String): String? = sourceVariables[key]

    fun getOrCreateBook(bookUrl: String): LegadoBook {
        return books.getOrPut(bookUrl) {
            LegadoBook().apply {
                this.bookUrl = bookUrl
                variableMap.putAll(bookVariables[bookUrl].orEmpty())
                onVariableChange = {
                    bookVariables[bookUrl] = HashMap(variableMap)
                    saveNestedMap(configKey("bookvars"), bookVariables)
                }
            }
        }
    }

    fun getOrCreateChapter(book: LegadoBook, chapterUrl: String): LegadoChapter {
        return chapters.getOrPut(book.bookUrl + "\u0000" + chapterUrl) {
            LegadoChapter(book.bookUrl, book.tocUrl).apply {
                url = chapterUrl
                variableMap.putAll(chapterVariables[chapterUrl].orEmpty())
                onVariableChange = {
                    chapterVariables[chapterUrl] = HashMap(variableMap)
                    saveNestedMap(configKey("chaptervars"), chapterVariables)
                }
            }
        }
    }

    fun storeChapterList(bookUrl: String, list: List<LegadoChapter>) {
        chapterLists[bookUrl] = list.toMutableList()
        list.forEach { chapters[bookUrl + "\u0000" + it.url] = it }
    }

    fun chapterListOf(bookUrl: String): List<LegadoChapter>? = chapterLists[bookUrl]

    fun chapterOf(bookUrl: String, chapterUrl: String): LegadoChapter? =
        chapters[bookUrl + "\u0000" + chapterUrl]

    fun refreshBookInfo(book: LegadoBook?) {
        if (book != null) onRefreshBookInfo?.invoke(book)
    }

    // ---------------- Cookie ----------------

    fun getCookie(tag: String): String {
        val domain = normalizeDomain(tag)
        return cookies[domain].orEmpty()
    }

    fun getCookieKey(tag: String, key: String): String = runtimeCookieMap(tag)[key].orEmpty()

    fun setCookie(url: String, cookie: String?) {
        val domain = normalizeDomain(url)
        if (domain.isEmpty()) return
        if (cookie.isNullOrBlank()) {
            cookies.remove(domain)
        } else {
            cookies[domain] = cookie
        }
        saveStringMap(configKey("cookies"), cookies)
    }

    fun replaceCookie(url: String, cookie: String) = setCookie(url, cookie)

    fun removeCookie(url: String) = setCookie(url, null)

    fun clearCookies() {
        cookies.clear()
        saveStringMap(configKey("cookies"), cookies)
    }

    fun cookieToMap(cookie: String): MutableMap<String, String> {
        val map = LinkedHashMap<String, String>()
        cookie.split(';').forEach { part ->
            val kv = part.trim().split('=', limit = 2)
            if (kv.size == 2 && kv[0].isNotBlank()) map[kv[0].trim()] = kv[1].trim()
        }
        return map
    }

    fun mapToCookie(cookieMap: Map<String, String>?): String? {
        if (cookieMap.isNullOrEmpty()) return null
        return cookieMap.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    fun mergeCookies(vararg cookieStrings: String?): String? {
        val map = LinkedHashMap<String, String>()
        for (cookie in cookieStrings) {
            if (cookie.isNullOrBlank()) continue
            map.putAll(cookieToMap(cookie))
        }
        return mapToCookie(map)
    }

    fun runtimeCookieMap(tag: String): MutableMap<String, String> = cookieToMap(getCookie(tag))

    fun saveSetCookieHeaders(headerList: List<Pair<String, String>>) {
        // OkHttp 的 CookieJar 已通过 saveFromResponse 写入；此处保留兼容入口
    }

    private fun mergeCookiesFromJar(host: String, newCookies: List<String>) {
        if (!source.isEnabledCookieJar()) return
        val domain = normalizeDomain(host)
        if (domain.isEmpty()) return
        val merged = runtimeCookieMap(domain)
        for (cookie in newCookies) {
            val kv = cookie.split('=', limit = 2)
            if (kv.size == 2 && kv[0].isNotBlank()) merged[kv[0].trim()] = kv[1]
        }
        mapToCookie(merged)?.let {
            cookies[domain] = it
            saveStringMap(configKey("cookies"), cookies)
        }
    }

    // ---------------- 缓存 ----------------

    fun cacheGet(key: String): String? {
        val entry = cacheStore[key] ?: return null
        if (entry.expireAt > 0 && entry.expireAt < System.currentTimeMillis()) {
            cacheStore.remove(key)
            saveCache(configKey("cache"), cacheStore)
            return null
        }
        return entry.value
    }

    fun cachePut(key: String, value: String, saveTimeSeconds: Int) {
        val expire = if (saveTimeSeconds > 0) {
            System.currentTimeMillis() + saveTimeSeconds * 1000L
        } else {
            0L
        }
        cacheStore[key] = CacheEntry(value, expire)
        saveCache(configKey("cache"), cacheStore)
    }

    fun cacheDelete(key: String) {
        cacheStore.remove(key)
        saveCache(configKey("cache"), cacheStore)
    }

    // ---------------- infoMap ----------------

    fun infoMapStore(): MutableMap<String, String> = infoStore

    fun saveInfoMap() {
        saveStringMap(configKey("info"), infoStore)
    }

    // ---------------- JS 绑定 ----------------

    fun log(message: String) {
        runCatching { pluginContext.log("host.novel", "[${source.bookSourceName}] $message") }
    }

    fun evalJs(
        jsStr: String,
        rule: LegadoAnalyzeRule,
        result: Any?,
        extraBindings: Map<String, Any?>? = null,
    ): Any? {
        val bindings = HashMap<String, Any?>()
        bindings["java"] = LegadoJsApi(rule, this)
        bindings["source"] = source
        bindings["book"] = rule.ruleData as? LegadoBook
        bindings["chapter"] = rule.chapter
        bindings["result"] = result
        bindings["baseUrl"] = rule.baseUrl
        bindings["src"] = rule.content
        bindings["title"] = rule.chapter?.title
        bindings["nextChapterUrl"] = rule.nextChapterUrl
        bindings["cookie"] = cookieApi
        bindings["cache"] = cacheApi
        bindings["infoMap"] = infoMapBinding
        if (extraBindings != null) bindings.putAll(extraBindings)
        return js.eval(jsStr, bindings)
    }

    // ---------------- JS 网络能力 ----------------

    fun ajax(urlStr: String, rule: LegadoAnalyzeRule?, callTimeout: Long? = null): String? {
        return runCatching {
            LegadoAnalyzeUrl(
                mUrl = urlStr,
                source = source,
                ruleData = rule?.ruleData,
                chapter = rule?.chapter,
                runtime = this,
                callTimeout = callTimeout,
            ).getStrResponse().body
        }.getOrElse {
            log("ajax 失败: ${it.message}")
            it.stackTraceToString()
        }
    }

    fun connect(
        urlStr: String,
        headers: Map<String, String>? = null,
        callTimeout: Long? = null,
    ): LegadoJsResponse {
        return runCatching {
            val merged = LinkedHashMap<String, String>(source.parsedHeaders)
            headers?.let { merged.putAll(it) }
            val result = LegadoAnalyzeUrl(
                mUrl = urlStr,
                source = source,
                runtime = this,
                callTimeout = callTimeout,
                headerMapF = merged,
            ).getStrResponse()
            LegadoJsResponse(result.url, result.body, result.code, result.headers)
        }.getOrElse {
            LegadoJsResponse(urlStr, it.stackTraceToString(), 500)
        }
    }

    fun ajaxAll(urlList: List<String>, timeoutMs: Long? = null): Array<LegadoJsResponse> {
        return urlList.map { url ->
            connect(url, null, timeoutMs)
        }.toTypedArray()
    }

    fun jsRequest(
        urlStr: String,
        method: String,
        body: String?,
        headers: Map<String, String>?,
        timeoutMs: Int?,
    ): LegadoJsResponse {
        val merged = LinkedHashMap<String, String>(source.parsedHeaders)
        headers?.let { merged.putAll(it) }
        val existingCookie = merged.entries.firstOrNull { it.key.equals("Cookie", true) }?.value
        val cookie = mergeCookies(getCookie(urlStr), existingCookie)
        if (!cookie.isNullOrEmpty()) merged["Cookie"] = cookie
        val contentType = merged.entries.firstOrNull { it.key.equals("Content-Type", true) }?.value
        val mediaType = contentType ?: when {
            body == null -> null
            body.trim().startsWith("{") || body.trim().startsWith("[") -> "application/json"
            else -> "application/x-www-form-urlencoded"
        }
        return runCatching {
            val result = httpClient.execute(
                method = method,
                url = urlStr,
                headers = merged,
                bodyBytes = body?.toByteArray(Charsets.UTF_8),
                bodyMediaType = mediaType,
                optionCharset = null,
                timeoutMs = timeoutMs?.toLong(),
                followRedirects = false,
            )
            LegadoJsResponse(result.url, result.body, result.code, result.headers)
        }.getOrElse {
            LegadoJsResponse(urlStr, it.stackTraceToString(), 500)
        }
    }

    // ---------------- JS 文件能力 ----------------

    fun importScript(path: String): String {
        val result = if (path.startsWith("http://") || path.startsWith("https://")) {
            cacheFile(path, 0)
        } else {
            readTxtFile(path, null)
        }
        if (result.isBlank()) throw IllegalStateException("$path 内容获取失败或者为空")
        return result
    }

    fun cacheFile(urlStr: String, saveTime: Int): String {
        val key = "file:" + LegadoEncoding.md5_16(urlStr)
        val cachedPath = cacheGet(key)
        if (!cachedPath.isNullOrBlank()) {
            val file = safeFile(cachedPath)
            if (file != null && file.exists()) {
                return readTxtFile(file.absolutePath, null)
            }
        }
        val path = downloadFile(urlStr)
        cachePut(key, path, saveTime)
        return readTxtFile(path, null)
    }

    fun downloadFile(url: String): String {
        val result = LegadoAnalyzeUrl(url, source = source, runtime = this).getStrResponse()
        val dir = cacheDir()
        val suffix = url.substringBefore('?').substringAfterLast('/', "").substringAfterLast('.', "")
            .takeIf { it.isNotEmpty() && it.length <= 8 } ?: "tmp"
        val file = File(dir, LegadoEncoding.md5_16(url) + "." + suffix)
        file.parentFile?.mkdirs()
        file.writeBytes(result.bytes)
        return file.absolutePath
    }

    fun readTxtFile(path: String, charsetName: String?): String {
        val file = safeFile(path)
        if (file == null || !file.exists()) return ""
        val charset = charsetName?.let { runCatching { Charset.forName(it) }.getOrNull() } ?: Charsets.UTF_8
        return runCatching { String(file.readBytes(), charset) }.getOrDefault("")
    }

    fun deleteFile(path: String): Boolean {
        val file = safeFile(path) ?: return false
        return runCatching { file.delete() }.getOrDefault(false)
    }

    fun fetchJsLib(url: String): String {
        val key = "jslib:" + LegadoEncoding.md5(url)
        cacheGet(key)?.let { return it }
        val result = LegadoAnalyzeUrl(url, source = source, runtime = this).getStrResponse()
        cachePut(key, result.body, 0)
        return result.body
    }

    private fun cacheDir(): String {
        val base = runCatching { pluginContext.cacheDir() }.getOrNull()
            ?: File(System.getProperty("java.io.tmpdir"), "dockbox-cache").absolutePath
        val dir = File(base, "legado")
        dir.mkdirs()
        return dir.absolutePath
    }

    private fun dataDir(): String {
        val base = runCatching { pluginContext.pluginDataDir("host.novel") }.getOrNull()
            ?: File(System.getProperty("java.io.tmpdir"), "dockbox-plugin").absolutePath
        val dir = File(base, "legado")
        dir.mkdirs()
        return dir.absolutePath
    }

    private fun safeFile(path: String): File? {
        val file = if (File(path).isAbsolute) File(path) else File(cacheDir(), path)
        val normalized = runCatching { file.canonicalFile }.getOrNull() ?: return null
        val cacheCanonical = runCatching { File(cacheDir()).canonicalPath }.getOrDefault("")
        val dataCanonical = runCatching { File(dataDir()).canonicalPath }.getOrDefault("")
        val pathStr = normalized.path
        return if (pathStr.startsWith(cacheCanonical) || pathStr.startsWith(dataCanonical)) normalized else null
    }

    // ---------------- 持久化 ----------------

    private fun configKey(name: String): String = "legado.$name.$hash"

    private fun loadStringMap(key: String): MutableMap<String, String> {
        val map = HashMap<String, String>()
        val raw = runCatching { pluginContext.config(key) }.getOrNull() ?: return map
        runCatching {
            JsonParser.parseString(raw).asJsonObject.entrySet().forEach { (k, v) ->
                map[k] = if (v.isJsonPrimitive) v.asString else v.toString()
            }
        }
        return map
    }

    private fun saveStringMap(key: String, map: Map<String, String>) {
        val obj = JsonObject()
        map.forEach { (k, v) -> obj.addProperty(k, v) }
        runCatching { pluginContext.putConfig(key, obj.toString()) }
    }

    private fun loadNestedMap(key: String): MutableMap<String, MutableMap<String, String>> {
        val map = HashMap<String, MutableMap<String, String>>()
        val raw = runCatching { pluginContext.config(key) }.getOrNull() ?: return map
        runCatching {
            JsonParser.parseString(raw).asJsonObject.entrySet().forEach { (k, v) ->
                val inner = HashMap<String, String>()
                if (v.isJsonObject) {
                    v.asJsonObject.entrySet().forEach { (ik, iv) ->
                        inner[ik] = if (iv.isJsonPrimitive) iv.asString else iv.toString()
                    }
                }
                map[k] = inner
            }
        }
        return map
    }

    private fun saveNestedMap(key: String, map: Map<String, Map<String, String>>) {
        val obj = JsonObject()
        map.forEach { (k, inner) ->
            val innerObj = JsonObject()
            inner.forEach { (ik, iv) -> innerObj.addProperty(ik, iv) }
            obj.add(k, innerObj)
        }
        runCatching { pluginContext.putConfig(key, obj.toString()) }
    }

    private fun loadCache(key: String): MutableMap<String, CacheEntry> {
        val map = HashMap<String, CacheEntry>()
        val raw = runCatching { pluginContext.config(key) }.getOrNull() ?: return map
        runCatching {
            JsonParser.parseString(raw).asJsonObject.entrySet().forEach { (k, v) ->
                if (v.isJsonObject) {
                    val obj = v.asJsonObject
                    val value = obj.get("v")?.takeUnless(JsonElement::isJsonNull)?.asString.orEmpty()
                    val expire = obj.get("e")?.takeUnless(JsonElement::isJsonNull)?.asLong ?: 0L
                    map[k] = CacheEntry(value, expire)
                }
            }
        }
        return map
    }

    private fun saveCache(key: String, map: Map<String, CacheEntry>) {
        val obj = JsonObject()
        map.forEach { (k, entry) ->
            val item = JsonObject()
            item.addProperty("v", entry.value)
            item.addProperty("e", entry.expireAt)
            obj.add(k, item)
        }
        runCatching { pluginContext.putConfig(key, obj.toString()) }
    }

    private fun normalizeDomain(input: String): String {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return ""
        val host = if (trimmed.contains("://")) {
            LegadoUrls.host(trimmed)
        } else {
            trimmed.substringBefore('/').substringBefore(':').trim('.')
        }
        val lower = host.lowercase()
        if (lower.matches(Regex("\\d+(\\.\\d+){3}"))) return lower
        val parts = lower.split('.')
        return if (parts.size > 2) parts.takeLast(2).joinToString(".") else lower
    }
}

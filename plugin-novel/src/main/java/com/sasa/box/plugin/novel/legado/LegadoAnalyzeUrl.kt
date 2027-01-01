package com.sasa.box.plugin.novel.legado

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.IOException
import java.net.URLEncoder
import java.nio.charset.Charset

/**
 * 移植自 Legado AnalyzeUrl：处理 JS 模板、`{{}}`、分页 `<1,2>`、URL 后置 JSON 选项、
 * query/form 编码、请求头、Cookie、重试与 bodyJs。
 */
class LegadoAnalyzeUrl(
    private val mUrl: String,
    val key: String? = null,
    val page: Int? = null,
    baseUrl: String = "",
    val source: LegadoBookSource? = null,
    val ruleData: LegadoRuleData? = null,
    val chapter: LegadoChapter? = null,
    val runtime: LegadoSourceRuntime,
    private val readTimeout: Long? = null,
    private val callTimeout: Long? = null,
    headerMapF: Map<String, String>? = null,
) {
    var ruleUrl = ""
        private set
    var url: String = ""
        private set
    var type: String? = null
        private set
    var currentBaseUrl: String = baseUrl
        private set
    val headerMap = LinkedHashMap<String, String>()

    private var baseUrl: String = baseUrl
    private var body: String? = null
    private var urlNoQuery: String = ""
    private var encodedForm: String? = null
    private var encodedQuery: String? = null
    private var charset: String? = null
    private var method: String = "GET"
    private var retry: Int = 0
    private var useWebView: Boolean = false
    private var webJs: String? = null
    private var bodyJs: String? = null
    private var dnsIp: String? = null
    private var jsOption: String? = null
    private var enabledCookieJar: Boolean = source?.isEnabledCookieJar() == true
    private var domain: String = ""

    init {
        (headerMapF ?: source?.parsedHeaders)?.let { headerMap.putAll(it) }
        headerMap.remove("proxy")
        initUrl()
        domain = LegadoUrls.host(source?.bookSourceUrl?.takeIf { it.isNotBlank() } ?: url)
    }

    private fun initUrl() {
        ruleUrl = mUrl
        analyzeJs()
        replaceKeyPageJs()
        analyzeUrl()
    }

    private fun analyzeJs() {
        var start = 0
        var result = ruleUrl
        for (match in JS_PATTERN.findAll(ruleUrl)) {
            if (match.range.first > start) {
                val prefix = ruleUrl.substring(start, match.range.first).trim()
                if (prefix.isNotEmpty()) result = prefix.replace("@result", result)
            }
            val js = match.groupValues[2].ifEmpty { match.groupValues[1] }
            result = evalJS(js, result)?.toString().orEmpty()
            start = match.range.last + 1
        }
        if (ruleUrl.length > start) {
            val suffix = ruleUrl.substring(start).trim()
            if (suffix.isNotEmpty()) result = suffix.replace("@result", result)
        }
        ruleUrl = result
    }

    private fun replaceKeyPageJs() {
        if (ruleUrl.contains("{{") && ruleUrl.contains("}}")) {
            val analyze = LegadoRuleAnalyzer(ruleUrl)
            val replaced = analyze.innerRule("{{", "}}") {
                val jsEval = evalJS(it)
                when {
                    jsEval == null -> ""
                    jsEval is String -> jsEval
                    jsEval is Double && jsEval % 1.0 == 0.0 ->
                        String.format(java.util.Locale.ROOT, "%.0f", jsEval)

                    else -> jsEval.toString()
                }
            }
            if (replaced.isNotEmpty()) ruleUrl = replaced
        }
        val pageValue = page ?: return
        for (match in PAGE_PATTERN.findAll(ruleUrl)) {
            val pages = match.groupValues[1].split(",")
            val replacement = if (pageValue in 1 until pages.size) {
                pages[pageValue - 1].trim()
            } else {
                pages.last().trim()
            }
            ruleUrl = ruleUrl.replace(match.value, replacement)
        }
    }

    private fun analyzeUrl() {
        val urlMatch = PARAM_PATTERN.find(ruleUrl)
        val urlNoOption = if (urlMatch != null) ruleUrl.substring(0, urlMatch.range.first) else ruleUrl
        url = LegadoUrls.absolute(baseUrl, urlNoOption)
        LegadoUrls.baseUrl(url)?.let {
            baseUrl = it
            currentBaseUrl = it
        }
        if (urlMatch != null) {
            val urlOptionStr = ruleUrl.substring(urlMatch.range.last + 1)
            val option = runCatching { JsonParser.parseString(urlOptionStr).asJsonObject }.getOrNull()
            if (option != null) applyOption(option)
        }
        urlNoQuery = url
        when (method.uppercase()) {
            "GET" -> {
                val pos = url.indexOf('?')
                if (pos != -1) {
                    analyzeQuery(url.substring(pos + 1))
                    urlNoQuery = url.substring(0, pos)
                }
            }

            "POST" -> {
                val b = body
                if (b != null && !isJson(b) && !isXml(b) && headerValue("Content-Type").isNullOrBlank()) {
                    analyzeFields(b)
                }
            }
        }
    }

    private fun applyOption(option: JsonObject) {
        option.str("method")?.takeIf { it.isNotBlank() }?.let { method = it.uppercase() }
        option.str("charset")?.takeIf { it.isNotBlank() }?.let { charset = it }
        option.get("headers")?.let { element ->
            parseOptionHeaders(element)?.forEach { (k, v) -> headerMap[k] = v }
        }
        option.get("body")?.takeUnless { it.isJsonNull }?.let { element ->
            body = when {
                element.isJsonPrimitive -> element.asString
                else -> element.toString()
            }
        }
        type = option.str("type")
        retry = option.get("retry")?.takeUnless { it.isJsonNull }
            ?.let { runCatching { it.asInt }.getOrNull() }?.coerceAtLeast(0) ?: 0
        option.get("webView")?.takeUnless { it.isJsonNull }?.let { element ->
            useWebView = when {
                element.isJsonPrimitive && element.asJsonPrimitive.isBoolean -> element.asBoolean
                element.isJsonPrimitive -> element.asString.equals("true", true)
                else -> true
            }
        }
        webJs = option.str("webJs")
        bodyJs = option.str("bodyJs")
        dnsIp = option.str("dnsIp")
        jsOption = option.str("js")
        jsOption?.let { jsStr ->
            evalJS(jsStr, url)?.toString()?.let { url = it }
        }
    }

    private fun parseOptionHeaders(element: JsonElement): Map<String, String>? {
        if (element.isJsonObject) {
            return element.asJsonObject.entrySet().associate { (k, v) ->
                k to (if (v.isJsonNull) "" else if (v.isJsonPrimitive) v.asString else v.toString())
            }
        }
        if (element.isJsonPrimitive) {
            return LegadoBookSource.parseHeaderMap(element.asString)
        }
        return null
    }

    private fun analyzeFields(fieldsTxt: String) {
        encodedForm = encodeParams(fieldsTxt, charset, false)
    }

    private fun analyzeQuery(query: String) {
        encodedQuery = encodeParams(query, charset, true)
    }

    private fun encodeParams(params: String, charset: String?, isQuery: Boolean): String {
        val checkEncoded = charset.isNullOrEmpty()
        val resolved: Charset? = when {
            charset.isNullOrEmpty() -> Charsets.UTF_8
            charset.equals("escape", true) -> null
            else -> runCatching { Charset.forName(charset) }.getOrDefault(Charsets.UTF_8)
        }
        if (isQuery && resolved != null) {
            if (encodedQuery(params)) return params
            return encodeQueryParams(params, resolved)
        }
        val len = params.length
        val sb = StringBuilder()
        var pos = 0
        while (pos <= len) {
            if (sb.isNotEmpty()) sb.append("&")
            var ampOffset = params.indexOf("&", pos)
            if (ampOffset == -1) ampOffset = len
            val eqOffset = params.indexOf("=", pos)
            val key: String
            val value: String?
            if (eqOffset == -1 || eqOffset > ampOffset) {
                key = params.substring(pos, ampOffset)
                value = null
            } else {
                key = params.substring(pos, eqOffset)
                value = params.substring(eqOffset + 1, ampOffset)
            }
            sb.appendEncoded(key, checkEncoded, resolved)
            if (value != null) {
                sb.append("=")
                sb.appendEncoded(value, checkEncoded, resolved)
            }
            pos = ampOffset + 1
        }
        return sb.toString()
    }

    private fun StringBuilder.appendEncoded(value: String, checkEncoded: Boolean, charset: Charset?) {
        if (checkEncoded && encodedForm(value)) {
            append(value)
        } else if (charset == null) {
            append(LegadoEncoding.escape(value))
        } else {
            append(URLEncoder.encode(value, charset.name()))
        }
    }

    private fun encodeQueryParams(str: String, charset: Charset): String {
        val builder = StringBuilder(str.length)
        for (c in str) {
            if (c.code < 128 && QUERY_SAFE[c.code]) {
                builder.append(c)
            } else {
                val bytes = c.toString().toByteArray(charset)
                for (b in bytes) {
                    val v = b.toInt() and 0xFF
                    builder.append('%')
                    builder.append(QUERY_HEX[v ushr 4])
                    builder.append(QUERY_HEX[v and 0x0F])
                }
            }
        }
        return builder.toString()
    }

    private fun encodedQuery(str: String): Boolean {
        var i = 0
        while (i < str.length) {
            val c = str[i]
            if (c.code < 128 && QUERY_ALLOWED_NO_ENCODE[c.code]) {
                i++
                continue
            }
            if (c == '%' && i + 2 < str.length) {
                val c1 = str[++i]
                val c2 = str[++i]
                if (isHexDigit(c1) && isHexDigit(c2)) {
                    i++
                    continue
                }
            }
            return false
        }
        return true
    }

    private fun encodedForm(str: String): Boolean {
        var i = 0
        while (i < str.length) {
            val c = str[i]
            if (c.code < 128 && FORM_ALLOWED_NO_ENCODE[c.code]) {
                i++
                continue
            }
            if (c == '%' && i + 2 < str.length) {
                val c1 = str[++i]
                val c2 = str[++i]
                if (isHexDigit(c1) && isHexDigit(c2)) {
                    i++
                    continue
                }
            }
            return false
        }
        return true
    }

    private fun isHexDigit(c: Char): Boolean =
        c in '0'..'9' || c in 'a'..'f' || c in 'A'..'F'

    private fun isJson(text: String): Boolean {
        val trimmed = text.trim()
        if (!trimmed.startsWith("{") && !trimmed.startsWith("[")) return false
        return runCatching {
            JsonParser.parseString(trimmed).let { it.isJsonObject || it.isJsonArray }
        }.getOrDefault(false)
    }

    private fun isXml(text: String): Boolean = text.trim().startsWith("<")

    private fun headerValue(name: String): String? =
        headerMap.entries.firstOrNull { it.key.equals(name, true) }?.value

    // ---------------- JS / Cookie / 请求 ----------------

    fun evalJS(jsStr: String, result: Any? = null): Any? {
        val rule = LegadoAnalyzeRule(ruleData, source, runtime).also {
            it.chapter = chapter
        }
        rule.setBaseUrl(baseUrl)
        val bindings = HashMap<String, Any?>()
        bindings["java"] = LegadoJsApi(rule, runtime)
        bindings["baseUrl"] = baseUrl
        bindings["cookie"] = runtime.cookieApi
        bindings["cache"] = runtime.cacheApi
        bindings["page"] = page
        bindings["key"] = key
        bindings["book"] = ruleData as? LegadoBook
        bindings["chapter"] = chapter
        bindings["source"] = source
        bindings["result"] = result
        bindings["infoMap"] = runtime.infoMapBinding
        return runtime.js.eval(jsStr, bindings)
    }

    private fun applyCookies() {
        val cookie = runtime.getCookie(domain)
        if (cookie.isNotEmpty()) {
            val existing = headerValue("Cookie")
            val merged = runtime.mergeCookies(cookie, existing)
            if (!merged.isNullOrEmpty()) {
                headerMap.keys.firstOrNull { it.equals("Cookie", true) }?.let { headerMap.remove(it) }
                headerMap["Cookie"] = merged
            }
        }
        if (!enabledCookieJar) {
            headerMap.keys.firstOrNull { it.equals("CookieJar", true) }?.let { headerMap.remove(it) }
        }
    }

    private data class RequestParts(val url: String, val bodyBytes: ByteArray?, val mediaType: String?)

    private fun buildRequestParts(): RequestParts {
        val upper = method.uppercase()
        if (upper == "POST") {
            val bodyStr = body
            val contentType = headerValue("Content-Type")
            return if (!encodedForm.isNullOrEmpty() || bodyStr.isNullOrBlank()) {
                val form = encodedForm ?: ""
                RequestParts(
                    url = urlNoQuery,
                    bodyBytes = form.toByteArray(Charsets.UTF_8),
                    mediaType = contentType ?: "application/x-www-form-urlencoded",
                )
            } else if (!contentType.isNullOrBlank()) {
                val enc = charsetFromContentType(contentType) ?: charset?.let { safeCharset(it) } ?: Charsets.UTF_8
                RequestParts(
                    url = urlNoQuery,
                    bodyBytes = bodyStr.toByteArray(enc),
                    mediaType = contentType,
                )
            } else {
                val enc = charset?.let { safeCharset(it) } ?: Charsets.UTF_8
                RequestParts(
                    url = urlNoQuery,
                    bodyBytes = bodyStr.toByteArray(enc),
                    mediaType = "application/json",
                )
            }
        }
        val queryPart = encodedQuery?.let { "?$it" } ?: ""
        val reqUrl = urlNoQuery + queryPart
        return RequestParts(url = reqUrl, bodyBytes = null, mediaType = null)
    }

    private fun charsetFromContentType(contentType: String): Charset? {
        val name = Regex("charset\\s*=\\s*([^;\\s]+)", RegexOption.IGNORE_CASE)
            .find(contentType)?.groupValues?.get(1)?.trim('"', '\'')
            ?: return null
        return runCatching { Charset.forName(name) }.getOrNull()
    }

    private fun safeCharset(name: String): Charset? =
        runCatching { Charset.forName(name) }.getOrNull()

    fun getStrResponse(
        jsStr: String? = null,
        sourceRegex: String? = null,
        useWebView: Boolean = true,
    ): LegadoHttpResult {
        applyCookies()
        val headers = LinkedHashMap(headerMap)
        val attempts = retry + 1
        var lastError: Throwable? = null
        for (attempt in 0 until attempts) {
            try {
                val parts = buildRequestParts()
                val result = runtime.httpClient.execute(
                    method = method.uppercase(),
                    url = parts.url,
                    headers = headers,
                    bodyBytes = parts.bodyBytes,
                    bodyMediaType = parts.mediaType,
                    optionCharset = charset,
                    timeoutMs = callTimeout ?: readTimeout,
                )
                if (result.code >= 500 && attempt < attempts - 1) {
                    lastError = IOException("HTTP ${result.code}")
                    continue
                }
                runtime.saveSetCookieHeaders(result.headerList)
                var finalResult = result
                if (!bodyJs.isNullOrBlank()) {
                    val processed = evalJS(bodyJs!!, result.body)?.toString()
                    if (processed != null) {
                        finalResult = result.copy(
                            body = processed,
                            bytes = processed.toByteArray(Charsets.UTF_8),
                        )
                    }
                }
                val checkJs = source?.loginCheckJs
                if (!checkJs.isNullOrBlank()) {
                    runCatching {
                        evalJS(
                            checkJs!!,
                            LegadoJsResponse(
                                finalResult.url,
                                finalResult.body,
                                finalResult.code,
                                finalResult.headers,
                            ),
                        )
                    }
                }
                return finalResult
            } catch (e: Throwable) {
                lastError = e
                if (attempt >= attempts - 1) throw e
            }
        }
        throw lastError ?: IOException("网络请求失败")
    }

    companion object {
        private val PARAM_PATTERN = Regex("\\s*,\\s*(?=\\{)")
        private val PAGE_PATTERN = Regex("<(.*?)>")
        private val JS_PATTERN =
            Regex("<js>([\\w\\W]*?)</js>|@js:([\\w\\W]*)", RegexOption.IGNORE_CASE)
        private const val QUERY_HEX = "0123456789ABCDEF"
        private val QUERY_SAFE = BooleanArray(128).apply {
            for (c in "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789_.-~!$%&()*+,/:;=?@[\\]^`{|}") {
                this[c.code] = true
            }
        }
        private val QUERY_ALLOWED_NO_ENCODE = BooleanArray(256).apply {
            for (i in 'a'.code..'z'.code) set(i, true)
            for (i in 'A'.code..'Z'.code) set(i, true)
            for (i in '0'.code..'9'.code) set(i, true)
            for (c in "!$&()*+,-./:;=?@[\\]^_`{|}~") set(c.code, true)
        }
        private val FORM_ALLOWED_NO_ENCODE = BooleanArray(256).apply {
            for (i in 'a'.code..'z'.code) set(i, true)
            for (i in 'A'.code..'Z'.code) set(i, true)
            for (i in '0'.code..'9'.code) set(i, true)
            for (c in "*-._") set(c.code, true)
        }
    }
}

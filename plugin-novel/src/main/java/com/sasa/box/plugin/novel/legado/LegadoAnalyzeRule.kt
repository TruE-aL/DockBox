package com.sasa.box.plugin.novel.legado

import com.google.gson.JsonParser
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser
import org.mozilla.javascript.NativeObject

/**
 * 移植自 Legado AnalyzeRule：把书源规则字符串拆成 SourceRule 并按模式解析。
 * 支持 `@CSS:`、`@XPath:`、`@Json:`、`@js:`、`<js>`、`@webjs:`、`@put`、`@get`、
 * `{{js}}`、`$1`、`##regex##repl###`、`&&`、`||`、`%%`。
 */
class LegadoAnalyzeRule(
    var ruleData: LegadoRuleData? = null,
    val source: LegadoBookSource? = null,
    private val runtime: LegadoSourceRuntime? = null,
    var preUpdateJs: Boolean = false,
    var isFromBookInfo: Boolean = false,
) {
    private val book: LegadoBook? get() = ruleData as? LegadoBook

    var chapter: LegadoChapter? = null
    var nextChapterUrl: String? = null
    var content: Any? = null
        private set
    var baseUrl: String? = null
        private set
    var redirectUrl: String? = null
        private set
    private var isJSON: Boolean = false
    private var isRegex: Boolean = false

    private val stringRuleCache = HashMap<String, List<SourceRule>>()
    private val regexCache = HashMap<String, Regex?>()

    fun setRuleData(ruleData: LegadoRuleData?): LegadoAnalyzeRule {
        this.ruleData = ruleData
        return this
    }

    fun setChapter(chapter: LegadoChapter?): LegadoAnalyzeRule {
        this.chapter = chapter
        return this
    }

    fun setNextChapterUrl(nextChapterUrl: String?): LegadoAnalyzeRule {
        this.nextChapterUrl = nextChapterUrl
        return this
    }

    fun setContent(content: Any?, baseUrl: String? = null): LegadoAnalyzeRule {
        this.content = content
        isJSON = detectJson(content)
        baseUrl?.let { this.baseUrl = it }
        return this
    }

    fun setBaseUrl(baseUrl: String?): LegadoAnalyzeRule {
        baseUrl?.let { this.baseUrl = it }
        return this
    }

    fun setRedirectUrl(url: String?): LegadoAnalyzeRule {
        if (url == null || LegadoUrls.isData(url)) return this
        redirectUrl = url
        return this
    }

    private fun detectJson(content: Any?): Boolean {
        if (content == null || content is Element) return false
        if (content !is String) return false
        val trimmed = content.trim()
        if (!trimmed.startsWith("{") && !trimmed.startsWith("[")) return false
        return runCatching {
            val element = JsonParser.parseString(trimmed)
            element.isJsonObject || element.isJsonArray
        }.getOrDefault(false)
    }

    private fun getAnalyzeByXPath(o: Any) = LegadoXPathAnalyzer(o)
    private fun getAnalyzeByJSoup(o: Any) = LegadoHtmlAnalyzer(o)
    private fun getAnalyzeByJSonPath(o: Any) = LegadoJsonAnalyzer(o)

    fun getStringList(
        rule: String?,
        mContent: Any? = null,
        isUrl: Boolean = false,
    ): List<String>? {
        if (rule.isNullOrEmpty()) return null
        val ruleList = splitSourceRuleCacheString(rule)
        return getStringList(ruleList, mContent, isUrl)
    }

    fun getStringList(
        ruleList: List<SourceRule>,
        mContent: Any? = null,
        isUrl: Boolean = false,
    ): List<String>? {
        var result: Any? = null
        val content = mContent ?: this.content
        if (content != null && ruleList.isNotEmpty()) {
            result = content
            if (result is NativeObject) {
                val sourceRule = ruleList.first()
                putRule(sourceRule.putMap)
                sourceRule.makeUpRule(result)
                result = when {
                    sourceRule.mode == Mode.Js || sourceRule.mode == Mode.WebJs ->
                        evalJS(sourceRule.rule, result)
                    sourceRule.mode == Mode.Json -> getAnalyzeByJSonPath(result).getStringList(sourceRule.rule)
                    sourceRule.getParamSize() > 1 -> sourceRule.rule
                    else -> (result as Map<*, *>)[sourceRule.rule]?.toString()
                }
                if (result != null && sourceRule.replaceRegex.isNotEmpty()) {
                    result = if (result is List<*>) {
                        result.map { replaceRegex(it.toString(), sourceRule) }
                    } else {
                        replaceRegex(result.toString(), sourceRule)
                    }
                }
            } else {
                for (sourceRule in ruleList) {
                    putRule(sourceRule.putMap)
                    sourceRule.makeUpRule(result)
                    result ?: continue
                    val rule = sourceRule.rule
                    if (rule.isNotEmpty()) {
                        result = when (sourceRule.mode) {
                            Mode.WebJs -> evalJS(rule, result)
                            Mode.Js -> evalJS(rule, result)
                            Mode.Json -> getAnalyzeByJSonPath(result).getStringList(rule)
                            Mode.XPath -> getAnalyzeByXPath(result).getStringList(rule)
                            Mode.Default -> getAnalyzeByJSoup(result).getStringList(rule)
                            else -> rule
                        }
                    }
                    if (result != null && sourceRule.replaceRegex.isNotEmpty()) {
                        result = if (result is List<*>) {
                            result.map { replaceRegex(it.toString(), sourceRule) }
                        } else {
                            replaceRegex(result.toString(), sourceRule)
                        }
                    }
                }
            }
        }
        if (result == null) return null
        if (result is String) {
            result = result.split("\n")
        }
        if (isUrl) {
            val urlList = ArrayList<String>()
            if (result is List<*>) {
                for (url in result) {
                    val absoluteURL = LegadoUrls.absolute(redirectUrl ?: baseUrl, url?.toString().orEmpty())
                    if (absoluteURL.isNotEmpty() && !urlList.contains(absoluteURL)) {
                        urlList.add(absoluteURL)
                    }
                }
            }
            return urlList
        }
        return (result as? List<*>)?.map { it?.toString().orEmpty() }
    }

    fun getString(ruleStr: String?): String = getString(ruleStr, null, false, true)

    fun getString(ruleStr: String?, unescape: Boolean): String = getString(ruleStr, null, false, unescape)

    fun getString(ruleStr: String?, mContent: Any?, isUrl: Boolean = false): String =
        getString(ruleStr, mContent, isUrl, true)

    fun getString(
        ruleStr: String?,
        mContent: Any?,
        isUrl: Boolean,
        unescape: Boolean,
    ): String {
        if (ruleStr.isNullOrEmpty()) return ""
        val ruleList = splitSourceRuleCacheString(ruleStr)
        return getString(ruleList, mContent, isUrl, unescape)
    }

    fun getString(
        ruleList: List<SourceRule>,
        mContent: Any? = null,
        isUrl: Boolean = false,
        unescape: Boolean = true,
    ): String {
        var result: Any? = null
        val content = mContent ?: this.content
        if (content != null && ruleList.isNotEmpty()) {
            result = content
            if (result is NativeObject) {
                val sourceRule = ruleList.first()
                putRule(sourceRule.putMap)
                sourceRule.makeUpRule(result)
                result = when {
                    sourceRule.mode == Mode.Js || sourceRule.mode == Mode.WebJs ->
                        evalJS(sourceRule.rule, result)
                    sourceRule.mode == Mode.Json -> getAnalyzeByJSonPath(result).getString(sourceRule.rule)
                    sourceRule.getParamSize() > 1 -> sourceRule.rule
                    else -> (result as Map<*, *>)[sourceRule.rule]?.toString()
                }?.let { replaceRegex(it.toString(), sourceRule) }
            } else {
                for (sourceRule in ruleList) {
                    putRule(sourceRule.putMap)
                    sourceRule.makeUpRule(result)
                    result ?: continue
                    val rule = sourceRule.rule
                    if (rule.isNotBlank() || sourceRule.replaceRegex.isEmpty()) {
                        result = when (sourceRule.mode) {
                            Mode.WebJs -> evalJS(rule, result)
                            Mode.Js -> evalJS(rule, result)
                            Mode.Json -> getAnalyzeByJSonPath(result).getString(rule)
                            Mode.XPath -> getAnalyzeByXPath(result).getString(rule)
                            Mode.Default -> if (isUrl) {
                                getAnalyzeByJSoup(result).getString0(rule)
                            } else {
                                getAnalyzeByJSoup(result).getString(rule)
                            }

                            else -> rule
                        }
                    }
                    if (result != null && sourceRule.replaceRegex.isNotEmpty()) {
                        result = replaceRegex(result.toString(), sourceRule)
                    }
                }
            }
        }
        val resultStr = result?.toString() ?: ""
        val str = if (unescape && resultStr.indexOf('&') > -1) {
            runCatching { Parser.unescapeEntities(resultStr, false) }.getOrDefault(resultStr)
        } else {
            resultStr
        }
        if (isUrl) {
            return if (str.isBlank()) {
                baseUrl ?: ""
            } else {
                LegadoUrls.absolute(redirectUrl ?: baseUrl, str)
            }
        }
        return str
    }

    fun getElement(ruleStr: String?): Any? {
        if (ruleStr.isNullOrEmpty()) return null
        var result: Any? = null
        val content = this.content
        val ruleList = splitSourceRule(ruleStr, true)
        if (content != null && ruleList.isNotEmpty()) {
            result = content
            for (sourceRule in ruleList) {
                putRule(sourceRule.putMap)
                sourceRule.makeUpRule(result)
                result ?: continue
                val rule = sourceRule.rule
                result = when (sourceRule.mode) {
                    Mode.Regex -> LegadoRegexAnalyzer.getElement(
                        result.toString(),
                        rule.splitNotBlank("&&"),
                    )

                    Mode.WebJs -> evalJS(rule, result)
                    Mode.Js -> evalJS(rule, result)
                    Mode.Json -> getAnalyzeByJSonPath(result).getObject(rule)
                    Mode.XPath -> getAnalyzeByXPath(result).getElements(rule)
                    else -> getAnalyzeByJSoup(result).getElements(rule)
                }
                if (result != null && sourceRule.replaceRegex.isNotEmpty()) {
                    result = replaceRegex(result.toString(), sourceRule)
                }
            }
        }
        return result
    }

    fun getElements(ruleStr: String): List<Any> {
        var result: Any? = null
        val content = this.content
        val ruleList = splitSourceRule(ruleStr, true)
        if (content != null && ruleList.isNotEmpty()) {
            result = content
            for (sourceRule in ruleList) {
                putRule(sourceRule.putMap)
                result ?: continue
                val rule = sourceRule.rule
                result = when (sourceRule.mode) {
                    Mode.Regex -> LegadoRegexAnalyzer.getElements(
                        result.toString(),
                        rule.splitNotBlank("&&"),
                    )

                    Mode.WebJs -> evalJS(rule, result)
                    Mode.Js -> evalJS(rule, result)
                    Mode.Json -> getAnalyzeByJSonPath(result).getList(rule)
                    Mode.XPath -> getAnalyzeByXPath(result).getElements(rule)
                    else -> getAnalyzeByJSoup(result).getElements(rule)
                }
            }
        }
        return when (result) {
            is List<*> -> result.filterNotNull()
            is Array<*> -> result.filterNotNull()
            null -> ArrayList()
            else -> arrayListOf(result)
        }
    }

    private fun putRule(map: Map<String, String>) {
        for ((key, value) in map) {
            put(key, getString(value))
        }
    }

    private fun splitPutRule(ruleStr: String, putMap: HashMap<String, String>): String {
        var vRuleStr = ruleStr
        for (putMatch in PUT_PATTERN.findAll(vRuleStr)) {
            vRuleStr = vRuleStr.replace(putMatch.value, "")
            val putJsonStr = putMatch.groupValues[1]
            runCatching {
                JsonParser.parseString(putJsonStr).asJsonObject.entrySet().forEach { (k, v) ->
                    putMap[k] = if (v.isJsonPrimitive) v.asString else v.toString()
                }
            }
        }
        return vRuleStr
    }

    private fun replaceRegex(result: String, rule: SourceRule): String {
        if (rule.replaceRegex.isEmpty()) return result
        val replaceRegex = rule.replaceRegex
        val replacement = rule.replacement
        val regex = regexCache.getOrPut(replaceRegex) {
            runCatching { replaceRegex.toRegex() }.getOrNull()
        }
        if (rule.replaceFirst) {
            if (regex != null) {
                return if (regex.containsMatchIn(result)) {
                    regex.replaceFirst(result, replacement)
                } else {
                    ""
                }
            }
            return if (result.contains(replaceRegex)) {
                result.replaceFirst(replaceRegex, replacement)
            } else {
                ""
            }
        }
        if (regex != null) {
            runCatching {
                return result.replace(regex, replacement)
            }
        }
        return result.replace(replaceRegex, replacement)
    }

    private fun splitSourceRuleCacheString(ruleStr: String?): List<SourceRule> {
        if (ruleStr.isNullOrEmpty()) return emptyList()
        return stringRuleCache.getOrPut(ruleStr) { splitSourceRule(ruleStr) }
    }

    fun splitSourceRule(ruleStr: String?, allInOne: Boolean = false): List<SourceRule> {
        if (ruleStr.isNullOrEmpty()) return emptyList()
        val ruleList = ArrayList<SourceRule>()
        var mMode = Mode.Default
        var start = 0
        if (allInOne && ruleStr.startsWith(":")) {
            mMode = Mode.Regex
            isRegex = true
            start = 1
        } else if (isRegex) {
            mMode = Mode.Regex
        }
        var tmp: String
        for (jsMatch in JS_PATTERN.findAll(ruleStr)) {
            if (jsMatch.range.first > start) {
                tmp = ruleStr.substring(start, jsMatch.range.first).trim { it <= ' ' }
                if (tmp.isNotEmpty()) ruleList.add(SourceRule(tmp, mMode))
            }
            ruleList.add(SourceRule(jsMatch.groupValues[2].ifEmpty { jsMatch.groupValues[1] }, Mode.Js))
            start = jsMatch.range.last + 1
        }
        for (webJsMatch in WEB_JS_PATTERN.findAll(ruleStr)) {
            if (webJsMatch.range.first > start) {
                tmp = ruleStr.substring(start, webJsMatch.range.first).trim { it <= ' ' }
                if (tmp.isNotEmpty()) ruleList.add(SourceRule(tmp, mMode))
            }
            ruleList.add(SourceRule(webJsMatch.groupValues[1], Mode.WebJs))
            start = webJsMatch.range.last + 1
        }
        if (ruleStr.length > start) {
            tmp = ruleStr.substring(start).trim { it <= ' ' }
            if (tmp.isNotEmpty()) ruleList.add(SourceRule(tmp, mMode))
        }
        return ruleList
    }

    inner class SourceRule internal constructor(
        ruleStr: String,
        internal var mode: Mode = Mode.Default,
    ) {
        internal var rule: String
        internal var replaceRegex = ""
        internal var replacement = ""
        internal var replaceFirst = false
        internal val putMap = HashMap<String, String>()
        private val ruleParam = ArrayList<String>()
        private val ruleType = ArrayList<Int>()
        private val getRuleType = -2
        private val jsRuleType = -1
        private val defaultRuleType = 0

        init {
            rule = when {
                mode == Mode.Js || mode == Mode.Regex -> ruleStr
                ruleStr.startsWith("@CSS:", true) -> {
                    mode = Mode.Default
                    ruleStr
                }

                ruleStr.startsWith("@@") -> {
                    mode = Mode.Default
                    ruleStr.substring(2)
                }

                ruleStr.startsWith("@XPath:", true) -> {
                    mode = Mode.XPath
                    ruleStr.substring(7)
                }

                ruleStr.startsWith("@Json:", true) -> {
                    mode = Mode.Json
                    ruleStr.substring(6)
                }

                isJSON || ruleStr.startsWith("$.") || ruleStr.startsWith("$[") -> {
                    mode = Mode.Json
                    ruleStr
                }

                ruleStr.startsWith("/") -> {
                    mode = Mode.XPath
                    ruleStr
                }

                else -> ruleStr
            }
            rule = splitPutRule(rule, putMap)
            var start = 0
            var tmp: String
            val firstMatch = EVAL_PATTERN.find(rule)
            if (firstMatch != null) {
                tmp = rule.substring(start, firstMatch.range.first)
                if (mode != Mode.Js && mode != Mode.Regex &&
                    (firstMatch.range.first == 0 || !tmp.contains("##"))
                ) {
                    mode = Mode.Regex
                }
            }
            for (evalMatch in EVAL_PATTERN.findAll(rule)) {
                if (evalMatch.range.first > start) {
                    tmp = rule.substring(start, evalMatch.range.first)
                    splitRegex(tmp)
                }
                tmp = evalMatch.value
                when {
                    tmp.startsWith("@get:", true) -> {
                        ruleType.add(getRuleType)
                        ruleParam.add(tmp.substring(6, tmp.length - 1))
                    }

                    tmp.startsWith("{{") -> {
                        ruleType.add(jsRuleType)
                        ruleParam.add(tmp.substring(2, tmp.length - 2))
                    }

                    else -> splitRegex(tmp)
                }
                start = evalMatch.range.last + 1
            }
            if (rule.length > start) {
                tmp = rule.substring(start)
                splitRegex(tmp)
            }
        }

        private fun splitRegex(ruleStr: String) {
            var start = 0
            var tmp: String
            val ruleStrArray = ruleStr.split("##")
            if (REGEX_PATTERN.find(ruleStrArray[0]) != null) {
                if (mode != Mode.Js && mode != Mode.Regex) mode = Mode.Regex
            }
            for (regexMatch in REGEX_PATTERN.findAll(ruleStrArray[0])) {
                if (regexMatch.range.first > start) {
                    tmp = ruleStr.substring(start, regexMatch.range.first)
                    ruleType.add(defaultRuleType)
                    ruleParam.add(tmp)
                }
                tmp = regexMatch.value
                ruleType.add(tmp.substring(1).toInt())
                ruleParam.add(tmp)
                start = regexMatch.range.last + 1
            }
            if (ruleStr.length > start) {
                tmp = ruleStr.substring(start)
                ruleType.add(defaultRuleType)
                ruleParam.add(tmp)
            }
        }

        fun makeUpRule(result: Any?) {
            val infoVal = StringBuilder()
            if (ruleParam.isNotEmpty()) {
                var index = ruleParam.size
                while (index-- > 0) {
                    val regType = ruleType[index]
                    when {
                        regType > defaultRuleType -> {
                            val list = result as? List<*>
                            if (list != null && list.size > regType) {
                                list[regType]?.let { infoVal.insert(0, it.toString()) }
                            } else {
                                infoVal.insert(0, ruleParam[index])
                            }
                        }

                        regType == jsRuleType -> {
                            val param = ruleParam[index]
                            if (isRule(param)) {
                                val ruleList = listOf(SourceRule(param))
                                getString(ruleList).let { infoVal.insert(0, it) }
                            } else {
                                val jsEval: Any? = evalJS(param, result)
                                when {
                                    jsEval == null -> Unit
                                    jsEval is String -> infoVal.insert(0, jsEval)
                                    jsEval is Double && jsEval % 1.0 == 0.0 ->
                                        infoVal.insert(0, String.format(java.util.Locale.ROOT, "%.0f", jsEval))

                                    else -> infoVal.insert(0, jsEval.toString())
                                }
                            }
                        }

                        regType == getRuleType -> infoVal.insert(0, get(ruleParam[index]))
                        else -> infoVal.insert(0, ruleParam[index])
                    }
                }
                rule = infoVal.toString()
            }
            val ruleStrS = rule.split("##")
            rule = ruleStrS[0].trim()
            if (ruleStrS.size > 1) replaceRegex = ruleStrS[1]
            if (ruleStrS.size > 2) replacement = ruleStrS[2]
            if (ruleStrS.size > 3) replaceFirst = true
        }

        private fun isRule(ruleStr: String): Boolean =
            ruleStr.startsWith("@") ||
                ruleStr.startsWith("$.") ||
                ruleStr.startsWith("$[") ||
                ruleStr.startsWith("//")

        fun getParamSize(): Int = ruleParam.size
    }

    enum class Mode { XPath, Json, Default, Js, Regex, WebJs }

    fun put(key: String, value: String): String {
        val ch = chapter
        if (ch != null) {
            ch.putVariable(key, value)
        } else {
            val bk = book
            if (bk != null) {
                bk.putVariable(key, value)
            } else if (ruleData != null) {
                ruleData?.putVariable(key, value)
            } else {
                runtime?.putSourceVariable(key, value)
            }
        }
        return value
    }

    fun get(key: String): String {
        when (key) {
            "bookName" -> book?.let { return it.name }
            "title" -> chapter?.let { return it.title }
        }
        return chapter?.getVariable(key)?.takeIf { it.isNotEmpty() }
            ?: book?.getVariable(key)?.takeIf { it.isNotEmpty() }
            ?: ruleData?.getVariable(key)?.takeIf { it.isNotEmpty() }
            ?: runtime?.getSourceVariable(key)?.takeIf { it.isNotEmpty() }
            ?: ""
    }

    fun evalJS(jsStr: String, result: Any? = null): Any? {
        val rt = runtime ?: return null
        return rt.evalJs(jsStr, this, result)
    }

    fun getTag(): String? = source?.bookSourceName

    fun ajax(url: Any, callTimeout: Long? = null): String? {
        val rt = runtime ?: return null
        val urlStr = if (url is List<*>) url.firstOrNull()?.toString().orEmpty() else url.toString()
        return rt.ajax(urlStr, this, callTimeout)
    }

    /** preUpdateJs 中刷新目录链接：由 WebBook 流程注入。 */
    fun refreshTocUrl() {
        if (!preUpdateJs) return
        runtime?.refreshBookInfo(book)
    }

    companion object {
        private val PUT_PATTERN = Regex("@put:(\\{[^}]+?\\})", RegexOption.IGNORE_CASE)
        private val EVAL_PATTERN =
            Regex("@get:\\{[^}]+?\\}|\\{\\{[\\w\\W]*?\\}\\}", RegexOption.IGNORE_CASE)
        private val REGEX_PATTERN = Regex("\\$\\d{1,2}")
        private val JS_PATTERN =
            Regex("<js>([\\w\\W]*?)</js>|@js:([\\w\\W]*)", RegexOption.IGNORE_CASE)
        private val WEB_JS_PATTERN = Regex("@webjs:([\\w\\W]{5,})", RegexOption.IGNORE_CASE)
    }
}

internal fun String.splitNotBlank(delimiter: String): List<String> =
    split(delimiter).map { it.trim() }.filter { it.isNotEmpty() }

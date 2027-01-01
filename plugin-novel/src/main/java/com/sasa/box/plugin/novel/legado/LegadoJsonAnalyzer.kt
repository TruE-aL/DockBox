package com.sasa.box.plugin.novel.legado

import com.jayway.jsonpath.DocumentContext
import com.jayway.jsonpath.JsonPath
import org.mozilla.javascript.Scriptable

/** 移植自 Legado AnalyzeByJSonPath，支持 `&& || %%` 与 `{$.xxx}` 内嵌规则。 */
internal class LegadoJsonAnalyzer(json: Any) {

    private var ctx: DocumentContext? = runCatching { parse(json) }.getOrNull()

    private fun parse(json: Any): DocumentContext {
        if (json is DocumentContext) return json
        if (json is String) return JsonPath.parse(json)
        val compatible = toJsonCompatible(json)
        return if (compatible is String) {
            JsonPath.parse(compatible)
        } else {
            JsonPath.parse(compatible)
        }
    }

    fun getString(rule: String): String? {
        if (rule.isEmpty()) return null
        val ruleAnalyzes = LegadoRuleAnalyzer(rule, true)
        val rules = runCatching { ruleAnalyzes.splitRule("&&", "||") }.getOrElse { arrayListOf(rule) }
        if (rules.size == 1) {
            ruleAnalyzes.reSetPos()
            var result = ruleAnalyzes.innerRule("{$.") { getString(it) } ?: ""
            if (result.isEmpty()) {
                runCatching {
                    val ob: Any? = ctx?.read<Any>(normalizePath(rules[0]))
                    result = if (ob is List<*>) {
                        ob.joinToString("\n")
                    } else {
                        ob?.toString() ?: ""
                    }
                }
            }
            return result
        }
        val textList = arrayListOf<String>()
        for (rl in rules) {
            val temp = getString(rl)
            if (!temp.isNullOrEmpty()) {
                textList.add(temp)
                if (ruleAnalyzes.elementsType == "||") break
            }
        }
        return textList.joinToString("\n")
    }

    fun getStringList(rule: String): List<String> {
        val result = ArrayList<String>()
        if (rule.isEmpty()) return result
        val ruleAnalyzes = LegadoRuleAnalyzer(rule, true)
        val rules = runCatching { ruleAnalyzes.splitRule("&&", "||", "%%") }.getOrElse { arrayListOf(rule) }
        if (rules.size == 1) {
            ruleAnalyzes.reSetPos()
            val st = ruleAnalyzes.innerRule("{$.") { getString(it) } ?: ""
            if (st.isEmpty()) {
                runCatching {
                    val obj: Any? = ctx?.read<Any>(normalizePath(rules[0]))
                    when (obj) {
                        is List<*> -> obj.forEach { if (it != null) result.add(it.toString()) }
                        null -> Unit
                        else -> result.add(obj.toString())
                    }
                }
            } else {
                result.add(st)
            }
            return result
        }
        val results = ArrayList<List<String>>()
        for (rl in rules) {
            val temp = getStringList(rl)
            if (temp.isNotEmpty()) {
                results.add(temp)
                if (ruleAnalyzes.elementsType == "||") break
            }
        }
        if (results.isNotEmpty()) {
            if ("%%" == ruleAnalyzes.elementsType) {
                for (i in results[0].indices) {
                    for (temp in results) {
                        if (i < temp.size) result.add(temp[i])
                    }
                }
            } else {
                for (temp in results) result.addAll(temp)
            }
        }
        return result
    }

    fun getObject(rule: String): Any? {
        return runCatching { ctx?.read<Any>(normalizePath(rule)) }.getOrNull()
    }

    private fun normalizePath(rule: String): String {
        val trimmed = rule.trim()
        if (trimmed.isEmpty()) return rule
        return if (trimmed.startsWith("$") || trimmed.startsWith("[") || trimmed.startsWith("@")) {
            rule
        } else {
            "$.$rule"
        }
    }

    fun getList(rule: String): List<Any> {
        val result = ArrayList<Any>()
        if (rule.isEmpty()) return result
        val ruleAnalyzes = LegadoRuleAnalyzer(rule, true)
        val rules = runCatching { ruleAnalyzes.splitRule("&&", "||", "%%") }.getOrElse { arrayListOf(rule) }
        if (rules.size == 1) {
            runCatching {
                val list: Any? = ctx?.read<Any>(normalizePath(rules[0]))
                if (list is List<*>) {
                    list.forEach { if (it != null) result.add(it) }
                } else if (list != null) {
                    result.add(list)
                }
            }
            return result
        }
        val results = ArrayList<List<Any>>()
        for (rl in rules) {
            val temp = getList(rl)
            if (temp.isNotEmpty()) {
                results.add(temp)
                if (ruleAnalyzes.elementsType == "||") break
            }
        }
        if (results.isNotEmpty()) {
            if ("%%" == ruleAnalyzes.elementsType) {
                for (i in results[0].indices) {
                    for (temp in results) {
                        if (i < temp.size) result.add(temp[i])
                    }
                }
            } else {
                for (temp in results) result.addAll(temp)
            }
        }
        return result
    }

    companion object {
        fun toJsonCompatible(value: Any?): Any? {
            return when (value) {
                null -> null
                is String, is Number, is Boolean -> value
                is Map<*, *> -> value.entries.associate { (k, v) ->
                    k.toString() to if (v is Scriptable && v !is Map<*, *>) scriptableToMap(v) else toJsonCompatible(v)
                }

                is Iterable<*> -> value.map { toJsonCompatible(it) }
                is Scriptable -> scriptableToMap(value).let { map ->
                    map.mapValues { toJsonCompatible(it.value) }
                }

                else -> value.toString()
            }
        }

        private fun scriptableToMap(scriptable: Scriptable): Map<String, Any?> {
            val map = LinkedHashMap<String, Any?>()
            for (id in scriptable.ids) {
                val key = id.toString()
                val raw = scriptable.get(key, scriptable)
                if (raw == Scriptable.NOT_FOUND) continue
                map[key] = if (raw is Scriptable && raw !is Map<*, *>) scriptableToMap(raw) else raw
            }
            return map
        }
    }
}

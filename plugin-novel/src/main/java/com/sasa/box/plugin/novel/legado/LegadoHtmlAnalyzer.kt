package com.sasa.box.plugin.novel.legado

import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser
import org.jsoup.select.Collector
import org.jsoup.select.Elements
import org.jsoup.select.Evaluator
import org.seimicrawler.xpath.JXNode

/** 移植自 Legado AnalyzeByJSoup：支持 CSS、`tag./class./id.`、索引、`&& || %%` 等语法。 */
internal class LegadoHtmlAnalyzer(doc: Any) {

    private val element: Element = parse(doc)

    private fun parse(doc: Any): Element {
        if (doc is Element) return doc
        if (doc is JXNode) {
            return if (doc.isElement) doc.asElement() else Jsoup.parse(doc.toString())
        }
        return runCatching {
            if (doc.toString().startsWith("<?xml", true)) {
                return Jsoup.parse(doc.toString(), Parser.xmlParser())
            }
            Jsoup.parse(doc.toString())
        }.getOrDefault(Jsoup.parse(""))
    }

    fun getElements(rule: String): Elements = getElements(element, rule)

    fun getString(ruleStr: String): String? {
        if (ruleStr.isEmpty()) return null
        val list = getStringList(ruleStr)
        if (list.isEmpty()) return null
        if (list.size == 1) return list.first()
        return list.joinToString("\n")
    }

    fun getString0(ruleStr: String): String =
        getStringList(ruleStr).let { if (it.isEmpty()) "" else it[0] }

    fun getStringList(ruleStr: String): List<String> {
        val textS = ArrayList<String>()
        if (ruleStr.isEmpty()) return textS
        val sourceRule = SourceRule(ruleStr)
        if (sourceRule.elementsRule.isEmpty()) {
            textS.add(element.data())
            return textS
        }
        val ruleAnalyzes = LegadoRuleAnalyzer(sourceRule.elementsRule)
        val ruleStrS = runCatching { ruleAnalyzes.splitRule("&&", "||", "%%") }
            .getOrElse { arrayListOf(sourceRule.elementsRule) }
        val results = ArrayList<List<String>>()
        for (ruleStrX in ruleStrS) {
            val temp: List<String>? = if (sourceRule.isCss) {
                val lastIndex = ruleStrX.lastIndexOf('@')
                if (lastIndex >= 0) {
                    getResultLast(
                        element.select(ruleStrX.substring(0, lastIndex)),
                        ruleStrX.substring(lastIndex + 1),
                    )
                } else {
                    getResultLast(element.select(ruleStrX), "text")
                }
            } else {
                getResultList(ruleStrX)
            }
            if (!temp.isNullOrEmpty()) {
                results.add(temp)
                if (ruleAnalyzes.elementsType == "||") break
            }
        }
        if (results.isNotEmpty()) {
            if ("%%" == ruleAnalyzes.elementsType) {
                for (i in results[0].indices) {
                    for (temp in results) {
                        if (i < temp.size) textS.add(temp[i])
                    }
                }
            } else {
                for (temp in results) textS.addAll(temp)
            }
        }
        return textS
    }

    private fun getElements(temp: Element?, rule: String): Elements {
        if (temp == null || rule.isEmpty()) return Elements()
        val elements = Elements()
        val sourceRule = SourceRule(rule)
        val ruleAnalyzes = LegadoRuleAnalyzer(sourceRule.elementsRule)
        val ruleStrS = runCatching { ruleAnalyzes.splitRule("&&", "||", "%%") }
            .getOrElse { arrayListOf(sourceRule.elementsRule) }
        val elementsList = ArrayList<Elements>()
        if (sourceRule.isCss) {
            for (ruleStr in ruleStrS) {
                val tempS = temp.select(ruleStr)
                elementsList.add(tempS)
                if (tempS.isNotEmpty() && ruleAnalyzes.elementsType == "||") break
            }
        } else {
            for (ruleStr in ruleStrS) {
                val rsRule = LegadoRuleAnalyzer(ruleStr)
                rsRule.trim()
                val rs = runCatching { rsRule.splitRule("@") }.getOrElse { arrayListOf(ruleStr) }
                val el: Elements = if (rs.size > 1) {
                    val result = Elements()
                    result.add(temp)
                    for (rl in rs) {
                        val es = Elements()
                        for (et in result) {
                            es.addAll(getElements(et, rl))
                        }
                        result.clear()
                        result.addAll(es)
                    }
                    result
                } else {
                    ElementsSingle().getElementsSingle(temp, ruleStr)
                }
                elementsList.add(el)
                if (el.isNotEmpty() && ruleAnalyzes.elementsType == "||") break
            }
        }
        if (elementsList.isNotEmpty()) {
            if ("%%" == ruleAnalyzes.elementsType) {
                for (i in elementsList[0].indices) {
                    for (es in elementsList) {
                        if (i < es.size) elements.add(es[i])
                    }
                }
            } else {
                for (es in elementsList) elements.addAll(es)
            }
        }
        return elements
    }

    private fun getResultList(ruleStr: String): ArrayList<String>? {
        if (ruleStr.isEmpty()) return null
        val elements = Elements()
        elements.add(element)
        val rule = LegadoRuleAnalyzer(ruleStr)
        rule.trim()
        val rules = runCatching { rule.splitRule("@") }.getOrElse { arrayListOf(ruleStr) }
        if (rules.isEmpty()) return null
        val last = rules.size - 1
        for (i in 0 until last) {
            val es = Elements()
            for (elt in elements) {
                es.addAll(ElementsSingle().getElementsSingle(elt, rules[i]))
            }
            elements.clear()
            elements.addAll(es)
        }
        return if (elements.isEmpty()) null else getResultLast(elements, rules[last])
    }

    private fun getResultLast(elements: Elements, lastRule: String): ArrayList<String> {
        val textS = ArrayList<String>()
        when (lastRule) {
            "text" -> for (element in elements) {
                val text = element.text()
                if (text.isNotEmpty()) textS.add(text)
            }

            "textNodes" -> for (element in elements) {
                val tn = arrayListOf<String>()
                for (item in element.textNodes()) {
                    val text = item.text().trim { it <= ' ' }
                    if (text.isNotEmpty()) tn.add(text)
                }
                if (tn.isNotEmpty()) textS.add(tn.joinToString("\n"))
            }

            "ownText" -> for (element in elements) {
                val text = element.ownText()
                if (text.isNotEmpty()) textS.add(text)
            }

            "html" -> {
                val copy = Elements()
                for (element in elements) copy.add(element.clone())
                copy.select("script").remove()
                copy.select("style").remove()
                val html = copy.outerHtml()
                if (html.isNotEmpty()) textS.add(html)
            }

            "all" -> textS.add(elements.clone().outerHtml())

            else -> for (element in elements) {
                val url = element.attr(lastRule)
                if (url.isBlank() || textS.contains(url)) continue
                textS.add(url)
            }
        }
        return textS
    }

    private data class SourceRule(val ruleStr: String) {
        var isCss: Boolean = false
        val elementsRule: String = if (ruleStr.startsWith("@CSS:", true)) {
            isCss = true
            ruleStr.substring(5).trim { it <= ' ' }
        } else {
            ruleStr
        }
    }

    /**
     * 单个元素按一条规则定位：
     * `tag.div.-1`、`class.name.0`、`div.list[-1, 0:2]`、`div.list[!0]` 等。
     */
    class ElementsSingle(
        private var split: Char = '.',
        private var beforeRule: String = "",
        private val indexDefault: MutableList<Int> = mutableListOf(),
        private val indexes: MutableList<Any> = mutableListOf(),
    ) {
        fun getElementsSingle(temp: Element, rawRule: String): Elements {
            findIndexSet(rawRule)
            val elements: Elements = if (beforeRule.isEmpty()) {
                temp.children()
            } else {
                val rules = beforeRule.split(".")
                when (rules[0]) {
                    "children" -> temp.children()
                    "class" -> temp.getElementsByClass(rules.getOrElse(1) { "" })
                    "tag" -> temp.getElementsByTag(rules.getOrElse(1) { "" })
                    "id" -> Collector.collect(Evaluator.Id(rules.getOrElse(1) { "" }), temp)
                    "text" -> temp.getElementsContainingOwnText(rules.getOrElse(1) { "" })
                    else -> temp.select(beforeRule)
                }
            }
            val len = elements.size
            val lastIndexes = (indexDefault.size - 1).takeIf { it != -1 } ?: (indexes.size - 1)
            val indexSet = LinkedHashSet<Int>()
            if (indexes.isEmpty()) {
                for (ix in lastIndexes downTo 0) {
                    val it = indexDefault[ix]
                    if (it in 0 until len) {
                        indexSet.add(it)
                    } else if (it < 0 && len >= -it) {
                        indexSet.add(it + len)
                    }
                }
            } else {
                for (ix in lastIndexes downTo 0) {
                    when (val value = indexes[ix]) {
                        is Triple<*, *, *> -> {
                            @Suppress("UNCHECKED_CAST")
                            val tuple = value as Triple<Int?, Int?, Int>
                            var start = tuple.first ?: 0
                            if (start < 0) start += len
                            var end = tuple.second ?: (len - 1)
                            if (end < 0) end += len
                            if ((start < 0 && end < 0) || (start >= len && end >= len)) continue
                            if (start >= len) start = len - 1 else if (start < 0) start = 0
                            if (end >= len) end = len - 1 else if (end < 0) end = 0
                            val stepX = tuple.third
                            if (start == end || stepX >= len) {
                                indexSet.add(start)
                                continue
                            }
                            val step = if (stepX > 0) stepX else if (-stepX < len) stepX + len else 1
                            if (end > start) {
                                var i = start
                                while (i <= end) {
                                    indexSet.add(i)
                                    i += step
                                }
                            } else {
                                var i = start
                                while (i >= end) {
                                    indexSet.add(i)
                                    i -= step
                                }
                            }
                        }

                        is Int -> {
                            if (value in 0 until len) {
                                indexSet.add(value)
                            } else if (value < 0 && len >= -value) {
                                indexSet.add(value + len)
                            }
                        }
                    }
                }
            }
            if (len == 0) return Elements()
            if (split == '!') {
                val filtered = Elements()
                for (i in 0 until len) if (i !in indexSet) filtered.add(elements[i])
                return filtered
            } else if (split == '.') {
                val es = Elements()
                for (pcInt in indexSet) if (pcInt in 0 until len) es.add(elements[pcInt])
                return es
            }
            return elements
        }

        private fun findIndexSet(rawRule: String) {
            val rus = rawRule.trim { it <= ' ' }
            if (rus.isEmpty()) {
                split = ' '
                beforeRule = ""
                return
            }
            var len = rus.length
            var curInt: Int?
            var curMinus = false
            val curList = mutableListOf<Int?>()
            var l = ""
            val head = rus.last() == ']'
            if (head) {
                len--
                while (len-- >= 0) {
                    var rl = rus[len]
                    if (rl == ' ') continue
                    if (rl in '0'..'9') {
                        l = rl + l
                    } else if (rl == '-') {
                        curMinus = true
                    } else {
                        curInt = if (l.isEmpty()) null else if (curMinus) -l.toInt() else l.toInt()
                        when (rl) {
                            ':' -> curList.add(curInt)
                            else -> {
                                if (curList.isEmpty()) {
                                    if (curInt == null) break
                                    indexes.add(curInt)
                                } else {
                                    indexes.add(
                                        Triple(
                                            curInt,
                                            curList.last(),
                                            if (curList.size == 2) curList.first() ?: 1 else 1,
                                        ),
                                    )
                                    curList.clear()
                                }
                                if (rl == '!') {
                                    split = '!'
                                    do {
                                        if (len <= 0) break
                                        rl = rus[--len]
                                    } while (len > 0 && rl == ' ')
                                }
                                if (rl == '[') {
                                    beforeRule = rus.substring(0, len)
                                    return
                                }
                                if (rl != ',') break
                            }
                        }
                        l = ""
                        curMinus = false
                    }
                }
            } else {
                while (len-- >= 0) {
                    val rl = rus[len]
                    if (rl == ' ') continue
                    if (rl in '0'..'9') {
                        l = rl + l
                    } else if (rl == '-') {
                        curMinus = true
                    } else {
                        if (rl == '!' || rl == '.' || rl == ':') {
                            if (l.isNotEmpty()) {
                                indexDefault.add(if (curMinus) -l.toInt() else l.toInt())
                            }
                            if (rl != ':') {
                                split = rl
                                beforeRule = rus.substring(0, len)
                                return
                            }
                        } else {
                            break
                        }
                        l = ""
                        curMinus = false
                    }
                }
            }
            split = ' '
            beforeRule = rus
        }
    }
}

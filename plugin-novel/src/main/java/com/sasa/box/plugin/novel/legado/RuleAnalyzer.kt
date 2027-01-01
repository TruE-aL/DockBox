package com.sasa.box.plugin.novel.legado

/**
 * Legado 规则切分器，按 `@` / `&&` / `||` / `%%` 切分规则，
 * 同时跳过 `[]`、`()`、引号与 `{{}}` 内出现的分隔符。
 *
 * 与上游 `RuleAnalyzer` 保持同样的语义与边界处理。
 */
internal class LegadoRuleAnalyzer(
    private val data: String,
    private val code: Boolean = false,
) {
    private val queue: String = data
    private var pos: Int = 0
    private var start: Int = 0
    private var startX: Int = 0
    private var rule: ArrayList<String> = ArrayList()
    private var step: Int = 0
    var elementsType: String = ""

    fun trim() {
        if (pos >= queue.length) return
        if (queue[pos] == '@' || queue[pos] < '!') {
            pos++
            while (pos < queue.length && (queue[pos] == '@' || queue[pos] < '!')) pos++
            start = pos
            startX = pos
        }
    }

    fun reSetPos() {
        pos = 0
        startX = 0
    }

    private fun consumeTo(seq: String): Boolean {
        start = pos
        val offset = queue.indexOf(seq, pos)
        return if (offset != -1) {
            pos = offset
            true
        } else {
            false
        }
    }

    private fun consumeToAny(vararg seq: String): Boolean {
        var p = pos
        while (p < queue.length) {
            for (s in seq) {
                if (queue.regionMatches(p, s, 0, s.length)) {
                    step = s.length
                    this.pos = p
                    return true
                }
            }
            p++
        }
        return false
    }

    private fun findToAny(vararg seq: Char): Int {
        var p = pos
        while (p < queue.length) {
            for (s in seq) if (queue[p] == s) return p
            p++
        }
        return -1
    }

    private fun chompCodeBalanced(open: Char, close: Char): Boolean {
        var p = pos
        var depth = 0
        var otherDepth = 0
        var inSingleQuote = false
        var inDoubleQuote = false
        do {
            if (p == queue.length) break
            val c = queue[p++]
            if (c != ESC) {
                if (c == '\'' && !inDoubleQuote) {
                    inSingleQuote = !inSingleQuote
                } else if (c == '"' && !inSingleQuote) {
                    inDoubleQuote = !inDoubleQuote
                }
                if (inSingleQuote || inDoubleQuote) continue
                if (c == '[') {
                    depth++
                } else if (c == ']') {
                    depth--
                } else if (depth == 0) {
                    if (c == open) otherDepth++ else if (c == close) otherDepth--
                }
            } else {
                p++
            }
        } while (depth > 0 || otherDepth > 0)
        return if (depth > 0 || otherDepth > 0) {
            false
        } else {
            this.pos = p
            true
        }
    }

    private fun chompRuleBalanced(open: Char, close: Char): Boolean {
        var p = pos
        var depth = 0
        var inSingleQuote = false
        var inDoubleQuote = false
        do {
            if (p == queue.length) break
            val c = queue[p++]
            if (c == '\'' && !inDoubleQuote) {
                inSingleQuote = !inSingleQuote
            } else if (c == '"' && !inSingleQuote) {
                inDoubleQuote = !inDoubleQuote
            }
            if (inSingleQuote || inDoubleQuote) continue
            if (c == '\\') {
                p++
                continue
            }
            if (c == open) depth++ else if (c == close) depth--
        } while (depth > 0)
        return if (depth > 0) {
            false
        } else {
            this.pos = p
            true
        }
    }

    private fun chompBalanced(open: Char, close: Char): Boolean =
        if (code) chompCodeBalanced(open, close) else chompRuleBalanced(open, close)

    fun splitRule(vararg split: String): ArrayList<String> {
        if (split.size == 1) {
            elementsType = split[0]
            return if (!consumeTo(elementsType)) {
                rule += queue.substring(startX)
                rule
            } else {
                step = elementsType.length
                splitRuleNext()
            }
        } else if (!consumeToAny(*split)) {
            rule += queue.substring(startX)
            return rule
        }
        val end = pos
        pos = start
        var st: Int
        do {
            st = findToAny('[', '(')
            if (st == -1) {
                rule = arrayListOf(queue.substring(startX, end))
                elementsType = queue.substring(end, end + step)
                pos = end + step
                while (consumeTo(elementsType)) {
                    rule += queue.substring(start, pos)
                    pos += step
                }
                rule += queue.substring(pos)
                return rule
            }
            if (st > end) {
                rule = arrayListOf(queue.substring(startX, end))
                elementsType = queue.substring(end, end + step)
                pos = end + step
                while (consumeTo(elementsType) && pos < st) {
                    rule += queue.substring(start, pos)
                    pos += step
                }
                return if (pos > st) {
                    startX = start
                    splitRuleNext()
                } else {
                    rule += queue.substring(pos)
                    rule
                }
            }
            pos = st
            val next = if (queue[pos] == '[') ']' else ')'
            if (!chompBalanced(queue[pos], next)) {
                throw IllegalStateException("规则未闭合: ${queue.substring(0, start)}后未平衡")
            }
        } while (end > pos)
        start = pos
        return splitRule(*split)
    }

    private fun splitRuleNext(): ArrayList<String> {
        val end = pos
        pos = start
        var st: Int
        do {
            st = findToAny('[', '(')
            if (st == -1) {
                rule += queue.substring(startX, end)
                pos = end + step
                while (consumeTo(elementsType)) {
                    rule += queue.substring(start, pos)
                    pos += step
                }
                rule += queue.substring(pos)
                return rule
            }
            if (st > end) {
                rule += queue.substring(startX, end)
                pos = end + step
                while (consumeTo(elementsType) && pos < st) {
                    rule += queue.substring(start, pos)
                    pos += step
                }
                return if (pos > st) {
                    startX = start
                    splitRuleNext()
                } else {
                    rule += queue.substring(pos)
                    rule
                }
            }
            pos = st
            val next = if (queue[pos] == '[') ']' else ')'
            if (!chompBalanced(queue[pos], next)) {
                throw IllegalStateException("规则未闭合: ${queue.substring(0, start)}后未平衡")
            }
        } while (end > pos)
        start = pos
        return if (!consumeTo(elementsType)) {
            rule += queue.substring(startX)
            rule
        } else {
            splitRuleNext()
        }
    }

    fun innerRule(
        inner: String,
        startStep: Int = 1,
        endStep: Int = 1,
        fr: (String) -> String?,
    ): String {
        val st = StringBuilder()
        while (consumeTo(inner)) {
            val posPre = pos
            if (chompCodeBalanced('{', '}')) {
                val frv = fr(queue.substring(posPre + startStep, pos - endStep))
                if (!frv.isNullOrEmpty()) {
                    st.append(queue.substring(startX, posPre)).append(frv)
                    startX = pos
                    continue
                }
            }
            pos += inner.length
        }
        return if (startX == 0) "" else st.append(queue.substring(minOf(startX, queue.length))).toString()
    }

    fun innerRule(
        startStr: String,
        endStr: String,
        fr: (String) -> String?,
    ): String {
        val st = StringBuilder()
        while (consumeTo(startStr)) {
            pos += startStr.length
            val posPre = pos
            if (consumeTo(endStr)) {
                val frv = fr(queue.substring(posPre, pos))
                st.append(queue.substring(startX, posPre - startStr.length)).append(frv)
                pos += endStr.length
                startX = pos
            }
        }
        return if (startX == 0) queue else st.append(queue.substring(minOf(startX, queue.length))).toString()
    }

    companion object {
        private const val ESC = '\\'
    }
}

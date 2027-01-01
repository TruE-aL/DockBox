package com.sasa.box.plugin.novel.legado

/** 移植自 Legado AnalyzeByRegex。 */
internal object LegadoRegexAnalyzer {
    fun getElement(res: String, regs: List<String>, index: Int = 0): List<String>? {
        if (regs.isEmpty() || index >= regs.size) return null
        val regex = runCatching { Regex(regs[index]) }.getOrNull() ?: return null
        val firstMatch = regex.find(res) ?: return null
        return if (index + 1 == regs.size) {
            ArrayList(firstMatch.groupValues)
        } else {
            val result = StringBuilder()
            for (m in regex.findAll(res)) result.append(m.value)
            getElement(result.toString(), regs, index + 1)
        }
    }

    fun getElements(res: String, regs: List<String>, index: Int = 0): List<List<String>> {
        if (regs.isEmpty() || index >= regs.size) return emptyList()
        val regex = runCatching { Regex(regs[index]) }.getOrNull() ?: return emptyList()
        if (regex.find(res) == null) return emptyList()
        return if (index + 1 == regs.size) {
            val books = ArrayList<List<String>>()
            for (m in regex.findAll(res)) {
                books.add(ArrayList(m.groupValues))
            }
            books
        } else {
            val result = StringBuilder()
            for (m in regex.findAll(res)) result.append(m.value)
            getElements(result.toString(), regs, index + 1)
        }
    }
}

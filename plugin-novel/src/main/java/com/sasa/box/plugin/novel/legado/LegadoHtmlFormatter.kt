package com.sasa.box.plugin.novel.legado

/** 移植自 Legado HtmlFormatter 的正文/简介净化格式化。 */
internal object LegadoHtmlFormatter {
    private val nbspRegex = Regex("(&nbsp;)+")
    private val espRegex = Regex("(&ensp;|&emsp;)")
    private val noPrintRegex = Regex("(&thinsp;|&zwnj;|&zwj;|\u2009|\u200C|\u200D)")
    private val wrapHtmlRegex = Regex("</?(?:div|p|br|hr|h\\d|article|dd|dl)[^>]*>")
    private val commentRegex = Regex("<!--[^>]*-->")
    private val notImgHtmlRegex = Regex("</?(?!img)[a-zA-Z]+(?=[ >])[^<>]*>")
    private val otherHtmlRegex = Regex("</?[a-zA-Z]+(?=[ >])[^<>]*>")
    private val indent1Regex = Regex("\\s*\\n+\\s*")
    private val indent2Regex = Regex("^[\\n\\s]+")
    private val lastRegex = Regex("[\\n\\s]+$")
    private val imageTagRegex = Regex("<img[^>]*>", RegexOption.IGNORE_CASE)
    private val srcAttrRegex = Regex(
        "\\s(?:data-src|data-original|src)\\s*=\\s*['\"]([^'\"]*)['\"]",
        RegexOption.IGNORE_CASE,
    )

    fun format(html: String?, otherRegex: Regex = otherHtmlRegex): String {
        html ?: return ""
        return html
            .replace(nbspRegex, " ")
            .replace(espRegex, " ")
            .replace(noPrintRegex, "")
            .replace(wrapHtmlRegex, "\n")
            .replace(commentRegex, "")
            .replace(otherRegex, "")
            .replace(indent1Regex, "\n　　")
            .replace(indent2Regex, "　　")
            .replace(lastRegex, "")
    }

    fun formatKeepImg(html: String?, redirectUrl: String? = null): String {
        if (html == null) return ""
        val keepImg = format(html, notImgHtmlRegex)
        return imageTagRegex.replace(keepImg) { match ->
            val value = match.value
            val src = srcAttrRegex.find(value)?.groupValues?.get(1)
            if (src.isNullOrBlank()) {
                value
            } else {
                val resolved = LegadoUrls.absolute(redirectUrl, src)
                "<img src=\"$resolved\">"
            }
        }
    }
}

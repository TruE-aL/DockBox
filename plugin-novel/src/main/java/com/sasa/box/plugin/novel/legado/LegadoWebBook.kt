package com.sasa.box.plugin.novel.legado

import com.google.gson.JsonParser
import com.sasa.box.kernel.model.MediaItem

class LegadoContentResult(
    val content: String,
    val chapterTitle: String?,
)

/**
 * 移植自 Legado WebBook / BookList / BookInfo / BookChapterList / BookContent 的主流程。
 * 覆盖发现页、搜索、详情、多页目录、多页正文、子内容、标题与全文替换。
 */
class LegadoWebBook(val runtime: LegadoSourceRuntime) {
    private val source = runtime.source

    // ---------------- 发现页 ----------------

    fun exploreKinds(): List<LegadoExploreKind> {
        val raw = source.exploreUrl?.trim().orEmpty()
        if (raw.isEmpty()) return emptyList()
        val cacheKey = "exploreKinds:" + LegadoEncoding.md5(source.bookSourceUrl + raw)
        var ruleStr = runtime.cacheGet(cacheKey)
        if (ruleStr == null) {
            ruleStr = if (raw.startsWith("<js>", true) || raw.startsWith("@js:", true)) {
                val jsStr = if (raw.startsWith("@", true)) {
                    raw.substring(4)
                } else {
                    val end = raw.lastIndexOf("</js>", ignoreCase = true)
                    if (end > 4) raw.substring(4, end) else raw.substring(4)
                }
                val rule = LegadoAnalyzeRule(null, source, runtime)
                val result = runtime.evalJs(
                    jsStr,
                    rule,
                    null,
                    mapOf("infoMap" to runtime.infoMapBinding),
                )?.toString()?.trim().orEmpty()
                if (result.isNotEmpty()) runtime.cachePut(cacheKey, result, 0)
                result
            } else {
                raw
            }
        }
        if (ruleStr.isBlank()) return emptyList()
        return runCatching {
            val trimmed = ruleStr.trim()
            if (trimmed.startsWith("[")) {
                val array = JsonParser.parseString(trimmed).asJsonArray
                array.mapNotNull { element ->
                    element.takeIf { it.isJsonObject }?.asJsonObject?.let {
                        LegadoExploreKind.parse(it)
                    }
                }
            } else {
                trimmed.split(Regex("(&&|\\n)+"))
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .map { kindStr ->
                        val parts = kindStr.split("::")
                        LegadoExploreKind(
                            title = parts.first().trim(),
                            url = parts.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() },
                        )
                    }
            }
        }.onFailure {
            runtime.log("解析发现页失败: ${it.message}")
        }.getOrDefault(emptyList())
    }

    fun findExploreKind(kindId: String): LegadoExploreKind? {
        val kinds = exploreKinds()
        return kinds.firstOrNull { it.title == kindId }
            ?: kindId.toIntOrNull()?.let { kinds.getOrNull(it) }
    }

    fun homeItems(): List<MediaItem> {
        val kind = exploreKinds().firstOrNull {
            it.type.equals(LegadoExploreKind.TYPE_URL, true) && !it.url.isNullOrBlank()
        } ?: return emptyList()
        return exploreBook(kind, 1)
    }

    fun exploreById(kindId: String, page: Int, filter: Map<String, String>): List<MediaItem> {
        if (filter.isNotEmpty()) {
            runtime.infoMapStore().putAll(filter)
            runtime.saveInfoMap()
            val raw = source.exploreUrl?.trim().orEmpty()
            if (raw.isNotEmpty()) {
                runtime.cacheDelete("exploreKinds:" + LegadoEncoding.md5(source.bookSourceUrl + raw))
            }
        }
        val kind = findExploreKind(kindId) ?: return emptyList()
        return exploreBook(kind, page)
    }

    fun exploreBook(
        kind: LegadoExploreKind,
        page: Int,
    ): List<MediaItem> {
        val rawUrl = kind.url?.takeIf { it.isNotBlank() } ?: return emptyList()
        val urlStr = buildExploreUrl(rawUrl, page)
        val ruleData = LegadoRuleDataImpl()
        return runCatching {
            val analyzeUrl = LegadoAnalyzeUrl(
                mUrl = urlStr,
                key = null,
                page = page,
                baseUrl = source.bookSourceUrl,
                source = source,
                ruleData = ruleData,
                runtime = runtime,
            )
            val res = analyzeUrl.getStrResponse()
            analyzeBookList(res, ruleData, analyzeUrl, isSearch = false)
        }.onFailure {
            runtime.log("发现页加载失败: ${it.message}")
        }.getOrDefault(emptyList())
    }

    private fun buildExploreUrl(rawUrl: String, page: Int): String {
        val url = rawUrl
        if (page <= 1) return url
        if (url.contains("<") || url.contains("{{") || url.contains("}}") ||
            url.contains("@js:", true) || url.contains("<js>", true) ||
            Regex("\\s*,\\s*(?=\\{)").containsMatchIn(url)
        ) {
            return url
        }
        val param = source.ruleExplore.pageParam?.takeIf { it.isNotBlank() } ?: "page"
        val hashIndex = url.indexOf('#')
        val base = if (hashIndex >= 0) url.substring(0, hashIndex) else url
        val fragment = if (hashIndex >= 0) url.substring(hashIndex) else ""
        val pattern = Regex("([?&])${Regex.escape(param)}=\\d+")
        val withPage = if (pattern.containsMatchIn(base)) {
            pattern.replace(base) { "${it.groupValues[1]}$param=$page" }
        } else {
            base + (if (base.contains('?')) "&" else "?") + "$param=$page"
        }
        return withPage + fragment
    }

    // ---------------- 搜索 / 列表 ----------------

    fun search(query: String, page: Int): Pair<List<MediaItem>, Boolean> {
        val searchUrl = source.searchUrl?.takeIf { it.isNotBlank() } ?: return emptyList<MediaItem>() to false
        val ruleData = LegadoRuleDataImpl()
        return runCatching {
            val analyzeUrl = LegadoAnalyzeUrl(
                mUrl = searchUrl,
                key = query,
                page = page,
                baseUrl = source.bookSourceUrl,
                source = source,
                ruleData = ruleData,
                runtime = runtime,
            )
            val res = analyzeUrl.getStrResponse()
            val items = analyzeBookList(res, ruleData, analyzeUrl, isSearch = true)
            items to items.isNotEmpty()
        }.onFailure {
            runtime.log("搜索失败: ${it.message}")
        }.getOrDefault(emptyList<MediaItem>() to false)
    }

    private data class ListRuleSet(
        val bookList: String?,
        val name: String?,
        val author: String?,
        val intro: String?,
        val kind: String?,
        val lastChapter: String?,
        val updateTime: String?,
        val bookUrl: String?,
        val coverUrl: String?,
        val wordCount: String?,
    )

    private fun searchRuleSet(): ListRuleSet {
        val r = source.ruleSearch
        return ListRuleSet(
            r.bookList, r.name, r.author, r.intro, r.kind, r.lastChapter,
            r.updateTime, r.bookUrl, r.coverUrl, r.wordCount,
        )
    }

    private fun exploreRuleSet(): ListRuleSet {
        val r = source.ruleExplore
        return ListRuleSet(
            r.bookList, r.name, r.author, r.intro, r.kind, r.lastChapter,
            r.updateTime, r.bookUrl, r.coverUrl, r.wordCount,
        )
    }

    private fun analyzeBookList(
        res: LegadoHttpResult,
        outerRuleData: LegadoRuleDataImpl,
        analyzeUrl: LegadoAnalyzeUrl,
        isSearch: Boolean,
    ): List<MediaItem> {
        val baseUrl = res.url
        val body = res.body
        val analyzeRule = LegadoAnalyzeRule(outerRuleData, source, runtime)
        analyzeRule.setContent(body, baseUrl)
        analyzeRule.setRedirectUrl(baseUrl)

        val pattern = source.bookUrlPattern
        if (isSearch && !pattern.isNullOrBlank() &&
            runCatching { Regex(pattern).matches(baseUrl) }.getOrDefault(false)
        ) {
            runtime.getOrCreateBook(baseUrl).let { book ->
                outerRuleData.variableMap.forEach { (k, v) -> book.putVariable(k, v) }
                analyzeBookInfo(book, body, baseUrl, baseUrl, canReName = true)
                return listOfNotNull(bookToItem(book))
            }
        }

        val listRuleSet = when {
            isSearch -> searchRuleSet()
            source.ruleExplore.bookList.isNullOrBlank() -> searchRuleSet()
            else -> exploreRuleSet()
        }
        var listRule = listRuleSet.bookList.orEmpty()
        var reverse = false
        if (listRule.startsWith("-")) {
            reverse = true
            listRule = listRule.substring(1)
        }
        if (listRule.startsWith("+")) {
            listRule = listRule.substring(1)
        }
        val collections = runCatching { analyzeRule.getElements(listRule) }.getOrDefault(emptyList())
        val result = ArrayList<MediaItem>()
        if (collections.isEmpty() && pattern.isNullOrBlank()) {
            val book = runtime.getOrCreateBook(baseUrl)
            outerRuleData.variableMap.forEach { (k, v) -> book.putVariable(k, v) }
            analyzeBookInfo(book, body, baseUrl, baseUrl, canReName = true)
            bookToItem(book)?.let { result.add(it) }
            return result
        }

        val ruleName = analyzeRule.splitSourceRule(listRuleSet.name)
        val ruleBookUrl = analyzeRule.splitSourceRule(listRuleSet.bookUrl)
        val ruleAuthor = analyzeRule.splitSourceRule(listRuleSet.author)
        val ruleCover = analyzeRule.splitSourceRule(listRuleSet.coverUrl)
        val ruleIntro = analyzeRule.splitSourceRule(listRuleSet.intro)
        val ruleKind = analyzeRule.splitSourceRule(listRuleSet.kind)
        val ruleLastChapter = analyzeRule.splitSourceRule(listRuleSet.lastChapter)
        val ruleWordCount = analyzeRule.splitSourceRule(listRuleSet.wordCount)

        val dedupe = LinkedHashMap<String, MediaItem>()
        for ((index, item) in collections.withIndex()) {
            val tempBook = LegadoBook()
            tempBook.variableMap.putAll(outerRuleData.variableMap)
            analyzeRule.setRuleData(tempBook)
            analyzeRule.setContent(item)
            val title = runCatching { analyzeRule.getString(ruleName) }.getOrDefault("").trim()
            if (title.isEmpty()) continue
            val author = runCatching { analyzeRule.getString(ruleAuthor) }.getOrDefault("").trim()
            val kind = runCatching {
                analyzeRule.getStringList(ruleKind)?.joinToString(",")
            }.getOrNull().orEmpty().take(1000)
            val intro = runCatching {
                LegadoHtmlFormatter.format(analyzeRule.getString(ruleIntro)).take(5000)
            }.getOrDefault("")
            val coverRaw = runCatching { analyzeRule.getString(ruleCover) }.getOrDefault("")
            val cover = if (coverRaw.isNotEmpty()) LegadoUrls.absolute(baseUrl, coverRaw) else null
            val wordCount = runCatching { analyzeRule.getString(ruleWordCount) }.getOrDefault("")
            val latest = runCatching { analyzeRule.getString(ruleLastChapter) }.getOrDefault("")
            var bookUrl = runCatching {
                analyzeRule.getString(ruleBookUrl, isUrl = true)
            }.getOrDefault("")
            if (bookUrl.isEmpty()) bookUrl = baseUrl
            tempBook.bookUrl = bookUrl
            val stored = runtime.getOrCreateBook(bookUrl)
            tempBook.variableMap.forEach { (k, v) -> stored.putVariable(k, v) }
            stored.name = title
            stored.author = author
            stored.kind = kind
            stored.intro = intro
            stored.coverUrl = cover
            stored.latestChapterTitle = latest
            stored.wordCount = wordCount
            stored.origin = source.bookSourceUrl
            stored.originName = source.bookSourceName
            val mediaItem = MediaItem(
                id = bookUrl,
                title = title,
                cover = cover,
                subtitle = author.takeIf { it.isNotEmpty() },
                description = intro.takeIf { it.isNotEmpty() },
                tags = kind.split(',', '，', '/').map { it.trim() }.filter { it.isNotEmpty() },
                extra = buildMap {
                    if (latest.isNotEmpty()) put("latestChapter", latest)
                    if (wordCount.isNotEmpty()) put("wordCount", wordCount)
                },
                sourceId = null,
            )
            dedupe.putIfAbsent(bookUrl + "\u0000" + title, mediaItem)
        }
        result.addAll(dedupe.values)
        if (reverse) result.reverse()
        return result
    }

    private fun bookToItem(book: LegadoBook): MediaItem? {
        val title = book.name.ifBlank { book.bookUrl }
        if (title.isBlank()) return null
        return MediaItem(
            id = book.bookUrl,
            title = title,
            cover = book.coverUrl,
            subtitle = book.author.takeIf { it.isNotBlank() },
            description = book.intro.takeIf { it.isNotBlank() },
            tags = book.kind.split(',', '，', '/').map { it.trim() }.filter { it.isNotEmpty() },
            extra = buildMap {
                if (book.latestChapterTitle.isNotBlank()) put("latestChapter", book.latestChapterTitle)
                if (book.wordCount.isNotBlank()) put("wordCount", book.wordCount)
            },
        )
    }

    // ---------------- 详情 ----------------

    fun detail(bookUrl: String): LegadoBook? {
        val book = runtime.getOrCreateBook(bookUrl)
        if (book.tocUrl.isBlank()) {
            loadBookInfo(book, bookUrl)
        }
        return book.takeIf { it.name.isNotBlank() || it.tocUrl.isNotBlank() }
    }

    private fun loadBookInfo(book: LegadoBook, bookUrl: String, canReName: Boolean = true) {
        val analyzeUrl = LegadoAnalyzeUrl(
            mUrl = bookUrl,
            baseUrl = bookUrl,
            source = source,
            ruleData = book,
            runtime = runtime,
        )
        val res = analyzeUrl.getStrResponse()
        analyzeBookInfo(book, res.body, bookUrl, res.url, canReName)
    }

    private fun analyzeBookInfo(
        book: LegadoBook,
        body: String,
        baseUrl: String,
        redirectUrl: String,
        canReName: Boolean,
    ) {
        val infoRule = source.ruleBookInfo
        val analyzeRule = LegadoAnalyzeRule(book, source, runtime)
        analyzeRule.isFromBookInfo = true
        analyzeRule.setContent(body, baseUrl)
        analyzeRule.setRedirectUrl(redirectUrl)
        if (!infoRule.init.isNullOrBlank()) {
            analyzeRule.setContent(analyzeRule.getElement(infoRule.init))
        }
        runCatching { analyzeRule.getString(infoRule.name) }.getOrNull()?.trim()?.let {
            if (it.isNotEmpty() && (canReName || book.name.isEmpty())) book.name = it
        }
        runCatching { analyzeRule.getString(infoRule.author) }.getOrNull()?.trim()?.let {
            if (it.isNotEmpty() && (canReName || book.author.isEmpty())) book.author = it
        }
        runCatching { analyzeRule.getStringList(infoRule.kind)?.joinToString(",")?.take(1000) }
            .getOrNull()?.takeIf { it.isNotEmpty() }?.let { book.kind = it }
        runCatching { analyzeRule.getString(infoRule.wordCount) }.getOrNull()?.takeIf { it.isNotEmpty() }
            ?.let { book.wordCount = it }
        runCatching { analyzeRule.getString(infoRule.lastChapter) }.getOrNull()?.takeIf { it.isNotEmpty() }
            ?.let { book.latestChapterTitle = it }
        runCatching {
            val intro = analyzeRule.getString(infoRule.intro)
            val introTrim = intro.trimStart()
            if (introTrim.startsWith("<usehtml>") || introTrim.startsWith("<md>") ||
                introTrim.startsWith("<useweb>")
            ) {
                book.intro = introTrim
            } else {
                LegadoHtmlFormatter.format(introTrim).take(5000).let {
                    if (it.isNotEmpty()) book.intro = it
                }
            }
        }
        runCatching { analyzeRule.getString(infoRule.coverUrl) }.getOrNull()?.let {
            if (it.isNotEmpty()) book.coverUrl = LegadoUrls.absolute(redirectUrl, it)
        }
        val tocUrl = runCatching { analyzeRule.getString(infoRule.tocUrl, null, true) }
            .getOrDefault("")
        book.tocUrl = tocUrl.ifEmpty { baseUrl }
        if (book.tocUrl == baseUrl) {
            book.tocHtml = body
        }
    }

    // ---------------- 目录 ----------------

    fun chapters(bookUrl: String): List<LegadoChapter> {
        val book = runtime.getOrCreateBook(bookUrl)
        if (book.tocUrl.isBlank()) {
            runCatching { loadBookInfo(book, bookUrl) }
        }
        if (book.tocUrl.isBlank()) return emptyList()
        val tocRule = source.ruleToc
        runPreUpdateJs(book, bookUrl, tocRule)
        var listRule = tocRule.chapterList.orEmpty()
        var reverse = false
        if (listRule.startsWith("-")) {
            reverse = true
            listRule = listRule.substring(1)
        }
        if (listRule.startsWith("+")) {
            listRule = listRule.substring(1)
        }
        val chapterList = ArrayList<LegadoChapter>()
        val visited = HashSet<String>()
        val queue = ArrayDeque<Pair<String, String?>>() // (urlToFetch, preloadedBody)
        val firstToc = book.tocUrl
        val firstBody = if (book.tocHtml != null && firstToc == bookUrl) book.tocHtml else null
        queue.add(firstToc to firstBody)
        visited.add(firstToc)
        var pageCount = 0
        while (queue.isNotEmpty() && pageCount < 200) {
            val (pageUrl, preloadedBody) = queue.removeFirst()
            pageCount++
            val body: String
            val redirectUrl: String
            if (preloadedBody != null) {
                body = preloadedBody
                redirectUrl = pageUrl
            } else {
                val analyzeUrl = LegadoAnalyzeUrl(
                    mUrl = pageUrl,
                    baseUrl = pageUrl,
                    source = source,
                    ruleData = book,
                    runtime = runtime,
                )
                val res = analyzeUrl.getStrResponse()
                body = res.body
                redirectUrl = res.url
            }
            val data = analyzeChapterPage(book, pageUrl, redirectUrl, body, tocRule, listRule, getNext = true)
            chapterList.addAll(data.first)
            for (next in data.second) {
                if (next.isNotBlank() && visited.add(next)) {
                    queue.add(next to null)
                }
            }
        }
        if (chapterList.isEmpty()) return emptyList()
        val ordered = ArrayList<LegadoChapter>()
        if (!reverse) {
            ordered.addAll(chapterList.reversed())
        } else {
            ordered.addAll(chapterList)
        }
        val dedupe = LinkedHashMap<String, LegadoChapter>()
        for (ch in ordered) {
            dedupe.putIfAbsent(ch.url + "\u0000" + ch.title, ch)
        }
        val finalList = ArrayList<LegadoChapter>()
        finalList.addAll(dedupe.values.reversed())
        finalList.forEachIndexed { index, chapter -> chapter.index = index }
        val formatJs = tocRule.formatJs
        if (!formatJs.isNullOrBlank()) {
            val rule = LegadoAnalyzeRule(book, source, runtime)
            finalList.forEachIndexed { index, chapter ->
                runCatching {
                    val value = runtime.evalJs(
                        formatJs,
                        rule,
                        null,
                        mapOf(
                            "gInt" to 0,
                            "index" to index + 1,
                            "chapter" to chapter,
                            "title" to chapter.title,
                        ),
                    )
                    if (value != null) chapter.title = value.toString()
                }.onFailure { runtime.log("格式化章节标题失败: ${it.message}") }
            }
        }
        runtime.storeChapterList(bookUrl, finalList)
        return finalList
    }

    private fun runPreUpdateJs(book: LegadoBook, bookUrl: String, tocRule: LegadoTocRule) {
        val js = tocRule.preUpdateJs?.takeIf { it.isNotBlank() } ?: return
        runtime.onRefreshBookInfo = { b ->
            runCatching { loadBookInfo(b, bookUrl) }
        }
        try {
            val rule = LegadoAnalyzeRule(book, source, runtime)
            rule.preUpdateJs = true
            rule.setBaseUrl(book.tocUrl.ifBlank { bookUrl })
            rule.evalJS(js)
        } catch (e: Throwable) {
            runtime.log("preUpdateJs 执行失败: ${e.message}")
        } finally {
            runtime.onRefreshBookInfo = null
        }
    }

    private fun analyzeChapterPage(
        book: LegadoBook,
        pageUrl: String,
        redirectUrl: String,
        body: String,
        tocRule: LegadoTocRule,
        listRule: String,
        getNext: Boolean,
    ): Pair<List<LegadoChapter>, List<String>> {
        val analyzeRule = LegadoAnalyzeRule(book, source, runtime)
        analyzeRule.setContent(body, pageUrl)
        analyzeRule.setRedirectUrl(redirectUrl)
        val chapterList = ArrayList<LegadoChapter>()
        val nextUrlList = ArrayList<String>()
        val nextTocRule = tocRule.nextTocUrl
        if (getNext && !nextTocRule.isNullOrBlank()) {
            runCatching { analyzeRule.getStringList(nextTocRule, null, true) }.getOrNull()?.forEach {
                if (it.isNotBlank() && it != redirectUrl) nextUrlList.add(it)
            }
        }
        val elements = runCatching { analyzeRule.getElements(listRule) }.getOrDefault(emptyList())
        if (elements.isEmpty()) return chapterList to nextUrlList
        val nameRule = analyzeRule.splitSourceRule(tocRule.chapterName)
        val urlRule = analyzeRule.splitSourceRule(tocRule.chapterUrl)
        val vipRule = analyzeRule.splitSourceRule(tocRule.isVip)
        val payRule = analyzeRule.splitSourceRule(tocRule.isPay)
        val upTimeRule = analyzeRule.splitSourceRule(tocRule.updateTime)
        val isVolumeRule = analyzeRule.splitSourceRule(tocRule.isVolume)
        elements.forEachIndexed { index, item ->
            analyzeRule.setContent(item)
            val tempChapter = LegadoChapter(book.bookUrl, redirectUrl)
            analyzeRule.setChapter(tempChapter)
            val title = runCatching { analyzeRule.getString(nameRule) }.getOrDefault("")
            val rawUrl = runCatching { analyzeRule.getString(urlRule) }.getOrDefault("")
            val tag = runCatching { analyzeRule.getString(upTimeRule) }.getOrDefault("")
            val volumeText = runCatching { analyzeRule.getString(isVolumeRule) }.getOrDefault("")
            val isVolume = isTrue(volumeText)
            if (title.isEmpty()) return@forEachIndexed
            val isVip = isTrue(runCatching { analyzeRule.getString(vipRule) }.getOrDefault(""))
            val isPay = isTrue(runCatching { analyzeRule.getString(payRule) }.getOrDefault(""))
            val resolvedUrl = when {
                rawUrl.isNotEmpty() -> LegadoUrls.absolute(redirectUrl, rawUrl)
                isVolume -> LegadoUrls.absolute(redirectUrl, title + index)
                else -> LegadoUrls.absolute(redirectUrl, pageUrl)
            }
            val chapter = runtime.getOrCreateChapter(book, resolvedUrl)
            tempChapter.variableMap.forEach { (k, v) -> chapter.putVariable(k, v) }
            chapter.title = title
            chapter.url = resolvedUrl
            chapter.baseUrl = redirectUrl
            chapter.tag = tag
            chapter.isVolume = isVolume
            chapter.isVip = isVip
            chapter.isPay = isPay
            chapterList.add(chapter)
        }
        return chapterList to nextUrlList
    }

    private fun isTrue(value: String?): Boolean = value?.trim()?.lowercase() in setOf("true", "1", "yes")

    // ---------------- 正文 ----------------

    fun content(bookUrl: String, chapterUrl: String): LegadoContentResult {
        val book = runtime.getOrCreateBook(bookUrl)
        if (book.tocUrl.isBlank()) {
            runCatching { loadBookInfo(book, bookUrl) }
        }
        val chapter = runtime.chapterOf(bookUrl, chapterUrl)
            ?: runtime.getOrCreateChapter(book, chapterUrl).also {
                it.url = chapterUrl
                it.baseUrl = book.tocUrl.ifBlank { bookUrl }
            }
        val contentRule = source.ruleContent
        val contentRuleText = contentRule.content
        if (contentRuleText.isNullOrBlank()) {
            return LegadoContentResult(chapter.url, chapter.title)
        }
        val chapterAbsUrl = chapter.url.ifBlank { chapterUrl }
        val nextChapterUrl = nextChapterUrl(bookUrl, chapterAbsUrl)
        val firstBody: String
        val firstBaseUrl: String
        val firstRedirectUrl: String
        if (chapterAbsUrl == book.bookUrl && !book.tocHtml.isNullOrEmpty()) {
            firstBody = book.tocHtml!!
            firstBaseUrl = chapterAbsUrl
            firstRedirectUrl = chapterAbsUrl
        } else {
            val analyzeUrl = LegadoAnalyzeUrl(
                mUrl = chapterAbsUrl,
                baseUrl = book.tocUrl,
                source = source,
                ruleData = book,
                chapter = chapter,
                runtime = runtime,
            )
            val res = analyzeUrl.getStrResponse()
            firstBody = res.body
            firstBaseUrl = chapterAbsUrl
            firstRedirectUrl = res.url
        }
        val analyzeRule = LegadoAnalyzeRule(book, source, runtime)
        analyzeRule.setContent(firstBody, firstBaseUrl)
        analyzeRule.setRedirectUrl(firstRedirectUrl)
        analyzeRule.setChapter(chapter)
        analyzeRule.setNextChapterUrl(nextChapterUrl)

        val contentBuilder = StringBuilder()
        var pageCount = 0
        fun appendContent(content: String) {
            if (pageCount > 0) contentBuilder.append('\n')
            contentBuilder.append(content)
            pageCount++
        }

        var contentData = analyzeContentPage(
            book, chapter, firstBaseUrl, firstRedirectUrl, firstBody,
            contentRule, nextChapterUrl, getNextPageUrl = true,
        )
        appendContent(contentData.first)
        val visited = ArrayList<String>()
        visited.add(firstRedirectUrl)
        if (contentData.second.size == 1) {
            var nextUrl = contentData.second[0]
            while (nextUrl.isNotEmpty() && !visited.contains(nextUrl)) {
                if (!nextChapterUrl.isNullOrEmpty() &&
                    LegadoUrls.absolute(firstRedirectUrl, nextUrl) ==
                    LegadoUrls.absolute(firstRedirectUrl, nextChapterUrl)
                ) {
                    break
                }
                visited.add(nextUrl)
                val nextRes = runCatching {
                    LegadoAnalyzeUrl(
                        mUrl = nextUrl,
                        source = source,
                        ruleData = book,
                        runtime = runtime,
                    ).getStrResponse()
                }.getOrNull() ?: break
                contentData = analyzeContentPage(
                    book, chapter, nextUrl, nextRes.url, nextRes.body,
                    contentRule, nextChapterUrl, getNextPageUrl = true,
                )
                appendContent(contentData.first)
                nextUrl = contentData.second.firstOrNull().orEmpty()
            }
        } else if (contentData.second.size > 1) {
            for (urlStr in contentData.second) {
                val nextRes = runCatching {
                    LegadoAnalyzeUrl(
                        mUrl = urlStr,
                        source = source,
                        ruleData = book,
                        runtime = runtime,
                    ).getStrResponse()
                }.getOrNull() ?: continue
                val nextContent = analyzeContentPage(
                    book, chapter, urlStr, nextRes.url, nextRes.body,
                    contentRule, nextChapterUrl, getNextPageUrl = false,
                )
                appendContent(nextContent.first)
            }
        }

        // 子内容（简介、音乐歌词等）
        contentRule.subContent?.takeIf { it.isNotBlank() }?.let { ruleStr ->
            runCatching {
                val rawSubContent = analyzeRule.getString(ruleStr, unescape = false).trim()
                val subContent = if (rawSubContent.startsWith("http", true)) {
                    LegadoAnalyzeUrl(
                        mUrl = rawSubContent,
                        source = source,
                        ruleData = book,
                        runtime = runtime,
                    ).getStrResponse().body
                } else {
                    rawSubContent
                }
                if (subContent.isNotBlank()) appendContent(subContent)
            }
        }

        var contentStr = contentBuilder.toString()
        // 章节标题规则
        contentRule.title?.takeIf { it.isNotBlank() }?.let { titleRule ->
            runCatching {
                val title = analyzeRule.getString(titleRule)
                if (title.isNotBlank()) {
                    chapter.title = title.trim()
                }
            }
        }
        // 全文替换
        contentRule.replaceRegex?.takeIf { it.isNotEmpty() }?.let { replaceRegex ->
            contentStr = contentStr.split(Regex("\\r?\\n"))
                .joinToString("\n") { it.trim() }
            contentStr = analyzeRule.getString(replaceRegex, contentStr)
            contentStr = contentStr.split(Regex("\\r?\\n"))
                .joinToString("\n") { "　　$it" }
        }
        return LegadoContentResult(contentStr, chapter.title)
    }

    private fun nextChapterUrl(bookUrl: String, chapterUrl: String): String? {
        val list = runtime.chapterListOf(bookUrl) ?: return null
        if (list.isEmpty()) return null
        val index = list.indexOfFirst { it.url == chapterUrl }
        if (index < 0) return null
        val next = list.getOrNull(index + 1) ?: list.firstOrNull()
        return next?.url
    }

    private fun analyzeContentPage(
        book: LegadoBook,
        chapter: LegadoChapter,
        baseUrl: String,
        redirectUrl: String,
        body: String,
        contentRule: LegadoContentRule,
        nextChapterUrl: String?,
        getNextPageUrl: Boolean,
    ): Pair<String, List<String>> {
        val analyzeRule = LegadoAnalyzeRule(book, source, runtime)
        analyzeRule.setContent(body, baseUrl)
        analyzeRule.setRedirectUrl(redirectUrl)
        analyzeRule.setChapter(chapter)
        analyzeRule.setNextChapterUrl(nextChapterUrl)
        var content = runCatching {
            analyzeRule.getString(contentRule.content, unescape = false)
        }.getOrDefault("")
        if (source.bookSourceType != 1 && source.bookSourceType != 4) {
            content = LegadoHtmlFormatter.formatKeepImg(content, redirectUrl)
            if (content.indexOf('&') > -1) {
                content = runCatching { org.jsoup.parser.Parser.unescapeEntities(content, false) }
                    .getOrDefault(content)
            }
        }
        val nextUrlList = ArrayList<String>()
        if (getNextPageUrl) {
            val nextUrlRule = contentRule.nextContentUrl
            if (!nextUrlRule.isNullOrEmpty()) {
                runCatching { analyzeRule.getStringList(nextUrlRule, null, true) }
                    .getOrNull()?.let { nextUrlList.addAll(it) }
            }
        }
        return content to nextUrlList
    }
}

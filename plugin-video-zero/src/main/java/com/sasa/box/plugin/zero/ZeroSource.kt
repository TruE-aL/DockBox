package com.sasa.box.plugin.zero

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.sasa.box.kernel.model.Capability
import com.sasa.box.kernel.model.Chapter
import com.sasa.box.kernel.model.ContentPayload
import com.sasa.box.kernel.model.ContentType
import com.sasa.box.kernel.model.Filter
import com.sasa.box.kernel.model.FilterValue
import com.sasa.box.kernel.model.MediaDetail
import com.sasa.box.kernel.model.MediaItem
import com.sasa.box.kernel.model.PagedResult
import com.sasa.box.kernel.source.ContentSource
import com.sasa.box.kernel.source.SourceConfig
import com.sasa.box.kernel.source.SourceFactory
import com.sasa.box.kernel.source.SourceMeta
import com.sasa.box.runtime.python.PythonRuntimeService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient

/**
 * 把一个 hipy（CatVod Python）源包装成内核的 [ContentSource]。
 *
 * 关键设计
 * ────────
 * hipy 的所有方法都返回 **JSON 字符串**，字段名是 CatVod 的约定：
 *
 *   homeContent        → {"class":[{type_id,type_name}], "list":[...]}
 *   categoryContent    → {"page":1,"pagecount":2,"limit":20,"total":40,"list":[...]}
 *   detailContent      → {"list":[{vod_id,vod_name,vod_pic,vod_play_from,vod_play_url,...}]}
 *   searchContent      → 同 categoryContent
 *   playerContent      → {"parse":0,"playUrl":"...","header":{...}}
 *
 * 本类负责在 CatVod 的 JSON 和内核的强类型模型之间转换。
 * **不碰 Python**，只通过宿主注册的运行时服务 [PythonRuntimeService] 调用。
 */
class ZeroSource(
    private val key: String,
    private val displayName: String,
    private val config: SourceConfig,
    private val runtime: PythonRuntimeService,
    private val http: OkHttpClient,
) : ContentSource {

    override val id: String = key
    override val name: String = displayName
    override val contentType: ContentType = ContentType.VIDEO
    override val capabilities: Set<Capability> = setOf(
        Capability.HOME,
        Capability.CATEGORY,
        Capability.SEARCH,
        Capability.DETAIL,
        Capability.CHAPTERS,
        Capability.CONTENT,
    )
    override val meta: SourceMeta = SourceMeta(
        engine = "hipy",
        extra = buildMap {
            put("key", key)
            put("t4_api", runtime.t4Api() ?: "")
        },
    )

    // ────────────────────────────────────────────────────────────
    // 首页
    // ────────────────────────────────────────────────────────────

    override suspend fun home(): List<MediaItem> {
        val r = runtime.invoke(key, "homeContent", false)
        val data = r.data
        if (!r.ok || data.isNullOrBlank()) return emptyList()
        return parseList(data)
    }

    // ────────────────────────────────────────────────────────────
    // 分类
    // ────────────────────────────────────────────────────────────

    override suspend fun category(
        categoryId: String,
        page: Int,
        filter: Map<String, String>,
    ): PagedResult<MediaItem> {
        // CatVod: categoryContent(tid, pg, filter, extend)
        // filter 传 true 表示源支持筛选；extend 是 Map<String,String>
        val r = runtime.invoke(
            key,
            "categoryContent",
            categoryId,
            page.toString(),
            filter.isNotEmpty(),
            filter,
        )
        val data = r.data
        if (!r.ok || data.isNullOrBlank()) {
            return PagedResult(emptyList(), page, false)
        }
        return parsePaged(data, page)
    }

    // ────────────────────────────────────────────────────────────
    // 搜索
    // ────────────────────────────────────────────────────────────

    override suspend fun search(query: String, page: Int): PagedResult<MediaItem> {
        // CatVod: searchContent(key, quick, pg)
        val r = runtime.invoke(key, "searchContent", query, false, page.toString())
        val data = r.data
        if (!r.ok || data.isNullOrBlank()) {
            return PagedResult(emptyList(), page, false)
        }
        return parsePaged(data, page)
    }

    // ────────────────────────────────────────────────────────────
    // 详情
    // ────────────────────────────────────────────────────────────

    override suspend fun detail(itemId: String): MediaDetail? {
        val r = runtime.invoke(key, "detailContent", listOf(itemId))
        val data = r.data
        if (!r.ok || data.isNullOrBlank()) return null
        return parseDetail(data)
    }

    override suspend fun chapters(itemId: String): List<Chapter> {
        return detail(itemId)?.chapters ?: emptyList()
    }

    // ────────────────────────────────────────────────────────────
    // 播放
    // ────────────────────────────────────────────────────────────

    override suspend fun content(itemId: String, chapterId: String): ContentPayload {
        // chapterId 的编码格式："flag||id"，由 [parseChapters] 生成
        val parts = chapterId.split("||", limit = 2)
        val flag = parts.getOrNull(0) ?: ""
        val rawId = parts.getOrNull(1) ?: chapterId

        // CatVod: playerContent(flag, id, vipFlags)
        val r = runtime.invoke(key, "playerContent", flag, rawId, null)
        val data = r.data
        if (!r.ok || data.isNullOrBlank()) return ContentPayload.Empty

        return parsePlayer(data, flag)
    }

    override suspend fun filters(): List<Filter> {
        val r = runtime.invoke(key, "homeContent", true)
        val data = r.data
        if (!r.ok || data.isNullOrBlank()) return emptyList()
        return parseFilters(data)
    }

    // ────────────────────────────────────────────────────────────
    // JSON 解析
    // ────────────────────────────────────────────────────────────

    private fun parseJson(raw: String): JsonObject? = try {
        JsonParser.parseString(raw).takeIf { it.isJsonObject }?.asJsonObject
    } catch (t: Throwable) {
        null
    }

    private fun parseList(raw: String): List<MediaItem> {
        val obj = parseJson(raw) ?: return emptyList()
        val arr = obj.getAsJsonArray("list") ?: return emptyList()
        return arr.mapNotNull { el ->
            el.takeIf { it.isJsonObject }?.asJsonObject?.let { toMediaItem(it) }
        }
    }

    private fun parsePaged(raw: String, reqPage: Int): PagedResult<MediaItem> {
        val obj = parseJson(raw) ?: return PagedResult(emptyList(), reqPage, false)
        val items = parseList(raw)
        val page = obj.get("page")?.takeIf { !it.isJsonNull }?.asInt ?: reqPage
        val pageCount = obj.get("pagecount")?.takeIf { !it.isJsonNull }?.asInt ?: page
        // CatVod 的 page 从 1 开始
        return PagedResult(items, page, hasMore = page < pageCount)
    }

    private fun toMediaItem(o: JsonObject): MediaItem {
        val vodId = o.str("vod_id") ?: o.str("id") ?: ""
        val title = o.str("vod_name") ?: o.str("name") ?: ""
        return MediaItem(
            id = vodId,
            title = title,
            cover = o.str("vod_pic") ?: o.str("pic"),
            subtitle = o.str("vod_remarks") ?: o.str("remarks"),
            description = o.str("vod_content") ?: o.str("desc"),
            tags = o.str("vod_class")?.split(',', '/')?.map { it.trim() }?.filter { it.isNotEmpty() }
                ?: emptyList(),
            extra = buildMap {
                o.str("vod_year")?.let { put("year", it) }
                o.str("vod_area")?.let { put("area", it) }
                o.str("type_name")?.let { put("typeName", it) }
            },
            sourceId = id,
        )
    }

    private fun parseDetail(raw: String): MediaDetail? {
        val obj = parseJson(raw) ?: return null
        val arr = obj.getAsJsonArray("list") ?: return null
        val first = arr.firstOrNull()?.takeIf { it.isJsonObject }?.asJsonObject ?: return null

        val item = toMediaItem(first)
        val chapters = parseChapters(first)

        val metadata = buildMap {
            first.str("vod_director")?.let { put("director", it) }
            first.str("vod_actor")?.let { put("actor", it) }
            first.str("vod_year")?.let { put("year", it) }
            first.str("vod_area")?.let { put("area", it) }
            first.str("vod_lang")?.let { put("lang", it) }
        }

        return MediaDetail(item = item, chapters = chapters, metadata = metadata)
    }

    /**
     * 解析 `vod_play_from` / `vod_play_url`。
     *
     * CatVod 格式：
     *   vod_play_from = "线路1$$$线路2"
     *   vod_play_url  = "第1集$url1#第2集$url2$$$第1集$url1#第2集$url2"
     *
     * 其中 `$$$` 分隔线路，`#` 分隔剧集，`$` 分隔「标题」与「URL」。
     *
     * chapterId 编码为 `flag||url`，这样 [content] 能还原出 (线路, 地址)。
     */
    private fun parseChapters(o: JsonObject): List<Chapter> {
        val froms = o.str("vod_play_from")?.split("\$\$\$") ?: return emptyList()
        val urls = o.str("vod_play_url")?.split("\$\$\$") ?: return emptyList()

        val result = mutableListOf<Chapter>()
        var order = 0
        froms.forEachIndexed { lineIdx, lineName ->
            val lineUrls = urls.getOrNull(lineIdx) ?: return@forEachIndexed
            lineUrls.split('#').forEach { entry ->
                if (entry.isBlank()) return@forEach
                val parts = entry.split('$', limit = 2)
                val title = parts.getOrNull(0)?.trim().orEmpty()
                val url = parts.getOrNull(1)?.trim().orEmpty()
                if (url.isEmpty()) return@forEach

                result += Chapter(
                    id = "$lineName||$url",
                    title = title.ifEmpty { "第${order + 1}集" },
                    order = order++,
                    group = lineName,
                    extra = buildMap {
                        put("flag", lineName)
                        put("url", url)
                    },
                )
            }
        }
        return result
    }

    /**
     * 解析 `playerContent` 的返回。
     *
     * 典型返回：
     *   {"parse":0,"playUrl":"https://...m3u8","header":{"Referer":"..."}}
     *   {"parse":1,"url":"https://...","header":{...}}   ← parse=1 表示需要嗅探
     */
    private fun parsePlayer(raw: String, flag: String): ContentPayload {
        val obj = parseJson(raw) ?: return ContentPayload.Empty

        val headers = mutableMapOf<String, String>()
        obj.get("header")?.takeIf { it.isJsonObject }?.asJsonObject?.entrySet()?.forEach { (k, v) ->
            if (!v.isJsonNull) headers[k] = v.asString
        }

        val parse = obj.get("parse")?.takeIf { !it.isJsonNull }?.asInt ?: 0
        val url = obj.str("playUrl") ?: obj.str("url") ?: ""

        // parse=1：URL 需要 WebView 嗅探才能拿到真实播放地址
        if (parse == 1 && url.isNotEmpty()) {
            return ContentPayload.Web(url = url, headers = headers)
        }

        if (url.isEmpty()) return ContentPayload.Empty

        return ContentPayload.Video(
            url = url,
            headers = headers,
            line = flag.ifEmpty { null },
            // 有自定义 header 时走本地代理，避免播放器不带 header 导致 403
            needProxy = headers.isNotEmpty(),
        )
    }

    private fun parseFilters(raw: String): List<Filter> {
        val obj = parseJson(raw) ?: return emptyList()
        val arr = obj.getAsJsonArray("filters") ?: return emptyList()
        return arr.mapNotNull { el ->
            val o = el.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
            val key = o.str("key") ?: o.str("name") ?: return@mapNotNull null
            val name = o.str("name") ?: key
            val values = o.getAsJsonArray("value")?.mapNotNull { v ->
                v.takeIf { it.isJsonObject }?.asJsonObject?.let { vo ->
                    FilterValue(
                        value = vo.str("v") ?: vo.str("value") ?: "",
                        name = vo.str("n") ?: vo.str("name") ?: "",
                    )
                }
            } ?: emptyList()
            Filter(key = key, name = name, values = values)
        }
    }

    // 便捷取值
    private fun JsonObject.str(key: String): String? =
        get(key)?.takeIf { !it.isJsonNull }?.asString?.takeIf { it.isNotEmpty() }
}

/**
 * hipy 源的工厂。
 *
 * 与 [ZeroSource] 分离的原因：内核的 [SourceFactory] 契约要求能「发现」源，
 * 而发现过程必须启动宿主内置的 Python 运行时（重量级），所以放在工厂里延迟做。
 */
class ZeroSourceFactory(
    private val runtime: PythonRuntimeService,
    private val http: OkHttpClient,
) : SourceFactory {

    override val engine: String = "hipy"

    /** 已发现的源（key -> 显示名） */
    private val discovered = linkedMapOf<String, String>()

    fun register(key: String, displayName: String) {
        discovered[key] = displayName
    }

    fun clear() {
        discovered.clear()
    }

    /**
     * 从配置构造源。
     *
     * [SourceConfig.raw] 的格式：直接就是源的 key（URL / 本地路径 / 内联代码），
     * 与 hipy 的 `load_spider(api_url, extend)` 第一个参数一致。
     */
    override suspend fun create(config: SourceConfig): ContentSource? = withContext(Dispatchers.IO) {
        val key = config.extra["key"] ?: config.key
        val loaded = runtime.loadSpider(key)
        if (!loaded.ok) return@withContext null
        runtime.setRecentPyKey(key)
        val name = loaded.data ?: config.name ?: key
        discovered[key] = name
        ZeroSource(key = key, displayName = name, config = config, runtime = runtime, http = http)
    }

    /**
     * 批量解析并加载。
     *
     * [raw] 支持两种形式：
     *   1. 换行分隔的 key 列表（每行一个源的 URL / 路径）
     *   2. 一个 JSON 数组，元素是 {"key": "...", "name": "..."}
     *
     * Python 运行时未就绪或某个源加载失败时直接抛出异常，
     * 由上层把原因展示给用户，而不是静默返回空列表。
     */
    override suspend fun createAll(raw: String): List<ContentSource> = withContext(Dispatchers.IO) {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return@withContext emptyList()

        val entries: List<Pair<String, String>> = if (trimmed.startsWith("[")) {
            // JSON 数组
            runCatching {
                com.google.gson.JsonParser.parseString(trimmed).asJsonArray.mapNotNull { el ->
                    val o = el.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
                    val k = o.get("key")?.takeIf { !it.isJsonNull }?.asString ?: return@mapNotNull null
                    val n = o.get("name")?.takeIf { !it.isJsonNull }?.asString ?: k
                    k to n
                }
            }.getOrDefault(emptyList())
        } else {
            // 换行分隔
            trimmed.split('\n')
                .map { it.trim() }
                .filter { it.isNotEmpty() && !it.startsWith("#") }
                .map { it to it }
        }
        if (entries.isEmpty()) return@withContext emptyList()

        val setup = runtime.start()
        check(setup.ok) { "Python 运行时启动失败：${setup.error ?: "未知错误"}" }

        entries.map { (key, name) ->
            val loaded = runtime.loadSpider(key)
            check(loaded.ok) { "加载源失败（$key）：${loaded.error ?: "未知错误"}" }
            runtime.setRecentPyKey(key)
            val displayName = loaded.data ?: name
            discovered[key] = displayName
            ZeroSource(
                key = key,
                displayName = displayName,
                config = SourceConfig(key = key, name = displayName, raw = key),
                runtime = runtime,
                http = http,
            )
        }
    }
}
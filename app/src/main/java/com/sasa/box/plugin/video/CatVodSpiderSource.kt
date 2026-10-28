package com.sasa.box.plugin.video

import android.content.Context
import com.github.avbox.osc.api.SpiderLoader
import com.github.avbox.osc.bean.SourceBean
import com.github.catvod.crawler.Spider
import com.sasa.box.kernel.model.Capability
import com.sasa.box.kernel.model.Chapter
import com.sasa.box.kernel.model.ContentPayload
import com.sasa.box.kernel.model.ContentType
import com.sasa.box.kernel.model.MediaDetail
import com.sasa.box.kernel.model.MediaItem
import com.sasa.box.kernel.model.PagedResult
import com.sasa.box.kernel.model.Subtitle
import com.sasa.box.kernel.source.ContentSource
import com.sasa.box.kernel.source.SourceMeta
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * 把 AVBox 的 CatVod Spider 适配成内核的 [ContentSource]。
 *
 * 这是「影视主插件」的核心：AVBox 原有 693 个文件的能力全部保留，
 * 只是在外层包了一层符合内核契约的壳。
 *
 * Spider 返回的是 JSON 字符串，这里负责转成内核的强类型模型。
 */
class CatVodSpiderSource(
    private val sourceBean: SourceBean,
    private val appContext: Context,
    private val loader: SpiderLoader,
) : ContentSource {

    override val id: String = "catvod:${sourceBean.key ?: sourceBean.name ?: "unknown"}"
    override val name: String = sourceBean.name ?: "未命名源"
    override val contentType: ContentType = ContentType.VIDEO

    override val capabilities: Set<Capability> = buildSet {
        add(Capability.HOME)
        add(Capability.SEARCH)
        add(Capability.DETAIL)
        add(Capability.CHAPTERS)
        add(Capability.CONTENT)
        if ((sourceBean.categories?.size ?: 0) > 0) add(Capability.CATEGORY)
    }

    override val meta: SourceMeta = SourceMeta(
        author = null,
        version = "1.0",
        iconUrl = sourceBean.icon,
        group = null,
        engine = "catvod",
        extra = buildMap {
            sourceBean.api?.let { put("api", it) }
            sourceBean.ext?.let { put("ext", it) }
            sourceBean.jar?.let { put("jar", it) }
            put("type", sourceBean.type.toString())
        },
    )

    /** Spider 实例懒加载，避免启动时把所有源都实例化 */
    @Volatile
    private var spider: Spider? = null

    private fun spider(): Spider? {
        spider?.let { return it }
        return synchronized(this) {
            spider ?: runCatching {
                loader.getCSP(sourceBean).also {
                    it.siteKey = sourceBean.key
                    it.init(appContext, sourceBean.ext)
                    spider = it
                }
            }.getOrNull()
        }
    }

    // ────────────────────────────────────────────────
    // 内核接口实现
    // ────────────────────────────────────────────────

    override suspend fun home(): List<MediaItem> = withContext(Dispatchers.IO) {
        val sp = spider() ?: return@withContext emptyList()
        val raw = runCatching { sp.homeContent(false) }.getOrNull() ?: return@withContext emptyList()
        parseList(raw)
    }

    override suspend fun category(
        categoryId: String,
        page: Int,
        filter: Map<String, String>,
    ): PagedResult<MediaItem> = withContext(Dispatchers.IO) {
        val sp = spider() ?: return@withContext PagedResult(emptyList(), page, false)
        val raw = runCatching {
            sp.categoryContent(categoryId, page.toString(), true, HashMap(filter))
        }.getOrNull()

        val items = raw?.let { parseList(it) } ?: emptyList()
        val hasMore = raw?.let {
            runCatching { JSONObject(it).optInt("pagecount", 0) > page }.getOrDefault(false)
        } ?: false

        PagedResult(items, page, hasMore || items.isNotEmpty())
    }

    override suspend fun search(query: String, page: Int): PagedResult<MediaItem> =
        withContext(Dispatchers.IO) {
            val sp = spider() ?: return@withContext PagedResult(emptyList(), page, false)
            val raw = runCatching { sp.searchContent(query, false, page.toString()) }.getOrNull()
            val items = raw?.let { parseList(it) } ?: emptyList()
            PagedResult(items, page, items.isNotEmpty())
        }

    override suspend fun detail(itemId: String): MediaDetail? = withContext(Dispatchers.IO) {
        val sp = spider() ?: return@withContext null
        val raw = runCatching { sp.detailContent(listOf(itemId)) }.getOrNull()
            ?: return@withContext null

        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return@withContext null
        val arr = obj.optJSONArray("list") ?: return@withContext null
        if (arr.length() == 0) return@withContext null
        val vod = arr.optJSONObject(0) ?: return@withContext null

        val item = MediaItem(
            id = vod.optString("vod_id", itemId),
            title = vod.optString("vod_name", ""),
            cover = vod.optString("vod_pic").takeIf { it.isNotBlank() },
            subtitle = vod.optString("vod_remarks").takeIf { it.isNotBlank() },
            description = vod.optString("vod_content").takeIf { it.isNotBlank() },
            tags = parseTags(vod.optString("vod_class"), vod.optString("vod_tag")),
            sourceId = id,
        )

        MediaDetail(
            item = item,
            chapters = parseChapters(vod),
            metadata = buildMap {
                vod.optString("vod_actor").takeIf { it.isNotBlank() }?.let { put("演员", it) }
                vod.optString("vod_director").takeIf { it.isNotBlank() }?.let { put("导演", it) }
                vod.optString("vod_area").takeIf { it.isNotBlank() }?.let { put("地区", it) }
                vod.optString("vod_year").takeIf { it.isNotBlank() }?.let { put("年份", it) }
                vod.optString("vod_lang").takeIf { it.isNotBlank() }?.let { put("语言", it) }
                vod.optString("type_name").takeIf { it.isNotBlank() }?.let { put("类型", it) }
            },
        )
    }

    /**
     * 影视的章节就是「剧集」。CatVod 把剧集压在一个字符串里：
     * vod_play_from = "线路1$$$线路2"
     * vod_play_url  = "第1集$url1#第2集$url2$$$线路2的第1集$url"
     * 这里把每条线路的每个剧集展平成 Chapter，group 记录线路名。
     */
    override suspend fun chapters(itemId: String): List<Chapter> {
        val detail = detail(itemId) ?: return emptyList()
        return detail.chapters
    }

    override suspend fun content(itemId: String, chapterId: String): ContentPayload =
        withContext(Dispatchers.IO) {
            val sp = spider() ?: return@withContext ContentPayload.Empty

            // chapterId 里已经编码了线路 flag 与真实 url，格式：flag||url
            val parts = chapterId.split("||", limit = 2)
            val flag = parts.getOrNull(0) ?: ""
            val url = parts.getOrNull(1) ?: chapterId

            val raw = runCatching { sp.playerContent(flag, url, null) }.getOrNull()
                ?: return@withContext ContentPayload.Empty

            val obj = runCatching { JSONObject(raw) }.getOrNull()
                ?: return@withContext ContentPayload.Empty

            val playUrl = obj.optString("url")
            if (playUrl.isBlank()) return@withContext ContentPayload.Empty

            val headers = runCatching {
                val h = obj.optJSONObject("header") ?: return@runCatching emptyMap()
                buildMap {
                    h.keys().forEach { k -> h.optString(k).takeIf { it.isNotBlank() }?.let { put(k, it) } }
                }
            }.getOrDefault(emptyMap())

            // parse=1 表示返回的是需要再解析的网页地址，交给 WebView 兜底
            val needParse = obj.optInt("parse", 0) == 1

            if (needParse) {
                ContentPayload.Web(playUrl, headers)
            } else {
                ContentPayload.Video(
                    url = playUrl,
                    headers = headers,
                    subtitles = parseSubtitles(obj),
                    line = flag.takeIf { it.isNotBlank() },
                    needProxy = false,
                )
            }
        }

    override fun close() {
        runCatching { spider?.destroy() }
        spider = null
    }

    // ────────────────────────────────────────────────
    // JSON 解析
    // ────────────────────────────────────────────────

    private fun parseList(raw: String): List<MediaItem> {
        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return emptyList()
        val arr = obj.optJSONArray("list") ?: return emptyList()
        val out = ArrayList<MediaItem>(arr.length())
        for (i in 0 until arr.length()) {
            val v = arr.optJSONObject(i) ?: continue
            out += MediaItem(
                id = v.optString("vod_id"),
                title = v.optString("vod_name"),
                cover = v.optString("vod_pic").takeIf { it.isNotBlank() },
                subtitle = v.optString("vod_remarks").takeIf { it.isNotBlank() },
                description = v.optString("vod_content").takeIf { it.isNotBlank() },
                tags = parseTags(v.optString("vod_class"), null),
                sourceId = id,
            )
        }
        return out
    }

    private fun parseTags(a: String?, b: String?): List<String> =
        listOfNotNull(a, b)
            .flatMap { it.split(',', '，', '/', ' ') }
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()

    /**
     * 解析 CatVod 的剧集结构。
     * 注意 vod_play_url 的分隔符是 $$$（换线路）和 #（换集），
     * 集内用 $ 分隔「名称」与「地址」。
     */
    private fun parseChapters(vod: JSONObject): List<Chapter> {
        val froms = vod.optString("vod_play_from").split("$$$")
        val urlsBlob = vod.optString("vod_play_url")
        if (urlsBlob.isBlank()) return emptyList()

        val lines = urlsBlob.split("$$$")
        val result = ArrayList<Chapter>()
        var order = 0

        lines.forEachIndexed { lineIndex, line ->
            val lineName = froms.getOrNull(lineIndex)?.takeIf { it.isNotBlank() }
                ?: "线路${lineIndex + 1}"

            line.split("#").forEach { entry ->
                if (entry.isBlank()) return@forEach
                val sep = entry.indexOf('$')
                val title: String
                val url: String
                if (sep >= 0) {
                    title = entry.substring(0, sep).ifBlank { "第${order + 1}集" }
                    url = entry.substring(sep + 1)
                } else {
                    title = "第${order + 1}集"
                    url = entry
                }
                if (url.isBlank()) return@forEach

                // chapterId 编码 flag||url，供 content() 还原
                result += Chapter(
                    id = "$lineName||$url",
                    title = title,
                    order = order++,
                    group = lineName,
                    extra = mapOf("flag" to lineName, "url" to url),
                )
            }
        }
        return result
    }

    private fun parseSubtitles(obj: JSONObject): List<Subtitle> {
        val arr = obj.optJSONArray("subtitles") ?: return emptyList()
        val out = ArrayList<Subtitle>(arr.length())
        for (i in 0 until arr.length()) {
            val s = arr.optJSONObject(i) ?: continue
            val url = s.optString("url").takeIf { it.isNotBlank() } ?: continue
            out += Subtitle(
                url = url,
                lang = s.optString("lang").takeIf { it.isNotBlank() },
                title = s.optString("name").takeIf { it.isNotBlank() },
            )
        }
        return out
    }
}
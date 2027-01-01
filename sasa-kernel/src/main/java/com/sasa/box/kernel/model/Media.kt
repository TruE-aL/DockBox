package com.sasa.box.kernel.model

/**
 * 内容类型。内核不认识任何具体的媒体语义，只按类型分发到对应的主插件。
 */
enum class ContentType {
    VIDEO,
    COMIC,
    NOVEL,
    MUSIC,
    LIVE,
    ;

    companion object {
        fun of(raw: String?): ContentType? =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) }
    }
}

/**
 * 源能力声明。源不需要实现全部能力，按实际支持声明。
 * 主插件据此决定 UI 上显示哪些入口。
 */
enum class Capability {
    /** 首页推荐 / 发现页 */
    HOME,

    /** 分类浏览 */
    CATEGORY,

    /** 关键词搜索 */
    SEARCH,

    /** 详情 */
    DETAIL,

    /** 章节 / 剧集 / 曲目列表 */
    CHAPTERS,

    /** 取内容（播放地址 / 图片列表 / 正文 / 音频） */
    CONTENT,

    /** 筛选条件 */
    FILTER,

    /** 需要登录 */
    LOGIN,

    /** 评论 */
    COMMENT,

    /** 收藏 / 订阅同步 */
    SUBSCRIBE,
}

/**
 * 列表中的一项（书 / 漫画 / 影片 / 歌）。
 * 刻意保持扁平，源可以把私有信息塞进 [extra]。
 */
data class MediaItem(
    val id: String,
    val title: String,
    val cover: String? = null,
    val subtitle: String? = null,
    val description: String? = null,
    val tags: List<String> = emptyList(),
    val extra: Map<String, String> = emptyMap(),
    /** 来源源 ID，便于回跳与去重 */
    val sourceId: String? = null,
    /** 加载封面图时附带的请求头（防盗链 / 登录 Cookie 等） */
    val coverHeaders: Map<String, String> = emptyMap(),
)

/**
 * 章节 / 剧集 / 曲目。
 */
data class Chapter(
    val id: String,
    val title: String,
    /** 排序序号，越小越靠前；源可自行决定基准 */
    val order: Int = 0,
    /** 分组名（卷 / 季 / 播放线路），可为空 */
    val group: String? = null,
    val extra: Map<String, String> = emptyMap(),
)

/**
 * 详情页数据。
 */
data class MediaDetail(
    val item: MediaItem,
    val chapters: List<Chapter> = emptyList(),
    /** 章节是否倒序展示（漫画 / 小说常需要） */
    val chaptersReversed: Boolean = false,
    /** 元信息，如作者、地区、年份、状态 */
    val metadata: Map<String, String> = emptyMap(),
)

/**
 * 分页结果。
 */
data class PagedResult<T>(
    val items: List<T>,
    val page: Int,
    val hasMore: Boolean,
)

/**
 * 筛选条件。结构对齐 TVBox / Legado 的 filter 概念，但保持类型中立。
 */
data class Filter(
    val key: String,
    val name: String,
    val values: List<FilterValue> = emptyList(),
)

data class FilterValue(
    val value: String,
    val name: String,
)

/**
 * 字幕。
 */
data class Subtitle(
    val url: String,
    val lang: String? = null,
    val title: String? = null,
)
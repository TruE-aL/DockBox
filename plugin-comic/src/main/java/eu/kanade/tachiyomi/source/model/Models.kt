package eu.kanade.tachiyomi.source.model

/**
 * Mihon / Tachiyomi 源 API 兼容层 —— 数据模型。
 *
 * 这些类的包名、类名、字段名、方法签名必须与 Mihon 完全一致，
 * 否则第三方源 APK 在 DexClassLoader 下会 NoSuchMethodError / NoSuchFieldError。
 *
 * 参考：mihon/src/main/java/eu/kanade/tachiyomi/source/model/
 */

/**
 * 漫画条目。对应 Mihon 的 SManga。
 *
 * 注意：Mihon 里 SManga 与 SChapter 是**平级**关系，都只实现
 * `Serializable`，不存在继承。早期 Tachiyomi 版本也没有继承关系。
 * 所以这里必须让两者独立，否则第三方源里的类型判断会出错。
 */
open class SManga {

    /** 源内唯一 id。通常是 url 或数字 */
    var url: String = ""

    /** 标题 */
    var title: String = ""

    var artist: String? = null
    var author: String? = null
    var description: String? = null
    var genre: String? = null

    var status: Int = 0
    var thumbnail_url: String? = null

    /** 已初始化标记，App 维护 */
    var initialized: Boolean = false

    companion object {
        const val UNKNOWN = 0
        const val ONGOING = 1
        const val COMPLETED = 2
        const val LICENSED = 3
        const val PUBLISHING_FINISHED = 4
        const val CANCELLED = 5
        const val ON_HIATUS = 6

        fun create(): SManga = SManga()
    }
}

/** 章节基类。Mihon 里 SManga 继承 SChapter，这里保持一致。 */
open class SChapter {

    /** 源内唯一 id。源自己决定格式，通常是 url 或数字 */
    var url: String = ""

    var name: String = ""

    /** 章节号，可为小数（番外 1.5） */
    var chapter_number: Float = -1f

    /** 扫描组 / 汉化组 */
    var scanlator: String? = null

    /** 发布时间，毫秒 */
    var date_upload: Long = 0L

    /** 已读标记，App 维护 */
    var read: Boolean = false

    /** 书签，App 维护 */
    var bookmark: Boolean = false

    /** 最后一页的阅读位置，App 维护 */
    var last_page_read: Int = 0

    var thumbnail_url: String? = null
    var manga_id: Long = 0L

    /** 该章节是否需要 VIP / 付费 */
    var isLocked: Boolean = false

    fun copyFrom(other: SChapter) {
        url = other.url
        name = other.name
        chapter_number = other.chapter_number
        scanlator = other.scanlator
        date_upload = other.date_upload
        read = other.read
        bookmark = other.bookmark
        last_page_read = other.last_page_read
    }

    companion object {
        fun create(): SChapter = SChapter()
    }
}

/** 一页图片。对应 Mihon 的 Page。 */
open class Page(
    var index: Int,
    var url: String = "",
    var imageUrl: String? = null,
) {
    var uri: String? = null

    /** 是否需要 Referer 等请求头，由源在 fetchImageUrl 里设置 */
    var headers: Map<String, String>? = null

    constructor(index: Int, url: String) : this(index, url, null)

    val number: Int get() = index + 1
}

/** 章节列表分页。对应 Mihon 的 MangasPage。 */
class MangasPage(
    val mangas: List<SManga>,
    val hasNextPage: Boolean,
)

/** 章节列表分页。对应 Mihon 的 ChaptersPage。 */
class ChaptersPage(
    val chapters: List<SChapter>,
    val hasNextPage: Boolean,
)

/** 图片列表分页。对应 Mihon 的 PagesPage（Mihon 里 Page 不继承任何基类）。 */
class PagesPage(
    val pages: List<Page>,
    val hasNextPage: Boolean,
)

/** 筛选条件。对应 Mihon 的 FilterList / Filter。 */
open class Filter<T>(
    val name: String,
    var state: T? = null,
) {
    open fun state(): T? = state
}

class FilterList(
    vararg val filters: Filter<*>,
) {
    fun isEmpty(): Boolean = filters.isEmpty()
    operator fun iterator(): Iterator<Filter<*>> = filters.iterator()
}

/** 文本型筛选 */
class FilterText(name: String, state: String? = null) : Filter<String>(name, state)

/** 选择型筛选 */
open class FilterSelect<T>(
    name: String,
    val values: List<Pair<String, T>>,
    state: T? = null,
) : Filter<T>(name, state) {
    val valuesStrings: Array<String> get() = values.map { it.first }.toTypedArray()
}

/** 三态筛选（全选 / 包含 / 排除） */
class FilterTriState(name: String, state: Int = STATE_IGNORE) : Filter<Int>(name, state) {
    companion object {
        const val STATE_IGNORE = 0
        const val STATE_INCLUDE = 1
        const val STATE_EXCLUDE = 2
    }
}

/** 排序筛选 */
class FilterSort(
    name: String,
    val values: Array<String>,
    state: Int = 0,
) : Filter<Int>(name, state)
package com.sasa.box.kernel.source

import com.sasa.box.kernel.model.Capability
import com.sasa.box.kernel.model.Chapter
import com.sasa.box.kernel.model.ContentPayload
import com.sasa.box.kernel.model.ContentType
import com.sasa.box.kernel.model.Filter
import com.sasa.box.kernel.model.MediaDetail
import com.sasa.box.kernel.model.MediaItem
import com.sasa.box.kernel.model.PagedResult

/**
 * 源元信息，用于列表展示与去重。
 */
data class SourceMeta(
    val author: String? = null,
    val version: String = "1.0",
    val iconUrl: String? = null,
    val lang: String? = null,
    val group: String? = null,
    /** 源实现类型：js / jar / py / builtin / mihon / legado / catvod */
    val engine: String = "builtin",
    /** 额外信息，交给具体模块解释 */
    val extra: Map<String, String> = emptyMap(),
)

/**
 * 统一内容源接口。
 *
 * 设计原则：
 * 1. 内核不认识"视频 / 漫画 / 小说"的具体语义，只认 [ContentType] 与 [ContentPayload]。
 * 2. 源不实现全部能力，用 [capabilities] 声明支持范围，调用方先查再调。
 * 3. 所有方法挂起，源内部可以自由使用协程/线程池。
 */
interface ContentSource {
    val id: String
    val name: String
    val contentType: ContentType
    val capabilities: Set<Capability>
    val meta: SourceMeta

    /**
     * 首页 / 发现页。仅当声明了 [Capability.HOME] 时调用。
     */
    suspend fun home(): List<MediaItem> = emptyList()

    /**
     * 分类浏览。仅当声明了 [Capability.CATEGORY] 时调用。
     */
    suspend fun category(
        categoryId: String,
        page: Int,
        filter: Map<String, String> = emptyMap(),
    ): PagedResult<MediaItem> = PagedResult(emptyList(), page, false)

    /**
     * 搜索。仅当声明了 [Capability.SEARCH] 时调用。
     */
    suspend fun search(query: String, page: Int): PagedResult<MediaItem> =
        PagedResult(emptyList(), page, false)

    /**
     * 详情。仅当声明了 [Capability.DETAIL] 时调用。
     */
    suspend fun detail(itemId: String): MediaDetail? = null

    /**
     * 章节列表。仅当声明了 [Capability.CHAPTERS] 时调用。
     * 有些源的详情接口不带章节，需要单独拉取。
     */
    suspend fun chapters(itemId: String): List<Chapter> = emptyList()

    /**
     * 取内容。仅当声明了 [Capability.CONTENT] 时调用。
     * 返回值由主插件按 [contentType] 消费。
     */
    suspend fun content(itemId: String, chapterId: String): ContentPayload =
        ContentPayload.Empty

    /**
     * 筛选条件。仅当声明了 [Capability.FILTER] 时调用。
     */
    suspend fun filters(): List<Filter> = emptyList()

    /**
     * 允许源自行清理资源（连接池、临时文件等）。
     */
    fun close() {}

    /** 便捷判断 */
    fun supports(capability: Capability): Boolean = capability in capabilities
}

/**
 * 源仓库描述。UI 可据此提供“官方仓库”入口，由宿主下载索引并浏览安装。
 */
data class SourceRepository(
    val id: String,
    val name: String,
    val indexUrl: String,
    val mirrorUrl: String? = null,
    val description: String? = null,
)

/**
 * 源的工厂。插件通过实现它来提供源列表。
 */
interface SourceFactory {
    /** 工厂标识，如 "js"、"mihon-apk"、"catvod-js" */
    val engine: String

    /** 可选：默认源仓库（例如 Mihon 扩展仓库），内置展示在 UI 中 */
    val defaultRepository: SourceRepository? get() = null

    /**
     * 从配置构造源。
     * @param config 源配置，格式由引擎自行决定（JSON / URL / 文件路径）
     */
    suspend fun create(config: SourceConfig): ContentSource?

    /**
     * 批量从配置文本解析出多个源（如 TVBox 订阅、Legado 订阅格式）。
     */
    suspend fun createAll(raw: String): List<ContentSource> = emptyList()
}

/**
 * 源配置。保持极简，由各引擎自行解释 payload。
 */
data class SourceConfig(
    /** 源唯一键，用于持久化与去重 */
    val key: String,
    /** 名称，多数情况下由源自己再解析一次 */
    val name: String? = null,
    val contentType: ContentType? = null,
    /** 原始配置内容：可能是 JSON、JS 代码、URL、本地路径 */
    val raw: String,
    val extra: Map<String, String> = emptyMap(),
)
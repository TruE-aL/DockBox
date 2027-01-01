package com.sasa.box.kernel.model

/**
 * 内容载荷。这是内核能保持"类型中立"的关键：
 * 源只负责返回 [ContentPayload]，由具体的主插件决定怎么消费。
 *
 * - [Video]  → 影视模块交给播放器
 * - [Images] → 漫画模块交给图片浏览器
 * - [Text]   → 小说模块交给阅读器
 * - [Audio]  → 音乐模块交给音频播放器
 * - [Web]    → 兜底，交给 WebView
 */
/**
 * 解析后的单张图片：最终地址、请求头，以及可选的内容变换（如解密）。
 */
data class ImagePage(
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    /** 对下载到的原始字节做变换（例如 AES 解密），返回处理后的图片字节 */
    val transform: (suspend (ByteArray) -> ByteArray?)? = null,
    /**
     * 图片下载/解密失败时的重试回调（对应 Venera 的 onLoadFailed）：
     * 返回新的页面配置后由阅读器重新请求，多次失败会沿链继续调用。
     */
    val onLoadFailed: (suspend () -> ImagePage?)? = null,
    /**
     * 可选的原始字节加载器：非空时阅读器直接调用它获取图片字节，
     * 不再用 [url] 自行发请求。用于源自己的 HTTP 客户端带有拦截器
     * （例如 Mihon 扩展的图片解扰/防盗链拦截器）的场景。
     */
    val loader: (suspend () -> ByteArray?)? = null,
)

sealed class ContentPayload {
    /** 直链或带请求头的播放地址 */
    data class Video(
        val url: String,
        val headers: Map<String, String> = emptyMap(),
        val subtitles: List<Subtitle> = emptyList(),
        /** 该地址所属的播放线路名，便于多线路切换 */
        val line: String? = null,
        /** 是否需要在本地起代理后再播（防盗链 / 需要 cookie） */
        val needProxy: Boolean = false,
    ) : ContentPayload()

    /** 图片列表（漫画 / 图集） */
    data class Images(
        val urls: List<String>,
        val headers: Map<String, String> = emptyMap(),
        /** 每张图的说明文字，与 urls 一一对应，可为空 */
        val captions: List<String> = emptyList(),
        /** 是否需要在本地起代理 */
        val needProxy: Boolean = false,
        /** 每张图独立的请求头，与 urls 一一对应；为空时回退到 [headers] */
        val imageHeaders: List<Map<String, String>> = emptyList(),
        /**
         * 可选：按需解析第 index 张图片的最终地址与请求头。
         * 用于源必须逐页请求才能换取图片直链或解密配置的场景（如 Venera 的 onImageLoad）。
         */
        val resolveImage: (suspend (index: Int) -> ImagePage?)? = null,
    ) : ContentPayload()

    /** 纯文本（小说正文 / 简介） */
    data class Text(
        val content: String,
        /** 是否为富文本（HTML） */
        val isHtml: Boolean = false,
        /** 下一页的章节 id，用于分页正文 */
        val nextId: String? = null,
    ) : ContentPayload()

    /** 音频 */
    data class Audio(
        val url: String,
        val headers: Map<String, String> = emptyMap(),
        /** 原始歌词文本（LRC 或纯文本） */
        val lyric: String? = null,
        /** 歌曲时长，毫秒；未知填 0 */
        val durationMs: Long = 0L,
    ) : ContentPayload()

    /** 无法结构化时，交给 WebView 展示 */
    data class Web(
        val url: String,
        val headers: Map<String, String> = emptyMap(),
    ) : ContentPayload()

    /** 空载荷：源无内容或执行失败 */
    data object Empty : ContentPayload()

    /** 便捷判断：这个载荷是否属于某个内容类型 */
    fun belongsTo(type: ContentType): Boolean = when (type) {
        ContentType.VIDEO, ContentType.LIVE -> this is Video
        ContentType.COMIC -> this is Images
        ContentType.NOVEL -> this is Text
        ContentType.MUSIC -> this is Audio
    }

    companion object {
        /** 按类型生成空载荷，避免源在无数据时返回 null */
        fun emptyFor(type: ContentType): ContentPayload = when (type) {
            ContentType.VIDEO, ContentType.LIVE -> Empty
            ContentType.COMIC -> Images(emptyList())
            ContentType.NOVEL -> Text("")
            ContentType.MUSIC -> Empty
        }
    }
}
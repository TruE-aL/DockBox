package com.sasa.box.kernel.extension

import com.sasa.box.kernel.model.Chapter
import com.sasa.box.kernel.model.ContentPayload
import com.sasa.box.kernel.model.MediaItem
import com.sasa.box.kernel.plugin.ExtensionPointDecl

/**
 * 标准扩展点契约。
 *
 * 这些接口由内核定义、主插件声明、子插件实现。
 * 新增扩展点时优先加在这里，让各个主插件复用同一套契约。
 */
object StandardExtensions {

    // ────────────────────────────────────────────────
    // 通用扩展点
    // ─────────────────────────────────────────────────

    /** 翻译：对文本做翻译（小说正文、漫画对白、字幕） */
    interface Translator {
        val displayName: String

        /** 支持的目标语言，如 ["zh-CN", "en"] */
        val targetLangs: List<String>

        suspend fun translate(text: String, targetLang: String): String?
    }

    val TRANSLATE = ExtensionPointDecl(
        id = "translate",
        name = "翻译",
        description = "翻译正文、对白或字幕",
        contract = Translator::class.java.name,
        maxBindings = 1,
    )

    /** 图片增强：超分、去噪、切分（漫画 / 图集） */
    interface ImageEnhancer {
        val displayName: String

        /** 处理单张图片，返回处理后的字节；失败返回 null 表示保持原图 */
        suspend fun enhance(imageBytes: ByteArray): ByteArray?
    }

    val IMAGE_ENHANCE = ExtensionPointDecl(
        id = "image.enhance",
        name = "图片增强",
        description = "对漫画图片做超分 / 去噪 / 拼接矫正",
        contract = ImageEnhancer::class.java.name,
        maxBindings = 1,
    )

    /** 去广告：修改返回的正文 / 图片列表 / 播放地址 */
    interface ContentFilter {
        val displayName: String

        /** 过滤正文（小说） */
        suspend fun filterText(text: String): String = text

        /** 过滤图片列表（漫画） */
        suspend fun filterImages(urls: List<String>): List<String> = urls

        /** 过滤播放地址（影视 / 音乐） */
        suspend fun filterPlayUrl(url: String): String = url
    }

    val CONTENT_FILTER = ExtensionPointDecl(
        id = "content.filter",
        name = "内容过滤",
        description = "去除广告、替换失效域名、清洗正文",
        contract = ContentFilter::class.java.name,
        maxBindings = 8,
    )

    /** 搜索聚合：把多个源的搜索结果合并排序 */
    interface SearchRanker {
        val displayName: String

        suspend fun rank(query: String, results: List<MediaItem>): List<MediaItem> = results
    }

    val SEARCH_RANK = ExtensionPointDecl(
        id = "search.rank",
        name = "搜索排序",
        description = "调整多源搜索结果的排序",
        contract = SearchRanker::class.java.name,
        maxBindings = 1,
    )

    /** 下载器：接管离线下载 */
    interface Downloader {
        val displayName: String

        suspend fun download(item: MediaItem, chapters: List<Chapter>): Boolean
    }

    val DOWNLOADER = ExtensionPointDecl(
        id = "downloader",
        name = "下载器",
        description = "接管离线下载任务",
        contract = Downloader::class.java.name,
        maxBindings = 1,
    )

    /** 内容后处理钩子：源返回内容后的最后一道加工 */
    interface PayloadPostProcessor {
        val displayName: String

        suspend fun process(payload: ContentPayload): ContentPayload = payload
    }

    val PAYLOAD_POST = ExtensionPointDecl(
        id = "payload.post",
        name = "载荷后处理",
        description = "在内容交给 UI 之前做统一加工",
        contract = PayloadPostProcessor::class.java.name,
        maxBindings = 8,
    )

    /** 源适配器：为某个主插件增加新的源格式支持 */
    interface SourceAdapter {
        val displayName: String

        /** 该适配器处理的引擎名，如 "mihon-apk" / "legado-json" */
        val engine: String
    }

    val SOURCE_ADAPTER = ExtensionPointDecl(
        id = "source.adapter",
        name = "源适配器",
        description = "接入新的源格式，例如 Mihon / Legado / CatVod",
        contract = SourceAdapter::class.java.name,
        maxBindings = 16,
    )

    /** 所有标准扩展点的汇总，方便主插件快速声明「我全都支持」 */
    val ALL: List<ExtensionPointDecl> = listOf(
        TRANSLATE,
        IMAGE_ENHANCE,
        CONTENT_FILTER,
        SEARCH_RANK,
        DOWNLOADER,
        PAYLOAD_POST,
        SOURCE_ADAPTER,
    )
}
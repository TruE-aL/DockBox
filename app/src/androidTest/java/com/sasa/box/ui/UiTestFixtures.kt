package com.sasa.box.ui

import android.content.Context
import com.sasa.box.kernel.model.Capability
import com.sasa.box.kernel.model.Chapter
import com.sasa.box.kernel.model.ContentPayload
import com.sasa.box.kernel.model.ContentType
import com.sasa.box.kernel.model.MediaDetail
import com.sasa.box.kernel.model.MediaItem
import com.sasa.box.kernel.model.PagedResult
import com.sasa.box.kernel.plugin.HostPlugin
import com.sasa.box.kernel.plugin.PluginContext
import com.sasa.box.kernel.plugin.PluginHttp
import com.sasa.box.kernel.plugin.PluginKind
import com.sasa.box.kernel.plugin.PluginManifest
import com.sasa.box.kernel.source.ContentSource
import com.sasa.box.kernel.source.SourceFactory
import com.sasa.box.kernel.source.SourceMeta

internal class FakePluginContext(private val appContext: Context) : PluginContext {
    private val configs = mutableMapOf<String, String>()

    override fun pluginDataDir(pluginId: String): String =
        "${appContext.filesDir.absolutePath}/plugin-data/$pluginId"

    override fun cacheDir(): String = appContext.cacheDir.absolutePath

    override fun log(pluginId: String, message: String) = Unit

    override fun http(): PluginHttp = object : PluginHttp {
        override suspend fun get(url: String, headers: Map<String, String>): String? = null
        override suspend fun post(
            url: String,
            body: String,
            headers: Map<String, String>,
            contentType: String,
        ): String? = null

        override suspend fun getBytes(url: String, headers: Map<String, String>): ByteArray? = null
    }

    override fun config(key: String): String? = configs[key]

    override fun putConfig(key: String, value: String?) {
        if (value == null) configs.remove(key) else configs[key] = value
    }

    override fun registerSourceFactory(factory: SourceFactory) = Unit

    override fun <T : Any> extensionsOf(pluginId: String, pointId: String, cls: Class<T>): List<T> = emptyList()

    override fun childrenOf(pluginId: String): List<String> = emptyList()

    override fun parentManifestOf(pluginId: String): PluginManifest? = null

    override fun manifestOf(pluginId: String): PluginManifest? = null

    override fun androidContext(): Context = appContext
}

internal class FakeHostPlugin(
    override val manifest: PluginManifest,
    override val sourceFactories: List<SourceFactory> = emptyList(),
) : HostPlugin {
    override fun onInstall(context: PluginContext) = Unit
}

internal fun fakeHostManifest(
    id: String = "host.test",
    name: String = "测试插件",
    contentType: ContentType = ContentType.NOVEL,
) = PluginManifest(
    id = id,
    name = name,
    version = "1.0.0",
    kind = PluginKind.HOST,
    contentType = contentType,
    engine = "builtin",
    author = "DockBox",
    description = "用于 UI 自动化测试的本地假插件",
)

internal class FakeContentSource(
    override val id: String,
    override val name: String,
    override val contentType: ContentType = ContentType.NOVEL,
    override val capabilities: Set<Capability> = setOf(
        Capability.HOME,
        Capability.SEARCH,
        Capability.DETAIL,
        Capability.CHAPTERS,
        Capability.CONTENT,
    ),
    override val meta: SourceMeta = SourceMeta(lang = "zh", engine = "builtin"),
    val homeItems: List<MediaItem> = emptyList(),
    val searchItems: List<MediaItem> = emptyList(),
    val searchFailure: Throwable? = null,
    val detailChapters: List<Chapter> = listOf(
        Chapter(id = "c0", title = "序章", order = 0),
        Chapter(id = "c1", title = "第一章", order = 1),
    ),
    val chapterContent: String = "第一章正文",
) : ContentSource {
    @Volatile
    var lastContentChapterId: String? = null

    override suspend fun home(): List<MediaItem> = homeItems

    override suspend fun search(query: String, page: Int): PagedResult<MediaItem> {
        searchFailure?.let { throw it }
        return PagedResult(searchItems, page, false)
    }

    override suspend fun detail(itemId: String): MediaDetail = MediaDetail(
        item = MediaItem(
            id = itemId,
            title = "测试作品",
            subtitle = name,
            description = "这是用于界面测试的作品简介。",
            tags = listOf("测试", "样例"),
            sourceId = id,
        ),
        chapters = detailChapters,
        metadata = mapOf("作者" to "DockBox"),
    )

    override suspend fun chapters(itemId: String): List<Chapter> = detailChapters

    override suspend fun content(itemId: String, chapterId: String): ContentPayload {
        lastContentChapterId = chapterId
        return ContentPayload.Text(chapterContent)
    }
}

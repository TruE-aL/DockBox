package com.sasa.box.plugin.testhost

import com.sasa.box.kernel.extension.StandardExtensions
import com.sasa.box.kernel.model.Capability
import com.sasa.box.kernel.model.Chapter
import com.sasa.box.kernel.model.ContentPayload
import com.sasa.box.kernel.model.ContentType
import com.sasa.box.kernel.model.MediaDetail
import com.sasa.box.kernel.model.MediaItem
import com.sasa.box.kernel.model.PagedResult
import com.sasa.box.kernel.plugin.HostCustomScreen
import com.sasa.box.kernel.plugin.HostPlugin
import com.sasa.box.kernel.plugin.HostUiProvider
import com.sasa.box.kernel.plugin.PluginContext
import com.sasa.box.kernel.plugin.PluginKind
import com.sasa.box.kernel.plugin.PluginManifest
import com.sasa.box.kernel.source.ContentSource
import com.sasa.box.kernel.source.SourceConfig
import com.sasa.box.kernel.source.SourceFactory
import com.sasa.box.kernel.source.SourceMeta

/**
 * 外部 DEX HOST 示例插件。
 *
 * 验证第一层主插件热插拔：
 * - 入口类无参构造，由 DexPluginLoader 反射实例化
 * - onInstall 通过 PluginContext 注册源工厂
 * - 安装后内核/UI 动态出现「测试主插件」导航
 * - 卸载后导航消失，且它拥有的 Source 会被内核 close 并移除
 */
class TestHostPlugin : HostPlugin, HostUiProvider {

    override val manifest = PluginManifest(
        id = "host.test",
        name = "测试主插件",
        version = "1.0.0",
        kind = PluginKind.HOST,
        contentType = ContentType.MUSIC,
        description = "外部 DEX HOST 热插拔验证：安装后导航即时出现，卸载后导航与源一起清理。",
        author = "DockBox",
        engine = "dex",
        entryClass = "com.sasa.box.plugin.testhost.TestHostPlugin",
        minKernel = "1.0.0",
        extensionPoints = StandardExtensions.ALL,
    )

    private var factories: List<SourceFactory> = emptyList()

    override val sourceFactories: List<SourceFactory> get() = factories

    override fun onInstall(context: PluginContext) {
        val factory = TestHostSourceFactory()
        factories = listOf(factory)
        context.registerSourceFactory(factory)
        context.log(manifest.id, "测试主插件已安装（外部 DEX HOST）")
    }

    override fun onEnable() {}

    override fun onDisable() {}

    override fun onUninstall() {
        factories = emptyList()
    }

    /** 第二层：提供自定义原生界面，验证 HOST 插件可以扩展底部导航页面。 */
    override fun customScreens(): List<HostCustomScreen> = listOf(
        HostCustomScreen(
            id = "testhost-native",
            title = "插件页",
            createView = { context, pluginContext ->
                android.widget.LinearLayout(context).apply {
                    orientation = android.widget.LinearLayout.VERTICAL
                    setPadding(64, 64, 64, 64)
                    addView(
                        android.widget.TextView(context).apply {
                            text = "这是外部 DEX 主插件提供的原生 Android View"
                            textSize = 20f
                        },
                    )
                    val counter = android.widget.TextView(context).apply {
                        text = "点击次数：0"
                        textSize = 16f
                    }
                    var count = 0
                    addView(
                        android.widget.Button(context).apply {
                            text = "点我"
                            setOnClickListener {
                                count++
                                counter.text = "点击次数：$count"
                            }
                        },
                    )
                    addView(counter)
                    addView(
                        android.widget.TextView(context).apply {
                            text = "插件数据目录：${pluginContext.pluginDataDir("host.test")}"
                            textSize = 14f
                        },
                    )
                }
            },
        ),
    )
}

private class TestHostSourceFactory : SourceFactory {
    override val engine: String = "testhost"

    override suspend fun create(config: SourceConfig): ContentSource = TestHostSource()

    override suspend fun createAll(raw: String): List<ContentSource> = listOf(TestHostSource())
}

private class TestHostSource : ContentSource {
    override val id: String = "testhost:sample"
    override val name: String = "示例源"
    override val contentType: ContentType = ContentType.MUSIC
    override val capabilities: Set<Capability> = setOf(
        Capability.HOME,
        Capability.SEARCH,
        Capability.DETAIL,
        Capability.CHAPTERS,
        Capability.CONTENT,
    )
    override val meta: SourceMeta = SourceMeta(
        author = "DockBox",
        engine = "testhost",
        group = "热插拔测试",
    )

    override suspend fun home(): List<MediaItem> = listOf(
        MediaItem(
            id = "sample-1",
            title = "外部主插件示例",
            subtitle = "来自 DEX HOST 插件",
            description = "卸载测试主插件后，这个入口和它的内容都会消失。",
            sourceId = id,
        ),
    )

    override suspend fun search(query: String, page: Int): PagedResult<MediaItem> =
        PagedResult(
            items = listOf(
                MediaItem(
                    id = "sample-1",
                    title = "搜索：$query",
                    subtitle = "来自 DEX HOST 插件",
                    sourceId = id,
                ),
            ),
            page = page,
            hasMore = false,
        )

    override suspend fun detail(itemId: String): MediaDetail = MediaDetail(
        item = MediaItem(
            id = itemId,
            title = "外部主插件示例",
            description = "这是由外部 DEX 主插件提供的详情。",
            sourceId = id,
        ),
        chapters = chapters(itemId),
    )

    override suspend fun chapters(itemId: String): List<Chapter> = listOf(
        Chapter(id = "chapter-1", title = "第一章", order = 0),
    )

    override suspend fun content(itemId: String, chapterId: String): ContentPayload =
        ContentPayload.Text("这是由外部 DEX 主插件提供的内容。")
}

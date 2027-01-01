package com.sasa.box.plugin.testhost

import android.content.Context
import android.graphics.Color
import android.view.View
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import com.sasa.box.kernel.extension.StandardExtensions
import com.sasa.box.kernel.model.Capability
import com.sasa.box.kernel.model.Chapter
import com.sasa.box.kernel.model.ContentPayload
import com.sasa.box.kernel.model.ContentType
import com.sasa.box.kernel.model.MediaDetail
import com.sasa.box.kernel.model.MediaItem
import com.sasa.box.kernel.model.PagedResult
import com.sasa.box.kernel.plugin.HostDockProvider
import com.sasa.box.kernel.plugin.HostPlugin
import com.sasa.box.kernel.plugin.PluginContext
import com.sasa.box.kernel.plugin.PluginKind
import com.sasa.box.kernel.plugin.PluginManifest
import com.sasa.box.kernel.plugin.PluginUiHint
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
 * - 实现 HostDockProvider：整页自定义 Dock 替换默认四 Tab 骨架，底栏隐藏
 */
class TestHostPlugin : HostPlugin, HostDockProvider {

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
        permissions = listOf("network"),
        extensionPoints = StandardExtensions.ALL,
        uiHint = PluginUiHint(title = "测试主插件", accentColor = "#FF8A65"),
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

    /** 整页自定义 Dock：风格与宿主默认骨架截然不同，并包含横向滚动组件验证手势不冲突。 */
    override fun createDockView(context: Context, pluginContext: PluginContext): View? {
        val pad = (20 * context.resources.displayMetrics.density).toInt()
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#1B2430"))
            setPadding(pad, pad * 2, pad, pad)

            addView(
                TextView(context).apply {
                    text = "自定义 Dock 页"
                    textSize = 26f
                    setTextColor(Color.WHITE)
                },
            )
            addView(
                TextView(context).apply {
                    text = "该页面由 host.test 插件通过 HostDockProvider 整页提供；底栏已隐藏。"
                    textSize = 14f
                    setTextColor(Color.parseColor("#B0BEC5"))
                    setPadding(0, 12, 0, 20)
                },
            )

            // 横向滚动组件：验证横向拖动优先被插件 View 消费，不会误触宿主切页
            addView(
                HorizontalScrollView(context).apply {
                    isHorizontalScrollBarEnabled = false
                    addView(
                        LinearLayout(context).apply {
                            orientation = LinearLayout.HORIZONTAL
                            for (i in 1..12) {
                                addView(
                                    TextView(context).apply {
                                        text = "卡片 $i"
                                        textSize = 16f
                                        setTextColor(Color.WHITE)
                                        setBackgroundColor(Color.parseColor("#37474F"))
                                        setPadding(28, 18, 28, 18)
                                    },
                                )
                            }
                        },
                    )
                },
            )

            val counter = TextView(context).apply {
                text = "点击次数：0"
                textSize = 16f
                setTextColor(Color.WHITE)
                setPadding(0, 28, 0, 0)
            }
            var count = 0
            addView(
                Button(context).apply {
                    text = "点我"
                    setOnClickListener {
                        count++
                        counter.text = "点击次数：$count"
                    }
                },
            )
            addView(counter)
            addView(
                TextView(context).apply {
                    text = "插件数据目录：${pluginContext.pluginDataDir("host.test")}"
                    textSize = 13f
                    setTextColor(Color.parseColor("#90A4AE"))
                    setPadding(0, 20, 0, 0)
                },
            )
        }
    }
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

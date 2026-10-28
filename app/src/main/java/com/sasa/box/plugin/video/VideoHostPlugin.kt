package com.sasa.box.plugin.video

import android.content.Context
import com.github.avbox.osc.api.SpiderLoader
import com.github.avbox.osc.bean.SourceBean
import com.sasa.box.kernel.extension.StandardExtensions
import com.sasa.box.kernel.model.ContentType
import com.sasa.box.kernel.plugin.HostPlugin
import com.sasa.box.kernel.plugin.PluginContext
import com.sasa.box.kernel.plugin.PluginKind
import com.sasa.box.kernel.plugin.PluginManifest
import com.sasa.box.kernel.source.ContentSource
import com.sasa.box.kernel.source.SourceConfig
import com.sasa.box.kernel.source.SourceFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 影视主插件。
 *
 * 复用 AVBox 全部既有能力的入口：
 * - CatVod Spider（jar / js / py / 内置）
 * - 订阅解析（json / xml）
 * 全部通过 [SourceFactory] 暴露给内核。
 *
 * 它声明了内核的全部标准扩展点，因此弹幕、解析、去广告、下载器等
 * 都可以作为子插件挂上来。
 */
class VideoHostPlugin(
    private val appContext: Context,
    private val kernelContext: PluginContext,
) : HostPlugin {

    override val manifest = PluginManifest(
        id = "host.video",
        name = "影视",
        version = "1.0.0",
        kind = PluginKind.HOST,
        contentType = ContentType.VIDEO,
        description = "影视点播与直播。支持 CatVod / TVBox 生态的 jar、js、py 源。",
        author = "sasaBox",
        engine = "builtin",
        // 声明全部标准扩展点，允许子插件挂载
        extensionPoints = StandardExtensions.ALL,
    )

    /** SpiderLoader 内部会用到 ApiConfig，这里惰性创建 */
    private val spiderLoader: SpiderLoader by lazy { SpiderLoader() }

    override val sourceFactories: List<SourceFactory> = listOf(
        CatVodSourceFactory(appContext, spiderLoader),
    )

    override fun onInstall(context: PluginContext) {
        context.log(manifest.id, "影视主插件已安装，引擎=${sourceFactories.map { it.engine }}")
        sourceFactories.forEach { context.registerSourceFactory(it) }
    }

    override fun onUninstall() {
        kernelContext.log(manifest.id, "影视主插件卸载")
    }
}

/**
 * CatVod 源的工厂。负责把一个 [SourceConfig] 变成 [ContentSource]。
 *
 * 支持的 raw 形态：
 * 1. 单个 source 的 JSON：{"key":"xx","name":"xx","api":"csp_XX","type":3}
 * 2. 整个订阅配置 JSON：{"sites":[{...},{...}]}
 * 3. TVBox 的 .jar/.py 远程地址（由 api 字段决定）
 */
class CatVodSourceFactory(
    private val appContext: Context,
    private val loader: SpiderLoader,
) : SourceFactory {

    override val engine: String = "catvod"

    override suspend fun create(config: SourceConfig): ContentSource? = withContext(Dispatchers.IO) {
        val bean = parseBean(config) ?: return@withContext null
        CatVodSpiderSource(bean, appContext, loader)
    }

    override suspend fun createAll(raw: String): List<ContentSource> = withContext(Dispatchers.IO) {
        val out = ArrayList<ContentSource>()
        // 尝试作为整体订阅解析
        runCatching {
            val obj = org.json.JSONObject(raw)
            val sites = obj.optJSONArray("sites") ?: return@runCatching
            for (i in 0 until sites.length()) {
                val s = sites.optJSONObject(i) ?: continue
                val bean = beanFromJson(s) ?: continue
                out += CatVodSpiderSource(bean, appContext, loader)
            }
        }
        out
    }

    /** 单个配置：raw 是 JSON 或 url */
    private fun parseBean(config: SourceConfig): SourceBean? {
        val fromJson = runCatching { beanFromJson(org.json.JSONObject(config.raw)) }.getOrNull()
        if (fromJson != null) return fromJson

        // raw 只有 URL：当作 ext 里携带的信息
        val api = config.extra["api"] ?: config.raw.takeIf { it.startsWith("http") }
            ?: return null

        return SourceBean().apply {
            key = config.key
            name = config.name ?: config.key
            this.api = api
            type = config.extra["type"]?.toIntOrNull() ?: 1
            ext = config.extra["ext"]
            jar = config.extra["jar"]
            searchable = 1
            quickSearch = 0
            filterable = 0
            changeable = 1
        }
    }

    private fun beanFromJson(s: org.json.JSONObject): SourceBean? {
        val api = s.optString("api").takeIf { it.isNotBlank() } ?: return null
        return SourceBean().apply {
            key = s.optString("key").takeIf { it.isNotBlank() }
            name = s.optString("name").takeIf { it.isNotBlank() }
            this.api = api
            type = s.optInt("type", 1)
            ext = s.optString("ext").takeIf { it.isNotBlank() }
            jar = s.optString("jar").takeIf { it.isNotBlank() }
            searchable = s.optInt("searchable", 1)
            quickSearch = s.optInt("quickSearch", 0)
            filterable = s.optInt("filterable", 0)
            changeable = s.optInt("changeable", 1)
            playerType = s.optInt("playerType", 0)
            icon = s.optString("icon").takeIf { it.isNotBlank() }
            hide = s.optInt("hide", 0)
            timeout = s.optInt("timeout", 0)
        }
    }
}
package com.sasa.box.plugin.testfilter

import com.sasa.box.kernel.extension.StandardExtensions
import com.sasa.box.kernel.plugin.AddonPlugin
import com.sasa.box.kernel.plugin.PluginContext
import com.sasa.box.kernel.plugin.PluginKind
import com.sasa.box.kernel.plugin.PluginManifest

/**
 * 测试用去广告子插件。
 *
 * 这是**端到端验证载体**：如果它能被 DexPluginLoader 装载、
 * 能被内核绑定到 host.video 的 content.filter 扩展点、
 * 并且 filterText/filterImages 真的被调用，就说明整条链路通了：
 *
 * ```
 * 磁盘 dex → DexClassLoader → SasaPlugin 实例
 *   → 内核 installAll → bindAll 挂到扩展点 → 宿主查询到并调用
 * ```
 *
 * 功能上它做一件小事：从正文里剔除常见广告尾巴。
 * 功能本身不重要，链路的每一环能否走通才是重点。
 */
class TestFilterPlugin : AddonPlugin {

    override val manifest = PluginManifest(
        id = "addon.video.testfilter",
        name = "测试去广告",
        version = "1.0.0",
        kind = PluginKind.ADDON,
        parentId = "host.video",
        extensionPointId = "content.filter",
        description = "验证 DEX 插件跨 classloader 装载链路。剔除正文里的广告尾巴。",
        author = "sasaBox",
        engine = "dex",
        entryClass = "com.sasa.box.plugin.testfilter.TestFilterPlugin",
        minKernel = "1.0.0",
    )

    override fun onInstall(context: PluginContext) {
        context.log(manifest.id, "测试插件已安装，classloader=${this.javaClass.classLoader}")
    }

    override fun provide(): Any = FilterImpl()

    /**
     * 实际实现。注意它实现的是内核定义的 ContentFilter 接口，
     * 这个接口类来自宿主的 classloader，因此宿主能直接强转使用。
     */
    class FilterImpl : StandardExtensions.ContentFilter {
        override val displayName: String = "测试去广告"

        override suspend fun filterText(text: String): String {
            // 剔除常见的行尾广告
            return text.lineSequence()
                .filterNot { line ->
                    val t = line.trim()
                    t.contains("更多精彩请访问") ||
                        t.contains("本站域名") ||
                        t.contains("请记住本站") ||
                        t.startsWith("【广告】")
                }
                .joinToString("\n")
        }

        override suspend fun filterImages(urls: List<String>): List<String> =
            urls.filterNot { it.contains("/ad/") || it.contains("banner") }

        override suspend fun filterPlayUrl(url: String): String =
            // 示例：把 http 升级成 https，很多源的老域名只支持 https
            if (url.startsWith("http://")) "https://" + url.removePrefix("http://") else url
    }
}
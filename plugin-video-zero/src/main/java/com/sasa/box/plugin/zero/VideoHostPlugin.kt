package com.sasa.box.plugin.zero

import android.content.Context
import com.sasa.box.kernel.extension.StandardExtensions
import com.sasa.box.kernel.model.ContentType
import com.sasa.box.kernel.plugin.HostPlugin
import com.sasa.box.kernel.plugin.PluginContext
import com.sasa.box.kernel.plugin.PluginKind
import com.sasa.box.kernel.plugin.PluginManifest
import com.sasa.box.kernel.source.SourceFactory
import okhttp3.OkHttpClient

/**
 * 影视主插件：归零box (peekpro 1.5.8) 的逆向还原。
 *
 * 定位
 * ────
 * 这是 DockBox 的「影视」入口，与 `host.comic`（Mihon 源）、`host.novel`（Legado 源）
 * 平级。三类源生态互不干扰：
 *
 *   host.comic   → Mihon 源 APK   （DexClassLoader + eu.kanade.tachiyomi.* 兼容层）
 *   host.novel   → Legado 书源 JSON（规则引擎，纯 Kotlin）
 *   host.video   → hipy / CatVod Python 源（Chaquopy + 原封不动的 pyc）
 *
 * 为什么用 Chaquopy
 * ────────────────
 * 归零box 的源是 Python（`base/spider.py` 是 hipy 的 BaseSpider），
 * 且经过 pyc 编译、magic 为 Python 3.11。
 *
 * 本项目采取「重建 + Chaquopy」的双层策略：
 *
 *   1. **重建**：把 base/spider、base/htmlParser、base/localProxy 用行为等价的
 *      明文 .py 重建出来（见 zerobox-reverse 仓库 reconstruction/），
 *      摆脱对原作者字节码的依赖，获得源码级控制权。
 *   2. **Chaquopy**：用嵌入式 CPython 3.11 跑这些源码，
 *      避免把 hipy 的 87 个工具函数逐个翻成 Kotlin（工作量大、易出错）。
 *
 * 重建的源码通过 `:pyramid` 模块的 `chaquopy.sourceSets.srcDir` 引入，
 * 编译成 pyc 后与原版 pyc 走同一条加载链路。
 *
 * 后续如果要做「纯 Kotlin 化」，只需替换 [ZeroSource] 里的
 * [ZeroBridge] 调用，插件对外接口不变。
 */
class VideoHostPlugin(
    private val appContext: Context,
    private val context: PluginContext,
) : HostPlugin {

    override val manifest = PluginManifest(
        id = "host.video",
        name = "影视",
        version = "0.1.0",
        kind = PluginKind.HOST,
        contentType = ContentType.VIDEO,
        description = "影视。支持 CatVod / hipy 的 Python 源（归零box 生态），" +
            "含 M3U8 去广告。内嵌 CPython 3.11 运行原版 pyc。",
        author = "DockBox",
        engine = "builtin",
        extensionPoints = StandardExtensions.ALL,
    )

    private val http: OkHttpClient by lazy { OkHttpClient.Builder().build() }

    private val factory = ZeroSourceFactory(appContext, http)

    override val sourceFactories: List<SourceFactory> = listOf(factory)

    override fun onInstall(context: PluginContext) {
        context.registerSourceFactory(factory)
        context.log(manifest.id, "影视主插件已安装（Chaquopy 运行时按需启动）")
    }

    override fun onEnable() {
        context.log(manifest.id, "影视主插件已启用")
        // 启动自检：把 Python 运行时状态打到 logcat，方便真机验证。
        // 用主线程之外执行，不阻塞插件启用流程。
        Thread {
            val report = runCatching { selfCheck() }.getOrElse { "自检异常: ${it.message}" }
            report.lineSequence().forEach { line ->
                if (line.isNotBlank()) android.util.Log.i("ZeroBridge", line)
            }
        }.apply { name = "zero-selfcheck"; isDaemon = true }.start()
    }

    override fun onDisable() {
        context.log(manifest.id, "影视主插件已停用")
    }

    override fun onUninstall() {
        // 清掉 Python 侧缓存，避免残留源实例
        runCatching { ZeroBridge.clear() }
        factory.clear()
        context.log(manifest.id, "影视主插件已卸载")
    }

    /**
     * 启动 Python 运行时并自检。
     *
     * 供 UI 的「插件详情 → 自检」按钮调用。返回人类可读的报告。
     */
    fun selfCheck(): String {
        val setup = ZeroBridge.start(appContext)
        return buildString {
            appendLine("=== Chaquopy 运行时 ===")
            appendLine("就绪: ${setup.ok}")
            if (setup.ok) {
                appendLine("Python: ${setup.pythonVersion}")
                appendLine("端口: ${setup.port}")
                appendLine("pyc 目录: ${setup.assetsDir}")
                appendLine("缓存目录: ${setup.cacheDir}")
                appendLine("t4_api: ${ZeroBridge.t4Api()}")
            } else {
                appendLine("错误: ${setup.error}")
            }
            appendLine()
            appendLine("=== 模块自检 ===")
            appendLine(ZeroBridge.selfCheck())
            appendLine()
            appendLine("=== Python 日志 ===")
            ZeroBridge.logs().takeLast(20).forEach { appendLine(it) }
        }
    }

    /**
     * 载入一个源。key 可以是：
     *   - 远程 URL（如 https://example.com/spider.py）
     *   - 本地路径（相对于配置目录）
     *   - 内联 Python 代码
     */
    fun loadSource(key: String, ext: String? = null): ZeroBridge.BridgeResult<String> {
        val setup = ZeroBridge.start(appContext)
        if (!setup.ok) {
            return ZeroBridge.BridgeResult(false, error = "Python 启动失败: ${setup.error}")
        }
        val loaded = ZeroBridge.getSpider(key, ext = ext)
        if (loaded.ok) {
            ZeroBridge.setRecentPyKey(key)
            factory.register(key, loaded.data ?: key)
        }
        return loaded
    }
}
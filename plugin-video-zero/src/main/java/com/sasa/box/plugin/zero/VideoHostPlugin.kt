package com.sasa.box.plugin.zero

import com.sasa.box.kernel.extension.StandardExtensions
import com.sasa.box.kernel.model.ContentType
import com.sasa.box.kernel.plugin.HostPlugin
import com.sasa.box.kernel.plugin.PluginContext
import com.sasa.box.kernel.plugin.PluginKind
import com.sasa.box.kernel.plugin.PluginManifest
import com.sasa.box.kernel.source.SourceFactory
import com.sasa.box.runtime.python.PythonRuntimeService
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
 *   host.video   → hipy / CatVod Python 源（宿主内置 Python 运行时服务）
 *
 * 架构边界
 * ────────
 * CPython / Chaquopy 不在本模块里：它是宿主编译期内置的**运行时服务**
 * （`:runtime-python`），通过 [PythonRuntimeService] 注入本插件。
 * 本插件只做「CatVod 协议 ↔ 内核模型」的适配，因此：
 * - 卸载 host.video 不会卸载 Python 运行时
 * - 未来更换运行时实现（例如纯 Kotlin）时，本插件对外接口不变
 *
 * 重建源码（:pyramid）与 Python 桥接由 runtime-python 模块统一打包，
 * 不再分散在插件里。
 */
class VideoHostPlugin(
    private val context: PluginContext,
    private val pythonRuntime: PythonRuntimeService,
) : HostPlugin {

    override val manifest = PluginManifest(
        id = "host.video",
        name = "影视",
        version = "0.1.0",
        kind = PluginKind.HOST,
        contentType = ContentType.VIDEO,
        description = "影视。支持 CatVod / hipy 的 Python 源（归零box 生态），" +
            "依赖宿主内置的 Python 运行时服务（编译期打包，不可卸载）。",
        author = "DockBox",
        engine = "builtin",
        extensionPoints = StandardExtensions.ALL,
    )

    private val http: OkHttpClient by lazy { OkHttpClient.Builder().build() }

    private val factory = ZeroSourceFactory(pythonRuntime, http)

    override val sourceFactories: List<SourceFactory> = listOf(factory)

    override fun onInstall(context: PluginContext) {
        context.registerSourceFactory(factory)
        context.log(manifest.id, "影视主插件已安装（依赖内置 Python 运行时服务，按需启动）")
    }

    override fun onEnable() {
        context.log(manifest.id, "影视主插件已启用")
        // 启动自检：把运行时状态打到 logcat，方便真机验证。
        // 用主线程之外执行，不阻塞插件启用流程。
        Thread {
            val report = runCatching { selfCheck() }.getOrElse { "自检异常: ${it.message}" }
            report.lineSequence().forEach { line ->
                if (line.isNotBlank()) android.util.Log.i("PythonRuntime", line)
            }
        }.apply { name = "python-selfcheck"; isDaemon = true }.start()
    }

    override fun onDisable() {
        context.log(manifest.id, "影视主插件已停用")
    }

    override fun onUninstall() {
        // 只清掉源实例，不关闭宿主运行时服务
        runCatching { pythonRuntime.clear() }
        factory.clear()
        context.log(manifest.id, "影视主插件已卸载")
    }

    /**
     * 启动内置 Python 运行时并自检。
     *
     * 供 UI 的「插件详情 → 自检」按钮调用。返回人类可读的报告。
     */
    fun selfCheck(): String {
        val setup = pythonRuntime.start()
        return buildString {
            appendLine("=== 内置 Python 运行时服务 ===")
            appendLine("就绪: ${setup.ok}")
            if (setup.ok) {
                appendLine("Python: ${setup.pythonVersion}")
                appendLine("端口: ${setup.port}")
                appendLine("pyc 目录: ${setup.assetsDir}")
                appendLine("缓存目录: ${setup.cacheDir}")
                appendLine("t4_api: ${pythonRuntime.t4Api()}")
            } else {
                appendLine("错误: ${setup.error}")
            }
            appendLine()
            appendLine("=== 模块自检 ===")
            appendLine(pythonRuntime.selfCheck())
            appendLine()
            appendLine("=== Python 日志 ===")
            pythonRuntime.logs().takeLast(20).forEach { appendLine(it) }
        }
    }

    /**
     * 载入一个源。key 可以是：
     *   - 远程 URL（如 https://example.com/spider.py）
     *   - 本地路径（相对于配置目录）
     *   - 内联 Python 代码
     */
    fun loadSource(
        key: String,
        ext: String? = null,
    ): PythonRuntimeService.Result<String> {
        val setup = pythonRuntime.start()
        if (!setup.ok) {
            return PythonRuntimeService.Result(false, error = "Python 启动失败: ${setup.error}")
        }
        val loaded = pythonRuntime.loadSpider(key, ext = ext)
        if (loaded.ok) {
            pythonRuntime.setRecentPyKey(key)
            factory.register(key, loaded.data ?: key)
        }
        return loaded
    }
}

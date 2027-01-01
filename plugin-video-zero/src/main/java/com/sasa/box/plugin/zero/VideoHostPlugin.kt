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
 * （`:runtime-python`），通过 `PluginContext.runtime("python")` 获取。
 * 本插件只做「CatVod 协议 ↔ 内核模型」的适配，入口类保持无参构造，
 * 方便未来以 DEX 插件形态热插拔。
 */
class VideoHostPlugin : HostPlugin {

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
        permissions = listOf("network", "runtime.python"),
        extensionPoints = StandardExtensions.ALL,
    )

    private var context: PluginContext? = null
    private var pythonRuntime: PythonRuntimeService? = null
    private var factory: ZeroSourceFactory? = null
    private var factories: List<SourceFactory> = emptyList()

    private val http: OkHttpClient by lazy { OkHttpClient.Builder().build() }

    override val sourceFactories: List<SourceFactory> get() = factories

    override fun onInstall(context: PluginContext) {
        this.context = context
        val runtime = context.runtime(PythonRuntimeService.RUNTIME_ID) as? PythonRuntimeService
            ?: error("缺少内置 Python 运行时服务：${PythonRuntimeService.RUNTIME_ID}")
        pythonRuntime = runtime
        val sourceFactory = ZeroSourceFactory(runtime, http)
        factory = sourceFactory
        factories = listOf(sourceFactory)
        context.registerSourceFactory(sourceFactory)
        context.log(manifest.id, "影视主插件已安装（依赖内置 Python 运行时服务，按需启动）")
    }

    override fun onEnable() {
        // 启动 Python 是重量级操作，这里只记录状态；首次导入源时再惰性启动。
        context?.log(manifest.id, "影视主插件已启用")
    }

    override fun onDisable() {
        context?.log(manifest.id, "影视主插件已停用")
    }

    override fun onUninstall() {
        // 只清掉源实例，不关闭宿主运行时服务
        runCatching { pythonRuntime?.clear() }
        factory?.clear()
        factory = null
        factories = emptyList()
        context?.log(manifest.id, "影视主插件已卸载")
    }

    /**
     * 启动内置 Python 运行时并自检。
     *
     * 供 UI 的「插件详情 → 自检」按钮调用。返回人类可读的报告。
     */
    fun selfCheck(): String {
        val runtime = pythonRuntime ?: return "内置 Python 运行时服务未就绪"
        val setup = runtime.start()
        return buildString {
            appendLine("=== 内置 Python 运行时服务 ===")
            appendLine("就绪: ${setup.ok}")
            if (setup.ok) {
                appendLine("Python: ${setup.pythonVersion}")
                appendLine("端口: ${setup.port}")
                appendLine("pyc 目录: ${setup.assetsDir}")
                appendLine("缓存目录: ${setup.cacheDir}")
                appendLine("t4_api: ${runtime.t4Api()}")
            } else {
                appendLine("错误: ${setup.error}")
            }
            appendLine()
            appendLine("=== 模块自检 ===")
            appendLine(runtime.selfCheck())
            appendLine()
            appendLine("=== Python 日志 ===")
            runtime.logs().takeLast(20).forEach { appendLine(it) }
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
        val runtime = pythonRuntime
            ?: return PythonRuntimeService.Result(false, error = "内置 Python 运行时服务未就绪")
        val setup = runtime.start()
        if (!setup.ok) {
            return PythonRuntimeService.Result(false, error = "Python 启动失败: ${setup.error}")
        }
        val loaded = runtime.loadSpider(key, ext = ext)
        if (loaded.ok) {
            runtime.setRecentPyKey(key)
            factory?.register(key, loaded.data ?: key)
        }
        return loaded
    }
}

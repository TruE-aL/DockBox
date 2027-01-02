package com.sasa.box.kernel.loader

import com.sasa.box.kernel.plugin.PluginManifest

/**
 * 插件包在磁盘上的形态。
 *
 * 一个插件 = 一个目录，结构固定：
 * ```
 * <pluginRoot>/<pluginId>/
 * ├── plugin.json      ← 清单，反序列化成 [PluginManifest]
 * ├── classes.dex      ← 代码（engine=dex 时必需）
 * └── res/             ← 可选资源，插件自己按文件路径读
 * ```
 */
data class InstalledPlugin(
    val manifest: PluginManifest,
    /** 插件根目录绝对路径 */
    val dir: String,
    /** dex 文件绝对路径，engine 非 dex 时为空 */
    val dexPath: String?,
    /** 该插件是否已被内核成功装载 */
    val loaded: Boolean = false,
    /** 装载失败原因，成功后为 null */
    val error: String? = null,
)

/**
 * 插件加载器抽象。
 *
 * 目前只有 DEX 实现；未来 JS / 资源包插件实现同一个接口，
 * 上层（插件管理页、内核启动流程）无需感知差异。
 */
interface PluginLoader {

    /**
     * 扫描插件根目录，返回所有能读出清单的插件。
     * 清单损坏的插件也会返回，[InstalledPlugin.error] 里携带原因，
     * 这样 UI 能展示"这个插件坏了"而不是静默消失。
     */
    fun scan(): List<InstalledPlugin>

    /**
     * 装载插件，返回可直接交给内核的实例。
     * 失败时抛出异常，异常信息会展示在插件管理页。
     */
    fun load(plugin: InstalledPlugin): LoadedPlugin

    /**
     * 卸载：释放 classloader 引用，删除优化缓存。
     * 注意 Android 的 DexClassLoader 无法真正卸载类，
     * 但清掉引用后 GC 能回收，且下次装载会新建 classloader。
     */
    fun unload(pluginId: String)
}

/**
 * 装载结果。
 */
data class LoadedPlugin(
    val manifest: PluginManifest,
    /** 插件的入口类实例，可能是 HostPlugin 或 AddonPlugin */
    val instance: Any,
    /** 该插件专属的 classloader */
    val classLoader: ClassLoader,
    /** dex 文件路径，便于写进日志排查 */
    val dexPath: String?,
)

/**
 * 加载失败的类型化原因，方便 UI 分类展示。
 */
sealed class PluginLoadError(message: String, cause: Throwable? = null) : Exception(message, cause) {

    class ManifestMissing(dir: String, cause: Throwable? = null) :
        PluginLoadError("缺少 plugin.json：$dir", cause)

    class ManifestInvalid(dir: String, detail: String, cause: Throwable? = null) :
        PluginLoadError("plugin.json 格式错误（$dir）：$detail", cause)

    class ManifestRejected(pluginId: String, errors: List<String>, cause: Throwable? = null) :
        PluginLoadError("插件清单不合规（$pluginId）：${errors.joinToString("；")}", cause)

    class DexMissing(pluginId: String, cause: Throwable? = null) :
        PluginLoadError("插件 $pluginId 声明 engine=dex 但没有 classes.dex", cause)

    class EntryClassMissing(pluginId: String, className: String, cause: Throwable? = null) :
        PluginLoadError("插件 $pluginId 的入口类不存在：$className", cause)

    class EntryClassNotPlugin(pluginId: String, className: String, cause: Throwable? = null) :
        PluginLoadError("插件 $pluginId 的入口类未实现 SasaPlugin：$className", cause)

    class InstantiationFailed(pluginId: String, detail: String, cause: Throwable? = null) :
        PluginLoadError("插件 $pluginId 实例化失败：$detail", cause)

    class KernelTooOld(pluginId: String, need: String, current: String, cause: Throwable? = null) :
        PluginLoadError("插件 $pluginId 需要内核 >= $need，当前 $current", cause)

    class UnsupportedEngine(pluginId: String, engine: String, cause: Throwable? = null) :
        PluginLoadError("插件 $pluginId 使用了不支持的引擎：$engine", cause)
}
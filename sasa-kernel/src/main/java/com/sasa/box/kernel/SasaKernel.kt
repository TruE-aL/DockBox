package com.sasa.box.kernel

import com.sasa.box.kernel.model.ContentType
import com.sasa.box.kernel.plugin.AddonPlugin
import com.sasa.box.kernel.plugin.ExtensionPointDecl
import com.sasa.box.kernel.plugin.HostPlugin
import com.sasa.box.kernel.plugin.PluginKind
import com.sasa.box.kernel.plugin.PluginManifest
import com.sasa.box.kernel.plugin.SasaPlugin
import com.sasa.box.kernel.source.ContentSource
import com.sasa.box.kernel.source.SourceFactory

/**
 * 内核总注册中心。
 *
 * 职责：
 * 1. 管理主插件（HostPlugin）与子插件（AddonPlugin）的生命周期
 * 2. 校验扩展点绑定是否合法
 * 3. 按内容类型路由源工厂
 * 4. 提供扩展点实现的查询入口
 *
 * 线程安全：所有公开方法都在 [lock] 保护下操作内部表。
 */
class SasaKernel {

    private val lock = Any()

    /** 已安装插件：id -> 实例 */
    private val plugins = LinkedHashMap<String, SasaPlugin>()

    /** 主插件：id -> 实例 */
    private val hosts = LinkedHashMap<String, HostPlugin>()

    /** 子插件：hostId -> pointId -> 实现列表（按装配顺序） */
    private val bindings = HashMap<String, MutableMap<String, MutableList<BoundExtension>>>()

    /** 源工厂：engine -> factory */
    private val factories = LinkedHashMap<String, SourceFactory>()

    /** 当前已创建的源：id -> 源 */
    private val sources = LinkedHashMap<String, ContentSource>()

    /** 内核版本，供插件校验 minKernel */
    var kernelVersion: String = "1.0.0"
        private set

    // ────────────────────────────────────────────────
    // 插件安装
    // ────────────────────────────────────────────────

    /**
     * 安装插件。按依赖顺序自行调度，调用方只需传入全部插件即可。
     *
     * @throws IllegalStateException 依赖缺失或版本不满足时抛出
     */
    fun installAll(all: List<SasaPlugin>) {
        val pending = all.toMutableList()
        val installedIds = plugins.keys.toMutableSet()
        var progress = true

        while (pending.isNotEmpty() && progress) {
            progress = false
            val iterator = pending.iterator()
            while (iterator.hasNext()) {
                val plugin = iterator.next()
                val manifest = plugin.manifest

                // 依赖是否齐备
                val missing = manifest.dependsOn.filterNot { it in installedIds }
                if (missing.isNotEmpty()) continue

                // 内核版本
                if (compareVersion(manifest.minKernel, kernelVersion) > 0) {
                    throw IllegalStateException(
                        "插件 ${manifest.id} 需要内核 >= ${manifest.minKernel}，当前 $kernelVersion",
                    )
                }

                // 子插件必须能找到宿主
                if (manifest.kind == PluginKind.ADDON) {
                    val hostId = manifest.hostId
                        ?: throw IllegalStateException("子插件 ${manifest.id} 未声明 hostId")
                    if (hostId !in installedIds) continue
                }

                installSingle(plugin)
                installedIds += manifest.id
                iterator.remove()
                progress = true
            }
        }

        if (pending.isNotEmpty()) {
            val names = pending.joinToString { it.manifest.id }
            throw IllegalStateException("以下插件依赖无法满足或存在循环依赖：$names")
        }
    }

    private fun installSingle(plugin: SasaPlugin) {
        val manifest = plugin.manifest
        synchronized(lock) {
            if (plugins.containsKey(manifest.id)) return
            plugins[manifest.id] = plugin

            when (plugin) {
                is HostPlugin -> hosts[manifest.id] = plugin
                is AddonPlugin -> {
                    // 子插件绑定在 onInstall 之后由 bindAddon 完成
                }
            }
        }
    }

    /**
     * 完成子插件与宿主扩展点的绑定。
     * 必须在所有插件 onInstall 之后调用（因为宿主可能晚于子插件安装）。
     */
    fun bindAddons() {
        synchronized(lock) {
            plugins.values.filterIsInstance<AddonPlugin>().forEach { addon ->
                val manifest = addon.manifest
                val hostId = manifest.hostId ?: return@forEach
                val pointId = manifest.extensionPointId ?: return@forEach
                val host = hosts[hostId] ?: return@forEach

                val point = host.manifest.extensionPoints.firstOrNull { it.id == pointId }
                    ?: throw IllegalStateException(
                        "宿主 $hostId 未声明扩展点 $pointId（子插件 ${manifest.id}）",
                    )

                val current = bindings
                    .getOrPut(hostId) { HashMap() }
                    .getOrPut(pointId) { mutableListOf() }

                if (current.size >= point.maxBindings) {
                    throw IllegalStateException(
                        "扩展点 $hostId/$pointId 已达上限 ${point.maxBindings}",
                    )
                }

                current += BoundExtension(
                    pluginId = manifest.id,
                    contract = point.contract,
                    impl = addon.provide(),
                    priority = current.size,
                )
            }
        }
    }

    // ────────────────────────────────────────────────
    // 扩展点查询
    // ────────────────────────────────────────────────

    /**
     * 取某个主插件某扩展点上的所有实现。
     * 类型不匹配的实现会被跳过并记录，不会崩溃。
     */
    @Suppress("UNCHECKED_CAST")
    fun <T : Any> extensionsOf(hostId: String, pointId: String, cls: Class<T>): List<T> {
        val list = synchronized(lock) {
            bindings[hostId]?.get(pointId)?.toList() ?: emptyList()
        }
        return list.mapNotNull { bound ->
            val impl = bound.impl
            if (cls.isInstance(impl)) impl as T else null
        }
    }

    /** 取某个主插件某扩展点的首个实现 */
    fun <T : Any> firstExtensionOf(hostId: String, pointId: String, cls: Class<T>): T? =
        extensionsOf(hostId, pointId, cls).firstOrNull()

    /** 列出某主插件可用的扩展点声明 */
    fun extensionPointsOf(hostId: String): List<ExtensionPointDecl> =
        hosts[hostId]?.manifest?.extensionPoints ?: emptyList()

    /** 列出某主插件已绑定的子插件 id */
    fun addonsOf(hostId: String): List<String> = synchronized(lock) {
        bindings[hostId]?.values?.flatten()?.map { it.pluginId }?.distinct() ?: emptyList()
    }

    // ────────────────────────────────────────────────
    // 源管理
    // ────────────────────────────────────────────────

    /** 注册源工厂（主插件在 onInstall 中调用） */
    fun registerSourceFactory(factory: SourceFactory) {
        synchronized(lock) {
            factories[factory.engine] = factory
        }
    }

    /** 按引擎取工厂 */
    fun sourceFactory(engine: String): SourceFactory? = synchronized(lock) { factories[engine] }

    /** 所有已注册引擎 */
    fun engines(): List<String> = synchronized(lock) { factories.keys.toList() }

    /** 注册一个已经构造好的源 */
    fun registerSource(source: ContentSource) {
        synchronized(lock) { sources[source.id] = source }
    }

    /** 按内容类型取源 */
    fun sourcesOf(type: ContentType): List<ContentSource> = synchronized(lock) {
        sources.values.filter { it.contentType == type }
    }

    /** 取单个源 */
    fun source(id: String): ContentSource? = synchronized(lock) { sources[id] }

    /** 移除源 */
    fun removeSource(id: String) {
        synchronized(lock) {
            sources.remove(id)?.close()
        }
    }

    // ────────────────────────────────────────────────
    // 插件查询与卸载
    // ────────────────────────────────────────────────

    /** 所有已安装插件清单 */
    fun installed(): List<PluginManifest> = synchronized(lock) {
        plugins.values.map { it.manifest }
    }

    /** 按类型取插件 */
    fun hostsOf(type: ContentType): List<HostPlugin> = synchronized(lock) {
        hosts.values.filter { it.manifest.contentType == type }
    }

    /**
     * 卸载插件。会先解绑它作为子插件的所有绑定，
     * 若它是宿主则连同其子插件一起卸载。
     */
    fun uninstall(pluginId: String): Boolean {
        val target = synchronized(lock) { plugins[pluginId] } ?: return false

        // 卸掉挂在它下面的子插件
        if (target is HostPlugin) {
            val addonIds = addonsOf(pluginId)
            addonIds.forEach { uninstall(it) }
            synchronized(lock) {
                bindings.remove(pluginId)
                hosts.remove(pluginId)
            }
        }

        // 移掉它自己作为子插件的绑定
        synchronized(lock) {
            bindings.values.forEach { byPoint ->
                byPoint.values.forEach { list ->
                    list.removeAll { it.pluginId == pluginId }
                }
            }
            plugins.remove(pluginId)
        }

        runCatching { target.onUninstall() }
        return true
    }

    // ────────────────────────────────────────────────

    private data class BoundExtension(
        val pluginId: String,
        val contract: String,
        val impl: Any,
        val priority: Int,
    )

    companion object {
        /** 简易版本比较：1.2.10 > 1.2.9 */
        fun compareVersion(a: String, b: String): Int {
            fun parts(s: String) = s.split('.', '-', '+')
                .mapNotNull { it.toIntOrNull() }
            val pa = parts(a)
            val pb = parts(b)
            for (i in 0 until maxOf(pa.size, pb.size)) {
                val x = pa.getOrElse(i) { 0 }
                val y = pb.getOrElse(i) { 0 }
                if (x != y) return x.compareTo(y)
            }
            return 0
        }
    }
}
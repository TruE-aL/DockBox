package com.sasa.box.kernel

import com.sasa.box.kernel.model.ContentType
import com.sasa.box.kernel.plugin.AddonPlugin
import com.sasa.box.kernel.plugin.ExtensionPointDecl
import com.sasa.box.kernel.plugin.HostPlugin
import com.sasa.box.kernel.plugin.PluginContext
import com.sasa.box.kernel.plugin.PluginManifest
import com.sasa.box.kernel.plugin.SasaPlugin
import com.sasa.box.kernel.source.ContentSource
import com.sasa.box.kernel.source.SourceFactory

/**
 * 内核总注册中心。
 *
 * 结构是一棵树：任意插件都可以声明扩展点被下层挂载，
 * 所以「子插件的子插件」与「主插件挂子插件」走同一套逻辑。
 *
 * ```
 * host.video
 *  ├─ addon.video.danmaku
 *  └─ addon.video.parse           (声明 backend 扩展点)
 *       ├─ addon.parse.xx          (挂到 backend)
 *       └─ addon.parse.yy
 * host.comic
 *  └─ addon.comic.translate       (声明 backend 扩展点)
 *       └─ addon.translate.baidu
 * ```
 */
class SasaKernel(
    private val context: PluginContext,
) {

    private val lock = Any()

    /** 已安装插件：id -> 实例 */
    private val plugins = LinkedHashMap<String, SasaPlugin>()

    /** 扩展点绑定：providerPluginId -> pointId -> 绑定的实现列表 */
    private val bindings = HashMap<String, MutableMap<String, MutableList<Bound>>>()

    /** 插件子节点：parentId -> 子插件 id 集合（保持插入顺序） */
    private val children = LinkedHashMap<String, MutableSet<String>>()

    /** 源工厂：engine -> factory */
    private val factories = LinkedHashMap<String, SourceFactory>()

    /** 已创建的源：id -> 源 */
    private val sources = LinkedHashMap<String, ContentSource>()

    /** 内核版本，供插件校验 minKernel */
    var kernelVersion: String = "1.0.0"
        private set

    /** 对外暴露的上下文，插件通过它回调内核 */
    val pluginContext: PluginContext get() = context

    // ────────────────────────────────────────────────
    // 安装
    // ────────────────────────────────────────────────

    /**
     * 安装一批插件。自动处理父子顺序与依赖顺序。
     *
     * 排序规则：
     * 1. [PluginManifest.dependsOn] 必须先装
     * 2. [PluginManifest.parentId] 必须比子插件先装
     *
     * @throws IllegalStateException 无法排序（依赖缺失 / 成环）或清单非法时
     */
    fun installAll(all: List<SasaPlugin>) {
        // 先做清单自检，避免带病插件进内核
        all.forEach { plugin ->
            val errors = plugin.manifest.validate()
            if (errors.isNotEmpty()) {
                throw IllegalStateException(
                    "插件 ${plugin.manifest.id} 清单非法：${errors.joinToString("；")}",
                )
            }
        }

        val pending = all.toMutableList()
        val done = plugins.keys.toMutableSet()
        var progressed = true

        while (pending.isNotEmpty() && progressed) {
            progressed = false
            val it = pending.iterator()
            while (it.hasNext()) {
                val plugin = it.next()
                val m = plugin.manifest

                // 依赖齐备
                if (m.dependsOn.any { it !in done }) continue
                // 父插件齐备
                if (m.parentId != null && m.parentId !in done) continue
                // 内核版本
                if (compareVersion(m.minKernel, kernelVersion) > 0) {
                    throw IllegalStateException(
                        "插件 ${m.id} 需要内核 >= ${m.minKernel}，当前 $kernelVersion",
                    )
                }

                installSingle(plugin)
                done += m.id
                it.remove()
                progressed = true
            }
        }

        if (pending.isNotEmpty()) {
            throw IllegalStateException(
                "以下插件依赖/父子关系无法满足或存在环：" +
                    pending.joinToString { it.manifest.id },
            )
        }

        bindAll()
    }

    private fun installSingle(plugin: SasaPlugin) {
        val m = plugin.manifest
        synchronized(lock) {
            if (plugins.containsKey(m.id)) return
            plugins[m.id] = plugin
            m.parentId?.let { parent ->
                children.getOrPut(parent) { LinkedHashSet() } += m.id
            }
        }
        runCatching { plugin.onInstall(context) }
            .onFailure { context.log(m.id, "onInstall 失败：${it.message}") }
    }

    /**
     * 把每个插件的「挂载关系」实际连起来。
     * 在全部插件 onInstall 之后执行，因此支持任意深度嵌套。
     */
    private fun bindAll() {
        synchronized(lock) {
            plugins.values.forEach { plugin ->
                val m = plugin.manifest
                val parentId = m.parentId ?: return@forEach
                val pointId = m.extensionPointId ?: return@forEach

                val parent = plugins[parentId]
                if (parent == null) {
                    context.log(m.id, "父插件 $parentId 不存在，跳过绑定")
                    return@forEach
                }

                val point = parent.manifest.extensionPoints.firstOrNull { it.id == pointId }
                if (point == null) {
                    context.log(m.id, "父插件 $parentId 未声明扩展点 $pointId，跳过绑定")
                    return@forEach
                }

                // 契约实现必须存在：ADDON 用 provide()，HOST 不支持被挂载
                val impl = (plugin as? AddonPlugin)?.provide()
                if (impl == null) {
                    context.log(m.id, "非 ADDON 插件不能挂到扩展点，跳过")
                    return@forEach
                }

                // 契约类型校验：优先用对象自身来判断，避免依赖类加载器一致性
                val list = bindings
                    .getOrPut(parentId) { HashMap() }
                    .getOrPut(pointId) { mutableListOf() }

                if (list.size >= point.maxBindings) {
                    context.log(m.id, "扩展点 $parentId/$pointId 已达上限 ${point.maxBindings}")
                    return@forEach
                }

                list += Bound(
                    pluginId = m.id,
                    contract = point.contract,
                    impl = impl,
                    order = list.size,
                )
                context.log(m.id, "已挂载到 $parentId/$pointId")
            }
        }
    }

    // ────────────────────────────────────────────────
    // 扩展点查询（插件纵向调用）
    // ────────────────────────────────────────────────

    /**
     * 取某个插件某扩展点上的所有实现。
     * 类型不匹配的实现会被静默跳过，不会导致宿主崩溃。
     */
    fun <T : Any> extensionsOf(providerId: String, pointId: String, cls: Class<T>): List<T> {
        val snapshot = synchronized(lock) {
            bindings[providerId]?.get(pointId)?.sortedBy { it.order }?.toList() ?: emptyList()
        }
        return snapshot.mapNotNull { b ->
            if (cls.isInstance(b.impl)) cls.cast(b.impl) else null
        }
    }

    fun <T : Any> firstExtensionOf(providerId: String, pointId: String, cls: Class<T>): T? =
        extensionsOf(providerId, pointId, cls).firstOrNull()

    /** 某插件声明的扩展点 */
    fun extensionPointsOf(pluginId: String): List<ExtensionPointDecl> =
        synchronized(lock) { plugins[pluginId]?.manifest?.extensionPoints } ?: emptyList()

    /** 所有插件的扩展点总表，便于插件市场展示 */
    fun allExtensionPoints(): Map<String, List<ExtensionPointDecl>> = synchronized(lock) {
        plugins.values.associate { it.manifest.id to it.manifest.extensionPoints }
    }

    /** 某插件直接子插件 */
    fun childrenOf(pluginId: String): List<String> = synchronized(lock) {
        children[pluginId]?.toList() ?: emptyList()
    }

    /** 整棵子树的 id（含自身），用于卸载级联 */
    fun subtreeOf(pluginId: String): List<String> {
        val result = mutableListOf<String>()
        fun walk(id: String) {
            result += id
            synchronized(lock) { children[id]?.toList() ?: emptyList() }.forEach { walk(it) }
        }
        walk(pluginId)
        return result
    }

    // ────────────────────────────────────────────────
    // 源管理
    // ────────────────────────────────────────────────

    fun registerSourceFactory(factory: SourceFactory) {
        synchronized(lock) { factories[factory.engine] = factory }
    }

    fun sourceFactory(engine: String): SourceFactory? = synchronized(lock) { factories[engine] }

    fun engines(): List<String> = synchronized(lock) { factories.keys.toList() }

    fun registerSource(source: ContentSource) {
        synchronized(lock) { sources[source.id] = source }
    }

    fun sourcesOf(type: ContentType): List<ContentSource> = synchronized(lock) {
        sources.values.filter { it.contentType == type }
    }

    fun source(id: String): ContentSource? = synchronized(lock) { sources[id] }

    fun removeSource(id: String) {
        val old = synchronized(lock) { sources.remove(id) }
        runCatching { old?.close() }
    }

    // ────────────────────────────────────────────────
    // 查询与卸载
    // ────────────────────────────────────────────────

    fun installed(): List<PluginManifest> =
        synchronized(lock) { plugins.values.map { it.manifest } }

    fun manifest(pluginId: String): PluginManifest? =
        synchronized(lock) { plugins[pluginId]?.manifest }

    fun plugin(pluginId: String): SasaPlugin? = synchronized(lock) { plugins[pluginId] }

    /** 按内容类型取主插件 */
    fun hostsOf(type: ContentType): List<HostPlugin> = synchronized(lock) {
        plugins.values.filterIsInstance<HostPlugin>()
            .filter { it.manifest.contentType == type }
    }

    /** 顶层插件（无父插件） */
    fun roots(): List<PluginManifest> = synchronized(lock) {
        plugins.values.map { it.manifest }.filter { it.isRoot }
    }

    /**
     * 卸载插件。会级联卸掉整棵子树（子插件、孙插件…）。
     */
    fun uninstall(pluginId: String): Boolean {
        val target = synchronized(lock) { plugins[pluginId] } ?: return false

        // 先反序卸载子树（叶子先走）
        val subtree = subtreeOf(pluginId).drop(1).reversed()
        subtree.forEach { id ->
            val p = synchronized(lock) { plugins[id] }
            uninstallOne(id, p)
        }
        uninstallOne(pluginId, target)
        return true
    }

    private fun uninstallOne(pluginId: String, plugin: SasaPlugin?) {
        synchronized(lock) {
            // 清掉它作为提供方的绑定
            bindings.remove(pluginId)
            // 清掉它作为挂载方的绑定
            bindings.values.forEach { byPoint ->
                byPoint.values.forEach { list -> list.removeAll { it.pluginId == pluginId } }
            }
            // 清掉树上的边
            children.remove(pluginId)
            children.values.forEach { it.remove(pluginId) }
            plugins.remove(pluginId)
        }
        runCatching { plugin?.onUninstall() }
            .onFailure { context.log(pluginId, "onUninstall 失败：${it.message}") }
    }

    /** 启用/停用走通用逻辑，供 UI 调用 */
    fun setEnabled(pluginId: String, enabled: Boolean) {
        val p = synchronized(lock) { plugins[pluginId] } ?: return
        runCatching { if (enabled) p.onEnable() else p.onDisable() }
            .onFailure { context.log(pluginId, "切换启用状态失败：${it.message}") }
    }

    // ────────────────────────────────────────────────

    private data class Bound(
        val pluginId: String,
        val contract: String,
        val impl: Any,
        val order: Int,
    )

    companion object {
        /** 简易版本比较：1.2.10 > 1.2.9 */
        fun compareVersion(a: String, b: String): Int {
            fun parts(s: String) = s.split('.', '-', '+').mapNotNull { it.toIntOrNull() }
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
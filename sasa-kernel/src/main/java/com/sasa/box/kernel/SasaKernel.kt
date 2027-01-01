package com.sasa.box.kernel

import com.sasa.box.kernel.model.ContentType
import com.sasa.box.kernel.plugin.AddonPlugin
import com.sasa.box.kernel.plugin.ExtensionPointDecl
import com.sasa.box.kernel.plugin.HostContentViewProvider
import com.sasa.box.kernel.plugin.HostPlugin
import com.sasa.box.kernel.plugin.PluginContext
import com.sasa.box.kernel.plugin.PluginKind
import com.sasa.box.kernel.plugin.PluginManifest
import com.sasa.box.kernel.plugin.SasaPlugin
import com.sasa.box.kernel.runtime.RuntimeService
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
 *
 * 安装分两阶段：先对整批候选做拓扑与契约预检，再逐个提交。
 * 单个插件提交失败会回滚自己的树边和绑定，不会留下半安装状态。
 */
class SasaKernel(
    private val context: PluginContext,
    /** 宿主 classloader，用于解析扩展点契约类。 */
    private val hostClassLoader: ClassLoader = SasaKernel::class.java.classLoader,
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

    /** 内置运行时服务：id -> service（编译期内置，不参与插件装卸） */
    private val runtimeServices = LinkedHashMap<String, RuntimeService>()

    /** 已创建的源：id -> 源 */
    private val sources = LinkedHashMap<String, ContentSource>()

    /** 源归属：sourceId -> 所属插件 id，卸载插件时按此清理 */
    private val sourceOwners = HashMap<String, String>()

    /** 插件注册的源工厂：pluginId -> factories，卸载插件时按此注销 */
    private val pluginFactories = HashMap<String, List<SourceFactory>>()

    /** 内核版本，供插件校验 minKernel */
    var kernelVersion: String = "1.0.0"
        private set

    /** 对外暴露的上下文，插件通过它回调内核 */
    val pluginContext: PluginContext get() = context

    data class InstallFailure(
        val pluginId: String,
        val reason: String,
    )

    data class InstallReport(
        val installed: List<String>,
        val failures: List<InstallFailure>,
    ) {
        val isSuccess: Boolean get() = failures.isEmpty()
    }

    // ────────────────────────────────────────────────
    // 安装
    // ────────────────────────────────────────────────

    /**
     * 安装一批插件。先完整预检，再按依赖和父子顺序提交。
     *
     * 缺失父插件、非法契约、超过 maxBindings、清单错误或重复 id 只会拒绝
     * 对应插件；其他自洽插件仍会安装。返回值明确列出成功与失败项。
     */
    fun installAll(all: List<SasaPlugin>): InstallReport = synchronized(lock) {
        val failures = mutableListOf<InstallFailure>()

        if (all.isEmpty()) return@synchronized InstallReport(emptyList(), emptyList())

        // 1. 批次内重复 id 全部拒绝，不能静默挑一个安装。
        val counts = all.groupingBy { it.manifest.id }.eachCount()
        val duplicates = counts.filterValues { it > 1 }.keys
        duplicates.forEach { id ->
            failures += InstallFailure(id, "安装批次中存在重复插件 id")
        }

        val candidates = all
            .filter { it.manifest.id !in duplicates }
            .distinctBy { it.manifest.id }

        val knownIds = (plugins.keys + candidates.map { it.manifest.id }).toMutableSet()
        val failedIds = duplicates.toMutableSet()
        val remaining = ArrayDeque<SasaPlugin>()
        val accepted = mutableListOf<SasaPlugin>()
        val available = plugins.keys.toMutableSet()

        // 2. 单插件清单自检；已安装 id 明确报错，不再静默忽略。
        candidates.forEach { plugin ->
            val m = plugin.manifest
            val errors = m.validate()
            when {
                errors.isNotEmpty() -> {
                    failures += InstallFailure(m.id, errors.joinToString("；"))
                    failedIds += m.id
                }
                plugins.containsKey(m.id) -> {
                    failures += InstallFailure(m.id, "插件已安装；更新前必须先卸载旧版本")
                    failedIds += m.id
                }
                else -> remaining += plugin
            }
        }

        // 3. 迭代选出依赖和父插件均已就绪的插件。无法满足的依赖会明确失败。
        var progressed = true
        while (remaining.isNotEmpty() && progressed) {
            progressed = false
            val iterator = remaining.iterator()
            while (iterator.hasNext()) {
                val plugin = iterator.next()
                val m = plugin.manifest

                val allDeps = listOfNotNull(m.parentId) + m.dependsOn
                val missing = allDeps.filter { it !in available }
                val failedDependency = missing.firstOrNull { it in failedIds }
                val unknownDependency = missing.firstOrNull { it !in knownIds }

                if (failedDependency != null || unknownDependency != null) {
                    val failed = allDeps.filter { it in failedIds }
                    val unknown = allDeps.filter { it !in knownIds }
                    val details = buildList {
                        if (unknown.isNotEmpty()) add("缺少依赖：${unknown.joinToString()}")
                        if (failed.isNotEmpty()) add("依赖安装失败：${failed.joinToString()}")
                    }.joinToString("；")
                    failures += InstallFailure(m.id, details)
                    failedIds += m.id
                    iterator.remove()
                    progressed = true
                    continue
                }

                if (missing.isNotEmpty()) continue

                if (compareVersion(m.minKernel, kernelVersion) > 0) {
                    failures += InstallFailure(
                        m.id,
                        "插件需要内核 >= ${m.minKernel}，当前 $kernelVersion",
                    )
                    failedIds += m.id
                    iterator.remove()
                    progressed = true
                    continue
                }

                val relationErrors = validateBinding(plugin, planned = accepted)
                if (relationErrors.isNotEmpty()) {
                    failures += InstallFailure(m.id, relationErrors.joinToString("；"))
                    failedIds += m.id
                    iterator.remove()
                    progressed = true
                    continue
                }

                accepted += plugin
                available += m.id
                iterator.remove()
                progressed = true
            }
        }

        remaining.forEach { plugin ->
            val reason = if (plugin.manifest.dependsOn.isNotEmpty()) {
                "依赖关系存在环或无法满足：${plugin.manifest.dependsOn.joinToString()}"
            } else {
                "父子关系存在环或无法满足"
            }
            failures += InstallFailure(plugin.manifest.id, reason)
        }

        // 4. 逐个提交。若运行期失败，只回滚当前插件，并隔离它的下游插件。
        val installed = mutableListOf<String>()
        val commitFailed = mutableSetOf<String>()
        accepted.forEach { plugin ->
            val m = plugin.manifest
            val failedDependency = (m.dependsOn + listOfNotNull(m.parentId))
                .firstOrNull { it in commitFailed }
            if (failedDependency != null) {
                failures += InstallFailure(m.id, "依赖 $failedDependency 提交失败")
                commitFailed += m.id
                return@forEach
            }

            val result = runCatching { commit(plugin) }
            if (result.isSuccess) {
                installed += m.id
            } else {
                val reason = result.exceptionOrNull()?.message ?: "未知错误"
                failures += InstallFailure(m.id, reason)
                commitFailed += m.id
            }
        }

        InstallReport(installed = installed, failures = failures)
    }

    /** 预检父子关系、扩展点和绑定上限。 */
    private fun validateBinding(
        plugin: SasaPlugin,
        planned: List<SasaPlugin>,
    ): List<String> {
        val m = plugin.manifest
        val errors = mutableListOf<String>()

        when (m.kind) {
            PluginKind.HOST -> if (plugin !is HostPlugin) {
                errors += "清单声明 HOST，但入口类未实现 HostPlugin"
            }
            PluginKind.ADDON -> if (plugin !is AddonPlugin) {
                errors += "清单声明 ADDON，但入口类未实现 AddonPlugin"
            }
        }

        val parentId = m.parentId ?: return errors
        val pointId = m.extensionPointId ?: return errors + "子插件缺少 extensionPointId"
        val parentManifest = plugins[parentId]?.manifest
            ?: planned.firstOrNull { it.manifest.id == parentId }?.manifest
        if (parentManifest == null) return errors + "父插件 $parentId 不存在"

        val point = parentManifest.extensionPoints.firstOrNull { it.id == pointId }
            ?: return errors + "父插件 $parentId 未声明扩展点 $pointId"

        val contractClass = loadContract(point)
        if (contractClass == null) {
            errors += "扩展点 $parentId/$pointId 的契约类无法从宿主 classloader 解析：" +
                point.contract
        } else if (!contractClass.isInterface) {
            errors += "扩展点 $parentId/$pointId 的契约不是接口：${point.contract}"
        }

        val alreadyBound = bindings[parentId]?.get(pointId)?.size ?: 0
        val plannedForPoint = planned.count {
            it.manifest.parentId == parentId && it.manifest.extensionPointId == pointId
        }
        if (alreadyBound + plannedForPoint + 1 > point.maxBindings) {
            errors += "扩展点 $parentId/$pointId 已达上限 ${point.maxBindings}"
        }

        return errors
    }

    private fun commit(plugin: SasaPlugin) {
        val m = plugin.manifest
        var installStarted = false
        try {
            // 先登记树边和绑定，插件在 onInstall 中即可查询自身关系。
            synchronized(lock) {
                plugins[m.id] = plugin
                m.parentId?.let { parent ->
                    children.getOrPut(parent) { LinkedHashSet() } += m.id
                }
            }
            bindOne(plugin)
            installStarted = true
            plugin.onInstall(context)
            (plugin as? HostPlugin)?.sourceFactories?.takeIf { it.isNotEmpty() }?.let { list ->
                synchronized(lock) { pluginFactories[m.id] = list.toList() }
            }
            runCatching { plugin.onEnable() }
                .onFailure { context.log(m.id, "onEnable 失败：${it.message}") }
        } catch (e: Throwable) {
            synchronized(lock) {
                plugins.remove(m.id)
                m.parentId?.let { parent ->
                    children[parent]?.remove(m.id)
                    if (children[parent].isNullOrEmpty()) children.remove(parent)
                }
                bindings.values.forEach { byPoint ->
                    byPoint.values.forEach { list -> list.removeAll { it.pluginId == m.id } }
                }
            }
            cleanupResources(m.id, plugin)
            // onInstall 已经开始就给它一次清理机会，即使 onInstall 自身抛异常。
            if (installStarted) runCatching { plugin.onUninstall() }
            throw IllegalStateException("安装失败：${e.message ?: e.javaClass.simpleName}", e)
        }
    }

    /** 把单个 ADDON 挂到父插件扩展点，并校验 provide() 的真实类型。 */
    private fun bindOne(plugin: SasaPlugin) {
        val m = plugin.manifest
        val parentId = m.parentId ?: return
        val pointId = m.extensionPointId ?: return

        val parent = plugins[parentId]
            ?: throw IllegalStateException("父插件 $parentId 不存在")
        val point = parent.manifest.extensionPoints.firstOrNull { it.id == pointId }
            ?: throw IllegalStateException("父插件 $parentId 未声明扩展点 $pointId")

        val contractClass = loadContract(point)
            ?: throw IllegalStateException("契约类无法解析：${point.contract}")

        val addon = plugin as? AddonPlugin
            ?: throw IllegalStateException("非 ADDON 插件不能挂到扩展点")
        val impl = addon.provide()
        if (!contractClass.isInstance(impl)) {
            throw IllegalStateException(
                "provide() 返回 ${impl.javaClass.name}，未实现契约 ${point.contract}",
            )
        }

        synchronized(lock) {
            val list = bindings
                .getOrPut(parentId) { HashMap() }
                .getOrPut(pointId) { mutableListOf() }
            if (list.size >= point.maxBindings) {
                throw IllegalStateException(
                    "扩展点 $parentId/$pointId 已达上限 ${point.maxBindings}",
                )
            }
            list += Bound(
                pluginId = m.id,
                contract = point.contract,
                impl = impl,
                order = list.size,
            )
        }
        context.log(m.id, "已挂载到 $parentId/$pointId")
    }

    private fun loadContract(point: ExtensionPointDecl): Class<*>? =
        runCatching { hostClassLoader.loadClass(point.contract) }.getOrNull()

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

    /**
     * 某插件的父插件清单。根插件或父插件尚未安装时返回 null。
     * 只返回不可变清单，不暴露父插件实例，避免跨 classloader 强转。
     */
    fun parentManifestOf(pluginId: String): PluginManifest? = synchronized(lock) {
        plugins[pluginId]?.manifest?.parentId?.let { parentId ->
            plugins[parentId]?.manifest
        }
    }

    /** 某插件清单；插件只拿到不可变数据，拿不到其他插件实例。 */
    fun manifestOf(pluginId: String): PluginManifest? =
        synchronized(lock) { plugins[pluginId]?.manifest }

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
    // 内置运行时服务
    // ────────────────────────────────────────────────

    /** 注册宿主编译期内置的运行时服务。同名 id 覆盖为新实例。 */
    fun registerRuntime(service: RuntimeService) {
        synchronized(lock) { runtimeServices[service.id] = service }
    }

    fun runtime(id: String): RuntimeService? = synchronized(lock) { runtimeServices[id] }

    fun runtimes(): List<RuntimeService> = synchronized(lock) { runtimeServices.values.toList() }

    // ────────────────────────────────────────────────
    // 源管理
    // ────────────────────────────────────────────────

    fun registerSourceFactory(factory: SourceFactory) {
        synchronized(lock) { factories[factory.engine] = factory }
    }

    fun sourceFactory(engine: String): SourceFactory? = synchronized(lock) { factories[engine] }

    fun engines(): List<String> = synchronized(lock) { factories.keys.toList() }

    /**
     * 注册一个内容源。
     * @param ownerPluginId 提供该源的 HOST 插件 id；卸载该插件时会自动移除此源并 close()
     */
    fun registerSource(source: ContentSource, ownerPluginId: String? = null) {
        synchronized(lock) {
            sources[source.id] = source
            if (ownerPluginId != null) {
                sourceOwners[source.id] = ownerPluginId
            } else {
                sourceOwners.remove(source.id)
            }
        }
    }

    fun sourcesOf(type: ContentType): List<ContentSource> = synchronized(lock) {
        sources.values.filter { it.contentType == type }
    }

    fun source(id: String): ContentSource? = synchronized(lock) { sources[id] }

    fun removeSource(id: String) {
        val old = synchronized(lock) {
            sourceOwners.remove(id)
            sources.remove(id)
        }
        runCatching { old?.close() }
    }

    /**
     * 查某个源所属 HOST 是否提供自定义内容消费界面。
     * 卸载 HOST 后 sourceOwners 已被清理，这里自然返回 null。
     */
    fun contentViewProviderFor(sourceId: String): HostContentViewProvider? = synchronized(lock) {
        sourceOwners[sourceId]?.let { ownerId -> plugins[ownerId] as? HostContentViewProvider }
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
        cleanupResources(pluginId, plugin)
        runCatching { plugin?.onUninstall() }
            .onFailure { context.log(pluginId, "onUninstall 失败：${it.message}") }
    }

    /**
     * 释放插件拥有的资源：
     * - 注销该 HOST 注册的 SourceFactory
     * - 移除并 close() 归属该插件的所有 ContentSource
     * 卸载与安装失败回滚共用，保证不会留下“卸载了但源还在”的状态。
     */
    private fun cleanupResources(pluginId: String, plugin: SasaPlugin?) {
        val factoriesToRemove = mutableSetOf<SourceFactory>()
        synchronized(lock) {
            pluginFactories.remove(pluginId)?.let { factoriesToRemove += it }
        }
        if (plugin is HostPlugin) {
            factoriesToRemove += plugin.sourceFactories
        }
        val sourcesToClose = mutableListOf<ContentSource>()
        synchronized(lock) {
            if (factoriesToRemove.isNotEmpty()) {
                val engines = factories.filterValues { factory ->
                    factoriesToRemove.any { it === factory }
                }.keys.toList()
                engines.forEach { factories.remove(it) }
            }
            val owned = sourceOwners.filterValues { it == pluginId }.keys.toList()
            owned.forEach { id ->
                sourceOwners.remove(id)
                sources.remove(id)?.let { sourcesToClose += it }
            }
        }
        sourcesToClose.forEach { runCatching { it.close() } }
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

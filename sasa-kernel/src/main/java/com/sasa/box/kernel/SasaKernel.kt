package com.sasa.box.kernel

import com.sasa.box.kernel.model.ContentType
import com.sasa.box.kernel.plugin.AddonPlugin
import com.sasa.box.kernel.plugin.ExtensionPointDecl
import com.sasa.box.kernel.plugin.HostContentViewProvider
import com.sasa.box.kernel.plugin.HostPlugin
import com.sasa.box.kernel.plugin.PluginContext
import com.sasa.box.kernel.plugin.PluginKind
import com.sasa.box.kernel.plugin.PermissionScopedPluginContext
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
 * 安装分两阶段：先对整批候选做拓扑与契约预检（在锁内完成），再逐个提交。
 * 第三方生命周期回调（provide / onInstall / onEnable / onUninstall）一律在锁外执行，
 * 期间查询内核不会长时间阻塞；状态通过 INSTALLING / INSTALLED / UNINSTALLING 管理，
 * 同一插件同一时间只允许一个安装/卸载操作。单个插件提交失败只回滚自己。
 */
class SasaKernel(
    private val context: PluginContext,
    /** 宿主 classloader，用于解析扩展点契约类。 */
    private val hostClassLoader: ClassLoader = SasaKernel::class.java.classLoader,
) {

    private enum class PluginState { INSTALLING, INSTALLED, UNINSTALLING }

    private val lock = Any()

    /** 已安装插件：id -> 实例（包含正在安装/卸载中的条目，对外查询按状态过滤） */
    private val plugins = LinkedHashMap<String, SasaPlugin>()

    /** 生命周期状态：id -> 状态；不存在表示未安装或已卸载完成 */
    private val states = HashMap<String, PluginState>()

    /** 用户停用的插件 id：仍保留实例与数据，但源/扩展点/HOST 入口对外不可见 */
    private val disabledPlugins = HashSet<String>()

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
     * 预检、拓扑排序和 id 预留在锁内完成；onInstall 等第三方代码在锁外执行。
     * 缺失父插件、非法契约、超过 maxBindings、清单错误或重复 id 只会拒绝
     * 对应插件；其他自洽插件仍会安装。返回值明确列出成功与失败项。
     */
    fun installAll(all: List<SasaPlugin>): InstallReport {
        if (all.isEmpty()) return InstallReport(emptyList(), emptyList())

        // 1. 预检 + 拓扑排序 + 预留 id（全部在锁内，不执行第三方回调）
        val failures = mutableListOf<InstallFailure>()
        val accepted = mutableListOf<SasaPlugin>()
        synchronized(lock) {
            // 批次内重复 id 全部拒绝，不能静默挑一个安装。
            val counts = all.groupingBy { it.manifest.id }.eachCount()
            val duplicates = counts.filterValues { it > 1 }.keys
            duplicates.forEach { id ->
                failures += InstallFailure(id, "安装批次中存在重复插件 id")
            }

            val candidates = all
                .filter { it.manifest.id !in duplicates }
                .distinctBy { it.manifest.id }

            val knownIds = (
                plugins.filterValues { p -> states[p.manifest.id] == PluginState.INSTALLED }.keys +
                    candidates.map { it.manifest.id }
                ).toMutableSet()
            val failedIds = duplicates.toMutableSet()
            val remaining = ArrayDeque<SasaPlugin>()
            val available = plugins
                .filterValues { p -> states[p.manifest.id] == PluginState.INSTALLED }
                .keys
                .toMutableSet()

            // 2. 单插件清单自检；已安装/正在装卸的 id 明确报错。
            candidates.forEach { plugin ->
                val m = plugin.manifest
                val errors = m.validate()
                val state = states[m.id]
                when {
                    errors.isNotEmpty() -> {
                        failures += InstallFailure(m.id, errors.joinToString("；"))
                        failedIds += m.id
                    }
                    state == PluginState.INSTALLING || state == PluginState.UNINSTALLING -> {
                        failures += InstallFailure(m.id, "插件正在安装或卸载中：${m.id}")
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

                    val relationErrors = validateBindingLocked(plugin, planned = accepted)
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

            // 4. 预留整批 accepted 的 id，防止其它线程并发装卸同一插件。
            accepted.forEach { plugin ->
                states[plugin.manifest.id] = PluginState.INSTALLING
            }
        }

        // 5. 锁外逐个提交。若运行期失败，只回滚当前插件，并隔离它的下游插件。
        val installed = mutableListOf<String>()
        val commitFailed = mutableSetOf<String>()
        accepted.forEach { plugin ->
            val m = plugin.manifest
            val failedDependency = (m.dependsOn + listOfNotNull(m.parentId))
                .firstOrNull { it in commitFailed }
            if (failedDependency != null) {
                failures += InstallFailure(m.id, "依赖 $failedDependency 提交失败")
                commitFailed += m.id
                synchronized(lock) {
                    if (states[m.id] == PluginState.INSTALLING) states.remove(m.id)
                }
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

        return InstallReport(installed = installed, failures = failures)
    }

    /** 预检父子关系、扩展点和绑定上限。调用方必须持有 [lock]。 */
    private fun validateBindingLocked(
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

    /**
     * 提交单个插件：provide / onInstall / onEnable 全部在锁外执行；
     * 成功后在锁内一次性发布树边、绑定与插件身份，失败则回滚并清理资源。
     */
    private fun commit(plugin: SasaPlugin) {
        val m = plugin.manifest
        var installStarted = false
        var prepared: PreparedBinding? = null
        try {
            // 1. 准备绑定（调用第三方 provide()），不在锁内
            prepared = prepareBinding(plugin)

            // 2. 安装回调，不在锁内；按清单 permissions 包装上下文做声明式软隔离
            installStarted = true
            plugin.onInstall(PermissionScopedPluginContext(context, m))

            // 3. 原子发布：树边、绑定与插件身份一起写入
            val binding = prepared
            synchronized(lock) {
                if (states[m.id] != PluginState.INSTALLING) {
                    error("插件 ${m.id} 的安装状态已变化")
                }
                if (binding != null) {
                    val parent = plugins[binding.parentId]
                        ?: error("父插件 ${binding.parentId} 不存在")
                    if (states[binding.parentId] != PluginState.INSTALLED) {
                        error("父插件 ${binding.parentId} 当前不可用")
                    }
                    val point = parent.manifest.extensionPoints
                        .firstOrNull { it.id == binding.pointId }
                        ?: error("父插件 ${binding.parentId} 未声明扩展点 ${binding.pointId}")
                    val list = bindings
                        .getOrPut(binding.parentId) { HashMap() }
                        .getOrPut(binding.pointId) { mutableListOf() }
                    if (list.size >= point.maxBindings) {
                        error("扩展点 ${binding.parentId}/${binding.pointId} 已达上限 ${point.maxBindings}")
                    }
                    list += Bound(
                        pluginId = m.id,
                        contract = binding.contract,
                        impl = binding.impl,
                        order = list.size,
                    )
                    children.getOrPut(binding.parentId) { LinkedHashSet() } += m.id
                }
                plugins[m.id] = plugin
                (plugin as? HostPlugin)?.sourceFactories
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { pluginFactories[m.id] = it.toList() }
                states[m.id] = PluginState.INSTALLED
                // 新安装/升级后的实例默认启用；启动时由宿主按持久化记录再停用
                disabledPlugins.remove(m.id)
            }
            if (binding != null) {
                context.log(m.id, "已挂载到 ${binding.parentId}/${binding.pointId}")
            }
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
                pluginFactories.remove(m.id)
                if (states[m.id] == PluginState.INSTALLING) states.remove(m.id)
            }
            cleanupResources(m.id, plugin)
            // onInstall 已经开始就给它一次清理机会，即使 onInstall 自身抛异常。
            if (installStarted) runCatching { plugin.onUninstall() }
            throw IllegalStateException("安装失败：${e.message ?: e.javaClass.simpleName}", e)
        }

        // 4. onEnable 在发布后的锁外调用；失败只记日志，不回滚已提交状态。
        runCatching { plugin.onEnable() }
            .onFailure { context.log(m.id, "onEnable 失败：${it.message}") }
    }

    /** 为 ADDON 准备绑定：在锁外调用 provide() 并校验契约实现。 */
    private fun prepareBinding(plugin: SasaPlugin): PreparedBinding? {
        val m = plugin.manifest
        val parentId = m.parentId ?: return null
        val pointId = m.extensionPointId
            ?: throw IllegalStateException("子插件缺少 extensionPointId")

        val (parentManifest, point) = synchronized(lock) {
            if (states[parentId] != PluginState.INSTALLED) {
                throw IllegalStateException("父插件 $parentId 不存在")
            }
            val parent = plugins[parentId]
                ?: throw IllegalStateException("父插件 $parentId 不存在")
            val decl = parent.manifest.extensionPoints.firstOrNull { it.id == pointId }
                ?: throw IllegalStateException("父插件 $parentId 未声明扩展点 $pointId")
            parent.manifest to decl
        }
        if (parentManifest.id.isBlank()) error("父插件 $parentId 清单无效")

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
        return PreparedBinding(
            parentId = parentId,
            pointId = pointId,
            contract = point.contract,
            impl = impl,
        )
    }

    private data class PreparedBinding(
        val parentId: String,
        val pointId: String,
        val contract: String,
        val impl: Any,
    )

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
            if (states[providerId] != PluginState.INSTALLED || providerId in disabledPlugins) {
                return emptyList<T>()
            }
            bindings[providerId]?.get(pointId)
                // 停用子插件的绑定暂停；父插件停用时整体已在上方拦截
                ?.filter { b ->
                    states[b.pluginId] == PluginState.INSTALLED && b.pluginId !in disabledPlugins
                }
                ?.sortedBy { it.order }
                ?.toList()
                ?: emptyList()
        }
        return snapshot.mapNotNull { b ->
            if (cls.isInstance(b.impl)) cls.cast(b.impl) else null
        }
    }

    fun <T : Any> firstExtensionOf(providerId: String, pointId: String, cls: Class<T>): T? =
        extensionsOf(providerId, pointId, cls).firstOrNull()

    /** 某插件声明的扩展点 */
    fun extensionPointsOf(pluginId: String): List<ExtensionPointDecl> =
        synchronized(lock) {
            if (states[pluginId] != PluginState.INSTALLED || pluginId in disabledPlugins) {
                emptyList()
            } else {
                plugins[pluginId]?.manifest?.extensionPoints ?: emptyList()
            }
        }

    /** 所有插件的扩展点总表，便于插件市场展示 */
    fun allExtensionPoints(): Map<String, List<ExtensionPointDecl>> = synchronized(lock) {
        plugins.values
            .filter {
                val id = it.manifest.id
                states[id] == PluginState.INSTALLED && id !in disabledPlugins
            }
            .associate { it.manifest.id to it.manifest.extensionPoints }
    }

    /** 某插件直接子插件（停用的子插件不计入） */
    fun childrenOf(pluginId: String): List<String> = synchronized(lock) {
        if (states[pluginId] != PluginState.INSTALLED || pluginId in disabledPlugins) {
            emptyList()
        } else {
            children[pluginId]?.filter { id ->
                states[id] == PluginState.INSTALLED && id !in disabledPlugins
            } ?: emptyList()
        }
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

    fun sourceFactory(engine: String): SourceFactory? =
        synchronized(lock) { factories[engine] }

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
        sources.values.filter { source ->
            source.contentType == type && isSourceVisibleLocked(source.id)
        }
    }

    fun source(id: String): ContentSource? = synchronized(lock) {
        if (!isSourceVisibleLocked(id)) null else sources[id]
    }

    private fun isSourceVisibleLocked(sourceId: String): Boolean {
        val owner = sourceOwners[sourceId] ?: return true
        return states[owner] == PluginState.INSTALLED && owner !in disabledPlugins
    }

    fun removeSource(id: String) {
        val old = synchronized(lock) {
            sourceOwners.remove(id)
            sources.remove(id)
        }
        runCatching { old?.close() }
    }

    /** 按源归属查找 HOST 提供的内容 View Provider（停用插件不返回）。 */
    fun contentViewProviderFor(sourceId: String): HostContentViewProvider? = synchronized(lock) {
        sourceOwners[sourceId]?.let { ownerId ->
            if (states[ownerId] == PluginState.INSTALLED && ownerId !in disabledPlugins) {
                plugins[ownerId] as? HostContentViewProvider
            } else {
                null
            }
        }
    }

    // ────────────────────────────────────────────────
    // 查询与卸载
    // ────────────────────────────────────────────────

    fun installed(): List<PluginManifest> = synchronized(lock) {
        plugins.values
            .filter { states[it.manifest.id] == PluginState.INSTALLED }
            .map { it.manifest }
    }

    fun manifest(pluginId: String): PluginManifest? =
        synchronized(lock) { plugins[pluginId]?.manifest }

    fun plugin(pluginId: String): SasaPlugin? = synchronized(lock) {
        if (states[pluginId] != PluginState.INSTALLED) null else plugins[pluginId]
    }

    /** 按内容类型取主插件（停用的 HOST 不可见） */
    fun hostsOf(type: ContentType): List<HostPlugin> = synchronized(lock) {
        plugins.values
            .filter {
                val id = it.manifest.id
                states[id] == PluginState.INSTALLED && id !in disabledPlugins
            }
            .filterIsInstance<HostPlugin>()
            .filter { it.manifest.contentType == type }
    }

    /** 顶层插件（无父插件，停用的不返回） */
    fun roots(): List<PluginManifest> = synchronized(lock) {
        plugins.values
            .filter {
                val id = it.manifest.id
                states[id] == PluginState.INSTALLED && id !in disabledPlugins
            }
            .map { it.manifest }
            .filter { it.isRoot }
    }

    /**
     * 卸载插件。会级联卸掉整棵子树（子插件、孙插件…）。
     * 正在安装/卸载中的插件会被拒绝，避免与生命周期回调并发。
     */
    fun uninstall(pluginId: String): Boolean {
        val ids: List<String>
        synchronized(lock) {
            val state = states[pluginId]
            if (state == PluginState.INSTALLING || state == PluginState.UNINSTALLING) {
                return false
            }
            if (!plugins.containsKey(pluginId)) return false
            // 先反序卸载子树（叶子先走），并一次性预留整棵子树
            ids = subtreeOf(pluginId).drop(1).reversed() + pluginId
            ids.forEach { id -> states[id] = PluginState.UNINSTALLING }
        }
        ids.forEach { id -> uninstallOne(id) }
        return true
    }

    private fun uninstallOne(pluginId: String) {
        val instance = synchronized(lock) {
            // 清掉它作为提供方的绑定
            bindings.remove(pluginId)
            // 清掉它作为挂载方的绑定
            bindings.values.forEach { byPoint ->
                byPoint.values.forEach { list -> list.removeAll { it.pluginId == pluginId } }
            }
            // 清掉树上的边
            children.remove(pluginId)
            children.values.forEach { it.remove(pluginId) }
            pluginFactories.remove(pluginId)
            disabledPlugins.remove(pluginId)
            plugins.remove(pluginId)
        }
        cleanupResources(pluginId, instance)
        runCatching { instance?.onUninstall() }
            .onFailure { context.log(pluginId, "onUninstall 失败：${it.message}") }
        synchronized(lock) {
            if (states[pluginId] == PluginState.UNINSTALLING) states.remove(pluginId)
        }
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

    /**
     * 启用/停用插件。停用后该插件与其子插件的绑定暂停，归属它的内容源对外不可见，
     * 但实例、数据与安装目录保留；再次启用立即恢复。回调在锁外执行。
     */
    fun setEnabled(pluginId: String, enabled: Boolean): Boolean {
        val p = synchronized(lock) {
            if (states[pluginId] != PluginState.INSTALLED) return false
            if (enabled) disabledPlugins.remove(pluginId) else disabledPlugins.add(pluginId)
            plugins[pluginId]
        } ?: return false
        runCatching { if (enabled) p.onEnable() else p.onDisable() }
            .onFailure { context.log(pluginId, "切换启用状态失败：${it.message}") }
        return true
    }

    /** 插件是否处于已安装且启用状态。 */
    fun isEnabled(pluginId: String): Boolean = synchronized(lock) {
        states[pluginId] == PluginState.INSTALLED && pluginId !in disabledPlugins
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

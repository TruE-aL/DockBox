package com.sasa.box.market

import com.sasa.box.kernel.SasaKernel

/** 市场条目的兼容性过滤、更新判断与依赖闭包解析（纯 JVM）。 */
object MarketCatalog {

    /** 返回 null 表示兼容，否则返回中文原因。 */
    fun incompatibilityReason(
        plugin: MarketPlugin,
        kernelVersion: String,
        deviceAbis: List<String>,
    ): String? {
        if (SasaKernel.compareVersion(plugin.minKernel, kernelVersion) > 0) {
            return "需要内核 >= ${plugin.minKernel}（当前 $kernelVersion）"
        }
        if (plugin.abis.isNotEmpty()) {
            val supported = deviceAbis.map { it.lowercase() }.toSet()
            val ok = plugin.abis.any { it.lowercase() in supported }
            if (!ok) {
                return "不支持当前设备 ABI（需要 ${plugin.abis.joinToString("/")}，设备 ${deviceAbis.joinToString("/")}）"
            }
        }
        return null
    }

    fun entries(
        plugins: List<MarketPlugin>,
        kernelVersion: String,
        deviceAbis: List<String>,
        installedVersions: Map<String, String>,
    ): List<MarketEntry> = plugins.map { plugin ->
        val installedVersion = installedVersions[plugin.id]
        MarketEntry(
            plugin = plugin,
            incompatibleReason = incompatibilityReason(plugin, kernelVersion, deviceAbis),
            installedVersion = installedVersion,
            hasUpdate = installedVersion != null &&
                SasaKernel.compareVersion(plugin.version, installedVersion) > 0,
        )
    }

    fun updates(
        plugins: List<MarketPlugin>,
        installedVersions: Map<String, String>,
    ): List<MarketEntry> = entries(
        plugins = plugins,
        kernelVersion = "9999.0.0",
        deviceAbis = emptyList(),
        installedVersions = installedVersions,
    ).filter { it.hasUpdate }

    /**
     * 解析选中插件的安装/更新闭包：递归收集 parentId 与 dependsOn，
     * 跳过已安装且版本不低于索引版本的插件，按「依赖先于被依赖」排序。
     * 缺失依赖、环、不兼容都会写入 errors，不会返回半成品计划。
     */
    fun resolve(
        selectedId: String,
        plugins: List<MarketPlugin>,
        installedVersions: Map<String, String>,
        kernelVersion: String,
        deviceAbis: List<String>,
    ): MarketResolution {
        val byId = plugins.associateBy { it.id }
        val selected = byId[selectedId]
        if (selected == null && !installedVersions.containsKey(selectedId)) {
            return MarketResolution(
                items = emptyList(),
                errors = listOf("市场索引里没有插件：$selectedId"),
            )
        }
        if (selected != null) {
            val installed = installedVersions[selectedId]
            if (installed != null && SasaKernel.compareVersion(selected.version, installed) <= 0) {
                return MarketResolution(
                    items = emptyList(),
                    skipped = listOf(selectedId),
                    errors = emptyList(),
                )
            }
        }
        val errors = mutableListOf<String>()
        val skipped = mutableListOf<String>()
        val ordered = mutableListOf<MarketPlugin>()
        val state = HashMap<String, Int>() // 0=visiting, 1=done

        fun visit(id: String, chain: List<String>) {
            if (state[id] == 1) return
            if (state[id] == 0) {
                errors += "依赖关系存在环：${(chain + id).joinToString(" -> ")}"
                return
            }
            val plugin = byId[id]
            if (plugin == null) {
                // 依赖不在索引里，但已经安装则视为满足
                if (installedVersions.containsKey(id)) {
                    skipped += id
                    state[id] = 1
                    return
                }
                errors += "缺少依赖插件：$id"
                return
            }
            state[id] = 0
            val deps = (listOfNotNull(plugin.parentId) + plugin.dependsOn).distinct()
            deps.forEach { dep -> visit(dep, chain + id) }
            if (state[id] == 0) state[id] = 1

            val installed = installedVersions[id]
            val actionNeeded = installed == null ||
                SasaKernel.compareVersion(plugin.version, installed) > 0
            if (!actionNeeded) {
                skipped += id
                return
            }
            val reason = incompatibilityReason(plugin, kernelVersion, deviceAbis)
            if (reason != null) {
                errors += "${plugin.displayTitle}（$id）不兼容：$reason"
                return
            }
            // 依赖遍历可能已加入同 id（例如被多个插件共享）
            if (ordered.none { it.id == id }) ordered += plugin
        }

        visit(selectedId, emptyList())
        val uniqueErrors = errors.distinct()
        if (uniqueErrors.isNotEmpty()) {
            return MarketResolution(items = emptyList(), skipped = skipped, errors = uniqueErrors)
        }
        // 去重并确保依赖始终排在前面（DFS 后序已保证，但共享依赖去重后保持顺序）
        val seen = mutableSetOf<String>()
        val finalItems = ordered.filter { seen.add(it.id) }
        return MarketResolution(
            items = finalItems,
            skipped = skipped,
            errors = emptyList(),
        )
    }

    /** 生成「已装(含更新)」视图数据：已安装插件 + 对应索引条目（若有）。 */
    fun installedEntries(
        plugins: List<MarketPlugin>,
        kernelVersion: String,
        deviceAbis: List<String>,
        installedVersions: Map<String, String>,
    ): List<MarketEntry> {
        val byId = plugins.associateBy { it.id }
        return installedVersions.entries
            .sortedBy { it.key }
            .map { (id, installed) ->
                val plugin = byId[id]
                if (plugin != null) {
                    MarketEntry(
                        plugin = plugin,
                        incompatibleReason = incompatibilityReason(plugin, kernelVersion, deviceAbis),
                        installedVersion = installed,
                        hasUpdate = SasaKernel.compareVersion(plugin.version, installed) > 0,
                    )
                } else {
                    // 索引里没有的已装插件：用占位条目展示本地版本
                    MarketEntry(
                        plugin = MarketPlugin(
                            id = id,
                            name = id,
                            kind = "UNKNOWN",
                            version = installed,
                            url = "",
                            sha256 = "",
                            description = "市场索引中未找到该插件",
                        ),
                        installedVersion = installed,
                        hasUpdate = false,
                    )
                }
            }
    }
}

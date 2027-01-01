package com.sasa.box.market

/** 应用内插件市场索引模型。字段与 docs/PluginRepo.md 及 DockBox-plugins/market.json 对齐。 */
data class MarketIndex(
    val schemaVersion: Int = 1,
    val updatedAt: String? = null,
    val kernelVersion: String? = null,
    val kernelDownloadUrl: String? = null,
    val plugins: List<MarketPlugin> = emptyList(),
)

data class MarketPlugin(
    val id: String,
    val name: String,
    val kind: String,
    val contentType: String? = null,
    val version: String,
    val engine: String = "dex",
    val url: String,
    val size: Long = 0L,
    val sha256: String,
    val minKernel: String = "1.0.0",
    val parentId: String? = null,
    val extensionPointId: String? = null,
    val dependsOn: List<String> = emptyList(),
    val permissions: List<String> = emptyList(),
    val signature: String? = null,
    val pubkeyId: String? = null,
    val author: String? = null,
    val description: String? = null,
    val userTitle: String? = null,
    val userBenefit: String? = null,
    val userSteps: String? = null,
    val userNeed: String? = null,
    val group: String? = null,
    val icon: String? = null,
    /** 可选：插件包支持 ABI 列表；空表示通用。 */
    val abis: List<String> = emptyList(),
) {
    val displayTitle: String get() = userTitle?.takeIf { it.isNotBlank() } ?: name
}

data class MarketEntry(
    val plugin: MarketPlugin,
    /** null 表示兼容；否则为不兼容原因。 */
    val incompatibleReason: String? = null,
    val installedVersion: String? = null,
    val hasUpdate: Boolean = false,
) {
    val compatible: Boolean get() = incompatibleReason == null
    val installed: Boolean get() = installedVersion != null
}

data class MarketLoadResult(
    val plugins: List<MarketPlugin>,
    val warnings: List<String> = emptyList(),
    val sourceErrors: List<String> = emptyList(),
    val fromCache: Boolean = false,
) {
    val hasError: Boolean get() = plugins.isEmpty() && sourceErrors.isNotEmpty()
}

/** 依赖闭包解析结果（items 已按依赖先于被依赖排序）。 */
data class MarketResolution(
    val items: List<MarketPlugin>,
    val skipped: List<String> = emptyList(),
    val errors: List<String> = emptyList(),
) {
    val hasInstallable: Boolean get() = items.isNotEmpty() && errors.isEmpty()
}

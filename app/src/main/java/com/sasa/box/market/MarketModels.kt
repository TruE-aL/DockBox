package com.sasa.box.market

import java.util.Locale

/** 市场索引可选多语言覆盖（schema 向后兼容：缺省回退中文/通用字段）。 */
data class MarketLocalizedText(
    val name: String? = null,
    val description: String? = null,
    val userTitle: String? = null,
    val userBenefit: String? = null,
    val userSteps: String? = null,
    val userNeed: String? = null,
)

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
    /** 可选多语言覆盖：语言码（如 en）-> 字段；缺省回退默认字段。 */
    val i18n: Map<String, MarketLocalizedText> = emptyMap(),
) {
    fun localized(languageTag: String? = null): MarketLocalizedText? {
        val lang = (languageTag ?: Locale.getDefault().language).lowercase()
        return i18n[lang] ?: i18n[lang.substringBefore('-')]
    }

    fun displayTitle(languageTag: String? = null): String {
        val loc = localized(languageTag)
        return loc?.userTitle?.takeIf { it.isNotBlank() }
            ?: userTitle?.takeIf { it.isNotBlank() }
            ?: loc?.name?.takeIf { it.isNotBlank() }
            ?: name
    }

    val displayTitle: String get() = displayTitle(null)

    fun localizedBenefit(languageTag: String? = null): String? {
        val loc = localized(languageTag)
        return loc?.userBenefit?.takeIf { it.isNotBlank() }
            ?: userBenefit?.takeIf { it.isNotBlank() }
            ?: loc?.description?.takeIf { it.isNotBlank() }
            ?: description?.takeIf { it.isNotBlank() }
    }

    fun localizedNeed(languageTag: String? = null): String? {
        val loc = localized(languageTag)
        return loc?.userNeed?.takeIf { it.isNotBlank() }
            ?: userNeed?.takeIf { it.isNotBlank() }
    }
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

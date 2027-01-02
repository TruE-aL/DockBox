package com.sasa.box.ui.theme

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * 界面层的轻量设置（Calm 主题种子/密度/自定义主色 + 纯黑 + 边缘翻页）。
 *
 * 用 SharedPreferences + Compose 状态，不引入 DataStore。
 * 旧备份字段 dynamicColor/pureBlack/edgeOnlyPageSwipe 保持兼容。
 */
object UiSettings {

    private const val PREFS = "dockbox_ui"
    private const val KEY_DYNAMIC_COLOR = "dynamic_color"
    private const val KEY_PURE_BLACK = "pure_black"
    private const val KEY_EDGE_ONLY_SWIPE = "edge_only_page_swipe"
    private const val KEY_SEED = "calm_seed"
    private const val KEY_CUSTOM_ACCENT = "calm_custom_accent"
    private const val KEY_DENSITY = "calm_density"
    private const val KEY_LIBRARY_LAYOUT = "library_layout"

    const val SEED_SYSTEM = "system"
    const val DEFAULT_SEED = "sky"
    const val DEFAULT_DENSITY = "compact"
    const val DEFAULT_LIBRARY_LAYOUT = "comfortable"

    private var prefs: android.content.SharedPreferences? = null

    /** 旧版跟随壁纸动态取色（保留用于备份兼容；seed=system 时生效）。 */
    var dynamicColor by mutableStateOf(true)
        private set

    /** 纯黑背景（AMOLED 模式）。 */
    var pureBlack by mutableStateOf(false)
        private set

    /** 仅左右边缘起手才切 Dock 页（兜底模式，默认全页可滑）。 */
    var edgeOnlyPageSwipe by mutableStateOf(false)
        private set

    /** Calm 种子：system / sky / mint / coral / tangerine / iris / sakura / custom。 */
    var seed by mutableStateOf(DEFAULT_SEED)
        private set

    /** 自定义主色（#RRGGBB），seed=custom 时生效。 */
    var customAccent by mutableStateOf("")
        private set

    /** 信息密度：compact / comfortable。 */
    var density by mutableStateOf(DEFAULT_DENSITY)
        private set

    /** 书库显示模式：compact / comfortable / list。 */
    var libraryLayout by mutableStateOf(DEFAULT_LIBRARY_LAYOUT)
        private set

    fun attach(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = p
        dynamicColor = p.getBoolean(KEY_DYNAMIC_COLOR, true)
        pureBlack = p.getBoolean(KEY_PURE_BLACK, false)
        edgeOnlyPageSwipe = p.getBoolean(KEY_EDGE_ONLY_SWIPE, false)
        seed = p.getString(KEY_SEED, null)?.takeIf { it.isNotBlank() } ?: DEFAULT_SEED
        customAccent = p.getString(KEY_CUSTOM_ACCENT, null).orEmpty()
        density = p.getString(KEY_DENSITY, null)?.takeIf { it.isNotBlank() } ?: DEFAULT_DENSITY
        libraryLayout = p.getString(KEY_LIBRARY_LAYOUT, null)?.takeIf { it.isNotBlank() }
            ?: DEFAULT_LIBRARY_LAYOUT
    }

    fun updateDynamicColor(value: Boolean) {
        dynamicColor = value
        prefs?.edit()?.putBoolean(KEY_DYNAMIC_COLOR, value)?.apply()
    }

    fun updatePureBlack(value: Boolean) {
        pureBlack = value
        prefs?.edit()?.putBoolean(KEY_PURE_BLACK, value)?.apply()
    }

    fun updateEdgeOnlyPageSwipe(value: Boolean) {
        edgeOnlyPageSwipe = value
        prefs?.edit()?.putBoolean(KEY_EDGE_ONLY_SWIPE, value)?.apply()
    }

    fun updateSeed(value: String) {
        seed = value
        prefs?.edit()?.putString(KEY_SEED, value)?.apply()
    }

    fun updateCustomAccent(value: String) {
        customAccent = value.take(9)
        prefs?.edit()?.putString(KEY_CUSTOM_ACCENT, customAccent)?.apply()
    }

    fun updateDensity(value: String) {
        density = value
        prefs?.edit()?.putString(KEY_DENSITY, value)?.apply()
    }

    fun updateLibraryLayout(value: String) {
        libraryLayout = value
        prefs?.edit()?.putString(KEY_LIBRARY_LAYOUT, value)?.apply()
    }

    /** 备份恢复：一次性应用界面设置并刷新 Compose 状态。新字段缺省保持当前值。 */
    fun applyBackup(
        dynamicColor: Boolean,
        pureBlack: Boolean,
        edgeOnlyPageSwipe: Boolean,
        seed: String = this.seed,
        customAccent: String = this.customAccent,
        density: String = this.density,
    ) {
        this.dynamicColor = dynamicColor
        this.pureBlack = pureBlack
        this.edgeOnlyPageSwipe = edgeOnlyPageSwipe
        this.seed = seed.takeIf { it.isNotBlank() } ?: DEFAULT_SEED
        this.customAccent = customAccent
        this.density = density.takeIf { it.isNotBlank() } ?: DEFAULT_DENSITY
        prefs?.edit()
            ?.putBoolean(KEY_DYNAMIC_COLOR, this.dynamicColor)
            ?.putBoolean(KEY_PURE_BLACK, this.pureBlack)
            ?.putBoolean(KEY_EDGE_ONLY_SWIPE, this.edgeOnlyPageSwipe)
            ?.putString(KEY_SEED, this.seed)
            ?.putString(KEY_CUSTOM_ACCENT, this.customAccent)
            ?.putString(KEY_DENSITY, this.density)
            ?.apply()
    }
}

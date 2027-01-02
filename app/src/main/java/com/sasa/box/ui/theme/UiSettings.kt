package com.sasa.box.ui.theme

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * 界面层的轻量设置（Calm 主题源/密度/自定义主色 + 旧版动态取色兼容 + 边缘翻页 + 书架布局）。
 *
 * 用 SharedPreferences + Compose 状态，不引入 DataStore。
 *
 * 主题源 `themeSource`：
 * - `wallpaper`：跟随壁纸（Android 12+ 取主色经 Calm HSL 派生；低版本回落晴空）
 * - `sky/mint/coral/tangerine/iris/sakura`：六套精调预设
 * - `custom`：自定义 #RRGGBB 主色
 * 深浅色始终由系统 darkTheme 独立决定，不再用 dynamicColor=true 暗中覆盖种子选择。
 *
 * 旧数据兼容：已有安装（存在旧 dynamic_color / calm_seed 键）默认主题源为 wallpaper；
 * 全新安装默认 sky（U0 视觉确认前的推荐值）。
 */
object UiSettings {

    private const val PREFS = "dockbox_ui"
    private const val KEY_DYNAMIC_COLOR = "dynamic_color"
    private const val KEY_PURE_BLACK = "pure_black"
    private const val KEY_EDGE_ONLY_SWIPE = "edge_only_page_swipe"
    private const val KEY_SEED = "calm_seed"
    private const val KEY_THEME_SOURCE = "calm_theme_source"
    private const val KEY_CUSTOM_ACCENT = "calm_custom_accent"
    private const val KEY_DENSITY = "calm_density"
    private const val KEY_LIBRARY_LAYOUT = "library_layout"

    const val THEME_WALLPAPER = "wallpaper"
    const val THEME_CUSTOM = "custom"
    const val DEFAULT_THEME_SOURCE = "sky"
    const val DEFAULT_SEED = DEFAULT_THEME_SOURCE
    const val DEFAULT_DENSITY = "compact"
    const val DEFAULT_LIBRARY_LAYOUT = "comfortable"

    private val VALID_THEME_SOURCES = setOf(
        THEME_WALLPAPER,
        "sky", "mint", "coral", "tangerine", "iris", "sakura",
        THEME_CUSTOM,
    )
    private val VALID_DENSITIES = setOf("compact", "comfortable")
    private val VALID_LIBRARY_LAYOUTS = setOf("compact", "comfortable", "list")

    /** 规范化主题源：system/seed 旧值 → wallpaper，未知值回退 fallback。 */
    fun sanitizeThemeSource(raw: String?, fallback: String = DEFAULT_THEME_SOURCE): String {
        val normalized = raw?.trim()?.lowercase().orEmpty()
        val mapped = when (normalized) {
            "system" -> THEME_WALLPAPER
            "" -> return fallback
            else -> normalized
        }
        return if (mapped in VALID_THEME_SOURCES) mapped else fallback
    }

    /** 规范化自定义主色为 #RRGGBB；非法值回退空串（主题层再回落默认种子）。 */
    fun sanitizeCustomAccent(raw: String?): String {
        val hex = raw?.trim()?.removePrefix("#")?.uppercase().orEmpty()
        val valid = hex.length == 6 && hex.all { it in '0'..'9' || it in 'A'..'F' }
        return if (valid) "#$hex" else ""
    }

    fun sanitizeDensity(raw: String?): String =
        raw?.trim()?.lowercase()?.takeIf { it in VALID_DENSITIES } ?: DEFAULT_DENSITY

    fun sanitizeLibraryLayout(raw: String?): String =
        raw?.trim()?.lowercase()?.takeIf { it in VALID_LIBRARY_LAYOUTS } ?: DEFAULT_LIBRARY_LAYOUT

    private var prefs: android.content.SharedPreferences? = null

    /** 旧版跟随壁纸动态取色（保留用于备份兼容；themeSource=wallpaper 时生效）。 */
    var dynamicColor by mutableStateOf(true)
        private set

    /** 纯黑/AMOLED 模式。 */
    var pureBlack by mutableStateOf(false)
        private set

    /** 仅左右边缘起手才切 Dock 页（兜底模式，默认全页可滑）。 */
    var edgeOnlyPageSwipe by mutableStateOf(false)
        private set

    /** Calm 主题源：wallpaper / sky / mint / coral / tangerine / iris / sakura / custom。 */
    var themeSource by mutableStateOf(DEFAULT_THEME_SOURCE)
        private set

    /** 自定义主色（#RRGGBB），themeSource=custom 时生效。 */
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

        val hasExistingSettings = p.contains(KEY_DYNAMIC_COLOR) ||
            p.contains(KEY_SEED) ||
            p.contains(KEY_THEME_SOURCE)
        val storedSource = p.getString(KEY_THEME_SOURCE, null)
        val legacySeed = p.getString(KEY_SEED, null)
        themeSource = when {
            storedSource != null -> sanitizeThemeSource(
                storedSource,
                fallback = if (hasExistingSettings) THEME_WALLPAPER else DEFAULT_THEME_SOURCE,
            )
            legacySeed != null -> sanitizeThemeSource(
                legacySeed,
                fallback = THEME_WALLPAPER,
            )
            hasExistingSettings -> THEME_WALLPAPER
            else -> DEFAULT_THEME_SOURCE
        }
        customAccent = sanitizeCustomAccent(p.getString(KEY_CUSTOM_ACCENT, null))
        density = sanitizeDensity(p.getString(KEY_DENSITY, null))
        libraryLayout = sanitizeLibraryLayout(p.getString(KEY_LIBRARY_LAYOUT, null))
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

    fun updateThemeSource(value: String) {
        themeSource = sanitizeThemeSource(value)
        prefs?.edit()?.putString(KEY_THEME_SOURCE, themeSource)?.apply()
    }

    fun updateCustomAccent(value: String) {
        customAccent = sanitizeCustomAccent(value).ifEmpty { value.trim().removePrefix("#").uppercase().take(6) }
        prefs?.edit()?.putString(KEY_CUSTOM_ACCENT, customAccent)?.apply()
    }

    fun updateDensity(value: String) {
        density = sanitizeDensity(value)
        prefs?.edit()?.putString(KEY_DENSITY, density)?.apply()
    }

    fun updateLibraryLayout(value: String) {
        libraryLayout = sanitizeLibraryLayout(value)
        prefs?.edit()?.putString(KEY_LIBRARY_LAYOUT, libraryLayout)?.apply()
    }

    /**
     * 备份恢复：一次性应用界面设置并刷新 Compose 状态；非法值回退默认。
     * 旧 dynamicColor 字段仅保留读取兼容，不再参与主题决策（由 themeSource 唯一决定）。
     */
    @Suppress("UNUSED_PARAMETER")
    fun applyBackup(
        dynamicColor: Boolean,
        pureBlack: Boolean,
        edgeOnlyPageSwipe: Boolean,
        themeSource: String = this.themeSource,
        customAccent: String = this.customAccent,
        density: String = this.density,
        libraryLayout: String = this.libraryLayout,
    ) {
        this.pureBlack = pureBlack
        this.edgeOnlyPageSwipe = edgeOnlyPageSwipe
        this.themeSource = sanitizeThemeSource(themeSource)
        this.customAccent = sanitizeCustomAccent(customAccent)
        this.density = sanitizeDensity(density)
        this.libraryLayout = sanitizeLibraryLayout(libraryLayout)
        prefs?.edit()
            ?.putBoolean(KEY_DYNAMIC_COLOR, this.dynamicColor)
            ?.putBoolean(KEY_PURE_BLACK, this.pureBlack)
            ?.putBoolean(KEY_EDGE_ONLY_SWIPE, this.edgeOnlyPageSwipe)
            ?.putString(KEY_THEME_SOURCE, this.themeSource)
            ?.putString(KEY_CUSTOM_ACCENT, this.customAccent)
            ?.putString(KEY_DENSITY, this.density)
            ?.putString(KEY_LIBRARY_LAYOUT, this.libraryLayout)
            ?.apply()
    }
}

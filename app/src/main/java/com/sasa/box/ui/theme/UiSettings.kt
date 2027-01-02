package com.sasa.box.ui.theme

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * 界面层的轻量设置（M3 主题源/自定义主色 + 旧版动态取色兼容 + 边缘翻页 + 书架布局）。
 *
 * 主题源只保留 `wallpaper`（跟随壁纸，Android 12+ 动态取色）与 `custom`（自定义主色）；
 * 旧版六套种子（sky/mint/coral/tangerine/iris/sakura）与 system 统一映射为 wallpaper。
 * `density` 已移除：旧备份与旧 prefs 中的 density 字段读取时忽略。
 */
object UiSettings {

    private const val PREFS = "dockbox_ui"
    private const val KEY_DYNAMIC_COLOR = "dynamic_color"
    private const val KEY_PURE_BLACK = "pure_black"
    private const val KEY_EDGE_ONLY_SWIPE = "edge_only_page_swipe"
    private const val KEY_THEME_SOURCE = "calm_theme_source"
    private const val KEY_CUSTOM_ACCENT = "calm_custom_accent"
    private const val KEY_LIBRARY_LAYOUT = "library_layout"

    const val THEME_WALLPAPER = "wallpaper"
    const val THEME_CUSTOM = "custom"
    const val DEFAULT_THEME_SOURCE = THEME_WALLPAPER
    const val DEFAULT_LIBRARY_LAYOUT = "comfortable"

    private val LEGACY_SEEDS = setOf("sky", "mint", "coral", "tangerine", "iris", "sakura", "system")
    private val VALID_THEME_SOURCES = setOf(THEME_WALLPAPER, THEME_CUSTOM)
    private val VALID_LIBRARY_LAYOUTS = setOf("compact", "comfortable", "gallery", "list")

    /** 规范化主题源：旧种子/system 映射为 wallpaper，未知值回退 fallback。 */
    fun sanitizeThemeSource(raw: String?, fallback: String = DEFAULT_THEME_SOURCE): String {
        val normalized = raw?.trim()?.lowercase().orEmpty()
        if (normalized.isEmpty()) return fallback
        if (normalized in LEGACY_SEEDS) return THEME_WALLPAPER
        return if (normalized in VALID_THEME_SOURCES) normalized else fallback
    }

    /** 规范化自定义主色为 #RRGGBB；非法值回退空串。 */
    fun sanitizeCustomAccent(raw: String?): String {
        val hex = raw?.trim()?.removePrefix("#")?.uppercase().orEmpty()
        val valid = hex.length == 6 && hex.all { it in '0'..'9' || it in 'A'..'F' }
        return if (valid) "#$hex" else ""
    }

    fun sanitizeLibraryLayout(raw: String?): String =
        raw?.trim()?.lowercase()?.takeIf { it in VALID_LIBRARY_LAYOUTS } ?: DEFAULT_LIBRARY_LAYOUT

    private var prefs: android.content.SharedPreferences? = null

    /** 旧版动态取色标记：仅保留读取/备份兼容，不再影响主题。 */
    var dynamicColor by mutableStateOf(true)
        private set

    /** 纯黑/AMOLED 模式。 */
    var pureBlack by mutableStateOf(false)
        private set

    /** 仅左右边缘起手才切 Dock 页（兜底模式，默认全页可滑）。 */
    var edgeOnlyPageSwipe by mutableStateOf(false)
        private set

    /** 主题源：wallpaper / custom。 */
    var themeSource by mutableStateOf(DEFAULT_THEME_SOURCE)
        private set

    /** 自定义主色（#RRGGBB），themeSource=custom 时生效。 */
    var customAccent by mutableStateOf("")
        private set

    /** 书库显示模式：comfortable（详细，默认）/ gallery（仅封面）/ list；compact 为旧版兼容值。 */
    var libraryLayout by mutableStateOf(DEFAULT_LIBRARY_LAYOUT)
        private set

    fun attach(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = p
        dynamicColor = p.getBoolean(KEY_DYNAMIC_COLOR, true)
        pureBlack = p.getBoolean(KEY_PURE_BLACK, false)
        edgeOnlyPageSwipe = p.getBoolean(KEY_EDGE_ONLY_SWIPE, false)
        themeSource = sanitizeThemeSource(p.getString(KEY_THEME_SOURCE, null))
        customAccent = sanitizeCustomAccent(p.getString(KEY_CUSTOM_ACCENT, null))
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
        customAccent = sanitizeCustomAccent(value)
        prefs?.edit()?.putString(KEY_CUSTOM_ACCENT, customAccent)?.apply()
    }

    fun updateLibraryLayout(value: String) {
        libraryLayout = sanitizeLibraryLayout(value)
        prefs?.edit()?.putString(KEY_LIBRARY_LAYOUT, libraryLayout)?.apply()
    }

    /** 备份恢复：一次性应用界面设置并刷新 Compose 状态；旧 density 参数不再存在。 */
    @Suppress("UNUSED_PARAMETER")
    fun applyBackup(
        dynamicColor: Boolean,
        pureBlack: Boolean,
        edgeOnlyPageSwipe: Boolean,
        themeSource: String = this.themeSource,
        customAccent: String = this.customAccent,
        libraryLayout: String = this.libraryLayout,
    ) {
        this.pureBlack = pureBlack
        this.edgeOnlyPageSwipe = edgeOnlyPageSwipe
        this.themeSource = sanitizeThemeSource(themeSource)
        this.customAccent = sanitizeCustomAccent(customAccent)
        this.libraryLayout = sanitizeLibraryLayout(libraryLayout)
        prefs?.edit()
            ?.putBoolean(KEY_DYNAMIC_COLOR, this.dynamicColor)
            ?.putBoolean(KEY_PURE_BLACK, this.pureBlack)
            ?.putBoolean(KEY_EDGE_ONLY_SWIPE, this.edgeOnlyPageSwipe)
            ?.putString(KEY_THEME_SOURCE, this.themeSource)
            ?.putString(KEY_CUSTOM_ACCENT, this.customAccent)
            ?.putString(KEY_LIBRARY_LAYOUT, this.libraryLayout)
            ?.apply()
    }
}

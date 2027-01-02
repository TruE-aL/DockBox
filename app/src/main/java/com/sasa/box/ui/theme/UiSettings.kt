package com.sasa.box.ui.theme

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * 界面层的轻量设置（主题取色、纯黑）。
 *
 * 用 SharedPreferences + Compose 状态，不引入 DataStore：
 * 目前只有两个开关，没必要为它加一条异步依赖链。
 */
object UiSettings {

    private const val PREFS = "dockbox_ui"
    private const val KEY_DYNAMIC_COLOR = "dynamic_color"
    private const val KEY_PURE_BLACK = "pure_black"
    private const val KEY_EDGE_ONLY_SWIPE = "edge_only_page_swipe"

    private var prefs: android.content.SharedPreferences? = null

    /** 跟随壁纸动态取色（AVBox 的「系统」主题源）。 */
    var dynamicColor by mutableStateOf(true)
        private set

    /** 纯黑背景，OLED 省电。 */
    var pureBlack by mutableStateOf(false)
        private set

    /** 仅左右边缘起手才切 Dock 页（兜底模式，默认全页可滑）。 */
    var edgeOnlyPageSwipe by mutableStateOf(false)
        private set

    fun attach(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = p
        dynamicColor = p.getBoolean(KEY_DYNAMIC_COLOR, true)
        pureBlack = p.getBoolean(KEY_PURE_BLACK, false)
        edgeOnlyPageSwipe = p.getBoolean(KEY_EDGE_ONLY_SWIPE, false)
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

    /** 备份恢复：一次性应用界面设置并刷新 Compose 状态。 */
    fun applyBackup(dynamicColor: Boolean, pureBlack: Boolean, edgeOnlyPageSwipe: Boolean) {
        this.dynamicColor = dynamicColor
        this.pureBlack = pureBlack
        this.edgeOnlyPageSwipe = edgeOnlyPageSwipe
        prefs?.edit()
            ?.putBoolean(KEY_DYNAMIC_COLOR, dynamicColor)
            ?.putBoolean(KEY_PURE_BLACK, pureBlack)
            ?.putBoolean(KEY_EDGE_ONLY_SWIPE, edgeOnlyPageSwipe)
            ?.apply()
    }
}

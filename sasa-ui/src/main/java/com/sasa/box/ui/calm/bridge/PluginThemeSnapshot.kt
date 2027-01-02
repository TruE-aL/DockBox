package com.sasa.box.ui.calm.bridge

import com.sasa.box.ui.calm.CalmColors
import com.sasa.box.ui.calm.CalmDensity

/**
 * 插件 UI 桥接的版本常量。
 *
 * 宿主与插件以 [UI_API_VERSION] 沟通公开桥接契约；新增可选 API 不升版本，
 * 破坏性变更必须提升版本并在 sasa-ui/README.md 与 CHANGELOG/PR 说明迁移方式。
 */
const val UI_API_VERSION: Int = 1

/**
 * 不可变原生主题快照：只含基础类型，不依赖 Compose。
 *
 * 原生 View 插件可直接读取 [DockBoxPluginThemes.current] 的 ARGB 字段自行绘制；
 * Compose 插件可把快照传给 `DockBoxPluginTheme` / `createPluginComposeView`。
 * 所有色值均为含 alpha 的 Android `Int`（`Color.toArgb()`）。
 */
data class PluginThemeSnapshot(
    val isDark: Boolean,
    val isAmoled: Boolean,
    val densityId: String,
    val backgroundArgb: Int,
    val surfaceArgb: Int,
    val surface2Argb: Int,
    val textArgb: Int,
    val textSecondaryArgb: Int,
    val accentArgb: Int,
    val onAccentArgb: Int,
    val borderArgb: Int,
    val successArgb: Int,
    val warningArgb: Int,
    val dangerArgb: Int,
    val cornerRadiusDp: Float,
) {
    companion object {
        /**
         * 从 Calm 令牌构造快照；颜色统一通过 `Color.toArgb()` 转换。
         *
         * 该文件本身不 import 任何 `androidx.compose.*`；映射实现位于同包 Compose 侧源文件，
         * 因此仅加载 [PluginThemeSnapshot] 与 [DockBoxPluginThemes] 不会触发 Compose 类加载。
         */
        fun fromCalm(
            colors: CalmColors,
            dark: Boolean,
            amoled: Boolean,
            density: CalmDensity,
        ): PluginThemeSnapshot = pluginThemeSnapshotFromCalm(colors, dark, amoled, density)
    }
}

/**
 * 当前宿主主题快照，由 app 侧 `SasaBoxTheme` 在每次 `CalmTheme` 求值后更新。
 *
 * 初始值使用基础类型字面量构造（不调用 Compose / `CalmColors`），
 * 保证原生插件在宿主主题尚未求值时不拿到 `null`，也不会触发 Compose 类加载。
 * `sasa-ui` 内不持有任何 Context / View / Activity。
 */
object DockBoxPluginThemes {
    @Volatile
    var current: PluginThemeSnapshot = defaultPluginThemeSnapshot()
}

private fun defaultPluginThemeSnapshot(): PluginThemeSnapshot = PluginThemeSnapshot(
    isDark = false,
    isAmoled = false,
    densityId = "compact",
    backgroundArgb = 0xFFF6F9FD.toInt(),
    surfaceArgb = 0xFFFFFFFF.toInt(),
    surface2Argb = 0xFFEDF3FA.toInt(),
    textArgb = 0xFF1E293B.toInt(),
    textSecondaryArgb = 0xFF52627A.toInt(),
    accentArgb = 0xFF2B8CEE.toInt(),
    onAccentArgb = 0xFFFFFFFF.toInt(),
    borderArgb = 0x0F0F172A,
    successArgb = 0xFF10B981.toInt(),
    warningArgb = 0xFFD97706.toInt(),
    dangerArgb = 0xFFE11D48.toInt(),
    cornerRadiusDp = 16f,
)

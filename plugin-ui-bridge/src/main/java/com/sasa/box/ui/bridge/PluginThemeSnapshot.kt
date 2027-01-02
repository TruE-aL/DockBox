package com.sasa.box.ui.bridge

/**
 * 宿主 Material 3 主题的不可变快照（只含基础类型，零 Compose / Android 依赖）。
 *
 * 字段逐项来自 MaterialTheme.colorScheme，ARGB 为 `Color.toArgb()` 结果（含 alpha）。
 * 插件应在创建 View 时读取一次 [DockBoxPluginThemes.current]；宿主切主题后已创建的
 * 插件 View 不会自动刷新，重新打开/重建页面后生效。
 */
data class PluginThemeSnapshot(
    val isDark: Boolean,
    val isAmoled: Boolean,
    val primaryArgb: Int,
    val onPrimaryArgb: Int,
    val primaryContainerArgb: Int,
    val onPrimaryContainerArgb: Int,
    val secondaryArgb: Int,
    val onSecondaryArgb: Int,
    val secondaryContainerArgb: Int,
    val onSecondaryContainerArgb: Int,
    val tertiaryArgb: Int,
    val onTertiaryArgb: Int,
    val backgroundArgb: Int,
    val onBackgroundArgb: Int,
    val surfaceArgb: Int,
    val onSurfaceArgb: Int,
    val surfaceVariantArgb: Int,
    val onSurfaceVariantArgb: Int,
    val surfaceContainerArgb: Int,
    val outlineArgb: Int,
    val outlineVariantArgb: Int,
    val errorArgb: Int,
    val onErrorArgb: Int,
    val scrimArgb: Int,
)

object DockBoxPluginThemes {
    const val UI_API_VERSION: Int = 1

    /**
     * 宿主尚未写入主题时的回退值：Material 3 基线浅色方案常量。
     * 直接以 ARGB 字面量构造，避免静态初始化触发 Compose 类加载。
     */
    private val FALLBACK_LIGHT = PluginThemeSnapshot(
        isDark = false,
        isAmoled = false,
        primaryArgb = 0xFF6750A4.toInt(),
        onPrimaryArgb = 0xFFFFFFFF.toInt(),
        primaryContainerArgb = 0xFFEADDFF.toInt(),
        onPrimaryContainerArgb = 0xFF21005D.toInt(),
        secondaryArgb = 0xFF625B71.toInt(),
        onSecondaryArgb = 0xFFFFFFFF.toInt(),
        secondaryContainerArgb = 0xFFE8DEF8.toInt(),
        onSecondaryContainerArgb = 0xFF1D192B.toInt(),
        tertiaryArgb = 0xFF7D5260.toInt(),
        onTertiaryArgb = 0xFFFFFFFF.toInt(),
        backgroundArgb = 0xFFFFFBFE.toInt(),
        onBackgroundArgb = 0xFF1C1B1F.toInt(),
        surfaceArgb = 0xFFFFFBFE.toInt(),
        onSurfaceArgb = 0xFF1C1B1F.toInt(),
        surfaceVariantArgb = 0xFFE7E0EC.toInt(),
        onSurfaceVariantArgb = 0xFF49454F.toInt(),
        surfaceContainerArgb = 0xFFF3EDF7.toInt(),
        outlineArgb = 0xFF79747E.toInt(),
        outlineVariantArgb = 0xFFCAC4D0.toInt(),
        errorArgb = 0xFFB3261E.toInt(),
        onErrorArgb = 0xFFFFFFFF.toInt(),
        scrimArgb = 0xFF000000.toInt(),
    )

    @Volatile
    var current: PluginThemeSnapshot = FALLBACK_LIGHT
        private set

    fun update(snapshot: PluginThemeSnapshot) {
        current = snapshot
    }
}

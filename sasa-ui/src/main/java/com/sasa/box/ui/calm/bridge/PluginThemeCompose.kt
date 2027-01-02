package com.sasa.box.ui.calm.bridge

import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.unit.dp
import com.sasa.box.ui.calm.CalmColors
import com.sasa.box.ui.calm.CalmDensity
import com.sasa.box.ui.calm.CalmMaterialShapes
import com.sasa.box.ui.calm.CalmMetrics
import com.sasa.box.ui.calm.CalmTypography
import com.sasa.box.ui.calm.LocalCalmColors
import com.sasa.box.ui.calm.LocalCalmMetrics
import com.sasa.box.ui.calm.onDangerColor
import com.sasa.box.ui.calm.toColorScheme

/**
 * 插件可选接入的 Calm 主题桥。
 *
 * 不修改宿主全局主题，也不强制插件换肤；插件显式用 [DockBoxPluginTheme] 包裹内容即可使用
 * `CalmButton` / `CalmBadge` / `CalmErrorState` 等组件。快照未包含的派生令牌按固定透明度
 * 从快照基础色计算，不读取宿主内部 Context。
 */
@Composable
fun DockBoxPluginTheme(
    snapshot: PluginThemeSnapshot = DockBoxPluginThemes.current,
    content: @Composable () -> Unit,
) {
    val colors = remember(snapshot) { snapshot.toCalmColors() }
    val metrics = remember(snapshot, colors) {
        CalmMetrics(
            density = colors.density,
            rowVPadding = colors.rowVPadding,
            buttonHeight = 48.dp,
            iconButtonSize = 48.dp,
            chipHeight = 36.dp,
            inputHeight = 48.dp,
        )
    }
    CompositionLocalProvider(
        LocalCalmColors provides colors,
        LocalCalmMetrics provides metrics,
    ) {
        MaterialTheme(
            colorScheme = colors.toColorScheme(),
            typography = CalmTypography,
            shapes = CalmMaterialShapes,
            content = content,
        )
    }
}

/**
 * 为插件创建使用宿主 Calm 主题的 [ComposeView]。
 *
 * 使用 `DisposeOnDetachedFromWindowOrReleasedFromPool`，避免 View 从窗口分离后组合仍驻留；
 * 快照在调用时读取，已创建页面不随宿主切主题自动刷新，重新打开后生效。
 */
fun createPluginComposeView(
    context: Context,
    theme: PluginThemeSnapshot = DockBoxPluginThemes.current,
    content: @Composable () -> Unit,
): ComposeView = ComposeView(context).apply {
    setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindowOrReleasedFromPool)
    setContent {
        DockBoxPluginTheme(snapshot = theme) {
            content()
        }
    }
}

internal fun pluginThemeSnapshotFromCalm(
    colors: CalmColors,
    dark: Boolean,
    amoled: Boolean,
    density: CalmDensity,
): PluginThemeSnapshot = PluginThemeSnapshot(
    isDark = dark,
    isAmoled = amoled,
    densityId = density.key,
    backgroundArgb = colors.bg.toArgb(),
    surfaceArgb = colors.surface.toArgb(),
    surface2Argb = colors.surface2.toArgb(),
    textArgb = colors.text.toArgb(),
    textSecondaryArgb = colors.text2.toArgb(),
    accentArgb = colors.accent.toArgb(),
    onAccentArgb = colors.accentFg.toArgb(),
    borderArgb = colors.border.toArgb(),
    successArgb = colors.success.toArgb(),
    warningArgb = colors.warning.toArgb(),
    dangerArgb = colors.danger.toArgb(),
    cornerRadiusDp = 16f,
)

/**
 * 用快照重建 Calm 令牌；快照之外的派生色（hover/soft/borderStrong/三级文字）按固定透明度派生，
 * 不引入主题文件以外的硬编码命名色。
 */
private fun PluginThemeSnapshot.toCalmColors(): CalmColors {
    val dark = isDark
    val surfaceColor = Color(surfaceArgb)
    val surface2Color = Color(surface2Argb)
    val accentColor = Color(accentArgb)
    val dangerColor = Color(dangerArgb)
    val textColor = Color(textArgb)
    val textSecondary = Color(textSecondaryArgb)
    return CalmColors(
        bg = Color(backgroundArgb),
        surface = surfaceColor,
        surface2 = surface2Color,
        surfaceHover = textColor.copy(alpha = if (dark) 0.06f else 0.045f).compositeOver(surface2Color),
        border = Color(borderArgb),
        borderStrong = textColor.copy(alpha = if (dark) 0.14f else 0.12f).compositeOver(surfaceColor),
        text = textColor,
        text2 = textSecondary,
        text3 = textSecondary.copy(alpha = if (dark) 0.66f else 0.55f).compositeOver(surfaceColor),
        accent = accentColor,
        accentFg = Color(onAccentArgb),
        accentSoft = accentColor.copy(alpha = if (dark) 0.16f else 0.11f).compositeOver(surfaceColor),
        accentBorder = accentColor.copy(alpha = if (dark) 0.30f else 0.24f).compositeOver(surfaceColor),
        success = Color(successArgb),
        successSoft = Color(successArgb).copy(alpha = if (dark) 0.15f else 0.12f).compositeOver(surfaceColor),
        warning = Color(warningArgb),
        warningSoft = Color(warningArgb).copy(alpha = if (dark) 0.16f else 0.15f).compositeOver(surfaceColor),
        danger = dangerColor,
        dangerSoft = dangerColor.copy(alpha = if (dark) 0.16f else 0.12f).compositeOver(surfaceColor),
        shadowColor = textColor,
        density = CalmDensity.fromKey(densityId),
        isDark = dark,
        onDanger = onDangerColor(dangerColor, dark),
    )
}

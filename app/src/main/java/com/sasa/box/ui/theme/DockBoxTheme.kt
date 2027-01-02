package com.sasa.box.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.materialkolor.PaletteStyle
import com.materialkolor.dynamicColorScheme
import com.sasa.box.ui.bridge.DockBoxPluginThemes
import com.sasa.box.ui.bridge.PluginThemeSnapshot

/**
 * DockBox 主题：Compose 原生 Material 3 + 动态取色（交互范式参考 Venera-Next）。
 *
 * themeSource 只接受 wallpaper / custom：
 * - wallpaper：Android 12+ 使用系统 dynamicLight/DarkColorScheme；低版本使用 M3 默认方案；
 * - custom：materialkolor 以用户色为 seed 派生（TonalSpot），非法色回落 wallpaper 路径。
 * 不自定义 Shapes/Typography，不维护自有颜色令牌。
 */
@Composable
fun DockBoxTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    themeSource: String = UiSettings.DEFAULT_THEME_SOURCE,
    customAccent: String = UiSettings.customAccent,
    pureBlack: Boolean = false,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val source = remember(themeSource) { UiSettings.sanitizeThemeSource(themeSource) }
    val scheme = remember(source, customAccent, darkTheme, pureBlack, context) {
        resolveDockBoxScheme(context, source, customAccent, darkTheme, pureBlack, Build.VERSION.SDK_INT)
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            DockBoxPluginThemes.update(
                scheme.toPluginThemeSnapshot(
                    dark = darkTheme,
                    amoled = pureBlack && darkTheme,
                ),
            )
        }
        SideEffect {
            val activity = view.context.findActivity() ?: return@SideEffect
            @Suppress("DEPRECATION")
            activity.window.statusBarColor = android.graphics.Color.TRANSPARENT
            @Suppress("DEPRECATION")
            activity.window.navigationBarColor = android.graphics.Color.TRANSPARENT
            WindowCompat.getInsetsController(activity.window, view).apply {
                isAppearanceLightStatusBars = !darkTheme
                isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    MaterialTheme(colorScheme = scheme, content = content)
}

internal fun ColorScheme.toPluginThemeSnapshot(
    dark: Boolean,
    amoled: Boolean,
): PluginThemeSnapshot = PluginThemeSnapshot(
    isDark = dark,
    isAmoled = amoled,
    primaryArgb = primary.toArgb(),
    onPrimaryArgb = onPrimary.toArgb(),
    primaryContainerArgb = primaryContainer.toArgb(),
    onPrimaryContainerArgb = onPrimaryContainer.toArgb(),
    secondaryArgb = secondary.toArgb(),
    onSecondaryArgb = onSecondary.toArgb(),
    secondaryContainerArgb = secondaryContainer.toArgb(),
    onSecondaryContainerArgb = onSecondaryContainer.toArgb(),
    tertiaryArgb = tertiary.toArgb(),
    onTertiaryArgb = onTertiary.toArgb(),
    backgroundArgb = background.toArgb(),
    onBackgroundArgb = onBackground.toArgb(),
    surfaceArgb = surface.toArgb(),
    onSurfaceArgb = onSurface.toArgb(),
    surfaceVariantArgb = surfaceVariant.toArgb(),
    onSurfaceVariantArgb = onSurfaceVariant.toArgb(),
    surfaceContainerArgb = surfaceContainer.toArgb(),
    outlineArgb = outline.toArgb(),
    outlineVariantArgb = outlineVariant.toArgb(),
    errorArgb = error.toArgb(),
    onErrorArgb = onError.toArgb(),
    scrimArgb = scrim.toArgb(),
)

internal fun resolveDockBoxScheme(
    context: Context,
    source: String,
    customAccent: String,
    darkTheme: Boolean,
    pureBlack: Boolean,
    sdkInt: Int = Build.VERSION.SDK_INT,
): ColorScheme {
    val base = resolveBaseScheme(context, source, customAccent, darkTheme, sdkInt)
    return if (pureBlack && darkTheme) {
        dynamicColorScheme(
            seedColor = base.primary,
            isDark = true,
            isAmoled = true,
            style = PaletteStyle.TonalSpot,
        )
    } else {
        base
    }
}

internal fun resolveDockBoxSchemeForTest(
    context: Context,
    source: String,
    customAccent: String,
    darkTheme: Boolean,
    sdkInt: Int,
): ColorScheme = resolveDockBoxScheme(context, source, customAccent, darkTheme, pureBlack = false, sdkInt = sdkInt)

private fun resolveBaseScheme(
    context: Context,
    source: String,
    customAccent: String,
    darkTheme: Boolean,
    sdkInt: Int,
): ColorScheme {
    if (source == UiSettings.THEME_CUSTOM) {
        parseHexColor(customAccent)?.let { seed ->
            return dynamicColorScheme(
                seedColor = seed,
                isDark = darkTheme,
                style = PaletteStyle.TonalSpot,
            )
        }
    }
    return if (sdkInt >= Build.VERSION_CODES.S) {
        if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else {
        if (darkTheme) darkColorScheme() else lightColorScheme()
    }
}

private fun parseHexColor(raw: String?): Color? {
    val hex = UiSettings.sanitizeCustomAccent(raw).removePrefix("#")
    if (hex.length != 6) return null
    val value = hex.toLongOrNull(16) ?: return null
    return Color((0xFF000000L or value).toInt())
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

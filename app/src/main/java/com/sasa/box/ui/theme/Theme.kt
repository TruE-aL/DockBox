package com.sasa.box.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.sasa.box.ui.calm.Calm
import com.sasa.box.ui.calm.CalmDensity
import com.sasa.box.ui.calm.CalmSeed
import com.sasa.box.ui.calm.CalmTheme
import com.sasa.box.ui.calm.bridge.DockBoxPluginThemes
import com.sasa.box.ui.calm.bridge.PluginThemeSnapshot
import com.sasa.box.ui.calm.parseCalmColor

/**
 * DockBox 主题：Calm 设计系统的薄包装。
 *
 * themeSource=wallpaper 且 Android 12+ 时从壁纸主色取色，再经 Calm 任意色派生收敛；
 * 六套预设或自定义主色时不会被动取色暗中覆盖。系统深浅由 darkTheme 独立决定。
 */
@Composable
fun SasaBoxTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    /** 是否使用 AMOLED 极夜分层（旧的 pureBlack 命名保持兼容）。 */
    pureBlack: Boolean = false,
    themeSource: String = UiSettings.DEFAULT_THEME_SOURCE,
    customAccent: String = UiSettings.customAccent,
    density: String = UiSettings.DEFAULT_DENSITY,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val source = remember(themeSource) { UiSettings.sanitizeThemeSource(themeSource) }
    val seed = remember(source) {
        if (source == UiSettings.THEME_WALLPAPER || source == UiSettings.THEME_CUSTOM) {
            CalmSeed.Sky
        } else {
            CalmSeed.fromKey(source)
        }
    }
    val calmDensity = remember(density) { CalmDensity.fromKey(UiSettings.sanitizeDensity(density)) }

    val seedColor: Color? = remember(source, customAccent, darkTheme) {
        when (source) {
            UiSettings.THEME_WALLPAPER -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val scheme = if (darkTheme) {
                        dynamicDarkColorScheme(context)
                    } else {
                        dynamicLightColorScheme(context)
                    }
                    scheme.primary
                } else {
                    CalmSeed.Sky.swatch
                }
            }
            UiSettings.THEME_CUSTOM -> {
                val sanitized = UiSettings.sanitizeCustomAccent(customAccent)
                parseCalmColor(sanitized) ?: CalmSeed.Sky.swatch
            }
            else -> null
        }
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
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

    CalmTheme(
        darkTheme = darkTheme,
        seed = seed,
        seedColor = seedColor,
        amoled = pureBlack,
        density = calmDensity,
    ) {
        val calmColors = Calm.colors
        SideEffect {
            DockBoxPluginThemes.current = PluginThemeSnapshot.fromCalm(
                colors = calmColors,
                dark = darkTheme,
                amoled = pureBlack,
                density = calmDensity,
            )
        }
        content()
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

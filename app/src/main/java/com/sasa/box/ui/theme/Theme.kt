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
import com.sasa.box.ui.calm.CalmColors
import com.sasa.box.ui.calm.CalmDensity
import com.sasa.box.ui.calm.CalmSeed
import com.sasa.box.ui.calm.CalmTheme
import com.sasa.box.ui.calm.parseCalmColor

/**
 * DockBox 主题：Calm 设计系统的薄包装。
 *
 * seed=system 且 Android 12+ 时从壁纸取色，再经 Calm 任意色派生算法收敛；
 * 其余情况使用六套精调种子或用户自定义主色。
 */
@Composable
fun SasaBoxTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    /** 旧设置：跟随壁纸取色（seed=system 时生效）。 */
    dynamicColor: Boolean = true,
    /** 是否使用 AMOLED 极夜分层。 */
    pureBlack: Boolean = false,
    seed: String = UiSettings.DEFAULT_SEED,
    customAccent: String = UiSettings.customAccent,
    density: String = UiSettings.DEFAULT_DENSITY,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val calmSeed = remember(seed) { CalmSeed.fromKey(seed) }
    val calmDensity = remember(density) { CalmDensity.fromKey(density) }

    val seedColor: Color? = remember(seed, customAccent, darkTheme, dynamicColor) {
        when {
            seed == UiSettings.SEED_SYSTEM -> {
                if (dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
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
            seed == "custom" -> parseCalmColor(customAccent) ?: CalmSeed.Sky.swatch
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
        seed = calmSeed,
        seedColor = seedColor,
        amoled = pureBlack,
        density = calmDensity,
        content = content,
    )
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

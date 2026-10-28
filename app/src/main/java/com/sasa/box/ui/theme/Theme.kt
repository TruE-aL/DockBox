package com.sasa.box.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.materialkolor.PaletteStyle
import com.materialkolor.dynamicColorScheme

/**
 * DockBox 主题，沿用 AVBox 的 Material You 设计语言：
 *
 * - Android 12+ 从壁纸动态取色（和 AVBox 的「系统」主题源一致）
 * - 更早的系统用 AVBox 默认的红色种子生成 TonalSpot 调色板，
 *   不会掉回 Material 的紫色基线
 * - 可选纯黑，OLED 省电
 * - 字体用系统默认，靠字重区分层级，不引入自定义字族
 */
@Composable
fun SasaBoxTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    /** 是否跟随壁纸取色，Android 12+ 默认开（与 AVBox 一致） */
    dynamicColor: Boolean = true,
    /** 是否使用纯黑背景（OLED 友好） */
    pureBlack: Boolean = false,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)

        dynamicColor -> remember(darkTheme) {
            dynamicColorScheme(
                seedColor = SeedRed,
                isDark = darkTheme,
                style = PaletteStyle.TonalSpot,
            )
        }

        darkTheme -> darkColorScheme()
        else -> lightColorScheme()
    }.let { if (pureBlack && darkTheme) it.toPureBlack() else it }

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

    MaterialTheme(
        colorScheme = colorScheme,
        typography = SasaTypography,
        content = content,
    )
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

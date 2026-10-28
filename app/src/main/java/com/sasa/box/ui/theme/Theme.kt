package com.sasa.box.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

/**
 * sasaBox 主题。
 *
 * 沿用 AVBox 的设计语言：
 * - Material3 动态取色（Android 12+ 从壁纸取色）
 * - 支持纯黑模式（OLED 省电）
 * - 圆角与间距沿用 AVBox 的调性
 */
@Composable
fun SasaBoxTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    /** 是否使用动态取色。Android 12+ 默认开 */
    dynamicColor: Boolean = true,
    /** 是否使用纯黑背景（OLED 友好） */
    pureBlack: Boolean = false,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> darkColorScheme(
            primary = Color(0xFFD0BCFF),
            onPrimary = Color(0xFF381E72),
            primaryContainer = Color(0xFF4F378B),
            onPrimaryContainer = Color(0xFFEADDFF),
            secondary = Color(0xFFCCC2DC),
            surface = Color(0xFF141218),
            background = Color(0xFF141218),
        )
        else -> lightColorScheme(
            primary = Color(0xFF6750A4),
            onPrimary = Color.White,
            primaryContainer = Color(0xFFEADDFF),
            onPrimaryContainer = Color(0xFF21005D),
            secondary = Color(0xFF625B71),
            surface = Color(0xFFFEF7FF),
            background = Color(0xFFFEF7FF),
        )
    }.let { if (pureBlack && darkTheme) it.toPureBlack() else it }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !darkTheme
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = SasaTypography,
        content = content,
    )
}
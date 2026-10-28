package com.sasa.box.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

/**
 * DockBox 主题：工业纸张 + 锈红。
 *
 * 刻意**不用**动态取色：品牌色需要稳定，插件控制台、清单 ID 这类元素在每台
 * 设备上长得一样，才方便对照文档排查问题。
 *
 * - 浅色：米白纸张 + 墨黑文字，像工程图纸
 * - 深色：炭黑油墨 + 亮锈红，夜间不刺眼
 * - 标题走衬线体，标签/ID 走等宽体，避免默认无衬线的"模板感"
 */
@Composable
fun SasaBoxTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) InkScheme else PaperScheme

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

/** 浅色：纸张。 */
val PaperScheme = lightColorScheme(
    primary = Rust,
    onPrimary = Color(0xFFFFF8F4),
    primaryContainer = RustWash,
    onPrimaryContainer = RustInk,
    inversePrimary = RustBright,

    secondary = Slate,
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = SlateWash,
    onSecondaryContainer = SlateInk,

    tertiary = Brass,
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = BrassWash,
    onTertiaryContainer = BrassInk,

    background = Paper,
    onBackground = Ink,
    surface = PaperRaised,
    onSurface = Ink,
    surfaceVariant = PaperShade,
    onSurfaceVariant = InkSoft,
    surfaceTint = Rust,

    surfaceDim = Color(0xFFDCD5C7),
    surfaceBright = PaperRaised,
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF8F3E9),
    surfaceContainer = Color(0xFFF1EADF),
    surfaceContainerHigh = Color(0xFFEAE3D6),
    surfaceContainerHighest = Color(0xFFE4DCCE),

    outline = Color(0xFF7E7466),
    outlineVariant = Color(0xFFCFC6B7),

    error = Color(0xFFB3261E),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFF9DEDC),
    onErrorContainer = Color(0xFF410E0B),

    scrim = Color(0xFF000000),
    inverseSurface = Color(0xFF322E28),
    inverseOnSurface = Color(0xFFF6F0E6),
)

/** 深色：油墨。 */
val InkScheme = darkColorScheme(
    primary = RustBright,
    onPrimary = RustInkDeep,
    primaryContainer = RustDeep,
    onPrimaryContainer = RustWash,
    inversePrimary = Rust,

    secondary = Color(0xFFB7C5B9),
    onSecondary = Color(0xFF23302A),
    secondaryContainer = Color(0xFF39463F),
    onSecondaryContainer = Color(0xFFD3E1D6),

    tertiary = Color(0xFFDCC38C),
    onTertiary = Color(0xFF3B2F0D),
    tertiaryContainer = Color(0xFF53451C),
    onTertiaryContainer = Color(0xFFF9E3B7),

    background = InkNight,
    onBackground = PaperInk,
    surface = InkNightRaised,
    onSurface = PaperInk,
    surfaceVariant = Color(0xFF49443B),
    onSurfaceVariant = Color(0xFFCDC5B6),
    surfaceTint = RustBright,

    surfaceDim = InkNight,
    surfaceBright = Color(0xFF39352E),
    surfaceContainerLowest = Color(0xFF0D0B08),
    surfaceContainerLow = Color(0xFF1C1915),
    surfaceContainer = Color(0xFF201D18),
    surfaceContainerHigh = Color(0xFF2B2722),
    surfaceContainerHighest = Color(0xFF36322B),

    outline = Color(0xFF988F7F),
    outlineVariant = Color(0xFF49443B),

    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),

    scrim = Color(0xFF000000),
    inverseSurface = PaperInk,
    inverseOnSurface = Color(0xFF322E28),
)

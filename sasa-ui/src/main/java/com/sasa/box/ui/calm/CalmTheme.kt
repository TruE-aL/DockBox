package com.sasa.box.ui.calm

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Calm 主题令牌（移植自 Breeze lib/ui/theme/calm_theme.dart，MPL-2.0）。
 *
 * 视觉语言：面分层 bg → surface → surface2、低饱和强调色、三级文字灰阶、
 * 细边框 + 轻阴影、克制的按压动效；AMOLED 只压 bg，浮层保留极夜蓝灰。
 *
 * Portions derived from Breeze (MPL-2.0) and Mihon (Apache-2.0).
 */

enum class CalmSeed(val key: String, val label: String, val swatch: Color) {
    Sky("sky", "晴空", Color(0xFF2B8CEE)),
    Mint("mint", "薄荷", Color(0xFF18A883)),
    Coral("coral", "珊瑚", Color(0xFFE86655)),
    Tangerine("tangerine", "柑橘", Color(0xFFE5811C)),
    Iris("iris", "鸢尾", Color(0xFF675FEA)),
    Sakura("sakura", "樱粉", Color(0xFFDC5788)),
    ;

    companion object {
        fun fromKey(key: String?): CalmSeed =
            entries.firstOrNull { it.key.equals(key?.trim(), ignoreCase = true) } ?: Sky
    }
}

enum class CalmDensity(val key: String, val label: String) {
    Compact("compact", "Compact"),
    Comfortable("comfortable", "Comfortable"),
    ;

    companion object {
        fun fromKey(key: String?): CalmDensity =
            entries.firstOrNull { it.key.equals(key?.trim(), ignoreCase = true) } ?: Compact
    }
}

@Immutable
data class SeedPalette(
    val bg: Color,
    val surface2: Color,
    val accent: Color,
    val accentFg: Color,
)

@Immutable
data class CalmShadowLayer(
    val color: Color,
    val blur: Dp,
    val offsetY: Dp,
)

@Immutable
data class CalmColors(
    val bg: Color,
    val surface: Color,
    val surface2: Color,
    val surfaceHover: Color,
    val border: Color,
    val borderStrong: Color,
    val text: Color,
    val text2: Color,
    val text3: Color,
    val accent: Color,
    val accentFg: Color,
    val accentSoft: Color,
    val accentBorder: Color,
    val success: Color,
    val successSoft: Color,
    val warning: Color,
    val warningSoft: Color,
    val danger: Color,
    val dangerSoft: Color,
    val shadowColor: Color,
    val density: CalmDensity,
    val isDark: Boolean,
    /** 危险色按钮上的文字色：浅色用白，深色按与 danger 的对比度选择深墨/白。 */
    val onDanger: Color = Color.White,
    /** 视频/图片阅读画布底色（命名令牌，替代主 UI 中直接写 Color.Black/White）。 */
    val mediaCanvas: Color = Color.Black,
    val onMediaCanvas: Color = Color.White,
) {
    val isCompact: Boolean get() = density == CalmDensity.Compact
    val rowVPadding: Dp get() = if (isCompact) 8.dp else 11.dp
    val shadowSm: List<CalmShadowLayer>
        get() = listOf(
            CalmShadowLayer(shadowColor.copy(alpha = if (isDark) 0.10f else 0.045f), 10.dp, 2.dp),
            CalmShadowLayer(shadowColor.copy(alpha = if (isDark) 0.08f else 0.03f), 3.dp, 1.dp),
        )
    val shadowMd: List<CalmShadowLayer>
        get() = listOf(
            CalmShadowLayer(shadowColor.copy(alpha = if (isDark) 0.24f else 0.11f), 28.dp, 10.dp),
            CalmShadowLayer(shadowColor.copy(alpha = if (isDark) 0.16f else 0.05f), 8.dp, 2.dp),
        )

    companion object {
        fun resolve(
            dark: Boolean,
            seed: CalmSeed = CalmSeed.Sky,
            seedColor: Color? = null,
            amoled: Boolean = false,
            density: CalmDensity = CalmDensity.Compact,
        ): CalmColors {
            val palette = resolvePalette(seed, dark, seedColor)
            val monochrome = dark && amoled
            val bg = if (monochrome) Color.Black else palette.bg
            val surface = when {
                monochrome -> Color(0xFF10131A)
                dark -> Color(0xFF1B202E)
                else -> Color.White
            }
            val surface2 = if (monochrome) Color(0xFF191E2A) else palette.surface2
            if (dark) {
                return CalmColors(
                    bg = bg,
                    surface = surface,
                    surface2 = surface2,
                    surfaceHover = Color.White.copy(alpha = 0.06f).compositeOver(surface2),
                    border = Color.White.copy(alpha = 0.07f),
                    borderStrong = Color.White.copy(alpha = 0.14f),
                    text = Color(0xFFF1F5F9),
                    text2 = Color(0xFFA5B4CB),
                    text3 = Color(0xFF6E7F99),
                    accent = palette.accent,
                    accentFg = palette.accentFg,
                    accentSoft = palette.accent.copy(alpha = 0.16f),
                    accentBorder = palette.accent.copy(alpha = 0.30f),
                    success = Color(0xFF4ADE80),
                    successSoft = Color(0xFF4ADE80).copy(alpha = 0.15f),
                    warning = Color(0xFFFBBF24),
                    warningSoft = Color(0xFFFBBF24).copy(alpha = 0.16f),
                    danger = Color(0xFFFB7185),
                    dangerSoft = Color(0xFFFB7185).copy(alpha = 0.16f),
                    shadowColor = Color.Black,
                    density = density,
                    isDark = true,
                    onDanger = onDangerColor(Color(0xFFFB7185), dark = true),
                )
            }
            return CalmColors(
                bg = bg,
                surface = surface,
                surface2 = surface2,
                surfaceHover = Color(0xFF0F172A).copy(alpha = 0.045f).compositeOver(surface2),
                border = Color(0xFF0F172A).copy(alpha = 0.06f),
                borderStrong = Color(0xFF0F172A).copy(alpha = 0.12f),
                text = Color(0xFF1E293B),
                text2 = Color(0xFF52627A),
                text3 = Color(0xFF8C9BB0),
                accent = palette.accent,
                accentFg = palette.accentFg,
                accentSoft = palette.accent.copy(alpha = 0.11f),
                accentBorder = palette.accent.copy(alpha = 0.24f),
                success = Color(0xFF10B981),
                successSoft = Color(0xFF10B981).copy(alpha = 0.12f),
                warning = Color(0xFFD97706),
                warningSoft = Color(0xFFF59E0B).copy(alpha = 0.15f),
                danger = Color(0xFFE11D48),
                dangerSoft = Color(0xFFF43F5E).copy(alpha = 0.12f),
                shadowColor = Color(0xFF0F172A),
                density = density,
                isDark = false,
                onDanger = onDangerColor(Color(0xFFE11D48), dark = false),
            )
        }

        internal fun resolvePalette(
            seed: CalmSeed,
            dark: Boolean,
            seedColor: Color?,
        ): SeedPalette {
            if (seedColor == null) return seedTokens(seed, dark)
            CalmSeed.entries.firstOrNull { it.swatch.toArgb() == seedColor.toArgb() }?.let {
                return seedTokens(it, dark)
            }
            return deriveSeedTokens(seedColor, dark)
        }

        /** 六套人工精调预设，禁止用公式替代。 */
        internal fun seedTokens(seed: CalmSeed, dark: Boolean): SeedPalette = when (seed) {
            CalmSeed.Sky -> if (dark) {
                SeedPalette(Color(0xFF131823), Color(0xFF232B3E), Color(0xFF68B5FF), Color(0xFF0B1929))
            } else {
                SeedPalette(Color(0xFFF6F9FD), Color(0xFFEDF3FA), Color(0xFF2B8CEE), Color.White)
            }
            CalmSeed.Mint -> if (dark) {
                SeedPalette(Color(0xFF121B1A), Color(0xFF20302E), Color(0xFF4FD8B2), Color(0xFF0A1F19))
            } else {
                SeedPalette(Color(0xFFF5FBF9), Color(0xFFEAF5F1), Color(0xFF18A883), Color.White)
            }
            CalmSeed.Coral -> if (dark) {
                SeedPalette(Color(0xFF1D1517), Color(0xFF312327), Color(0xFFFF9688), Color(0xFF29100D))
            } else {
                SeedPalette(Color(0xFFFDF8F7), Color(0xFFF9EFEA), Color(0xFFE86655), Color.White)
            }
            CalmSeed.Tangerine -> if (dark) {
                SeedPalette(Color(0xFF1C1712), Color(0xFF30271E), Color(0xFFFFB562), Color(0xFF261706))
            } else {
                SeedPalette(Color(0xFFFDF9F4), Color(0xFFF8F1E7), Color(0xFFE5811C), Color.White)
            }
            CalmSeed.Iris -> if (dark) {
                SeedPalette(Color(0xFF151624), Color(0xFF25273D), Color(0xFFA19BFF), Color(0xFF13112B))
            } else {
                SeedPalette(Color(0xFFF7F7FE), Color(0xFFEFEFFA), Color(0xFF675FEA), Color.White)
            }
            CalmSeed.Sakura -> if (dark) {
                SeedPalette(Color(0xFF1D141A), Color(0xFF31212B), Color(0xFFFF92B9), Color(0xFF290D18))
            } else {
                SeedPalette(Color(0xFFFDF7FA), Color(0xFFF9EEF3), Color(0xFFDC5788), Color.White)
            }
        }

        /**
         * 任意主色派生：保留色相，只钳制饱和度与亮度（只压上限不拉高饱和），
         * 低饱和/灰主色保持中性。规则逐项对应 Breeze _deriveTokens。
         */
        internal fun deriveSeedTokens(seedColor: Color, dark: Boolean): SeedPalette {
            val (h, s, l) = rgbToHsl(seedColor)
            if (dark) {
                val accent = hslToColor(h, s.coerceIn(0f, 0.62f), l.coerceIn(0.66f, 0.74f))
                val accentFg = hslToColor(h, (s * 0.7f).coerceIn(0f, 0.55f), 0.12f)
                return SeedPalette(
                    bg = accent.copy(alpha = 0.06f).compositeOver(Color(0xFF131720)),
                    surface2 = accent.copy(alpha = 0.09f).compositeOver(Color(0xFF212736)),
                    accent = accent,
                    accentFg = accentFg,
                )
            }
            val accent = hslToColor(h, s.coerceIn(0f, 0.72f), l.coerceIn(0.42f, 0.50f))
            val useDarkFg = accent.luminance() >= 0.52f
            return SeedPalette(
                bg = accent.copy(alpha = 0.04f).compositeOver(Color.White),
                surface2 = accent.copy(alpha = 0.09f).compositeOver(Color.White),
                accent = accent,
                accentFg = if (useDarkFg) Color(0xFF0B1929) else Color.White,
            )
        }
    }
}

/** 浅色固定白字；深色按 WCAG 对比度在深墨与白之间选择更清晰的一个。 */
internal fun onDangerColor(danger: Color, dark: Boolean): Color {
    if (!dark) return Color.White
    val darkInk = Color(0xFF2A0B12)
    val lightInk = Color.White
    fun contrast(a: Color, b: Color): Float {
        val l1 = maxOf(a.luminance(), b.luminance())
        val l2 = minOf(a.luminance(), b.luminance())
        return (l1 + 0.05f) / (l2 + 0.05f)
    }
    return if (contrast(danger, darkInk) >= contrast(danger, lightInk)) darkInk else lightInk
}

/** sRGB ↔ HSL（与 Flutter HSLColor 语义一致）。 */
internal fun rgbToHsl(color: Color): Triple<Float, Float, Float> {
    val r = color.red
    val g = color.green
    val b = color.blue
    val max = maxOf(r, g, b)
    val min = minOf(r, g, b)
    val l = (max + min) / 2f
    if (max == min) return Triple(0f, 0f, l)
    val d = max - min
    val s = if (l > 0.5f) d / (2f - max - min) else d / (max + min)
    val h = when (max) {
        r -> ((g - b) / d + if (g < b) 6f else 0f)
        g -> ((b - r) / d + 2f)
        else -> ((r - g) / d + 4f)
    } / 6f
    return Triple(h, s, l)
}

internal fun hslToColor(hue: Float, saturation: Float, lightness: Float): Color {
    val h = ((hue % 1f) + 1f) % 1f
    if (saturation == 0f) return Color(lightness, lightness, lightness, 1f)
    val q = if (lightness < 0.5f) {
        lightness * (1f + saturation)
    } else {
        lightness + saturation - lightness * saturation
    }
    val p = 2f * lightness - q
    fun channel(tIn: Float): Float {
        var t = tIn
        if (t < 0f) t += 1f
        if (t > 1f) t -= 1f
        return when {
            t < 1f / 6f -> p + (q - p) * 6f * t
            t < 1f / 2f -> q
            t < 2f / 3f -> p + (q - p) * (2f / 3f - t) * 6f
            else -> p
        }
    }
    return Color(channel(h + 1f / 3f), channel(h), channel(h - 1f / 3f), 1f)
}

fun parseCalmColor(hex: String?): Color? {
    val raw = hex?.trim()?.removePrefix("#") ?: return null
    if (raw.length != 6 && raw.length != 8) return null
    val value = raw.toLongOrNull(16) ?: return null
    return if (raw.length == 6) {
        Color((0xFF000000L or value).toInt())
    } else {
        Color(value.toInt())
    }
}

@Immutable
data class CalmMetrics(
    val density: CalmDensity,
    val rowVPadding: Dp,
    val buttonHeight: Dp,
    val iconButtonSize: Dp,
    val chipHeight: Dp,
    val inputHeight: Dp,
)

val LocalCalmColors = staticCompositionLocalOf<CalmColors> {
    CalmColors.resolve(dark = false, seed = CalmSeed.Sky)
}

val LocalCalmMetrics = staticCompositionLocalOf {
    CalmMetrics(
        density = CalmDensity.Compact,
        rowVPadding = 8.dp,
        buttonHeight = 48.dp,
        iconButtonSize = 48.dp,
        chipHeight = 36.dp,
        inputHeight = 48.dp,
    )
}

object Calm {
    val colors: CalmColors
        @Composable @ReadOnlyComposable get() = LocalCalmColors.current

    val metrics: CalmMetrics
        @Composable @ReadOnlyComposable get() = LocalCalmMetrics.current
}

object CalmShapes {
    val card = RoundedCornerShape(16.dp)
    val button = RoundedCornerShape(12.dp)
    val input = RoundedCornerShape(12.dp)
    val dialog = RoundedCornerShape(20.dp)
    val sheet = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    val cover = RoundedCornerShape(12.dp)
    val coverSmall = RoundedCornerShape(8.dp)
    val tooltip = RoundedCornerShape(10.dp)
}

object CalmMotion {
    const val FAST_MS = 150
    const val STANDARD_MS = 200
    const val SLOW_MS = 250
    const val PRESS_SCALE = 0.98f
}

val CalmTypography = Typography(
    headlineSmall = TextStyle(
        fontSize = 24.sp,
        lineHeight = 32.sp,
        fontWeight = FontWeight.W600,
        letterSpacing = (-0.2).sp,
    ),
    titleLarge = TextStyle(
        fontSize = 22.sp,
        lineHeight = 28.sp,
        fontWeight = FontWeight.W600,
        letterSpacing = (-0.2).sp,
    ),
    titleMedium = TextStyle(
        fontSize = 16.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.W600,
    ),
    titleSmall = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.W600,
    ),
    bodyLarge = TextStyle(
        fontSize = 16.sp,
        lineHeight = 23.sp,
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    bodySmall = TextStyle(
        fontSize = 12.sp,
        lineHeight = 17.sp,
    ),
    labelLarge = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.W500,
    ),
    labelMedium = TextStyle(
        fontSize = 13.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.Medium,
    ),
    labelSmall = TextStyle(
        fontSize = 11.sp,
        lineHeight = 15.sp,
        fontWeight = FontWeight.Medium,
    ),
)

internal val CalmMaterialShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

internal fun CalmColors.toColorScheme(): ColorScheme {
    val base = if (isDark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = accent,
        onPrimary = accentFg,
        primaryContainer = accentSoft,
        onPrimaryContainer = accent,
        secondary = accent,
        onSecondary = accentFg,
        secondaryContainer = accentSoft,
        onSecondaryContainer = accent,
        tertiary = warning,
        onTertiary = if (isDark) Color(0xFF261706) else Color.White,
        tertiaryContainer = warningSoft,
        onTertiaryContainer = warning,
        background = bg,
        onBackground = text,
        surface = surface,
        onSurface = text,
        surfaceVariant = surface2,
        onSurfaceVariant = text2,
        outline = borderStrong,
        outlineVariant = border,
        error = danger,
        onError = Color.White,
        errorContainer = dangerSoft,
        onErrorContainer = danger,
        surfaceContainerLowest = bg,
        surfaceContainerLow = surface,
        surfaceContainer = surface,
        surfaceContainerHigh = surface2,
        surfaceContainerHighest = surfaceHover,
        surfaceBright = surface,
        surfaceDim = bg,
        surfaceTint = accent,
        inverseSurface = text,
        inverseOnSurface = bg,
        inversePrimary = accentFg,
        scrim = shadowColor,
    )
}

@Composable
fun CalmTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    seed: CalmSeed = CalmSeed.Sky,
    seedColor: Color? = null,
    amoled: Boolean = false,
    density: CalmDensity = CalmDensity.Compact,
    content: @Composable () -> Unit,
) {
    val colors = CalmColors.resolve(
        dark = darkTheme,
        seed = seed,
        seedColor = seedColor,
        amoled = amoled,
        density = density,
    )
    val metrics = CalmMetrics(
        density = density,
        rowVPadding = colors.rowVPadding,
        buttonHeight = 48.dp,
        iconButtonSize = 48.dp,
        chipHeight = 36.dp,
        inputHeight = 48.dp,
    )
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

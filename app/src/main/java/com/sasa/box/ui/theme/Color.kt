package com.sasa.box.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.SelectableChipColors
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// DockBox 调色板。命名按"材料"而不是按 Material 角色，
// 角色映射统一放在 Theme.kt 里，换色时只动这一个文件。

/** 锈红：品牌主色。 */
internal val Rust = Color(0xFFB23A1F)

/** 亮锈红：深色底上的主色，浅色调高亮度保证对比度。 */
internal val RustBright = Color(0xFFE9895F)

/** 锈红淡洗：容器色。 */
internal val RustWash = Color(0xFFF3D9CD)

/** 锈红墨：容器上的文字。 */
internal val RustInk = Color(0xFF3C1408)

internal val RustDeep = Color(0xFF6E2A12)

internal val RustInkDeep = Color(0xFF4A1503)

/** 石板绿：次要色，用在"已启用/已安装"这类正向状态。 */
internal val Slate = Color(0xFF4B5A50)

internal val SlateWash = Color(0xFFDCE5DD)

internal val SlateInk = Color(0xFF141E17)

/** 黄铜：第三色，用在版本号、徽标这类点缀。 */
internal val Brass = Color(0xFF8A6A2F)

internal val BrassWash = Color(0xFFF1E2C2)

internal val BrassInk = Color(0xFF2A1F05)

/** 纸张 / 油墨中性色。 */
internal val Paper = Color(0xFFF5F0E6)

internal val PaperRaised = Color(0xFFFBF7EF)

internal val PaperShade = Color(0xFFE6DFD2)

internal val PaperInk = Color(0xFFEAE3D7)

internal val Ink = Color(0xFF1E1B16)

internal val InkSoft = Color(0xFF4F463C)

internal val InkNight = Color(0xFF14120E)

internal val InkNightRaised = Color(0xFF191713)

/** 状态色：给插件列表的"启用中"指示灯用。 */
val SuccessGreen: Color = Color(0xFF3F7D57)

@Composable
fun ColorScheme.filterChipColors(containerColor: Color = Color.Transparent): SelectableChipColors =
    FilterChipDefaults.filterChipColors(
        containerColor = containerColor,
        selectedContainerColor = primaryContainer,
        selectedLabelColor = onPrimaryContainer,
    )

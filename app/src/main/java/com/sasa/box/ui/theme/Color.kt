package com.sasa.box.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.SelectableChipColors
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * 旧主题颜色入口保留为 Calm 令牌的薄转发，页面不要再从此处取色。
 * 所有语义色统一使用 com.sasa.box.ui.calm.Calm.colors。
 */
@Deprecated("Use Calm.colors instead")
val SeedRed: Color = Color(0xFFE11D48)

@Deprecated("Use Calm.colors instead")
val SuccessGreen: Color = Color(0xFF10B981)

val ColorScheme.cardContainer: Color
    get() = surfaceContainer

@Composable
fun ColorScheme.filterChipColors(containerColor: Color = Color.Transparent): SelectableChipColors =
    FilterChipDefaults.filterChipColors(
        containerColor = containerColor,
        selectedContainerColor = primaryContainer,
        selectedLabelColor = onPrimaryContainer,
    )

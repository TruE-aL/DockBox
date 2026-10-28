package com.sasa.box.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.SelectableChipColors
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** AVBox 的默认种子色：红色。Android 12 以下用它生成同款调色板。 */
val SeedRed: Color = Color(0xFFD02020)

val ColorScheme.cardContainer: Color
    get() = surfaceBright

val SuccessGreen: Color = Color(0xFF4CAF50)

fun ColorScheme.toPureBlack(): ColorScheme = copy(
    background = Color.Black,
    surface = Color.Black,
    surfaceDim = Color.Black,
    surfaceContainerLowest = Color.Black,
    surfaceContainer = Color.Black,
    surfaceContainerLow = Color(0xFF060606),
    surfaceContainerHigh = Color(0xFF0B0B0B),
    surfaceContainerHighest = Color(0xFF121212),
    surfaceBright = Color(0xFF141414),
    surfaceVariant = Color(0xFF1A1A1A),
    surfaceTint = Color.Black,
)

@Composable
fun ColorScheme.filterChipColors(containerColor: Color = Color.Transparent): SelectableChipColors =
    FilterChipDefaults.filterChipColors(
        containerColor = containerColor,
        selectedContainerColor = primaryContainer,
        selectedLabelColor = onPrimaryContainer,
    )

package com.sasa.box.ui.calm

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp

/** 六套种子 × 浅/深/AMOLED 色板预览（供 U0 视觉评审）。 */
@Preview(name = "Seeds Light", widthDp = 360, heightDp = 320, showBackground = true, backgroundColor = 0xFFF6F9FD)
@Composable
private fun CalmSeedsLightPreview() {
    SeedGallery(dark = false, amoled = false)
}

@Preview(name = "Seeds Dark", widthDp = 360, heightDp = 320, showBackground = true, backgroundColor = 0xFF131823)
@Composable
private fun CalmSeedsDarkPreview() {
    SeedGallery(dark = true, amoled = false)
}

@Preview(name = "Seeds AMOLED", widthDp = 360, heightDp = 320, showBackground = true, backgroundColor = 0xFF000000)
@Composable
private fun CalmSeedsAmoledPreview() {
    SeedGallery(dark = true, amoled = true)
}

@Composable
private fun SeedGallery(dark: Boolean, amoled: Boolean) {
    Column(
        Modifier.fillMaxSize().background(if (dark) CalmColors.resolve(true, CalmSeed.Sky, amoled = amoled).bg else CalmColors.resolve(false).bg)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        CalmSeed.entries.forEach { seed ->
            val colors = CalmColors.resolve(dark = dark, seed = seed, amoled = amoled)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(28.dp).background(colors.accent, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("A", color = colors.accentFg)
                }
                Box(
                    Modifier.padding(start = 8.dp, end = 8.dp).size(28.dp).background(colors.surface2, CircleShape),
                )
                Text(
                    text = "${seed.label}  ${colors.accent}",
                    color = colors.text,
                )
            }
        }
    }
}

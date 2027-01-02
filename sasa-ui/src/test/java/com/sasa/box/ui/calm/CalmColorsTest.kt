package com.sasa.box.ui.calm

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CalmColorsTest {

    @Test
    fun `presets keep hand tuned values`() {
        val skyLight = CalmColors.resolve(dark = false, seed = CalmSeed.Sky)
        assertEquals(Color(0xFFF6F9FD), skyLight.bg)
        assertEquals(Color(0xFFEDF3FA), skyLight.surface2)
        assertEquals(Color(0xFF2B8CEE), skyLight.accent)
        assertEquals(Color.White, skyLight.accentFg)
        assertEquals(Color(0xFF1E293B), skyLight.text)
        assertEquals(Color(0xFF52627A), skyLight.text2)

        val coralDark = CalmColors.resolve(dark = true, seed = CalmSeed.Coral)
        assertEquals(Color(0xFF1D1517), coralDark.bg)
        assertEquals(Color(0xFF312327), coralDark.surface2)
        assertEquals(Color(0xFFFF9688), coralDark.accent)
        assertEquals(Color(0xFF29100D), coralDark.accentFg)
        assertEquals(Color(0xFF1B202E), coralDark.surface)
    }

    @Test
    fun `amoled only compresses bg while surfaces keep night blue gray`() {
        val amoled = CalmColors.resolve(dark = true, seed = CalmSeed.Sky, amoled = true)
        assertEquals(Color.Black, amoled.bg)
        assertEquals(Color(0xFF10131A), amoled.surface)
        assertEquals(Color(0xFF191E2A), amoled.surface2)
        assertFalse(amoled.surface == Color.Black)
        assertFalse(amoled.surface2 == Color.Black)

        val lightIgnored = CalmColors.resolve(dark = false, seed = CalmSeed.Sky, amoled = true)
        assertTrue(lightIgnored.bg != Color.Black)
    }

    @Test
    fun `arbitrary color derivation clamps saturation and lightness`() {
        // 高饱和红：深色 accent 饱和度压到 <= 0.62，亮度落在 0.66..0.74
        val hotRed = Color(0xFFFF0000)
        val derivedDark = CalmColors.deriveSeedTokens(hotRed, dark = true)
        val (_, sDark, lDark) = rgbToHsl(derivedDark.accent)
        assertTrue("s=$sDark", sDark <= 0.621f)
        assertTrue("l=$lDark", lDark in 0.659f..0.741f)

        // 浅色 accent：饱和度 <= 0.72，亮度 0.42..0.50
        val derivedLight = CalmColors.deriveSeedTokens(hotRed, dark = false)
        val (_, sLight, lLight) = rgbToHsl(derivedLight.accent)
        assertTrue("s=$sLight", sLight <= 0.721f)
        assertTrue("l=$lLight", lLight in 0.419f..0.501f)
    }

    @Test
    fun `gray seeds stay neutral and light accent contrast switches ink foreground`() {
        val gray = Color(0xFF808080)
        val darkTokens = CalmColors.deriveSeedTokens(gray, dark = true)
        val (_, sat, _) = rgbToHsl(darkTokens.accent)
        assertTrue("gray seed must stay near neutral, sat=$sat", sat <= 0.01f)

        // 极亮黄主色在浅色下切深墨字
        val brightYellow = Color(0xFFFFF176)
        val lightTokens = CalmColors.deriveSeedTokens(brightYellow, dark = false)
        assertTrue(lightTokens.accent.luminance() >= 0.52f)
        assertEquals(Color(0xFF0B1929), lightTokens.accentFg)
    }

    @Test
    fun `seed matching preset color reuses tuned preset`() {
        val palette = CalmColors.resolvePalette(
            seed = CalmSeed.Mint,
            dark = false,
            seedColor = CalmSeed.Iris.swatch,
        )
        assertEquals(Color(0xFFF7F7FE), palette.bg)
        assertEquals(Color(0xFF675FEA), palette.accent)
    }

    @Test
    fun `density changes row vertical padding`() {
        val compact = CalmColors.resolve(false, density = CalmDensity.Compact)
        val comfortable = CalmColors.resolve(false, density = CalmDensity.Comfortable)
        assertEquals(8f, compact.rowVPadding.value)
        assertEquals(11f, comfortable.rowVPadding.value)
    }
}

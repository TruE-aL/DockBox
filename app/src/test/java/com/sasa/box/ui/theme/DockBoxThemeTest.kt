package com.sasa.box.ui.theme

import android.app.Application
import android.graphics.Color as AndroidColor
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.toArgb
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class DockBoxThemeTest {

    @Test
    fun `wallpaper on pre-S returns plain material3 default scheme`() {
        // 通过内部可测入口验证低版本分支逻辑（SDK_INT 在 Robolectric SDK 30 下走默认方案）。
        val context = ApplicationProvider.getApplicationContext<Application>()
        assertEquals(
            lightColorScheme().primary,
            resolveDockBoxSchemeForTest(context, source = "wallpaper", customAccent = "", darkTheme = false, sdkInt = 30).primary,
        )
        assertEquals(
            darkColorScheme().primary,
            resolveDockBoxSchemeForTest(context, source = "wallpaper", customAccent = "", darkTheme = true, sdkInt = 30).primary,
        )
    }

    @Test
    fun `custom valid seed hue matches input within tolerance`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val scheme = resolveDockBoxSchemeForTest(
            context,
            source = "custom",
            customAccent = "#D9463E",
            darkTheme = false,
            sdkInt = 34,
        )
        val inputHue = hueOf(AndroidColor.parseColor("#D9463E"))
        val outputHue = hueOf(scheme.primary.toArgb())
        val diff = abs(inputHue - outputHue).let { minOf(it, 360f - it) }
        assertTrue("input=$inputHue output=$outputHue diff=$diff", diff <= 15f)
    }

    @Test
    fun `custom invalid seed falls back to wallpaper path`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val invalid = resolveDockBoxSchemeForTest(context, "custom", "#12345", darkTheme = false, sdkInt = 30)
        val wallpaper = resolveDockBoxSchemeForTest(context, "wallpaper", "", darkTheme = false, sdkInt = 30)
        assertEquals(wallpaper.primary, invalid.primary)
    }

    @Test
    fun `legacy iris maps to wallpaper`() {
        assertEquals("wallpaper", UiSettings.sanitizeThemeSource("iris"))
        assertEquals("wallpaper", UiSettings.DEFAULT_THEME_SOURCE)
    }

    @Test
    fun `plugin theme snapshot mirrors material3 color roles`() {
        val scheme = resolveDockBoxScheme(
            context = ApplicationProvider.getApplicationContext(),
            source = "custom",
            customAccent = "#2B8CEE",
            darkTheme = true,
            pureBlack = true,
            sdkInt = 34,
        )
        val snapshot = scheme.toPluginThemeSnapshot(dark = true, amoled = true)
        assertTrue(snapshot.isDark)
        assertTrue(snapshot.isAmoled)
        assertEquals(scheme.primary.toArgb(), snapshot.primaryArgb)
        assertEquals(scheme.onPrimary.toArgb(), snapshot.onPrimaryArgb)
        assertEquals(scheme.surface.toArgb(), snapshot.surfaceArgb)
        assertEquals(scheme.onSurface.toArgb(), snapshot.onSurfaceArgb)
        assertEquals(scheme.surfaceContainer.toArgb(), snapshot.surfaceContainerArgb)
        assertEquals(scheme.error.toArgb(), snapshot.errorArgb)
        assertEquals(scheme.scrim.toArgb(), snapshot.scrimArgb)
    }

    private fun hueOf(argb: Int): Float {
        val hsv = FloatArray(3)
        AndroidColor.colorToHSV(argb, hsv)
        return hsv[0]
    }
}

package com.sasa.box.backup

import com.google.gson.Gson
import com.sasa.box.ui.theme.UiSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 旧备份缺省 Calm 字段时仍能解析，并在应用时回落默认值。 */
class BackupCalmSettingsTest {

    @Test
    fun `old backup settings without calm fields parse and fall back to defaults`() {
        val oldJson = """
            {
              "marketIndexUrls": ["https://example.com/market.json"],
              "dynamicColor": false,
              "pureBlack": true,
              "edgeOnlyPageSwipe": false,
              "sidebarOrder": "general,market"
            }
        """.trimIndent()
        val parsed = Gson().fromJson(oldJson, BackupSettings::class.java)
        assertEquals(listOf("https://example.com/market.json"), parsed.marketIndexUrls)
        assertNull(parsed.themeSource)
        assertNull(parsed.density)
        assertNull(parsed.customAccent)
        assertNull(parsed.libraryLayout)
        // 旧备份缺主题字段时不覆盖现有安装值；已有安装的默认主题源为 wallpaper。
        assertEquals("wallpaper", UiSettings.sanitizeThemeSource(parsed.themeSource ?: "wallpaper"))
        assertEquals(UiSettings.DEFAULT_DENSITY, UiSettings.sanitizeDensity(parsed.density))
        assertEquals(
            UiSettings.DEFAULT_LIBRARY_LAYOUT,
            UiSettings.sanitizeLibraryLayout(parsed.libraryLayout),
        )
    }

    @Test
    fun `old backup with dynamicColor false and missing themeSource restores wallpaper`() {
        val oldJson = """
            {
              "dynamicColor": false,
              "pureBlack": false,
              "edgeOnlyPageSwipe": false
            }
        """.trimIndent()
        val parsed = Gson().fromJson(oldJson, BackupSettings::class.java)
        assertNull(parsed.themeSource)
        // 旧备份缺 themeSource 时保留现有安装值（已有安装默认 wallpaper）；
        // 旧 dynamicColor=false 不再影响主题源。
        val resolved = UiSettings.sanitizeThemeSource(parsed.themeSource ?: "wallpaper")
        assertEquals("wallpaper", resolved)
        UiSettings.applyBackup(
            dynamicColor = parsed.dynamicColor,
            pureBlack = parsed.pureBlack,
            edgeOnlyPageSwipe = parsed.edgeOnlyPageSwipe,
            themeSource = resolved,
            density = UiSettings.DEFAULT_DENSITY,
            libraryLayout = UiSettings.DEFAULT_LIBRARY_LAYOUT,
        )
        assertEquals("wallpaper", UiSettings.themeSource)
    }

    @Test
    fun `new backup settings round trip calm fields`() {
        val original = BackupSettings(
            themeSource = "iris",
            customAccent = "#123456",
            density = "comfortable",
            libraryLayout = "list",
        )
        val gson = Gson()
        val restored = gson.fromJson(gson.toJson(original), BackupSettings::class.java)
        assertEquals("iris", restored.themeSource)
        assertEquals("#123456", restored.customAccent)
        assertEquals("comfortable", restored.density)
        assertEquals("list", restored.libraryLayout)
    }

    @Test
    fun `invalid theme source custom accent density and layout fall back safely`() {
        assertEquals("sky", UiSettings.sanitizeThemeSource("not-a-seed"))
        assertEquals("wallpaper", UiSettings.sanitizeThemeSource("system"))
        assertEquals("wallpaper", UiSettings.sanitizeThemeSource(null, fallback = "wallpaper"))
        assertEquals("mint", UiSettings.sanitizeThemeSource("  MINT "))
        assertEquals("", UiSettings.sanitizeCustomAccent("not-a-color"))
        assertEquals("#2B8CEE", UiSettings.sanitizeCustomAccent("2b8cee"))
        assertEquals("", UiSettings.sanitizeCustomAccent("#12345"))
        assertEquals("compact", UiSettings.sanitizeDensity("weird"))
        assertEquals("comfortable", UiSettings.sanitizeLibraryLayout("weird"))
        assertEquals("list", UiSettings.sanitizeLibraryLayout("LIST"))
    }
}

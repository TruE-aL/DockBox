package com.sasa.box.backup

import com.google.gson.Gson
import com.sasa.box.ui.theme.UiSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 旧备份字段兼容：缺失主题字段回落默认；旧种子/density 归一化或忽略。 */
class BackupUiSettingsTest {

    @Test
    fun `old backup settings without theme fields parse and fall back to defaults`() {
        val oldJson = """
            {
              "marketIndexUrls": ["https://example.com/market.json"],
              "dynamicColor": false,
              "pureBlack": true,
              "edgeOnlyPageSwipe": false,
              "sidebarOrder": "general,market",
              "density": "compact"
            }
        """.trimIndent()
        val parsed = Gson().fromJson(oldJson, BackupSettings::class.java)
        assertEquals(listOf("https://example.com/market.json"), parsed.marketIndexUrls)
        assertNull(parsed.themeSource)
        assertNull(parsed.customAccent)
        assertNull(parsed.libraryLayout)
        assertEquals("wallpaper", UiSettings.sanitizeThemeSource(parsed.themeSource ?: "wallpaper"))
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
        val resolved = UiSettings.sanitizeThemeSource(parsed.themeSource ?: "wallpaper")
        assertEquals("wallpaper", resolved)
        UiSettings.applyBackup(
            dynamicColor = parsed.dynamicColor,
            pureBlack = parsed.pureBlack,
            edgeOnlyPageSwipe = parsed.edgeOnlyPageSwipe,
            themeSource = resolved,
            libraryLayout = UiSettings.DEFAULT_LIBRARY_LAYOUT,
        )
        assertEquals("wallpaper", UiSettings.themeSource)
    }

    @Test
    fun `new backup settings round trip theme fields`() {
        val original = BackupSettings(
            themeSource = "custom",
            customAccent = "#123456",
            libraryLayout = "list",
        )
        val gson = Gson()
        val restored = gson.fromJson(gson.toJson(original), BackupSettings::class.java)
        assertEquals("custom", restored.themeSource)
        assertEquals("#123456", restored.customAccent)
        assertEquals("list", restored.libraryLayout)
    }

    @Test
    fun `legacy seeds map to wallpaper and invalid values fall back safely`() {
        assertEquals("wallpaper", UiSettings.sanitizeThemeSource("iris"))
        assertEquals("wallpaper", UiSettings.sanitizeThemeSource("  MINT "))
        assertEquals("wallpaper", UiSettings.sanitizeThemeSource("sky"))
        assertEquals("wallpaper", UiSettings.sanitizeThemeSource("not-a-seed"))
        assertEquals("wallpaper", UiSettings.sanitizeThemeSource("system"))
        assertEquals("wallpaper", UiSettings.sanitizeThemeSource(null))
        assertEquals("custom", UiSettings.sanitizeThemeSource("CUSTOM"))
        assertEquals("", UiSettings.sanitizeCustomAccent("not-a-color"))
        assertEquals("#2B8CEE", UiSettings.sanitizeCustomAccent("2b8cee"))
        assertEquals("", UiSettings.sanitizeCustomAccent("#12345"))
        assertEquals("comfortable", UiSettings.sanitizeLibraryLayout("weird"))
        assertEquals("list", UiSettings.sanitizeLibraryLayout("LIST"))
    }
}

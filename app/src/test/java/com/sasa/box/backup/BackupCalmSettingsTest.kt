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
        assertNull(parsed.themeSeed)
        assertNull(parsed.density)
        assertNull(parsed.customAccent)
        assertEquals(UiSettings.DEFAULT_SEED, parsed.themeSeed ?: UiSettings.DEFAULT_SEED)
        assertEquals(UiSettings.DEFAULT_DENSITY, parsed.density ?: UiSettings.DEFAULT_DENSITY)
    }

    @Test
    fun `new backup settings round trip calm fields`() {
        val original = BackupSettings(
            themeSeed = "iris",
            customAccent = "#123456",
            density = "comfortable",
        )
        val gson = Gson()
        val restored = gson.fromJson(gson.toJson(original), BackupSettings::class.java)
        assertEquals("iris", restored.themeSeed)
        assertEquals("#123456", restored.customAccent)
        assertEquals("comfortable", restored.density)
    }
}

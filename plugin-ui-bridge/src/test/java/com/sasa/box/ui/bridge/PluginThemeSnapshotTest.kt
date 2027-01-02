package com.sasa.box.ui.bridge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PluginThemeSnapshotTest {

    @Test
    fun `api version is 1`() {
        assertEquals(1, DockBoxPluginThemes.UI_API_VERSION)
    }

    @Test
    fun `default snapshot is non-null material baseline`() {
        val current = DockBoxPluginThemes.current
        assertFalse(current.isDark)
        assertFalse(current.isAmoled)
        assertEquals(0xFF6750A4.toInt(), current.primaryArgb)
        assertEquals(0xFFFFFFFF.toInt(), current.onPrimaryArgb)
        assertEquals(0xFF000000.toInt(), current.scrimArgb)
    }

    @Test
    fun `update replaces current snapshot`() {
        val before = DockBoxPluginThemes.current
        val updated = before.copy(
            isDark = true,
            isAmoled = true,
            primaryArgb = 0xFF112233.toInt(),
            backgroundArgb = 0xFF000000.toInt(),
            surfaceArgb = 0xFF000000.toInt(),
        )
        try {
            DockBoxPluginThemes.update(updated)
            assertEquals(updated, DockBoxPluginThemes.current)
            assertTrue(DockBoxPluginThemes.current.isAmoled)
            assertNotEquals(before.primaryArgb, DockBoxPluginThemes.current.primaryArgb)
        } finally {
            DockBoxPluginThemes.update(before)
        }
    }

    @Test
    fun `snapshot is immutable data class`() {
        val snapshot = DockBoxPluginThemes.current
        val copy = snapshot.copy(primaryArgb = 0xFF445566.toInt())
        assertNotEquals(snapshot, copy)
        assertEquals(snapshot.primaryArgb, copy.copy(primaryArgb = snapshot.primaryArgb).primaryArgb)
    }
}

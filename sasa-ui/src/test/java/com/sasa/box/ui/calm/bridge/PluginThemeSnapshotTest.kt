package com.sasa.box.ui.calm.bridge

import androidx.compose.ui.graphics.toArgb
import com.sasa.box.ui.calm.CalmColors
import com.sasa.box.ui.calm.CalmDensity
import com.sasa.box.ui.calm.CalmSeed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.lang.reflect.Modifier
import java.net.URL
import java.net.URLClassLoader
import java.util.Collections

class PluginThemeSnapshotTest {

    private data class ThemeMode(val dark: Boolean, val amoled: Boolean)

    @Test
    fun `fromCalm maps light dark amoled for all seeds and densities`() {
        val modes = listOf(
            ThemeMode(dark = false, amoled = false),
            ThemeMode(dark = true, amoled = false),
            ThemeMode(dark = true, amoled = true),
        )
        for (seed in CalmSeed.entries) {
            for (mode in modes) {
                for (density in CalmDensity.entries) {
                    val colors = CalmColors.resolve(
                        dark = mode.dark,
                        seed = seed,
                        amoled = mode.amoled,
                        density = density,
                    )
                    val snapshot = PluginThemeSnapshot.fromCalm(
                        colors = colors,
                        dark = mode.dark,
                        amoled = mode.amoled,
                        density = density,
                    )
                    val label = "seed=${seed.key} dark=${mode.dark} amoled=${mode.amoled} density=${density.key}"
                    assertEquals(label, mode.dark, snapshot.isDark)
                    assertEquals(label, mode.amoled, snapshot.isAmoled)
                    assertEquals(label, density.key, snapshot.densityId)
                    assertEquals(label, colors.bg.toArgb(), snapshot.backgroundArgb)
                    assertEquals(label, colors.surface.toArgb(), snapshot.surfaceArgb)
                    assertEquals(label, colors.surface2.toArgb(), snapshot.surface2Argb)
                    assertEquals(label, colors.text.toArgb(), snapshot.textArgb)
                    assertEquals(label, colors.text2.toArgb(), snapshot.textSecondaryArgb)
                    assertEquals(label, colors.accent.toArgb(), snapshot.accentArgb)
                    assertEquals(label, colors.accentFg.toArgb(), snapshot.onAccentArgb)
                    assertEquals(label, colors.border.toArgb(), snapshot.borderArgb)
                    assertEquals(label, colors.success.toArgb(), snapshot.successArgb)
                    assertEquals(label, colors.warning.toArgb(), snapshot.warningArgb)
                    assertEquals(label, colors.danger.toArgb(), snapshot.dangerArgb)
                    assertEquals(label, 16f, snapshot.cornerRadiusDp, 0f)
                }
            }
        }
    }

    @Test
    fun `ui api version is constant one`() {
        assertEquals(1, UI_API_VERSION)
    }

    @Test
    fun `snapshot exposes only read only fields`() {
        val instanceFields = PluginThemeSnapshot::class.java.declaredFields
            .filter { !Modifier.isStatic(it.modifiers) }
        assertEquals(15, instanceFields.size)
        assertTrue(
            "PluginThemeSnapshot 字段必须全部为 final",
            instanceFields.all { Modifier.isFinal(it.modifiers) },
        )
        val setters = PluginThemeSnapshot::class.java.declaredMethods
            .filter { !Modifier.isStatic(it.modifiers) && it.name.startsWith("set") }
        assertTrue("PluginThemeSnapshot 不应有 setter：$setters", setters.isEmpty())
    }

    @Test
    fun `loading snapshot classes does not load any compose class`() {
        val classpathUrls = buildList {
            add(File(PluginThemeSnapshot::class.java.protectionDomain.codeSource.location.toURI()).toURI().toURL())
            add(File(kotlin.Unit::class.java.protectionDomain.codeSource.location.toURI()).toURI().toURL())
        }.toTypedArray()
        val loader = RecordingClassLoader(classpathUrls)

        val snapshotClass = Class.forName(
            "com.sasa.box.ui.calm.bridge.PluginThemeSnapshot",
            true,
            loader,
        )
        val themesClass = Class.forName(
            "com.sasa.box.ui.calm.bridge.DockBoxPluginThemes",
            true,
            loader,
        )
        val themesInstance = themesClass.getField("INSTANCE").get(null)
        val current = themesClass.getMethod("getCurrent").invoke(themesInstance)
        assertTrue(snapshotClass.isInstance(current))

        val composeLoaded = loader.loaded.filter { it.startsWith("androidx.compose.") }
        assertTrue(
            "只加载快照类时不应加载 Compose，实际加载：$composeLoaded",
            composeLoaded.isEmpty(),
        )
        assertFalse(
            "只加载快照类时不应加载 CalmColors，实际加载：${loader.loaded}",
            loader.loaded.contains("com.sasa.box.ui.calm.CalmColors"),
        )
    }

    private class RecordingClassLoader(
        urls: Array<URL>,
    ) : URLClassLoader(urls, null) {
        val loaded: MutableList<String> = Collections.synchronizedList(mutableListOf())

        override fun loadClass(name: String, resolve: Boolean): Class<*> {
            loaded += name
            return super.loadClass(name, resolve)
        }
    }
}

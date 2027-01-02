package com.sasa.box.kernel.loader

import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.InvocationTargetException

class PluginLoadErrorTest {

    @Test
    fun `PluginLoadError keeps original cause chain`() {
        val root = NoSuchMethodError("PluginManifest.<init>(...DefaultConstructorMarker)V")
        val wrapped = InvocationTargetException(root, "reflect")
        val error = PluginLoadError.InstantiationFailed(
            "host.comic",
            "NoSuchMethodError: ${root.message}",
            wrapped,
        )
        assertSame(wrapped, error.cause)
        assertSame(root, error.cause?.cause)
        assertTrue(error.message!!.contains("host.comic"))
        assertTrue(error.message!!.contains("NoSuchMethodError"))
    }

    @Test
    fun `all load error variants accept cause`() {
        val cause = IllegalStateException("root")
        val variants = listOf(
            PluginLoadError.ManifestMissing("/tmp/x", cause),
            PluginLoadError.ManifestInvalid("/tmp/x", "bad json", cause),
            PluginLoadError.ManifestRejected("id", listOf("err"), cause),
            PluginLoadError.DexMissing("id", cause),
            PluginLoadError.EntryClassMissing("id", "Cls", cause),
            PluginLoadError.EntryClassNotPlugin("id", "Cls", cause),
            PluginLoadError.KernelTooOld("id", "2.0.0", "1.0.0", cause),
            PluginLoadError.UnsupportedEngine("id", "js", cause),
        )
        variants.forEach { assertSame(cause, it.cause) }
    }
}

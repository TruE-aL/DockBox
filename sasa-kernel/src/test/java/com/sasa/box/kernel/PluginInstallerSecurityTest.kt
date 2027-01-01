package com.sasa.box.kernel

import com.sasa.box.kernel.loader.PluginInstaller
import com.sasa.box.kernel.plugin.PluginManifest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class PluginInstallerSecurityTest {

    private fun tempDir(prefix: String): File =
        Files.createTempDirectory(prefix).toFile().also { it.deleteOnExit() }

    private fun buildZip(
        file: File,
        entries: List<Pair<String, ByteArray>>,
    ) {
        ZipOutputStream(file.outputStream()).use { zos ->
            entries.forEach { (name, bytes) ->
                zos.putNextEntry(ZipEntry(name))
                zos.write(bytes)
                zos.closeEntry()
            }
        }
    }

    private fun manifestJson(
        id: String = "host.sample",
        version: String = "1.0.0",
        extra: String = "",
    ): ByteArray = """
        {
          "id": "$id",
          "name": "示例插件",
          "version": "$version",
          "kind": "HOST",
          "contentType": "COMIC",
          "entryClass": "com.example.Sample",
          "engine": "dex"$extra
        }
    """.trimIndent().toByteArray(Charsets.UTF_8)

    @Test
    fun `inspect parses manifest without writing plugin dir`() {
        val root = tempDir("inspect-root")
        val work = tempDir("inspect-work")
        val pkg = File(work, "sample.sasap")
        buildZip(
            pkg,
            listOf(
                "plugin.json" to manifestJson(extra = ""","uiHint":{"title":"示例","accentColor":"#112233"}"""),
                "classes.dex" to ByteArray(4) { 1 },
            ),
        )
        val installer = PluginInstaller(root)
        val manifest = installer.inspect(pkg)
        assertEquals("host.sample", manifest.id)
        assertEquals("示例", manifest.uiHint?.title)
        assertEquals("#112233", manifest.uiHint?.accentColor)
        assertFalse(root.exists() && root.listFiles()?.isNotEmpty() == true)
    }

    @Test
    fun `uiHint invalid accent is rejected by manifest validation`() {
        val manifest = PluginManifest.gson().fromJson(
            """
            {
              "id": "host.sample",
              "name": "示例",
              "version": "1.0.0",
              "kind": "HOST",
              "contentType": "COMIC",
              "entryClass": "com.example.Sample",
              "uiHint": { "accentColor": "red" }
            }
            """.trimIndent(),
            PluginManifest::class.java,
        )
        assertTrue(manifest.validate().any { it.contains("accentColor") })
    }

    @Test
    fun `install rejects sha256 mismatch`() {
        val root = tempDir("sha-root")
        val work = tempDir("sha-work")
        val pkg = File(work, "sample.sasap")
        buildZip(pkg, listOf("plugin.json" to manifestJson(), "classes.dex" to ByteArray(8)))
        val installer = PluginInstaller(root)
        assertThrows(PluginInstaller.InstallError::class.java) {
            installer.install(pkg, expectedSha256 = "deadbeef")
        }
        assertFalse(File(root, "host.sample").exists())
    }

    @Test
    fun `install rejects zip with too many entries and cleans staging`() {
        val root = tempDir("bomb-root")
        val work = tempDir("bomb-work")
        val pkg = File(work, "bomb.sasap")
        val entries = ArrayList<Pair<String, ByteArray>>()
        entries += "plugin.json" to manifestJson()
        for (i in 0 until PluginInstaller.MAX_ENTRY_COUNT) {
            entries += "f/$i.txt" to ByteArray(1)
        }
        buildZip(pkg, entries)
        val installer = PluginInstaller(root)
        val error = assertThrows(PluginInstaller.InstallError::class.java) {
            installer.install(pkg, allowOverwrite = true)
        }
        assertTrue(error.message.orEmpty().contains("条目数"))
        val leftovers = root.listFiles()?.filter { it.name.startsWith(".staging-") }.orEmpty()
        assertTrue("失败后不应残留 staging 目录：$leftovers", leftovers.isEmpty())
    }

    @Test
    fun `install rejects zip slip entry`() {
        val root = tempDir("slip-root")
        val work = tempDir("slip-work")
        val pkg = File(work, "slip.sasap")
        buildZip(
            pkg,
            listOf(
                "plugin.json" to manifestJson(),
                "../escape.txt" to "bad".toByteArray(),
            ),
        )
        val installer = PluginInstaller(root)
        assertThrows(PluginInstaller.InstallError::class.java) {
            installer.install(pkg, allowOverwrite = true)
        }
        assertFalse(File(root.parentFile, "escape.txt").exists())
    }

    @Test
    fun `backup and restore roundtrip preserves old plugin files`() {
        val root = tempDir("backup-root")
        val work = tempDir("backup-work")
        val pkg = File(work, "sample.sasap")
        buildZip(pkg, listOf("plugin.json" to manifestJson(version = "1.0.0"), "classes.dex" to byteArrayOf(1, 2, 3)))
        val installer = PluginInstaller(root)
        installer.install(pkg, allowOverwrite = true)
        val backup = installer.backup("host.sample")
        assertNotNull(backup)
        val backupDir = backup ?: error("backup is null")
        assertTrue(File(backupDir, "classes.dex").isFile)

        val upgraded = File(work, "upgrade.sasap")
        buildZip(upgraded, listOf("plugin.json" to manifestJson(version = "1.1.0"), "classes.dex" to byteArrayOf(9, 9)))
        installer.install(upgraded, allowOverwrite = true)
        val upgradedManifest = PluginManifest.gson().fromJson(
            File(root, "host.sample/plugin.json").readText(),
            PluginManifest::class.java,
        )
        assertEquals("1.1.0", upgradedManifest.version)

        assertTrue(installer.restoreBackup("host.sample", backupDir))
        assertEquals("1.0.0", PluginManifest.gson().fromJson(File(root, "host.sample/plugin.json").readText(), PluginManifest::class.java).version)
        assertEquals(3, File(root, "host.sample/classes.dex").length().toInt())
    }
}

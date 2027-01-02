package com.sasa.box.backup

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class BackupArchiveTest {

    private fun sampleBundle() = BackupBundle(
        manifest = BackupManifest(
            createdAt = "2027-01-02T00:00:00Z",
            appVersion = "0.2.0",
            librarySchemaVersion = 1,
            sections = listOf("library", "source_configs", "plugins", "settings", "trust"),
            note = "test",
        ),
        library = BackupLibrary(
            schemaVersion = 1,
            shelf = listOf(
                BackupShelf(
                    sourceId = "comic:1", itemId = "item-1", title = "标题",
                    subtitle = "作者", cover = "https://example.com/c.jpg",
                    contentType = "COMIC", sourceName = "漫画源", addedAt = 100L,
                ),
            ),
            history = listOf(
                BackupHistory(
                    sourceId = "comic:1", itemId = "item-1", title = "标题",
                    contentType = "COMIC", chapterId = "ch-1", chapterTitle = "第一话",
                    updatedAt = 200L,
                ),
            ),
            progress = listOf(
                BackupProgress(
                    sourceId = "comic:1", itemId = "item-1", chapterId = "ch-1",
                    page = 3, total = 12, updatedAt = 201L,
                ),
            ),
        ),
        sourceConfigs = BackupSourceConfigs(
            recordsJson = """[{"hostId":"host.comic","engine":"venera","configFile":"/data/x.cfg"}]""",
            disabledJson = """["old:source"]""",
            files = listOf("source-configs/a.cfg", "mihon-sources/source.apk"),
        ),
        plugins = BackupPlugins(
            disabledIds = listOf("host.novel"),
            manifests = listOf(
                BackupPluginInfo(
                    id = "host.comic", name = "漫画", version = "1.6.0", kind = "HOST",
                    engine = "dex", enabled = true,
                ),
            ),
        ),
        settings = BackupSettings(
            marketIndexUrls = listOf("https://example.com/market.json"),
            dynamicColor = false,
            pureBlack = true,
            edgeOnlyPageSwipe = true,
            sidebarOrder = "host.comic,__market",
            cleartextAllowedHosts = listOf("legacy.example.com"),
        ),
        trust = mapOf("618343aac77a05df" to "MCowBQYDK2VwAyEAHInVVFw5K843ZGbVF/sFxchnWvhSXegnQ8PT/eFppSk="),
    )

    @Test
    fun `export clear and import restores identical bundle and ciphertext files`() {
        val files = mapOf(
            "source-configs/a.cfg" to "dbx1:iv:cipher".toByteArray(),
            "mihon-sources/source.apk" to byteArrayOf(1, 2, 3, 4),
        )
        val original = sampleBundle()
        val file = File(System.getProperty("java.io.tmpdir"), "backup-${System.nanoTime()}.dockbox-backup")
        BackupArchive.writeTo(file, original, files)

        // 模拟清空本地状态后再导入
        var localBundle: BackupBundle? = null
        var localFiles: Map<String, ByteArray> = emptyMap()
        val restored = BackupArchive.read(file.readBytes())
        localBundle = restored.bundle
        localFiles = restored.files

        assertEquals(original, localBundle)
        assertArrayEquals(files["source-configs/a.cfg"], localFiles["source-configs/a.cfg"])
        assertArrayEquals(files["mihon-sources/source.apk"], localFiles["mihon-sources/source.apk"])
        file.delete()
    }

    @Test
    fun `corrupted and truncated backups are rejected`() {
        val bytes = BackupArchive.write(sampleBundle(), emptyMap())
        assertThrows(BackupArchive.BackupException::class.java) {
            BackupArchive.read(byteArrayOf(1, 2, 3, 4, 5))
        }
        assertThrows(BackupArchive.BackupException::class.java) {
            BackupArchive.read(bytes.copyOf(bytes.size / 2))
        }
        assertTrue(
            runCatching { BackupArchive.read(ByteArray(0)) }.exceptionOrNull() is BackupArchive.BackupException,
        )
    }

    @Test
    fun `unsupported backup version and wrong format are rejected`() {
        val future = sampleBundle().copy(manifest = BackupManifest(schemaVersion = 99))
        val futureBytes = BackupArchive.write(future, emptyMap())
        val error = assertThrows(BackupArchive.BackupException::class.java) {
            BackupArchive.read(futureBytes)
        }
        assertTrue("应提示版本不兼容：${error.message}", error.message!!.contains("版本不兼容"))

        val wrong = sampleBundle().copy(manifest = BackupManifest(format = "other-app"))
        val wrongBytes = BackupArchive.write(wrong, emptyMap())
        assertTrue(
            runCatching { BackupArchive.read(wrongBytes) }.exceptionOrNull() is BackupArchive.BackupException,
        )

        val futureLibrary = sampleBundle().copy(
            library = BackupLibrary(schemaVersion = 99),
        )
        val libBytes = BackupArchive.write(futureLibrary, emptyMap())
        val libError = assertThrows(BackupArchive.BackupException::class.java) {
            BackupArchive.read(libBytes)
        }
        assertTrue(libError.message!!.contains("书架/历史数据版本不兼容"))
    }

    @Test
    fun `missing manifest and path traversal entries are rejected`() {
        val noManifest = zipBytes("library.json" to "{}".toByteArray())
        assertThrows(BackupArchive.BackupException::class.java) {
            BackupArchive.read(noManifest)
        }
        val manifest = """{"format":"dockbox-backup","schemaVersion":1}"""
        val traversal = zipBytes(
            "manifest.json" to manifest.toByteArray(),
            "../evil.txt" to "x".toByteArray(),
        )
        val error = assertThrows(BackupArchive.BackupException::class.java) {
            BackupArchive.read(traversal)
        }
        assertTrue(error.message!!.contains("非法路径"))
    }

    @Test
    fun `cumulative decompressed bytes are capped without trusting entry size`() {
        val manifest = """{"format":"dockbox-backup","schemaVersion":1}""".toByteArray()
        val payload = ByteArray(100) { 'a'.code.toByte() }
        val bytes = zipBytes(
            "manifest.json" to manifest,
            "source-configs/a.bin" to payload,
            "source-configs/b.bin" to payload,
        )
        // manifest 约 45B + 100B <= 150B，再加第二个 100B 超过 150B
        val error = assertThrows(BackupArchive.BackupException::class.java) {
            BackupArchive.readWithLimits(bytes, maxTotalBytes = 150, maxEntryBytes = 200)
        }
        assertTrue("应提示累计解压上限：${error.message}", error.message!!.contains("累计解压"))
        // 单条目上限仍按实际读取字节生效
        val entryError = assertThrows(BackupArchive.BackupException::class.java) {
            BackupArchive.readWithLimits(bytes, maxTotalBytes = 10_000, maxEntryBytes = 50)
        }
        assertTrue(entryError.message!!.contains("条目过大"))
        // 提高总上限后正常读取
        val parsed = BackupArchive.readWithLimits(bytes, maxTotalBytes = 10_000, maxEntryBytes = 200)
        assertEquals(2, parsed.files.size)
    }

    private fun zipBytes(vararg entries: Pair<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zos ->
            entries.forEach { (name, data) ->
                zos.putNextEntry(ZipEntry(name))
                zos.write(data)
                zos.closeEntry()
            }
        }
        return out.toByteArray()
    }
}

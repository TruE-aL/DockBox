package com.sasa.box.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CrashLogStoreTest {

    private fun tempDir(): File =
        File(System.getProperty("java.io.tmpdir"), "crash-store-test-${System.nanoTime()}").apply { mkdirs() }

    @Test
    fun `keeps only recent entries within count and byte limits`() {
        val dir = tempDir()
        val now = 1_700_000_000_000L
        val store = CrashLogStore(
            dir = dir,
            maxEntries = 5,
            maxBytes = 500,
            retentionMillis = 7L * 24 * 3600 * 1000,
            clock = { now },
        )
        repeat(30) { index ->
            store.append("crash-$index-" + "x".repeat(60))
        }
        val lines = store.readLines()
        assertTrue("条数应受上限约束: ${lines.size}", lines.size in 1..5)
        assertTrue("最后一条崩溃必须保留", lines.last().startsWith("crash-29-"))
        assertTrue("文件大小应受上限约束: ${store.sizeBytes()}", store.sizeBytes() <= 500)
        assertTrue("每行必须完整", lines.all { it.endsWith("x".repeat(60)) })
        dir.deleteRecursively()
    }

    @Test
    fun `cleans expired crash file`() {
        val dir = tempDir()
        val now = 1_700_000_000_000L
        val store = CrashLogStore(dir = dir, clock = { now })
        store.append("old-crash")
        store.file.setLastModified(now - 8L * 24 * 3600 * 1000)
        assertTrue(store.file.isFile)
        store.cleanupExpired()
        assertFalse("超过 7 天的崩溃文件应被清理", store.file.exists())
        store.append("new-crash")
        assertTrue(store.readLines().contains("new-crash"))
        dir.deleteRecursively()
    }

    @Test
    fun `trims by byte limit while preserving newest record`() {
        val dir = tempDir()
        val store = CrashLogStore(dir = dir, maxEntries = 20, maxBytes = 120)
        repeat(10) { index -> store.append("entry-$index-" + "y".repeat(36)) }
        val lines = store.readLines()
        assertTrue(lines.isNotEmpty())
        assertEquals("entry-9-" + "y".repeat(36), lines.last())
        assertTrue(store.sizeBytes() <= 120)
        dir.deleteRecursively()
    }
}

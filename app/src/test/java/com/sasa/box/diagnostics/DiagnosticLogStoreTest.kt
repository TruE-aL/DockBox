package com.sasa.box.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class DiagnosticLogStoreTest {

    private fun tempDir(): File =
        File(System.getProperty("java.io.tmpdir"), "diag-test-${System.nanoTime()}").apply { mkdirs() }

    @Test
    fun `rotates by file size and keeps total size bounded`() {
        val dir = tempDir()
        var now = 1_700_000_000_000L
        val store = DiagnosticLogStore(
            dir = dir,
            maxFileBytes = 200,
            maxTotalBytes = 520,
            retentionMillis = 7L * 24 * 3600 * 1000,
            clock = { now },
        )
        repeat(60) { index ->
            now += 1000
            store.append("entry-$index-" + "x".repeat(60))
        }
        val files = store.filesForTest()
        assertTrue("应触发轮转生成多个文件: ${files.map { it.name }}", files.size >= 2)
        assertTrue("总容量应受上限约束: ${store.totalBytes()}", store.totalBytes() <= 520)
        val lines = store.readLines()
        assertTrue(lines.isNotEmpty())
        assertTrue(lines.all { it.startsWith("entry-") })
        // 最后写入的条目必须完整可读
        assertTrue(lines.last().startsWith("entry-59-"))
        assertTrue(lines.last().endsWith("x".repeat(60)))
        dir.deleteRecursively()
    }

    @Test
    fun `cleans expired files on startup`() {
        val dir = tempDir()
        val now = 1_700_000_000_000L
        val expired = File(dir, "diagnostics-old.log").apply {
            writeText("old\n")
            setLastModified(now - 8L * 24 * 3600 * 1000)
        }
        val fresh = File(dir, "diagnostics-new.log").apply {
            writeText("new\n")
            setLastModified(now)
        }
        val store = DiagnosticLogStore(dir = dir, clock = { now })
        store.cleanupExpired()
        assertFalse("超过 7 天的日志应被清理", expired.exists())
        assertTrue("保留期内的日志应保留", fresh.exists())
        dir.deleteRecursively()
    }

    @Test
    fun `concurrent appends stay intact and lossless`() {
        val dir = tempDir()
        val store = DiagnosticLogStore(
            dir = dir,
            maxFileBytes = 128 * 1024,
            maxTotalBytes = 4 * 1024 * 1024,
        )
        val threads = 4
        val perThread = 60
        val pool = Executors.newFixedThreadPool(threads)
        val ready = CountDownLatch(threads)
        val start = CountDownLatch(1)
        val done = CountDownLatch(threads)
        repeat(threads) { t ->
            pool.execute {
                ready.countDown()
                start.await()
                repeat(perThread) { i ->
                    store.append("T$t-%04d-%s".format(i, "y".repeat(40)))
                }
                done.countDown()
            }
        }
        assertTrue(ready.await(5, TimeUnit.SECONDS))
        start.countDown()
        assertTrue(done.await(15, TimeUnit.SECONDS))
        pool.shutdownNow()

        val lines = store.readLines()
        assertEquals(threads * perThread, lines.size)
        assertTrue("每行都必须完整", lines.all { Regex("T\\d-\\d{4}-y{40}").matches(it) })
        assertEquals(lines.size, lines.toSet().size)
        dir.deleteRecursively()
    }
}

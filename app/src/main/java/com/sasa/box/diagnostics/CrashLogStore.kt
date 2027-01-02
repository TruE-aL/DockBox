package com.sasa.box.diagnostics

import java.io.File

/**
 * 崩溃日志独立存储（纯 JVM，可单测）。
 *
 * 与普通诊断日志一样受容量与保留期约束：
 * - 最多保留最近 [maxEntries] 条崩溃记录；
 * - 文件总大小不超过 [maxBytes]；
 * - 超过 [retentionMillis] 的崩溃文件在启动/写入时清理。
 * 写入在同步锁内完成，崩溃路径不依赖后台线程。
 */
class CrashLogStore(
    val dir: File,
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
    private val maxBytes: Long = DEFAULT_MAX_BYTES,
    private val retentionMillis: Long = DEFAULT_RETENTION_MILLIS,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {

    private val lock = Any()

    val file: File get() = File(dir, FILE_NAME)

    fun append(line: String) {
        synchronized(lock) {
            runCatching {
                if (!dir.exists()) dir.mkdirs()
                cleanupExpiredLocked()
                file.appendBytes((line + "\n").toByteArray(Charsets.UTF_8))
                trimLocked()
            }
        }
    }

    fun cleanupExpired() {
        synchronized(lock) {
            runCatching { cleanupExpiredLocked() }
        }
    }

    fun readLines(): List<String> {
        val lines = ArrayList<String>()
        synchronized(lock) {
            runCatching {
                if (file.isFile) {
                    file.forEachLine(Charsets.UTF_8) { line ->
                        if (line.isNotBlank()) lines += line
                    }
                }
            }
        }
        return lines
    }

    fun clear() {
        synchronized(lock) {
            runCatching { if (file.exists()) file.delete() }
        }
    }

    fun sizeBytes(): Long = synchronized(lock) { runCatching { if (file.isFile) file.length() else 0L }.getOrDefault(0L) }

    private fun cleanupExpiredLocked() {
        if (file.isFile && file.lastModified() < clock() - retentionMillis) {
            runCatching { file.delete() }
        }
    }

    private fun trimLocked() {
        val current = file
        if (!current.isFile) return
        val lines = ArrayList<String>()
        runCatching {
            current.forEachLine(Charsets.UTF_8) { line ->
                if (line.isNotBlank()) lines += line
            }
        }
        if (lines.size <= maxEntries && current.length() <= maxBytes) return
        val kept = ArrayList<String>()
        var bytes = 0L
        for (line in lines.takeLast(maxEntries.coerceAtLeast(1)).asReversed()) {
            val size = (line + "\n").toByteArray(Charsets.UTF_8).size.toLong()
            if (kept.isNotEmpty() && bytes + size > maxBytes) break
            kept += line
            bytes += size
        }
        val ordered = kept.asReversed()
        val content = if (ordered.isEmpty()) "" else ordered.joinToString("\n") + "\n"
        val tmp = File(dir, "$FILE_NAME.tmp")
        runCatching {
            tmp.writeText(content, Charsets.UTF_8)
            if (!tmp.renameTo(current)) {
                current.writeText(content, Charsets.UTF_8)
                tmp.delete()
            }
        }.onFailure {
            runCatching { current.writeText(content, Charsets.UTF_8) }
            runCatching { tmp.delete() }
        }
    }

    companion object {
        const val FILE_NAME = "crashes.log"
        const val DEFAULT_MAX_ENTRIES = 20
        const val DEFAULT_MAX_BYTES = 1L * 1024 * 1024
        const val DEFAULT_RETENTION_MILLIS = 7L * 24 * 3600 * 1000
    }
}

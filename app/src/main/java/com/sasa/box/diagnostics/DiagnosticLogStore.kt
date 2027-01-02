package com.sasa.box.diagnostics

import java.io.File

/**
 * 诊断日志文件存储（纯 JVM，可单测）。
 *
 * - 单文件约 1MB 轮转，总容量上限默认 8MB；
 * - 默认保留 7 天，启动时清理过期文件；
 * - 所有写入/轮转/清理在同一把锁内完成，保证并发写入不交错、不损坏最后一条记录；
 * - 任何文件系统异常都不会向外抛出，避免日志系统自身导致 App 崩溃。
 */
class DiagnosticLogStore(
    val dir: File,
    private val maxFileBytes: Long = DEFAULT_MAX_FILE_BYTES,
    private val maxTotalBytes: Long = DEFAULT_MAX_TOTAL_BYTES,
    private val retentionMillis: Long = DEFAULT_RETENTION_MILLIS,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {

    private val lock = Any()
    private var rotateCounter = 0

    val activeFile: File get() = File(dir, ACTIVE_NAME)

    /** 追加一行日志。 */
    fun append(line: String) {
        synchronized(lock) {
            runCatching {
                ensureDir()
                cleanupExpiredLocked()
                val payload = (line + "\n").toByteArray(Charsets.UTF_8)
                rotateIfNeededLocked(payload.size.toLong())
                activeFile.appendBytes(payload)
                enforceTotalLimitLocked()
            }
        }
    }

    /** 启动时清理超过保留期的日志文件。 */
    fun cleanupExpired() {
        synchronized(lock) {
            runCatching {
                ensureDir()
                cleanupExpiredLocked()
                enforceTotalLimitLocked()
            }
        }
    }

    /** 读取所有日志行（按时间从旧到新）；limit 非空时只返回最近的若干行。 */
    fun readLines(limit: Int? = null): List<String> {
        val lines = ArrayList<String>()
        synchronized(lock) {
            runCatching {
                if (dir.isDirectory) {
                    listLogFilesLocked().forEach { file ->
                        runCatching {
                            file.forEachLine(Charsets.UTF_8) { line ->
                                if (line.isNotBlank()) lines += line
                            }
                        }
                    }
                }
            }
        }
        return if (limit != null && lines.size > limit) lines.takeLast(limit) else lines
    }

    /** 清空所有诊断日志文件。 */
    fun clear() {
        synchronized(lock) {
            runCatching {
                if (dir.isDirectory) {
                    dir.listFiles()?.forEach { child ->
                        if (child.isFile && child.name.startsWith(LOG_PREFIX)) {
                            runCatching { child.delete() }
                        }
                    }
                }
            }
        }
    }

    fun totalBytes(): Long = synchronized(lock) {
        runCatching {
            listLogFilesLocked().sumOf { it.length() }
        }.getOrDefault(0L)
    }

    fun filesForTest(): List<File> = synchronized(lock) {
        runCatching { listLogFilesLocked() }.getOrDefault(emptyList())
    }

    private fun ensureDir() {
        if (!dir.exists()) dir.mkdirs()
    }

    private fun rotateIfNeededLocked(incomingBytes: Long) {
        val active = activeFile
        if (!active.isFile) return
        val current = active.length()
        if (current <= 0) return
        if (current + incomingBytes <= maxFileBytes) return
        val stamp = ExceptionFormatter.utcTimestamp(clock())
            .replace("-", "")
            .replace(":", "")
            .replace(".", "")
            .replace("Z", "")
        var rotated = File(dir, "$LOG_PREFIX$stamp-${rotateCounter++}.log")
        while (rotated.exists()) {
            rotated = File(dir, "$LOG_PREFIX$stamp-${rotateCounter++}.log")
        }
        if (!active.renameTo(rotated)) {
            // 重命名失败时退化为复制+截断，仍保证容量上限
            runCatching {
                active.copyTo(rotated, overwrite = false)
                active.writeBytes(ByteArray(0))
            }
        }
    }

    private fun enforceTotalLimitLocked() {
        val files = listLogFilesLocked()
        var total = files.sumOf { it.length() }
        if (total <= maxTotalBytes) return
        // 旧文件先删；active 文件最后才考虑
        val deletable = files.filter { it.name != ACTIVE_NAME }.sortedWith(
            compareBy<File> { it.lastModified() }.thenBy { it.name },
        )
        for (file in deletable) {
            if (total <= maxTotalBytes) break
            val size = file.length()
            if (runCatching { file.delete() }.getOrDefault(false)) {
                total -= size
            }
        }
        if (total > maxTotalBytes) {
            // 极端场景（例如单条记录超过上限）：保留 active 但截断到容量上限
            val active = activeFile
            if (active.isFile && active.length() > maxTotalBytes) {
                runCatching {
                    val bytes = active.readBytes()
                    val keep = maxTotalBytes.toInt().coerceAtLeast(1)
                    val tail = bytes.copyOfRange(maxOf(0, bytes.size - keep), bytes.size)
                    active.writeBytes(tail)
                }
            }
        }
    }

    private fun cleanupExpiredLocked() {
        val cutoff = clock() - retentionMillis
        if (!dir.isDirectory) return
        dir.listFiles()?.forEach { file ->
            if (file.isFile && file.name.startsWith(LOG_PREFIX) && file.lastModified() < cutoff) {
                runCatching { file.delete() }
            }
        }
    }

    private fun listLogFilesLocked(): List<File> {
        if (!dir.isDirectory) return emptyList()
        val rotated = dir.listFiles()
            ?.filter { it.isFile && it.name.startsWith(LOG_PREFIX) && it.name != ACTIVE_NAME }
            ?.sortedWith(compareBy<File> { it.name })
            .orEmpty()
        val active = activeFile
        return if (active.isFile) rotated + active else rotated
    }

    companion object {
        const val LOG_PREFIX = "diagnostics"
        const val ACTIVE_NAME = "${LOG_PREFIX}.log"
        const val DEFAULT_MAX_FILE_BYTES = 1L * 1024 * 1024
        const val DEFAULT_MAX_TOTAL_BYTES = 8L * 1024 * 1024
        const val DEFAULT_RETENTION_MILLIS = 7L * 24 * 3600 * 1000
    }
}

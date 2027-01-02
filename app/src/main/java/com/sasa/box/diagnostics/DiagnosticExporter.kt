package com.sasa.box.diagnostics

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * 诊断日志导出（纯 JVM，可单测）。
 *
 * 导出文本和 zip 都包含运行环境、已安装插件版本与最近日志；
 * 所有内容在写出前再次统一脱敏，避免调用方漏处理。
 */
object DiagnosticExporter {

    private val gson: Gson = GsonBuilder().disableHtmlEscaping().create()

    fun buildText(
        entries: List<DiagnosticEntry>,
        environment: DiagnosticEnvironment,
        plugins: List<String>,
        exportedAtUtc: String = ExceptionFormatter.utcTimestamp(System.currentTimeMillis()),
    ): String {
        val header = buildString {
            appendLine("DockBox 诊断报告")
            appendLine("导出时间 (UTC): $exportedAtUtc")
            appendLine("应用版本: ${environment.appVersion} (versionCode ${environment.appVersionCode})")
            appendLine("Android API: ${environment.androidApi}")
            appendLine("设备 ABI: ${environment.abis}")
            appendLine("内核版本: ${environment.kernelVersion}")
            appendLine("已安装插件: ${if (plugins.isEmpty()) "(无)" else plugins.joinToString(", ")}")
            appendLine("日志条数: ${entries.size}")
            appendLine("提示: 堆栈可能包含来源域名、插件标识或本地路径；分享前请检查。")
            appendLine("─".repeat(48))
        }
        val body = entries.joinToString("\n") { formatEntry(it, includeStack = true) }
        return DiagnosticRedactor.redact(if (body.isEmpty()) header + "（暂无日志）" else header + body)
    }

    fun buildZipBytes(
        entries: List<DiagnosticEntry>,
        environment: DiagnosticEnvironment,
        plugins: List<String>,
        exportedAtUtc: String = ExceptionFormatter.utcTimestamp(System.currentTimeMillis()),
    ): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zos ->
            fun put(name: String, bytes: ByteArray) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(bytes)
                zos.closeEntry()
            }
            val text = buildText(entries, environment, plugins, exportedAtUtc)
            put("README.txt", text.toByteArray(Charsets.UTF_8))
            val jsonl = entries.joinToString("\n") { gson.toJson(it) }
            put("diagnostics.jsonl", DiagnosticRedactor.redact(jsonl).toByteArray(Charsets.UTF_8))
            val crashes = entries.filter { it.category == "crash" }
                .joinToString("\n") { formatEntry(it, includeStack = true) }
            if (crashes.isNotBlank()) {
                put("crash.txt", DiagnosticRedactor.redact(crashes).toByteArray(Charsets.UTF_8))
            }
        }
        return out.toByteArray()
    }

    /** 单条日志/错误的技术报告（用于复制）。 */
    fun entryReport(entry: DiagnosticEntry): String = DiagnosticRedactor.redact(formatEntry(entry, includeStack = true))

    fun formatEntry(entry: DiagnosticEntry, includeStack: Boolean = true): String = buildString {
        appendLine("[${entry.timestampUtc}] ${entry.level} ${entry.category}/${entry.operation} (${entry.thread})")
        appendLine("报告 ID: ${entry.reportId}")
        appendLine("消息: ${entry.message}")
        if (!entry.pluginId.isNullOrBlank()) {
            appendLine("插件: ${entry.pluginId}${entry.pluginVersion?.let { " v$it" }.orEmpty()}")
        }
        appendLine(
            "环境: app ${entry.appVersion} (${entry.appVersionCode}), API ${entry.androidApi}, " +
                "ABI ${entry.abis}, kernel ${entry.kernelVersion}",
        )
        if (includeStack && !entry.throwable.isNullOrBlank()) {
            appendLine("技术详情:")
            appendLine(entry.throwable)
        }
    }

    /** 把一条日志转成完整技术报告（带异常链摘要）。 */
    fun formatEntryWithSummary(entry: DiagnosticEntry): String =
        entryReport(entry).trimEnd()
}

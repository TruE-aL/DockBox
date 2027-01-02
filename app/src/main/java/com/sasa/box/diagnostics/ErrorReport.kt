package com.sasa.box.diagnostics

import com.sasa.box.plugin.PluginBootstrap
import com.sasa.box.plugin.PluginOperationException

/**
 * 面向 UI 的错误报告：摘要、可展开的技术详情、可复制的报告 id，
 * 以及批量安装时的成功/失败/未执行项列表。
 */
data class ErrorReport(
    val summary: String,
    val technicalDetail: String,
    val reportId: String,
    val pluginId: String? = null,
    val pluginVersion: String? = null,
    val operation: String = "",
    val successItems: List<String> = emptyList(),
    val failedItems: List<String> = emptyList(),
    val remainingItems: List<String> = emptyList(),
)

object ErrorReports {

    fun fromThrowable(
        error: Throwable,
        operation: String,
        pluginId: String? = null,
        pluginVersion: String? = null,
        category: String = "plugin",
    ): ErrorReport {
        if (error is PluginOperationException) {
            return ErrorReport(
                summary = error.message,
                technicalDetail = error.technicalDetail,
                reportId = error.reportId,
                pluginId = pluginId,
                pluginVersion = pluginVersion,
                operation = operation,
            )
        }
        val summary = ExceptionFormatter.summary(error)
        val reportId = Diagnostics.newReportId("err")
        val env = Diagnostics.environmentSnapshot()
        val detail = buildString {
            appendLine("操作: $operation")
            appendLine("摘要: $summary")
            appendLine("报告 ID: $reportId")
            if (!pluginId.isNullOrBlank()) {
                appendLine("插件: $pluginId${pluginVersion?.let { " v$it" }.orEmpty()}")
            }
            appendLine(
                "环境: app ${env.appVersion} (${env.appVersionCode}), " +
                    "Android API ${env.androidApi}, ABI ${env.abis}, kernel ${env.kernelVersion}",
            )
            appendLine("异常链: ${ExceptionFormatter.chain(error)}")
            appendLine("堆栈:")
            appendLine(ExceptionFormatter.formatThrowable(error) ?: "")
        }.trimEnd()
        Diagnostics.error(category, operation, summary, error, pluginId, pluginVersion, reportId)
        return ErrorReport(
            summary = summary,
            technicalDetail = detail,
            reportId = reportId,
            pluginId = pluginId,
            pluginVersion = pluginVersion,
            operation = operation,
        )
    }

    fun fromMessage(
        summary: String,
        operation: String,
        detail: String? = null,
        pluginId: String? = null,
        pluginVersion: String? = null,
        successItems: List<String> = emptyList(),
        failedItems: List<String> = emptyList(),
        remainingItems: List<String> = emptyList(),
        reportId: String? = null,
    ): ErrorReport {
        val id = reportId ?: Diagnostics.newReportId("err")
        val env = Diagnostics.environmentSnapshot()
        val fullDetail = detail?.takeIf { it.isNotBlank() } ?: buildString {
            appendLine("操作: $operation")
            appendLine("摘要: $summary")
            appendLine("报告 ID: $id")
            if (!pluginId.isNullOrBlank()) {
                appendLine("插件: $pluginId${pluginVersion?.let { " v$it" }.orEmpty()}")
            }
            appendLine(
                "环境: app ${env.appVersion} (${env.appVersionCode}), " +
                    "Android API ${env.androidApi}, ABI ${env.abis}, kernel ${env.kernelVersion}",
            )
            if (successItems.isNotEmpty()) appendLine("成功项: ${successItems.joinToString(", ")}")
            if (failedItems.isNotEmpty()) appendLine("失败项: ${failedItems.joinToString(" | ")}")
            if (remainingItems.isNotEmpty()) appendLine("未执行项: ${remainingItems.joinToString(", ")}")
        }.trimEnd()
        if (reportId == null) {
            Diagnostics.log(
                DiagnosticLevel.ERROR,
                "plugin",
                operation,
                summary,
                pluginId = pluginId,
                pluginVersion = pluginVersion,
                reportId = id,
            )
        }
        return ErrorReport(
            summary = summary,
            technicalDetail = fullDetail,
            reportId = id,
            pluginId = pluginId,
            pluginVersion = pluginVersion,
            operation = operation,
            successItems = successItems,
            failedItems = failedItems,
            remainingItems = remainingItems,
        )
    }

    fun fromImportOutcome(
        outcome: PluginBootstrap.BatchImportOutcome,
        preparedNames: Map<String, String>,
    ): ErrorReport {
        val successItems = outcome.results.filter { it.success }.map { result ->
            val id = result.pluginId
            "${preparedNames[id] ?: id ?: "插件"}${if (id != null) " ($id)" else ""}"
        }
        val failedItems = outcome.results.filter { !it.success }.map { result ->
            val id = result.pluginId
            "${preparedNames[id] ?: id ?: "插件"}${if (id != null) " ($id)" else ""}: ${result.message}"
        }
        val remainingItems = outcome.remainingPluginIds.map { id -> "${preparedNames[id] ?: id} ($id)" }
        return fromMessage(
            summary = outcome.message,
            operation = "plugin.batch-import",
            detail = outcome.technicalDetail,
            pluginId = outcome.failedPluginId,
            successItems = successItems,
            failedItems = failedItems,
            remainingItems = remainingItems,
            reportId = outcome.reportId,
        )
    }

    fun fromImportOutcome(outcome: PluginBootstrap.ImportOutcome): ErrorReport =
        fromMessage(
            summary = outcome.message,
            operation = "plugin.import",
            detail = outcome.technicalDetail,
            pluginId = outcome.pluginId,
            reportId = outcome.reportId,
        )

    fun fromDiagnosticEntry(entry: DiagnosticEntry): ErrorReport =
        ErrorReport(
            summary = entry.message,
            technicalDetail = DiagnosticExporter.entryReport(entry),
            reportId = entry.reportId,
            pluginId = entry.pluginId,
            pluginVersion = entry.pluginVersion,
            operation = entry.operation,
        )

    fun copyText(report: ErrorReport): String = buildString {
        appendLine("DockBox 错误报告")
        appendLine("报告 ID: ${report.reportId}")
        appendLine("操作: ${report.operation.ifBlank { "unknown" }}")
        appendLine("摘要: ${report.summary}")
        if (!report.pluginId.isNullOrBlank()) {
            appendLine("插件: ${report.pluginId}${report.pluginVersion?.let { " v$it" }.orEmpty()}")
        }
        if (report.successItems.isNotEmpty()) {
            appendLine("成功项:")
            report.successItems.forEach { appendLine("  - $it") }
        }
        if (report.failedItems.isNotEmpty()) {
            appendLine("失败项:")
            report.failedItems.forEach { appendLine("  - $it") }
        }
        if (report.remainingItems.isNotEmpty()) {
            appendLine("未执行项:")
            report.remainingItems.forEach { appendLine("  - $it") }
        }
        appendLine()
        appendLine(report.technicalDetail)
    }.trimEnd().let(DiagnosticRedactor::redact)
}

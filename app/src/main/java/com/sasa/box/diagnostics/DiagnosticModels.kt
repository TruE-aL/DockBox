package com.sasa.box.diagnostics

/** 诊断日志级别。 */
enum class DiagnosticLevel {
    DEBUG,
    INFO,
    WARN,
    ERROR,
}

/** 运行环境快照，随每条日志一起保存，便于离线排查。 */
data class DiagnosticEnvironment(
    val appVersion: String = "unknown",
    val appVersionCode: Int = 0,
    val androidApi: Int = 0,
    val abis: String = "",
    val kernelVersion: String = "unknown",
)

/**
 * 一条持久化诊断日志。字段与 R3 要求对齐：
 * UTC 时间、级别、分类、操作、线程、消息、Throwable、报告 id，
 * 以及应用版本/versionCode、Android API、ABI、内核版本、插件 id/版本。
 */
data class DiagnosticEntry(
    val timestampMs: Long,
    val timestampUtc: String,
    val level: DiagnosticLevel,
    val category: String,
    val operation: String,
    val thread: String,
    val message: String,
    val throwable: String? = null,
    val reportId: String,
    val appVersion: String,
    val appVersionCode: Int,
    val androidApi: Int,
    val abis: String,
    val kernelVersion: String,
    val pluginId: String? = null,
    val pluginVersion: String? = null,
)

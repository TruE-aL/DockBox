package com.sasa.box.diagnostics

import java.io.PrintWriter
import java.io.StringWriter
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.UndeclaredThrowableException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * 统一异常格式化工具：所有 UI 摘要、复制报告与持久日志都走这里，
 * 不再在各处重复 `e.message ?: e.javaClass.simpleName`。
 */
object ExceptionFormatter {

    private const val MAX_STACK_CHARS = 60_000
    private const val MAX_SUMMARY_CHARS = 300

    /** 展开反射调用 / 初始化包装，拿到最有意义的底层异常。 */
    fun rootCause(throwable: Throwable): Throwable {
        var current = throwable
        val seen = HashSet<Throwable>()
        var depth = 0
        while (depth++ < 32 && seen.add(current)) {
            val next: Throwable? = when (current) {
                is InvocationTargetException -> current.targetException
                is ExceptionInInitializerError -> current.exception
                is UndeclaredThrowableException -> current.undeclaredThrowable
                else -> current.cause
            }
            if (next == null || next === current) break
            current = next
        }
        return current
    }

    /** 异常链：`外层类名 → ... → 根因类名`。 */
    fun chain(throwable: Throwable): String {
        val parts = ArrayList<String>()
        var current: Throwable = throwable
        val seen = HashSet<Throwable>()
        var depth = 0
        while (depth++ < 32 && seen.add(current)) {
            parts += "${current.javaClass.name}(${trimMessage(current.message)})"
            val next: Throwable? = when (current) {
                is InvocationTargetException -> current.targetException
                is ExceptionInInitializerError -> current.exception
                is UndeclaredThrowableException -> current.undeclaredThrowable
                else -> current.cause
            }
            if (next == null || next === current) break
            current = next
        }
        return parts.joinToString(" → ")
    }

    /** 适合展示在 Toast / 摘要区的短消息，优先使用根因。 */
    fun summary(throwable: Throwable?): String {
        if (throwable == null) return "未知错误"
        val root = rootCause(throwable)
        val className = root.javaClass.name
        val message = root.message?.takeIf { it.isNotBlank() }
        val text = if (message != null) "$className: $message" else className
        return text.take(MAX_SUMMARY_CHARS)
    }

    /** UTC ISO-8601 时间。 */
    fun utcTimestamp(epochMs: Long): String {
        val format = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
        format.timeZone = TimeZone.getTimeZone("UTC")
        return format.format(Date(epochMs))
    }

    /** 完整堆栈（含 cause/suppressed），脱敏并做长度安全裁剪，保留头尾。 */
    fun formatThrowable(throwable: Throwable?, maxChars: Int = MAX_STACK_CHARS): String? {
        if (throwable == null) return null
        val raw = runCatching {
            val out = StringWriter()
            PrintWriter(out).use { writer -> throwable.printStackTrace(writer) }
            out.toString()
        }.getOrElse {
            "${throwable.javaClass.name}: ${throwable.message ?: "(no message)"}"
        }
        val redacted = DiagnosticRedactor.redact(raw)
        if (redacted.length <= maxChars) return redacted
        val half = maxChars / 2
        val head = redacted.substring(0, half)
        val tail = redacted.substring(redacted.length - half)
        return "$head\n... [堆栈过长，已省略 ${redacted.length - maxChars} 字符] ...\n$tail"
    }

    /** 将任意字符串消息安全脱敏并裁剪。 */
    fun safeMessage(message: String?, maxChars: Int = 8000): String {
        val redacted = DiagnosticRedactor.redact(message ?: "")
        return if (redacted.length <= maxChars) redacted else redacted.take(maxChars) + "…"
    }

    private fun trimMessage(message: String?): String {
        val safe = DiagnosticRedactor.redact(message ?: "")
        return if (safe.length <= 120) safe else safe.take(120) + "…"
    }
}

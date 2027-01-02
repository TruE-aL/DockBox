package com.sasa.box.diagnostics

import java.util.concurrent.atomic.AtomicBoolean

/**
 * 默认未捕获异常处理器安装器。
 *
 * - 同步记录崩溃（由调用方决定写入方式，默认走 [Diagnostics.crashSync]）；
 * - 记录后调用安装前的默认 handler，保留系统崩溃流程；
 * - 重复调用安全，不会重复包装；
 * - 日志逻辑自身异常被吞掉，避免形成崩溃循环。
 */
object CrashHandler {

    private val installed = AtomicBoolean(false)

    @Volatile
    private var wrapped: Thread.UncaughtExceptionHandler? = null

    fun install(onCrash: (Thread, Throwable) -> Unit = { thread, throwable ->
        Diagnostics.crashSync(thread, throwable)
    }): Boolean {
        if (!installed.compareAndSet(false, true)) return false
        val previous = runCatching { Thread.getDefaultUncaughtExceptionHandler() }.getOrNull()
        val handler = Thread.UncaughtExceptionHandler { thread, throwable ->
            runCatching { onCrash(thread, throwable) }
            if (previous != null) {
                runCatching { previous.uncaughtException(thread, throwable) }
            } else {
                throw RuntimeException("Uncaught exception in thread ${thread.name}", throwable)
            }
        }
        wrapped = handler
        Thread.setDefaultUncaughtExceptionHandler(handler)
        return true
    }

    /** 仅用于单测确认重复安装不会再次包装。 */
    internal fun currentHandlerForTest(): Thread.UncaughtExceptionHandler? = wrapped

    /** 仅测试用：恢复安装状态与默认 handler（不会在生产路径调用）。 */
    internal fun resetForTest(restore: Thread.UncaughtExceptionHandler?) {
        wrapped = null
        installed.set(false)
        Thread.setDefaultUncaughtExceptionHandler(restore)
    }
}

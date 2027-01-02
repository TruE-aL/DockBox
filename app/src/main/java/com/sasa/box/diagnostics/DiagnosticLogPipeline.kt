package com.sasa.box.diagnostics

import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.RejectedExecutionHandler
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/** 简单滑动窗口限速器（纯 JVM，可单测）。 */
class DiagnosticRateLimiter(
    private val maxPerWindow: Int = DEFAULT_MAX_PER_WINDOW,
    private val windowMs: Long = DEFAULT_WINDOW_MS,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {

    private var windowStart = 0L
    private var count = 0

    @Synchronized
    fun tryAcquire(): Boolean {
        val now = clock()
        if (now - windowStart >= windowMs) {
            windowStart = now
            count = 0
        }
        if (count >= maxPerWindow) return false
        count++
        return true
    }

    companion object {
        const val DEFAULT_MAX_PER_WINDOW = 200
        const val DEFAULT_WINDOW_MS = 1000L
    }
}

/**
 * 普通诊断日志的限速 + 有界队列写入器（纯 JVM，可单测）。
 *
 * - 单窗口超过 [maxPerWindow] 条直接丢弃，避免异常循环刷屏拖垮磁盘/CPU；
 * - 单线程执行；等待队列上限 [maxQueue]，队列满时丢弃新日志并计数；
 * - 写入失败绝不向外抛出。
 */
class DiagnosticLogPipeline(
    private val maxPerWindow: Int = DiagnosticRateLimiter.DEFAULT_MAX_PER_WINDOW,
    private val windowMs: Long = DiagnosticRateLimiter.DEFAULT_WINDOW_MS,
    private val maxQueue: Int = DEFAULT_MAX_QUEUE,
    clock: () -> Long = { System.currentTimeMillis() },
    private val write: (String) -> Unit,
) {

    private val rateLimiter = DiagnosticRateLimiter(maxPerWindow, windowMs, clock)
    private val droppedRateLimited = AtomicLong(0L)
    private val droppedQueueFull = AtomicLong(0L)
    private val queue = ArrayBlockingQueue<Runnable>(maxQueue.coerceAtLeast(1))
    private val executor = ThreadPoolExecutor(
        1,
        1,
        0L,
        TimeUnit.MILLISECONDS,
        queue,
        { runnable -> Thread(runnable, "dockbox-diagnostics").apply { isDaemon = true } },
        RejectedExecutionHandler { _, _ -> droppedQueueFull.incrementAndGet() },
    )

    val droppedRateLimitedCount: Long get() = droppedRateLimited.get()
    val droppedQueueFullCount: Long get() = droppedQueueFull.get()

    fun submit(line: String): Boolean {
        if (!rateLimiter.tryAcquire()) {
            droppedRateLimited.incrementAndGet()
            return false
        }
        val task = Runnable { runCatching { write(line) } }
        val before = droppedQueueFull.get()
        return try {
            executor.execute(task)
            droppedQueueFull.get() == before
        } catch (_: RejectedExecutionException) {
            droppedQueueFull.incrementAndGet()
            false
        }
    }

    /** 供测试/受控关闭使用。 */
    fun shutdown() {
        executor.shutdown()
        runCatching { executor.awaitTermination(2, TimeUnit.SECONDS) }
    }

    companion object {
        const val DEFAULT_MAX_QUEUE = 512
    }
}

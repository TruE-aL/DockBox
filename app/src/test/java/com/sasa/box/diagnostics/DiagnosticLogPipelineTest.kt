package com.sasa.box.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class DiagnosticLogPipelineTest {

    @Test
    fun `rate limiter enforces per-window quota`() {
        var now = 1_700_000_000_000L
        val limiter = DiagnosticRateLimiter(maxPerWindow = 2, windowMs = 1000, clock = { now })
        assertTrue(limiter.tryAcquire())
        assertTrue(limiter.tryAcquire())
        assertFalse("窗口内超过上限应拒绝", limiter.tryAcquire())
        now += 999
        assertFalse(limiter.tryAcquire())
        now += 1
        assertTrue("进入下一个窗口后恢复", limiter.tryAcquire())
    }

    @Test
    fun `pipeline rate limits log submissions`() {
        var now = 1_700_000_000_000L
        val written = Collections.synchronizedList(mutableListOf<String>())
        val pipeline = DiagnosticLogPipeline(
            maxPerWindow = 2,
            windowMs = 1000,
            maxQueue = 16,
            clock = { now },
            write = { written += it },
        )
        assertTrue(pipeline.submit("a"))
        assertTrue(pipeline.submit("b"))
        assertFalse("超过限速应丢弃", pipeline.submit("c"))
        assertEquals(1L, pipeline.droppedRateLimitedCount)
        pipeline.shutdown()
        assertEquals(listOf("a", "b"), written.toList())
    }

    @Test
    fun `pipeline drops logs when bounded queue is full`() {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val written = Collections.synchronizedList(mutableListOf<String>())
        val pipeline = DiagnosticLogPipeline(
            maxPerWindow = 100,
            windowMs = 1000,
            maxQueue = 2,
            write = { line ->
                if (line == "a") {
                    started.countDown()
                    release.await(5, TimeUnit.SECONDS)
                }
                written += line
            },
        )
        assertTrue(pipeline.submit("a"))
        assertTrue("worker 应开始处理第一条", started.await(2, TimeUnit.SECONDS))
        assertTrue(pipeline.submit("b"))
        assertTrue(pipeline.submit("c"))
        assertFalse("队列满时应丢弃新日志", pipeline.submit("d"))
        assertTrue("应记录队列满丢弃计数", pipeline.droppedQueueFullCount >= 1)
        release.countDown()
        pipeline.shutdown()
        assertEquals(setOf("a", "b", "c"), written.toSet())
        assertFalse("被丢弃的日志不应写入", written.contains("d"))
    }
}

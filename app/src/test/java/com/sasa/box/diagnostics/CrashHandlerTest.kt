package com.sasa.box.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class CrashHandlerTest {

    @Test
    fun `records crash and delegates to previous handler without duplicate install`() {
        val original = Thread.getDefaultUncaughtExceptionHandler()
        try {
            var previousCalls = 0
            val previous = Thread.UncaughtExceptionHandler { _, _ -> previousCalls++ }
            Thread.setDefaultUncaughtExceptionHandler(previous)
            CrashHandler.resetForTest(previous)

            var captured = 0
            val first = CrashHandler.install { _, _ -> captured++ }
            val installed = Thread.getDefaultUncaughtExceptionHandler()
            val second = CrashHandler.install { _, _ -> captured += 100 }
            assertTrue(first)
            assertFalse("重复初始化应安全返回 false", second)
            assertSame("重复安装不能再次包装 handler", installed, Thread.getDefaultUncaughtExceptionHandler())

            val boom = IllegalStateException("boom")
            requireNotNull(installed).uncaughtException(Thread.currentThread(), boom)
            assertEquals("崩溃应记录一次", 1, captured)
            assertEquals("必须继续调用原 handler", 1, previousCalls)
        } finally {
            CrashHandler.resetForTest(original)
        }
    }

    @Test
    fun `logger failure does not prevent previous handler or form crash loop`() {
        val original = Thread.getDefaultUncaughtExceptionHandler()
        try {
            var previousCalls = 0
            val previous = Thread.UncaughtExceptionHandler { _, _ -> previousCalls++ }
            Thread.setDefaultUncaughtExceptionHandler(previous)
            CrashHandler.resetForTest(previous)

            CrashHandler.install { _, _ -> throw RuntimeException("logger itself failed") }
            requireNotNull(Thread.getDefaultUncaughtExceptionHandler())
                .uncaughtException(Thread.currentThread(), RuntimeException("original crash"))
            assertEquals(1, previousCalls)
        } finally {
            CrashHandler.resetForTest(original)
        }
    }
}

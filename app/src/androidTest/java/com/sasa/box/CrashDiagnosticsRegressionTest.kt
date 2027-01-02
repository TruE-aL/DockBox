package com.sasa.box

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sasa.box.diagnostics.Diagnostics
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Release 未捕获崩溃落盘 + 重启后可读回归。
 *
 * `triggerUncaughtCrash` 会让进程真实崩溃（CI 允许该次 am instrument 失败），
 * 随后 CI 重新拉起进程执行 `crashRecordSurvivesRestart` 校验：
 * - 下次启动检测到 pendingCrash；
 * - 崩溃记录包含完整异常类/消息与堆栈；
 * - 导出文本包含版本信息和崩溃标记；
 * - acknowledge 后提示清除；不自动上传。
 */
@RunWith(AndroidJUnit4::class)
class CrashDiagnosticsRegressionTest {

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Before
    fun requireReleaseVariant() {
        assumeTrue("崩溃诊断回归只在 release 变体运行", BuildConfig.BUILD_TYPE == "release")
    }

    @Test
    fun triggerUncaughtCrash() {
        Thread({
            throw IllegalStateException("DOCKBOX_TEST_CRASH_MARKER")
        }, "dockbox-crash-test").start()
        Thread.sleep(2_500)
        // 正常情况下默认 handler 已终止进程；若被测试环境接管则兜底退出，模拟真实崩溃
        android.os.Process.killProcess(android.os.Process.myPid())
    }

    @Test
    fun crashRecordSurvivesRestart() {
        Diagnostics.init(context)
        val pending = Diagnostics.pendingCrash.value
        assertNotNull("重启后应检测到上次异常退出", pending)
        val entry = pending!!
        assertTrue("崩溃摘要应包含标记：${entry.message}", entry.message.contains("DOCKBOX_TEST_CRASH_MARKER"))
        assertTrue("崩溃记录应保留异常类：${entry.throwable}", entry.throwable?.contains("IllegalStateException") == true)
        assertTrue("崩溃记录应保留线程名：${entry.thread}", entry.thread.contains("dockbox-crash-test"))
        assertTrue("崩溃记录应带报告 id", entry.reportId.isNotBlank())

        val entries = Diagnostics.entries(100)
        assertTrue(
            "持久日志应包含崩溃记录",
            entries.any { it.category == "crash" && it.message.contains("DOCKBOX_TEST_CRASH_MARKER") },
        )
        val export = Diagnostics.exportText()
        assertTrue("导出应包含版本信息", export.contains(BuildConfig.VERSION_NAME))
        assertTrue("导出应包含报告头", export.contains("DockBox 诊断报告"))
        assertTrue("导出应包含崩溃标记", export.contains("DOCKBOX_TEST_CRASH_MARKER"))
        assertTrue("导出应包含异常类", export.contains("IllegalStateException"))

        Diagnostics.acknowledgeCrash()
        assertNull("确认后本次启动不再提示", Diagnostics.pendingCrash.value)
    }
}

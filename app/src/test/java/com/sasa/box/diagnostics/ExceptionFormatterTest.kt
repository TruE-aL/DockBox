package com.sasa.box.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.InvocationTargetException

class ExceptionFormatterTest {

    @Test
    fun `unwraps InvocationTargetException and preserves root cause message and stack`() {
        val root = NoSuchMethodError("no method PluginManifest.<init>(...DefaultConstructorMarker)V")
        val wrapped = InvocationTargetException(root, "reflect invoke failed")
        val outer = IllegalStateException("导入失败", wrapped)

        assertSame(root, ExceptionFormatter.rootCause(outer))
        val chain = ExceptionFormatter.chain(outer)
        assertTrue("异常链应包含外层: $chain", chain.contains("IllegalStateException"))
        assertTrue("异常链应包含反射包装: $chain", chain.contains("InvocationTargetException"))
        assertTrue("异常链应包含根因: $chain", chain.contains("NoSuchMethodError"))

        val summary = ExceptionFormatter.summary(outer)
        assertTrue("摘要应展示根因而非 InvocationTargetException: $summary", summary.contains("NoSuchMethodError"))
        assertTrue(summary.contains("DefaultConstructorMarker"))

        val stack = ExceptionFormatter.formatThrowable(outer)
        assertNotNull(stack)
        assertTrue("堆栈应包含根因消息: $stack", stack!!.contains("NoSuchMethodError"))
        assertTrue("堆栈应包含根因消息文本", stack.contains("DefaultConstructorMarker"))
        assertTrue("堆栈应包含调用栈帧", stack.contains("ExceptionFormatterTest"))
    }

    @Test
    fun `summary does not lose class name when message is null`() {
        val error = IllegalStateException()
        val summary = ExceptionFormatter.summary(error)
        assertEquals("java.lang.IllegalStateException", summary)
    }
}

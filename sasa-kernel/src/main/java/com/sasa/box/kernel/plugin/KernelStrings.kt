package com.sasa.box.kernel.plugin

import java.util.Locale

/**
 * 内核无 Android Context，使用系统 Locale 在中文（默认）与英文之间选择用户可见提示。
 * 仅覆盖需要直接展示给用户的内核错误/状态文案；日志与内部异常仍以中文为主。
 */
object KernelStrings {
    fun text(zh: String, en: String): String =
        if (Locale.getDefault().language.equals("en", ignoreCase = true)) en else zh
}

package com.sasa.box.plugin.comic.venera

import android.util.Base64
import java.io.ByteArrayInputStream
import java.util.zip.GZIPInputStream

/**
 * Venera 官方 JS 运行时库（init.js）与 DockBox 桥接辅助函数。
 *
 * 来源：https://github.com/venera-app/venera 的 assets/init.js（GPL-3.0），
 * 仅将 setTimeout 改为同步实现以适配 DockBox 的同步桥接层；
 * dockbox.js 为 DockBox 自己补充的标准化辅助函数。
 * 源码保存在 src/main/venera/，此处为压缩后的内嵌副本（约 13636 字节）。
 */
internal object VeneraJsInit {
    val script: String by lazy {
        val raw = Base64.decode(encoded, Base64.DEFAULT)
        GZIPInputStream(ByteArrayInputStream(raw)).use { input ->
            input.readBytes().toString(Charsets.UTF_8)
        }
    }

    private val encoded: String =
        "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" +
        "QdRrIHfbONZN4b3fc8js/wFCQ26EPdkAAA=="
}

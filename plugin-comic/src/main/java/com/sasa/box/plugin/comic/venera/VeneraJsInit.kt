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
 * 源码保存在 src/main/venera/，此处为压缩后的内嵌副本。
 */
internal object VeneraJsInit {
    val script: String by lazy {
        val raw = Base64.decode(encoded, Base64.DEFAULT)
        GZIPInputStream(ByteArrayInputStream(raw)).use { input ->
            input.readBytes().toString(Charsets.UTF_8)
        }
    }

    private val encoded: String =
        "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"
}

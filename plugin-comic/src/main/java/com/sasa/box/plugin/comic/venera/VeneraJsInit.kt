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

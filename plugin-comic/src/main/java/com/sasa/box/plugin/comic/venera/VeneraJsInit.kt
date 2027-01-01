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
        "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" +
        "qjlwqPzva/rq1p2yWzuZX88zt/8PyTk2XRbzAAA="
}

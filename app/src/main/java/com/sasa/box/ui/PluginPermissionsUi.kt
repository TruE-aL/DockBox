package com.sasa.box.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.ui.graphics.vector.ImageVector

internal data class PluginPermissionInfo(
    val icon: ImageVector,
    val title: String,
    val description: String,
)

/** 插件权限的中文展示（图标 + 说明），未知权限也给出明确提示。 */
internal fun permissionInfo(id: String): PluginPermissionInfo = when (id) {
    "network" -> PluginPermissionInfo(
        Icons.Default.Wifi,
        "网络访问",
        "允许插件访问互联网，用于加载源内容、图片与更新数据",
    )
    "storage" -> PluginPermissionInfo(
        Icons.Default.Storage,
        "本地存储",
        "允许插件读写自己的私有目录与缓存文件",
    )
    "runtime.python" -> PluginPermissionInfo(
        Icons.Default.Build,
        "Python 运行时",
        "允许插件调用内置 Python 运行时执行影视源脚本",
    )
    "webview" -> PluginPermissionInfo(
        Icons.Default.Language,
        "网页视图",
        "允许插件使用 WebView 打开登录页或网页内容",
    )
    else -> PluginPermissionInfo(
        Icons.Default.Build,
        id,
        "插件声明了未识别的权限，当前版本不会赋予额外能力",
    )
}

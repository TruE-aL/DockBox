package com.sasa.box.ui

import android.content.Context
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.ui.graphics.vector.ImageVector
import com.sasa.box.R

internal data class PluginPermissionInfo(
    val icon: ImageVector,
    val title: String,
    val description: String,
)

/** 插件权限的本地化展示（图标 + 说明），未知权限也给出明确提示。 */
internal fun permissionInfo(context: Context, id: String): PluginPermissionInfo = when (id) {
    "network" -> PluginPermissionInfo(
        Icons.Default.Wifi,
        context.getString(R.string.permission_network_title),
        context.getString(R.string.permission_network_desc),
    )
    "storage" -> PluginPermissionInfo(
        Icons.Default.Storage,
        context.getString(R.string.permission_storage_title),
        context.getString(R.string.permission_storage_desc),
    )
    "runtime.python" -> PluginPermissionInfo(
        Icons.Default.Build,
        context.getString(R.string.permission_python_title),
        context.getString(R.string.permission_python_desc),
    )
    "webview" -> PluginPermissionInfo(
        Icons.Default.Language,
        context.getString(R.string.permission_webview_title),
        context.getString(R.string.permission_webview_desc),
    )
    else -> PluginPermissionInfo(
        Icons.Default.Build,
        id,
        context.getString(R.string.permission_unknown_desc),
    )
}

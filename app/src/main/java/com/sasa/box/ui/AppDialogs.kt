package com.sasa.box.ui

import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.sasa.box.kernel.plugin.PluginManifest

@Composable
internal fun ImportConfirmDialog(
    uri: Uri,
    importing: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!importing) onDismiss() },
        icon = { Icon(Icons.Default.Warning, contentDescription = null) },
        title = { Text("导入外部插件？") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("插件包中的 DEX 代码会在 DockBox 进程内执行，拥有与宿主相同的应用权限。只导入你信任的来源。")
                Text(
                    text = uri.lastPathSegment ?: "所选文件",
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text("导入不会覆盖同 id 的现有插件。")
            }
        },
        confirmButton = {
            TextButton(enabled = !importing, onClick = onConfirm) {
                Text(if (importing) "导入中…" else "继续导入")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !importing) {
                Text("取消")
            }
        },
    )
}

@Composable
internal fun UninstallConfirmDialog(
    manifest: PluginManifest,
    uninstalling: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!uninstalling) onDismiss() },
        title = { Text("卸载 ${manifest.name}？") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("会级联卸载挂在它下面的子插件，并删除插件目录。之后可以重新导入。")
                Text(
                    text = manifest.id,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(enabled = !uninstalling, onClick = onConfirm) {
                Text(if (uninstalling) "卸载中…" else "卸载")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

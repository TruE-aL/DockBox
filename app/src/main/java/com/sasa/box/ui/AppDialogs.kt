package com.sasa.box.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.sasa.box.kernel.SasaKernel
import com.sasa.box.kernel.plugin.PluginManifest
import com.sasa.box.kernel.security.PluginSignature
import com.sasa.box.plugin.PluginBootstrap
import com.sasa.box.plugin.PluginTrustDecision
import com.sasa.box.ui.content.HostSourcesTab

private data class InfoRowModel(val label: String, val value: String)

@Composable
internal fun ImportConfirmDialog(
    prepared: PluginBootstrap.PreparedPackage,
    importing: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (expectedSha256: String, allowKeyChange: Boolean) -> Unit,
) {
    var expectedSha by remember(prepared.sha256) { mutableStateOf("") }
    var keyChangeAccepted by remember(prepared) { mutableStateOf(false) }
    val manifest = prepared.manifest
    val title = if (prepared.isUpgrade) "确认升级插件？" else "确认安装外部插件？"
    val keyChanged = prepared.trustDecision is PluginTrustDecision.KeyChanged
    AlertDialog(
        onDismissRequest = { if (!importing) onDismiss() },
        icon = { Icon(Icons.Default.Warning, contentDescription = null) },
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        InfoRow("名称", manifest.name)
                        InfoRow("ID", manifest.id)
                        InfoRow(
                            "版本",
                            if (prepared.isUpgrade) {
                                "v${prepared.installedVersion} → v${manifest.version}"
                            } else {
                                "v${manifest.version}"
                            },
                        )
                        InfoRow("作者", manifest.author?.takeIf { it.isNotBlank() } ?: "未声明")
                        InfoRow("类型", "${manifest.kind} · ${manifest.engine}")
                        InfoRow("来源", prepared.displayName)
                        InfoRow("大小", formatSize(prepared.sizeBytes))
                        InfoRow("SHA-256", prepared.sha256)
                        InfoRow("签名", prepared.signature.displayStatus)
                    }
                }
                PermissionSection(manifest)
                SignatureNotice(prepared)
                if (keyChanged) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = keyChangeAccepted,
                            onCheckedChange = { keyChangeAccepted = it },
                            enabled = !importing,
                        )
                        Text(
                            text = "我确认该签名公钥已更换，并信任新公钥",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Text(
                    text = "等价于安装 APK：插件包内的 DEX 代码会在 DockBox 进程内执行，拥有与宿主相同的应用权限，且可访问你的网络与本地数据。只安装你信任的来源。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
                OutlinedTextField(
                    value = expectedSha,
                    onValueChange = { expectedSha = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("SHA-256 校验（可选）") },
                    placeholder = { Text("留空则跳过校验") },
                    singleLine = true,
                    enabled = !importing,
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = !importing && (!keyChanged || keyChangeAccepted),
                onClick = { onConfirm(expectedSha, keyChangeAccepted) },
            ) {
                Text(
                    when {
                        importing -> "处理中…"
                        prepared.isUpgrade -> "同意并升级"
                        else -> "同意并安装"
                    },
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !importing) { Text("取消") }
        },
    )
}

@Composable
private fun PermissionSection(manifest: PluginManifest) {
    Text(
        text = "权限声明",
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
    )
    if (manifest.permissions.isEmpty()) {
        Text(
            text = "未声明额外权限",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    manifest.permissions.forEach { id ->
        val info = permissionInfo(id)
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = info.icon,
                contentDescription = null,
                modifier = Modifier.padding(end = 10.dp),
            )
            Column(Modifier.weight(1f)) {
                Text(text = info.title, style = MaterialTheme.typography.bodyMedium)
                Text(
                    text = info.description,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun SignatureNotice(prepared: PluginBootstrap.PreparedPackage) {
    when (val trust = prepared.trustDecision) {
        PluginTrustDecision.Unsigned -> Text(
            text = "未签名插件：无法验证来源与完整性，安装时请谨慎确认。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
        is PluginTrustDecision.Trusted -> Text(
            text = "签名已验证，公钥指纹 ${trust.pubkeyId} 已受信。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary,
        )
        is PluginTrustDecision.FirstUse -> Text(
            text = "首次使用公钥 ${trust.pubkeyId}，安装成功后将记录该公钥（TOFU）。请确认该插件来源渠道可信；首次信任后同密钥不再提示。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        is PluginTrustDecision.KeyChanged -> Text(
            text = "警告：pubkeyId=${trust.pubkeyId} 的公钥与已记录的不一致，可能是密钥更换或中间人替换。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            fontWeight = FontWeight.SemiBold,
        )
    }
    if (prepared.signature !is PluginSignature.VerifyResult.Verified &&
        prepared.signature !is PluginSignature.VerifyResult.Unsigned
    ) {
        Text(
            text = "签名状态异常：${prepared.signature.displayStatus}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(end = 10.dp),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f),
        )
    }
}

private fun formatSize(bytes: Long): String = when {
    bytes >= 1024 * 1024 -> "%.2f MB".format(bytes / 1024.0 / 1024.0)
    bytes >= 1024 -> "%.1f KB".format(bytes / 1024.0)
    else -> "$bytes B"
}

/**
 * 插件控制台里的源管理兜底入口：自定义 Dock 隐藏默认四 Tab 后，用户仍能从这里导入/管理该 HOST 的源。
 */
@Composable
internal fun HostSourceManagerDialog(
    kernel: SasaKernel,
    manifest: PluginManifest,
    revision: Long,
    onDismiss: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "${manifest.name} · 源管理",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onDismiss) { Text("关闭") }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                val contentType = manifest.contentType
                if (contentType == null) {
                    Text(
                        text = "该插件未声明内容类型",
                        modifier = Modifier.padding(16.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Box(Modifier.weight(1f)) {
                        HostSourcesTab(
                            kernel = kernel,
                            hostId = manifest.id,
                            contentType = contentType,
                            revision = revision,
                            onOpenDiscover = onDismiss,
                        )
                    }
                }
            }
        }
    }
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
                Text("会级联卸载挂在它下面的子插件，删除插件目录与插件数据目录。之后可以重新导入。")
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

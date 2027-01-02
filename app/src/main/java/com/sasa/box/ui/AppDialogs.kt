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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.sasa.box.R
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
    val title = stringResource(
        if (prepared.isUpgrade) R.string.import_title_upgrade else R.string.import_title_install,
    )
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
                        InfoRow(stringResource(R.string.info_name), manifest.name)
                        InfoRow("ID", manifest.id)
                        InfoRow(
                            stringResource(R.string.info_version),
                            if (prepared.isUpgrade) {
                                stringResource(
                                    R.string.info_version_upgrade,
                                    prepared.installedVersion.orEmpty(),
                                    manifest.version,
                                )
                            } else {
                                stringResource(R.string.info_version_single, manifest.version)
                            },
                        )
                        InfoRow(
                            stringResource(R.string.info_author),
                            manifest.author?.takeIf { it.isNotBlank() }
                                ?: stringResource(R.string.info_undeclared),
                        )
                        InfoRow(stringResource(R.string.info_type), "${manifest.kind} · ${manifest.engine}")
                        InfoRow(stringResource(R.string.info_source), prepared.displayName)
                        InfoRow(stringResource(R.string.info_size), formatSize(prepared.sizeBytes))
                        InfoRow("SHA-256", prepared.sha256)
                        InfoRow(stringResource(R.string.info_signature), prepared.signature.displayStatus)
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
                            text = stringResource(R.string.trust_key_change_ack),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Text(
                    text = stringResource(R.string.import_risk_text),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
                OutlinedTextField(
                    value = expectedSha,
                    onValueChange = { expectedSha = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.import_sha_label)) },
                    placeholder = { Text(stringResource(R.string.import_sha_placeholder)) },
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
                        importing -> stringResource(R.string.import_processing)
                        prepared.isUpgrade -> stringResource(R.string.import_agree_upgrade)
                        else -> stringResource(R.string.import_agree_install)
                    },
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !importing) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

@Composable
private fun PermissionSection(manifest: PluginManifest) {
    val context = androidx.compose.ui.platform.LocalContext.current
    Text(
        text = stringResource(R.string.permission_section),
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
    )
    if (manifest.permissions.isEmpty()) {
        Text(
            text = stringResource(R.string.permission_none),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        return
    }
    manifest.permissions.forEach { id ->
        val info = permissionInfo(context, id)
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
            text = stringResource(R.string.trust_unsigned),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
        is PluginTrustDecision.Trusted -> Text(
            text = stringResource(R.string.trust_trusted, trust.pubkeyId),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary,
        )
        is PluginTrustDecision.FirstUse -> Text(
            text = stringResource(R.string.trust_first_use, trust.pubkeyId),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        is PluginTrustDecision.KeyChanged -> Text(
            text = stringResource(R.string.trust_key_changed, trust.pubkeyId),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            fontWeight = FontWeight.SemiBold,
        )
    }
    if (prepared.signature !is PluginSignature.VerifyResult.Verified &&
        prepared.signature !is PluginSignature.VerifyResult.Unsigned
    ) {
        Text(
            text = stringResource(R.string.trust_abnormal, prepared.signature.displayStatus),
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
                        text = stringResource(R.string.host_sources_dialog_title, manifest.name),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                val contentType = manifest.contentType
                if (contentType == null) {
                    Text(
                        text = stringResource(R.string.host_sources_no_type),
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
        title = { Text(stringResource(R.string.uninstall_title, manifest.name)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.uninstall_desc))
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
                Text(
                    stringResource(
                        if (uninstalling) R.string.uninstalling else R.string.uninstall_action,
                    ),
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

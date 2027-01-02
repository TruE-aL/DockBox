package com.sasa.box.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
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

@OptIn(ExperimentalMaterial3Api::class)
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
    val toggleKeyChange: (Boolean) -> Unit = { keyChangeAccepted = it }
    val confirmText = when {
        importing -> stringResource(R.string.import_processing)
        prepared.isUpgrade -> stringResource(R.string.import_agree_upgrade)
        else -> stringResource(R.string.import_agree_install)
    }
    ModalBottomSheet(onDismissRequest = { if (!importing) onDismiss() }) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp)) {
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
                SignatureNotice(prepared)
                PermissionSection(manifest)
                if (keyChanged) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !importing) { keyChangeAccepted = !keyChangeAccepted }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = keyChangeAccepted,
                            onCheckedChange = if (!importing) toggleKeyChange else null,
                        )
                        Text(stringResource(R.string.trust_key_change_ack))
                    }
                }
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            Icons.Default.Warning,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(end = 8.dp),
                        )
                        Text(
                            text = stringResource(R.string.import_risk_text),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                OutlinedTextField(
                    value = expectedSha,
                    onValueChange = { expectedSha = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.import_sha_label)) },
                    placeholder = { Text(stringResource(R.string.import_sha_placeholder)) },
                    singleLine = true,
                    enabled = !importing,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = onDismiss,
                        enabled = !importing,
                        modifier = Modifier.weight(1f),
                    ) { Text(stringResource(R.string.action_cancel)) }
                    Button(
                        onClick = { onConfirm(expectedSha, keyChangeAccepted) },
                        enabled = !importing && (!keyChanged || keyChangeAccepted),
                        modifier = Modifier.weight(1f),
                        colors = if (keyChanged) {
                            ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError,
                            )
                        } else {
                            ButtonDefaults.buttonColors()
                        },
                    ) {
                        if (importing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = LocalContentColor.current,
                            )
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(confirmText)
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionSection(manifest: PluginManifest) {
    val context = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = stringResource(R.string.permission_section),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            fontWeight = FontWeight.SemiBold,
        )
        if (manifest.permissions.isEmpty()) {
            Text(
                text = stringResource(R.string.permission_none),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            manifest.permissions.forEach { id ->
                val info = permissionInfo(context, id)
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = info.icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(end = 10.dp),
                    )
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = info.title,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = info.description,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SignatureNotice(prepared: PluginBootstrap.PreparedPackage) {
    val trust = prepared.trustDecision
    val trustText = when (trust) {
        PluginTrustDecision.Unsigned -> stringResource(R.string.trust_unsigned)
        is PluginTrustDecision.Trusted -> stringResource(R.string.trust_trusted, trust.pubkeyId)
        is PluginTrustDecision.FirstUse -> stringResource(R.string.trust_first_use, trust.pubkeyId)
        is PluginTrustDecision.KeyChanged -> stringResource(R.string.trust_key_changed, trust.pubkeyId)
    }
    val trustColors = when (trust) {
        PluginTrustDecision.Unsigned ->
            MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
        is PluginTrustDecision.Trusted ->
            MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
        is PluginTrustDecision.FirstUse ->
            MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        is PluginTrustDecision.KeyChanged ->
            MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
    }
    Surface(
        color = trustColors.first,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Default.Warning,
                contentDescription = null,
                tint = trustColors.second,
                modifier = Modifier.padding(end = 8.dp),
            )
            Text(
                text = trustText,
                style = MaterialTheme.typography.bodySmall,
                color = trustColors.second,
                modifier = Modifier.weight(1f),
            )
        }
    }
    if (prepared.signature !is PluginSignature.VerifyResult.Verified &&
        prepared.signature !is PluginSignature.VerifyResult.Unsigned
    ) {
        Surface(
            color = MaterialTheme.colorScheme.errorContainer,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Default.Warning,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(end = 8.dp),
                )
                Text(
                    text = stringResource(R.string.trust_abnormal, prepared.signature.displayStatus),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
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
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
    }
}

private fun formatSize(bytes: Long): String = when {
    bytes >= 1024 * 1024 -> "%.2f MB".format(bytes / 1024.0 / 1024.0)
    bytes >= 1024 -> "%.1f KB".format(bytes / 1024.0)
    else -> "$bytes B"
}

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
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
        ) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.host_sources_dialog_title, manifest.name),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onDismiss) {
                        Text(stringResource(R.string.action_close))
                    }
                }
                HorizontalDivider()
                val contentType = manifest.contentType
                if (contentType == null) {
                    Text(
                        text = stringResource(R.string.host_sources_no_type),
                        modifier = Modifier.padding(16.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    androidx.compose.foundation.layout.Box(Modifier.weight(1f)) {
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
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(R.string.uninstall_desc),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = manifest.id,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = !uninstalling,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
            ) {
                Text(
                    stringResource(
                        if (uninstalling) R.string.uninstalling else R.string.uninstall_action,
                    ),
                )
            }
        },
        dismissButton = {
            TextButton(onClick = { if (!uninstalling) onDismiss() }) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

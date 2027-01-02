package com.sasa.box.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import com.sasa.box.R
import com.sasa.box.kernel.SasaKernel
import com.sasa.box.kernel.plugin.PluginManifest
import com.sasa.box.kernel.security.PluginSignature
import com.sasa.box.plugin.PluginBootstrap
import com.sasa.box.plugin.PluginTrustDecision
import com.sasa.box.ui.calm.Calm
import com.sasa.box.ui.calm.CalmBanner
import com.sasa.box.ui.calm.CalmButton
import com.sasa.box.ui.calm.CalmButtonVariant
import com.sasa.box.ui.calm.CalmCard
import com.sasa.box.ui.calm.CalmCheckRow
import com.sasa.box.ui.calm.CalmDialog
import com.sasa.box.ui.calm.CalmDivider
import com.sasa.box.ui.calm.CalmSheet
import com.sasa.box.ui.calm.CalmTextField
import com.sasa.box.ui.calm.CalmTone
import com.sasa.box.ui.content.HostSourcesTab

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
    CalmSheet(
        onDismiss = { if (!importing) onDismiss() },
        title = title,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            CalmCard(padding = androidx.compose.foundation.layout.PaddingValues(14.dp)) {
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
            SignatureNotice(prepared)
            PermissionSection(manifest)
            if (keyChanged) {
                CalmCheckRow(
                    checked = keyChangeAccepted,
                    onCheckedChange = { keyChangeAccepted = it },
                    text = stringResource(R.string.trust_key_change_ack),
                    enabled = !importing,
                )
            }
            CalmBanner(
                text = stringResource(R.string.import_risk_text),
                tone = CalmTone.Danger,
                icon = Icons.Default.Warning,
            )
            CalmTextField(
                value = expectedSha,
                onValueChange = { expectedSha = it },
                modifier = Modifier.fillMaxWidth(),
                label = stringResource(R.string.import_sha_label),
                placeholder = stringResource(R.string.import_sha_placeholder),
                singleLine = true,
                enabled = !importing,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CalmButton(
                    text = stringResource(R.string.action_cancel),
                    onClick = onDismiss,
                    enabled = !importing,
                    variant = CalmButtonVariant.Secondary,
                    modifier = Modifier.weight(1f),
                )
                CalmButton(
                    text = when {
                        importing -> stringResource(R.string.import_processing)
                        prepared.isUpgrade -> stringResource(R.string.import_agree_upgrade)
                        else -> stringResource(R.string.import_agree_install)
                    },
                    onClick = { onConfirm(expectedSha, keyChangeAccepted) },
                    enabled = !importing && (!keyChanged || keyChangeAccepted),
                    loading = importing,
                    variant = if (keyChanged) CalmButtonVariant.Danger else CalmButtonVariant.Primary,
                    modifier = Modifier.weight(1f),
                )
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
            color = Calm.colors.text,
            fontWeight = FontWeight.SemiBold,
        )
        if (manifest.permissions.isEmpty()) {
            Text(
                text = stringResource(R.string.permission_none),
                style = MaterialTheme.typography.bodySmall,
                color = Calm.colors.text2,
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
                        tint = Calm.colors.accent,
                        modifier = Modifier.padding(end = 10.dp),
                    )
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = info.title,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Calm.colors.text,
                        )
                        Text(
                            text = info.description,
                            style = MaterialTheme.typography.labelSmall,
                            color = Calm.colors.text2,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SignatureNotice(prepared: PluginBootstrap.PreparedPackage) {
    when (val trust = prepared.trustDecision) {
        PluginTrustDecision.Unsigned -> CalmBanner(
            text = stringResource(R.string.trust_unsigned),
            tone = CalmTone.Danger,
        )
        is PluginTrustDecision.Trusted -> CalmBanner(
            text = stringResource(R.string.trust_trusted, trust.pubkeyId),
            tone = CalmTone.Success,
        )
        is PluginTrustDecision.FirstUse -> CalmBanner(
            text = stringResource(R.string.trust_first_use, trust.pubkeyId),
            tone = CalmTone.Accent,
        )
        is PluginTrustDecision.KeyChanged -> CalmBanner(
            text = stringResource(R.string.trust_key_changed, trust.pubkeyId),
            tone = CalmTone.Danger,
        )
    }
    if (prepared.signature !is PluginSignature.VerifyResult.Verified &&
        prepared.signature !is PluginSignature.VerifyResult.Unsigned
    ) {
        CalmBanner(
            text = stringResource(R.string.trust_abnormal, prepared.signature.displayStatus),
            tone = CalmTone.Danger,
        )
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = Calm.colors.text3,
            modifier = Modifier.padding(end = 10.dp),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Medium,
            color = Calm.colors.text,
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
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
    ) {
        androidx.compose.material3.Surface(
            modifier = Modifier.fillMaxSize(),
            color = Calm.colors.bg,
        ) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.host_sources_dialog_title, manifest.name),
                        style = MaterialTheme.typography.titleMedium,
                        color = Calm.colors.text,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    CalmButton(
                        text = stringResource(R.string.action_close),
                        onClick = onDismiss,
                        variant = CalmButtonVariant.Ghost,
                    )
                }
                CalmDivider()
                val contentType = manifest.contentType
                if (contentType == null) {
                    Text(
                        text = stringResource(R.string.host_sources_no_type),
                        modifier = Modifier.padding(16.dp),
                        color = Calm.colors.text2,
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
    CalmDialog(
        title = stringResource(R.string.uninstall_title, manifest.name),
        onDismiss = { if (!uninstalling) onDismiss() },
        confirmLabel = stringResource(
            if (uninstalling) R.string.uninstalling else R.string.uninstall_action,
        ),
        onConfirm = onConfirm,
        dismissLabel = stringResource(R.string.action_cancel),
        confirmEnabled = !uninstalling,
        danger = true,
    ) {
        Text(
            stringResource(R.string.uninstall_desc),
            style = MaterialTheme.typography.bodyMedium,
            color = Calm.colors.text2,
        )
        Text(
            text = manifest.id,
            fontFamily = FontFamily.Monospace,
            style = MaterialTheme.typography.bodySmall,
            color = Calm.colors.text3,
        )
    }
}

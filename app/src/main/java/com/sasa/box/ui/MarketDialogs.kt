package com.sasa.box.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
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
import com.sasa.box.kernel.security.PluginSignature
import com.sasa.box.market.MarketSettings
import com.sasa.box.plugin.PluginBootstrap
import com.sasa.box.plugin.PluginTrustDecision
import com.sasa.box.ui.calm.Calm
import com.sasa.box.ui.calm.CalmBadge
import com.sasa.box.ui.calm.CalmBanner
import com.sasa.box.ui.calm.CalmButton
import com.sasa.box.ui.calm.CalmButtonVariant
import com.sasa.box.ui.calm.CalmCard
import com.sasa.box.ui.calm.CalmCheckRow
import com.sasa.box.ui.calm.CalmDialog
import com.sasa.box.ui.calm.CalmDivider
import com.sasa.box.ui.calm.CalmIconButton
import com.sasa.box.ui.calm.CalmProgress
import com.sasa.box.ui.calm.CalmSheet
import com.sasa.box.ui.calm.CalmTextField
import com.sasa.box.ui.calm.CalmTone

@Composable
internal fun CalmDownloadProgressDialog(progressText: String) {
    androidx.compose.ui.window.Dialog(onDismissRequest = {}) {
        CalmCard {
            Text(
                text = stringResource(R.string.market_prepare_title),
                style = MaterialTheme.typography.titleMedium,
                color = Calm.colors.text,
            )
            Spacer(Modifier.padding(top = 8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(
                    modifier = Modifier.size(22.dp),
                    strokeWidth = 2.dp,
                    color = Calm.colors.accent,
                )
                Spacer(Modifier.width(12.dp))
                Text(progressText, style = MaterialTheme.typography.bodyMedium, color = Calm.colors.text)
            }
            Spacer(Modifier.padding(top = 10.dp))
            CalmProgress()
        }
    }
}

@Composable
internal fun BatchInstallDialog(
    packages: List<PluginBootstrap.PreparedPackage>,
    installing: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (allowKeyChange: Boolean) -> Unit,
) {
    val context = LocalContext.current
    val keyChanged = packages.any { it.trustDecision is PluginTrustDecision.KeyChanged }
    val hasUnsigned = packages.any { it.signature !is PluginSignature.VerifyResult.Verified }
    var acknowledged by remember(packages) { mutableStateOf(false) }
    CalmSheet(
        onDismiss = { if (!installing) onDismiss() },
        title = stringResource(R.string.market_batch_title, packages.size),
    ) {
        Column(
            modifier = Modifier.verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            packages.forEach { pkg ->
                val manifest = pkg.manifest
                CalmCard(padding = androidx.compose.foundation.layout.PaddingValues(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = manifest.name,
                            style = MaterialTheme.typography.titleSmall,
                            color = Calm.colors.text,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        CalmBadge(
                            text = if (pkg.installedVersion != null) {
                                "v${pkg.installedVersion} → v${manifest.version}"
                            } else {
                                "v${manifest.version}"
                            },
                            tone = CalmTone.Neutral,
                        )
                    }
                    Text(
                        text = manifest.id,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = Calm.colors.text3,
                    )
                    CalmBadge(
                        text = stringResource(
                            R.string.market_batch_signature_prefix,
                            pkg.signature.displayStatus,
                        ),
                        tone = if (pkg.signature is PluginSignature.VerifyResult.Verified) {
                            CalmTone.Success
                        } else {
                            CalmTone.Danger
                        },
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    Text(
                        text = stringResource(R.string.market_batch_permissions_prefix) +
                            if (manifest.permissions.isEmpty()) {
                                stringResource(R.string.market_batch_no_permissions)
                            } else {
                                manifest.permissions.joinToString("、") {
                                    permissionInfo(context, it).title
                                }
                            },
                        style = MaterialTheme.typography.labelSmall,
                        color = Calm.colors.text2,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    when (val trust = pkg.trustDecision) {
                        PluginTrustDecision.Unsigned -> CalmBanner(
                            text = stringResource(R.string.market_batch_unsigned_detail),
                            tone = CalmTone.Danger,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                        is PluginTrustDecision.Trusted -> Unit
                        is PluginTrustDecision.FirstUse -> CalmBanner(
                            text = stringResource(R.string.market_batch_first_use, trust.pubkeyId),
                            tone = CalmTone.Accent,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                        is PluginTrustDecision.KeyChanged -> CalmBanner(
                            text = stringResource(R.string.market_batch_key_changed, trust.pubkeyId),
                            tone = CalmTone.Danger,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                }
            }
            if (keyChanged) {
                CalmCheckRow(
                    checked = acknowledged,
                    onCheckedChange = { acknowledged = it },
                    text = stringResource(R.string.market_batch_key_change_ack),
                    enabled = !installing,
                )
            }
            CalmBanner(
                text = stringResource(
                    if (hasUnsigned) R.string.market_batch_unsigned_warning
                    else R.string.market_batch_install_warning,
                ),
                tone = if (hasUnsigned) CalmTone.Danger else CalmTone.Neutral,
                icon = Icons.Default.Warning,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CalmButton(
                    text = stringResource(R.string.market_batch_cancel),
                    onClick = onDismiss,
                    enabled = !installing,
                    variant = CalmButtonVariant.Secondary,
                    modifier = Modifier.weight(1f),
                )
                CalmButton(
                    text = stringResource(
                        if (installing) R.string.market_batch_installing else R.string.market_batch_agree,
                    ),
                    onClick = { onConfirm(acknowledged) },
                    enabled = !installing && (!keyChanged || acknowledged),
                    loading = installing,
                    variant = if (hasUnsigned) CalmButtonVariant.Danger else CalmButtonVariant.Primary,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
internal fun MarketIndexSettingsDialog(
    initial: List<String>,
    onDismiss: () -> Unit,
    onSave: (List<String>) -> Unit,
) {
    val context = LocalContext.current
    var urls by remember(initial) { mutableStateOf(initial) }
    var newUrl by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    CalmSheet(
        onDismiss = onDismiss,
        title = stringResource(R.string.market_index_settings_title),
    ) {
        Column(
            modifier = Modifier.verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            urls.forEach { url ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = url,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = Calm.colors.text2,
                        modifier = Modifier.weight(1f),
                    )
                    CalmIconButton(
                        icon = Icons.Default.Delete,
                        contentDescription = "移除索引源",
                        onClick = { urls = urls - url },
                        tint = Calm.colors.danger,
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                CalmTextField(
                    value = newUrl,
                    onValueChange = {
                        newUrl = it
                        error = null
                    },
                    modifier = Modifier.weight(1f),
                    label = stringResource(R.string.market_index_new_label),
                    placeholder = stringResource(R.string.market_index_new_placeholder),
                    singleLine = true,
                )
                CalmIconButton(
                    icon = Icons.Default.Add,
                    contentDescription = "添加索引源",
                    onClick = {
                        val trimmed = newUrl.trim()
                        if (!MarketSettings.isValidIndexUrl(trimmed)) {
                            error = context.getString(R.string.market_index_invalid)
                        } else if (trimmed in urls) {
                            error = context.getString(R.string.market_index_duplicate)
                        } else {
                            urls = urls + trimmed
                            newUrl = ""
                        }
                    },
                    tint = Calm.colors.accent,
                )
            }
            error?.let {
                Text(it, style = MaterialTheme.typography.labelSmall, color = Calm.colors.danger)
            }
            Text(
                text = stringResource(R.string.market_index_default, MarketSettings.DEFAULT_INDEX_URL),
                style = MaterialTheme.typography.labelSmall,
                color = Calm.colors.text3,
            )
            CalmButton(
                text = stringResource(R.string.market_index_reset),
                onClick = { urls = listOf(MarketSettings.DEFAULT_INDEX_URL) },
                variant = CalmButtonVariant.Ghost,
            )
            CalmDivider()
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CalmButton(
                    text = stringResource(R.string.market_index_cancel),
                    onClick = onDismiss,
                    variant = CalmButtonVariant.Secondary,
                    modifier = Modifier.weight(1f),
                )
                CalmButton(
                    text = stringResource(R.string.market_index_save),
                    onClick = { onSave(urls) },
                    variant = CalmButtonVariant.Primary,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

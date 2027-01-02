package com.sasa.box.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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

@Composable
internal fun MarketDownloadProgressDialog(progressText: String) {
    val colors = MaterialTheme.colorScheme
    androidx.compose.ui.window.Dialog(onDismissRequest = {}) {
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text(
                    text = stringResource(R.string.market_prepare_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.onSurface,
                )
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        strokeWidth = 2.dp,
                        color = colors.primary,
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = progressText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurface,
                    )
                }
                Spacer(Modifier.height(10.dp))
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BatchInstallDialog(
    packages: List<PluginBootstrap.PreparedPackage>,
    installing: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (allowKeyChange: Boolean) -> Unit,
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val keyChanged = packages.any { it.trustDecision is PluginTrustDecision.KeyChanged }
    val hasUnsigned = packages.any { it.signature !is PluginSignature.VerifyResult.Verified }
    var acknowledged by remember(packages) { mutableStateOf(false) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = { if (!installing) onDismiss() },
        sheetState = sheetState,
        containerColor = colors.surface,
        contentColor = colors.onSurface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.market_batch_title, packages.size),
                style = MaterialTheme.typography.titleLarge,
                color = colors.onSurface,
            )
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                packages.forEach { pkg ->
                    val manifest = pkg.manifest
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = manifest.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = colors.onSurface,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f),
                                )
                                Surface(shape = CircleShape, color = colors.surfaceVariant) {
                                    Text(
                                        text = if (pkg.installedVersion != null) {
                                            "v${pkg.installedVersion} → v${manifest.version}"
                                        } else {
                                            "v${manifest.version}"
                                        },
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.onSurfaceVariant,
                                    )
                                }
                            }
                            Text(
                                text = manifest.id,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = colors.onSurfaceVariant,
                            )
                            val verified = pkg.signature is PluginSignature.VerifyResult.Verified
                            Surface(
                                shape = CircleShape,
                                color = if (verified) colors.tertiaryContainer else colors.errorContainer,
                                modifier = Modifier.padding(top = 4.dp),
                            ) {
                                Text(
                                    text = stringResource(
                                        R.string.market_batch_signature_prefix,
                                        pkg.signature.displayStatus,
                                    ),
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (verified) {
                                        colors.onTertiaryContainer
                                    } else {
                                        colors.onErrorContainer
                                    },
                                )
                            }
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
                                color = colors.onSurfaceVariant,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                            when (val trust = pkg.trustDecision) {
                                PluginTrustDecision.Unsigned -> Surface(
                                    color = colors.errorContainer,
                                    shape = MaterialTheme.shapes.medium,
                                    modifier = Modifier.padding(top = 6.dp).fillMaxWidth(),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(Icons.Default.Warning, contentDescription = null)
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = stringResource(R.string.market_batch_unsigned_detail),
                                            style = MaterialTheme.typography.bodySmall,
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }
                                is PluginTrustDecision.Trusted -> Unit
                                is PluginTrustDecision.FirstUse -> Surface(
                                    color = colors.primaryContainer,
                                    shape = MaterialTheme.shapes.medium,
                                    modifier = Modifier.padding(top = 6.dp).fillMaxWidth(),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(Icons.Default.Warning, contentDescription = null)
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = stringResource(
                                                R.string.market_batch_first_use,
                                                trust.pubkeyId,
                                            ),
                                            style = MaterialTheme.typography.bodySmall,
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }
                                is PluginTrustDecision.KeyChanged -> Surface(
                                    color = colors.errorContainer,
                                    shape = MaterialTheme.shapes.medium,
                                    modifier = Modifier.padding(top = 6.dp).fillMaxWidth(),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(Icons.Default.Warning, contentDescription = null)
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = stringResource(
                                                R.string.market_batch_key_changed,
                                                trust.pubkeyId,
                                            ),
                                            style = MaterialTheme.typography.bodySmall,
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                if (keyChanged) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !installing) { acknowledged = !acknowledged }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = acknowledged,
                            onCheckedChange = { acknowledged = it },
                            enabled = !installing,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.market_batch_key_change_ack),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurface,
                        )
                    }
                }
                Surface(
                    color = if (hasUnsigned) colors.errorContainer else colors.surfaceVariant,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Default.Warning, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(
                                if (hasUnsigned) R.string.market_batch_unsigned_warning
                                else R.string.market_batch_install_warning,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = onDismiss,
                        enabled = !installing,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.market_batch_cancel))
                    }
                    Button(
                        onClick = { onConfirm(acknowledged) },
                        enabled = !installing && (!keyChanged || acknowledged),
                        modifier = Modifier.weight(1f),
                        colors = if (hasUnsigned) {
                            ButtonDefaults.buttonColors(
                                containerColor = colors.error,
                                contentColor = colors.onError,
                            )
                        } else {
                            ButtonDefaults.buttonColors()
                        },
                    ) {
                        if (installing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                            )
                        }
                        Text(
                            stringResource(
                                if (installing) R.string.market_batch_installing
                                else R.string.market_batch_agree,
                            ),
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MarketIndexSettingsDialog(
    initial: List<String>,
    onDismiss: () -> Unit,
    onSave: (List<String>) -> Unit,
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    var urls by remember(initial) { mutableStateOf(initial) }
    var newUrl by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.surface,
        contentColor = colors.onSurface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.market_index_settings_title),
                style = MaterialTheme.typography.titleLarge,
                color = colors.onSurface,
            )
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
                            color = colors.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = { urls = urls - url }) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = "移除索引源",
                                tint = colors.error,
                            )
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = newUrl,
                        onValueChange = {
                            newUrl = it
                            error = null
                        },
                        modifier = Modifier.weight(1f),
                        label = { Text(stringResource(R.string.market_index_new_label)) },
                        placeholder = { Text(stringResource(R.string.market_index_new_placeholder)) },
                        singleLine = true,
                    )
                    IconButton(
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
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = "添加索引源",
                            tint = colors.primary,
                        )
                    }
                }
                error?.let {
                    Text(it, style = MaterialTheme.typography.labelSmall, color = colors.error)
                }
                Text(
                    text = stringResource(R.string.market_index_default, MarketSettings.DEFAULT_INDEX_URL),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                )
                TextButton(onClick = { urls = listOf(MarketSettings.DEFAULT_INDEX_URL) }) {
                    Text(stringResource(R.string.market_index_reset))
                }
                HorizontalDivider()
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.market_index_cancel))
                    }
                    Button(
                        onClick = { onSave(urls) },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.market_index_save))
                    }
                }
            }
        }
    }
}

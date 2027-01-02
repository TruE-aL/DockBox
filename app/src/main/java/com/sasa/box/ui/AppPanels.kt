package com.sasa.box.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.sasa.box.BuildConfig
import com.sasa.box.R
import com.sasa.box.backup.BackupArchive
import com.sasa.box.backup.BackupImportMode
import com.sasa.box.backup.BackupManager
import com.sasa.box.diagnostics.Diagnostics
import com.sasa.box.diagnostics.ExceptionFormatter
import com.sasa.box.kernel.plugin.PluginKind
import com.sasa.box.kernel.plugin.PluginManifest
import com.sasa.box.kernel.security.EncryptionHealth
import com.sasa.box.network.CleartextAllowlist
import com.sasa.box.ui.theme.UiSettings
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun GeneralPanel(manifests: List<PluginManifest>, kernelVersion: String) {
    val networkRevision by CleartextAllowlist.revision.collectAsState()
    val allowedHosts = remember(networkRevision) { CleartextAllowlist.allowedHosts().sorted() }
    val pendingHosts = remember(networkRevision) { CleartextAllowlist.pendingHosts().sorted() }
    val bridgeError by CleartextAllowlist.bridgeErrorFlow.collectAsState()
    val encryptionIssues by EncryptionHealth.issuesFlow.collectAsState()
    val bridgeInstalled = remember(networkRevision) { CleartextAllowlist.bridgeInstalled }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var backupBusy by remember { mutableStateOf(false) }
    var backupStatus by remember { mutableStateOf<String?>(null) }
    var pendingImport by remember { mutableStateOf<BackupArchive.ParsedBackup?>(null) }
    var showDiagnostics by remember { mutableStateOf(false) }
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri ->
        if (uri != null) {
            backupBusy = true
            scope.launch {
                val result = BackupManager.exportToUri(context, uri)
                backupBusy = false
                backupStatus = result.fold(
                    onSuccess = { s ->
                        context.getString(
                            R.string.backup_export_ok,
                            s.shelfCount,
                            s.historyCount,
                            s.progressCount,
                            s.sourceConfigCount,
                            s.pluginCount,
                        )
                    },
                    onFailure = {
                        Diagnostics.error("backup", "export", "导出备份失败", it)
                        context.getString(
                            R.string.backup_export_failed,
                            ExceptionFormatter.summary(it),
                        )
                    },
                )
            }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            backupBusy = true
            scope.launch {
                val result = BackupManager.readFromUri(context, uri)
                backupBusy = false
                result.onSuccess { parsed -> pendingImport = parsed }
                    .onFailure {
                        Diagnostics.error("backup", "read", "读取备份失败", it)
                        backupStatus = context.getString(
                            R.string.backup_read_failed,
                            ExceptionFormatter.summary(it),
                        )
                    }
            }
        }
    }
    fun applyImport(parsed: BackupArchive.ParsedBackup, mode: BackupImportMode) {
        if (backupBusy) return
        backupBusy = true
        scope.launch {
            val result = BackupManager.apply(context, parsed, mode)
            backupBusy = false
            pendingImport = null
            backupStatus = result.fold(
                onSuccess = { it },
                onFailure = {
                    Diagnostics.error("backup", "apply", "导入备份失败", it)
                    context.getString(R.string.backup_import_failed, ExceptionFormatter.summary(it))
                },
            )
        }
    }
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            HeroCard(
                title = stringResource(R.string.general_title),
                body = stringResource(R.string.general_body),
                count = manifests.size,
            )
        }
        item { SectionTitle(stringResource(R.string.appearance_section)) }
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                ),
            ) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    SettingSwitch(
                        title = stringResource(R.string.dynamic_color_title),
                        subtitle = stringResource(R.string.dynamic_color_sub),
                        checked = UiSettings.dynamicColor,
                        onCheckedChange = UiSettings::updateDynamicColor,
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    SettingSwitch(
                        title = stringResource(R.string.pure_black_title),
                        subtitle = stringResource(R.string.pure_black_sub),
                        checked = UiSettings.pureBlack,
                        onCheckedChange = UiSettings::updatePureBlack,
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    SettingSwitch(
                        title = stringResource(R.string.edge_swipe_title),
                        subtitle = stringResource(R.string.edge_swipe_sub),
                        checked = UiSettings.edgeOnlyPageSwipe,
                        onCheckedChange = UiSettings::updateEdgeOnlyPageSwipe,
                    )
                }
            }
        }
        item { SectionTitle(stringResource(R.string.http_whitelist_title)) }
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                ),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.http_whitelist_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (bridgeError != null) {
                        Text(
                            text = stringResource(R.string.http_bridge_failed, bridgeError.orEmpty()),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    } else if (bridgeInstalled) {
                        Text(
                            text = stringResource(R.string.http_bridge_active),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    if (pendingHosts.isEmpty() && allowedHosts.isEmpty()) {
                        Text(
                            text = stringResource(R.string.http_no_domains),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (pendingHosts.isNotEmpty()) {
                        Text(stringResource(R.string.http_pending), style = MaterialTheme.typography.labelMedium)
                        pendingHosts.forEach { host ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = host,
                                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = { CleartextAllowlist.approve(host) }) {
                                    Text(stringResource(R.string.http_allow))
                                }
                                TextButton(onClick = { CleartextAllowlist.deny(host) }) {
                                    Text(stringResource(R.string.http_deny))
                                }
                            }
                        }
                    }
                    if (allowedHosts.isNotEmpty()) {
                        Text(stringResource(R.string.http_allowed), style = MaterialTheme.typography.labelMedium)
                        allowedHosts.forEach { host ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = host,
                                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = { CleartextAllowlist.revoke(host) }) {
                                    Text(stringResource(R.string.http_remove))
                                }
                            }
                        }
                    }
                }
            }
        }
        item { SectionTitle(stringResource(R.string.encryption_title)) }
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (encryptionIssues.isEmpty()) {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    } else {
                        MaterialTheme.colorScheme.errorContainer
                    },
                ),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (encryptionIssues.isEmpty()) {
                        Text(
                            text = stringResource(R.string.encryption_ok),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Text(
                            text = stringResource(R.string.encryption_failed_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                        encryptionIssues.forEach { issue ->
                            Text(
                                text = "${issue.fileName}：${issue.reason}",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        }
                        TextButton(onClick = { EncryptionHealth.retryAll() }) {
                            Text(stringResource(R.string.encryption_retry))
                        }
                    }
                }
            }
        }
        item { SectionTitle(stringResource(R.string.backup_title)) }
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                ),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.backup_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Button(
                            onClick = {
                                val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
                                exportLauncher.launch("dockbox-backup-$stamp.dockbox-backup")
                            },
                            enabled = !backupBusy,
                        ) { Text(stringResource(R.string.backup_export)) }
                        Button(
                            onClick = { importLauncher.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) },
                            enabled = !backupBusy,
                        ) { Text(stringResource(R.string.backup_import)) }
                        if (backupBusy) {
                            Text(stringResource(R.string.backup_processing), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    backupStatus?.let { status ->
                        Text(
                            text = status,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        item { SectionTitle(stringResource(R.string.diag_title)) }
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                ),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.diag_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(onClick = { showDiagnostics = true }) {
                        Text(stringResource(R.string.diag_open))
                    }
                }
            }
        }
        item { SectionTitle(stringResource(R.string.about_title)) }
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                ),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    MetaRow("DockBox", "v${BuildConfig.VERSION_NAME}")
                    MetaRow(stringResource(R.string.about_kernel), kernelVersion)
                    MetaRow(
                        stringResource(R.string.about_plugins),
                        stringResource(R.string.about_plugins_count, manifests.size),
                    )
                    MetaRow(stringResource(R.string.about_package), BuildConfig.APPLICATION_ID)
                }
            }
        }
        item { HintCard(stringResource(R.string.general_hint)) }
    }

    if (showDiagnostics) {
        DiagnosticsDialog(onDismiss = { showDiagnostics = false })
    }

    pendingImport?.let { parsed ->
        AlertDialog(
            onDismissRequest = { if (!backupBusy) pendingImport = null },
            title = { Text(stringResource(R.string.backup_dialog_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    BackupManager.previewLines(context, parsed.bundle).forEach { line ->
                        Text(line, style = MaterialTheme.typography.bodySmall)
                    }
                    Text(
                        text = stringResource(R.string.backup_preview_confirm_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(enabled = !backupBusy, onClick = { applyImport(parsed, BackupImportMode.MERGE) }) {
                        Text(stringResource(R.string.backup_merge))
                    }
                    TextButton(enabled = !backupBusy, onClick = { applyImport(parsed, BackupImportMode.OVERWRITE) }) {
                        Text(stringResource(R.string.backup_overwrite))
                    }
                }
            },
            dismissButton = {
                TextButton(enabled = !backupBusy, onClick = { pendingImport = null }) {
                    Text(stringResource(R.string.backup_cancel))
                }
            },
        )
    }
}

@Composable
internal fun SettingSwitch(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.sasa.box.BuildConfig
import com.sasa.box.R
import com.sasa.box.backup.BackupArchive
import com.sasa.box.backup.BackupImportMode
import com.sasa.box.backup.BackupManager
import com.sasa.box.diagnostics.Diagnostics
import com.sasa.box.diagnostics.ExceptionFormatter
import com.sasa.box.kernel.plugin.PluginManifest
import com.sasa.box.kernel.security.EncryptionHealth
import com.sasa.box.network.CleartextAllowlist
import com.sasa.box.ui.theme.UiSettings
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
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
    var showGallery by remember { mutableStateOf(false) }
    var customAccent by remember { mutableStateOf(UiSettings.customAccent) }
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
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            HeroCard(
                title = stringResource(R.string.general_title),
                body = stringResource(R.string.general_body),
                count = manifests.size,
            )
        }

        item {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.appearance_section), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                        Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(stringResource(R.string.theme_seed_title), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                            Text(stringResource(R.string.theme_seed_sub), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            val themeOptions = listOf(
                                UiSettings.THEME_WALLPAPER to stringResource(R.string.theme_seed_system),
                                UiSettings.THEME_CUSTOM to stringResource(R.string.theme_seed_custom),
                            )
                            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                themeOptions.forEachIndexed { index, (key, label) ->
                                    SegmentedButton(
                                        selected = UiSettings.themeSource == key,
                                        onClick = { UiSettings.updateThemeSource(key) },
                                        shape = SegmentedButtonDefaults.itemShape(index = index, count = themeOptions.size),
                                    ) { Text(label) }
                                }
                            }
                            if (UiSettings.themeSource == UiSettings.THEME_CUSTOM) {
                                OutlinedTextField(
                                    value = customAccent,
                                    onValueChange = {
                                        customAccent = it
                                        if (it.removePrefix("#").length == 6) UiSettings.updateCustomAccent(it)
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    label = { Text(stringResource(R.string.theme_custom_accent_title)) },
                                    placeholder = { Text(stringResource(R.string.theme_custom_accent_sub)) },
                                    singleLine = true,
                                )
                            }
                            HorizontalDivider(Modifier.padding(vertical = 4.dp))
                            Text(stringResource(R.string.library_layout_title), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                            val layoutOptions = listOf(
                                "compact" to stringResource(R.string.library_layout_compact),
                                "comfortable" to stringResource(R.string.library_layout_comfortable),
                                "list" to stringResource(R.string.library_layout_list),
                            )
                            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                layoutOptions.forEachIndexed { index, (key, label) ->
                                    SegmentedButton(
                                        selected = UiSettings.libraryLayout == key,
                                        onClick = { UiSettings.updateLibraryLayout(key) },
                                        shape = SegmentedButtonDefaults.itemShape(index = index, count = layoutOptions.size),
                                    ) { Text(label) }
                                }
                            }
                        }
                        HorizontalDivider()
                        SettingSwitch(stringResource(R.string.pure_black_title), stringResource(R.string.pure_black_sub), UiSettings.pureBlack, UiSettings::updatePureBlack)
                        HorizontalDivider()
                        SettingSwitch(stringResource(R.string.edge_swipe_title), stringResource(R.string.edge_swipe_sub), UiSettings.edgeOnlyPageSwipe, UiSettings::updateEdgeOnlyPageSwipe)
                        if (BuildConfig.DEBUG) {
                            HorizontalDivider()
                            SettingSwitch(stringResource(R.string.design_gallery_title), stringResource(R.string.design_gallery_sub), showGallery) { showGallery = it }
                        }
                    }
                }
            }
        }

        item {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.http_whitelist_title), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                        Text(
                            stringResource(R.string.http_whitelist_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 8.dp),
                        )
                        if (bridgeError != null) {
                            Surface(color = MaterialTheme.colorScheme.errorContainer, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
                                Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.padding(end = 8.dp))
                                    Text(
                                        stringResource(R.string.http_bridge_failed, bridgeError.orEmpty()),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        } else if (bridgeInstalled) {
                            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.tertiaryContainer) {
                                Text(
                                    stringResource(R.string.http_bridge_active),
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                                )
                            }
                        }
                        if (pendingHosts.isEmpty() && allowedHosts.isEmpty()) {
                            Text(
                                stringResource(R.string.http_no_domains),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 8.dp),
                            )
                        }
                        if (pendingHosts.isNotEmpty()) {
                            Spacer(Modifier.padding(top = 4.dp))
                            Text(stringResource(R.string.http_pending), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.tertiary)
                            pendingHosts.forEach { host ->
                                HostRow(
                                    host = host,
                                    actionLabel = stringResource(R.string.http_allow),
                                    onAction = { CleartextAllowlist.approve(host) },
                                    secondLabel = stringResource(R.string.http_deny),
                                    onSecond = { CleartextAllowlist.deny(host) },
                                )
                            }
                        }
                        if (allowedHosts.isNotEmpty()) {
                            Text(stringResource(R.string.http_allowed), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.tertiary)
                            allowedHosts.forEach { host ->
                                HostRow(
                                    host = host,
                                    actionLabel = stringResource(R.string.http_remove),
                                    onAction = { CleartextAllowlist.revoke(host) },
                                )
                            }
                        }
                        Spacer(Modifier.padding(bottom = 6.dp))
                    }
                }
            }
        }

        item {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.encryption_title), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                        if (encryptionIssues.isEmpty()) {
                            Text(
                                stringResource(R.string.encryption_ok),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 12.dp),
                            )
                        } else {
                            Surface(color = MaterialTheme.colorScheme.errorContainer, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
                                Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.padding(end = 8.dp))
                                    Text(
                                        stringResource(R.string.encryption_failed_desc),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                            encryptionIssues.forEach { issue ->
                                Text(
                                    "${issue.fileName}：${issue.reason}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.padding(top = 6.dp),
                                )
                            }
                            FilledTonalButton(
                                onClick = { EncryptionHealth.retryAll() },
                                modifier = Modifier.padding(vertical = 8.dp),
                            ) { Text(stringResource(R.string.encryption_retry)) }
                        }
                    }
                }
            }
        }

        item {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.backup_title), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                        Text(
                            stringResource(R.string.backup_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 8.dp),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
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
                            OutlinedButton(
                                onClick = {
                                    importLauncher.launch(arrayOf("application/zip", "application/octet-stream", "*/*"))
                                },
                                enabled = !backupBusy,
                            ) { Text(stringResource(R.string.backup_import)) }
                            if (backupBusy) {
                                Text(stringResource(R.string.backup_processing), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        backupStatus?.let { status ->
                            Text(
                                status,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(bottom = 8.dp),
                            )
                        }
                    }
                }
            }
        }

        item {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.diag_title), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                        Text(
                            stringResource(R.string.diag_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 8.dp),
                        )
                        FilledTonalButton(
                            onClick = { showDiagnostics = true },
                            modifier = Modifier.padding(bottom = 8.dp),
                        ) { Text(stringResource(R.string.diag_open)) }
                    }
                }
            }
        }

        item {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.about_title), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                        Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
            }
        }
        item {
            Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(end = 8.dp))
                    Text(
                        stringResource(R.string.general_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }

    if (showDiagnostics) {
        DiagnosticsDialog(onDismiss = { showDiagnostics = false })
    }
    if (showGallery && BuildConfig.DEBUG) {
        DebugM3GalleryDialog(onDismiss = { showGallery = false })
    }

    pendingImport?.let { parsed ->
        AlertDialog(
            onDismissRequest = { if (!backupBusy) pendingImport = null },
            title = { Text(stringResource(R.string.backup_dialog_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    BackupManager.previewLines(context, parsed.bundle).forEach { line ->
                        Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Surface(color = MaterialTheme.colorScheme.errorContainer, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.padding(end = 8.dp))
                            Text(
                                stringResource(R.string.backup_preview_confirm_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    Button(
                        onClick = { applyImport(parsed, BackupImportMode.OVERWRITE) },
                        enabled = !backupBusy,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError,
                        ),
                    ) { Text(stringResource(R.string.backup_overwrite)) }
                }
            },
            confirmButton = {
                Button(
                    onClick = { applyImport(parsed, BackupImportMode.MERGE) },
                    enabled = !backupBusy,
                ) { Text(stringResource(R.string.backup_merge)) }
            },
            dismissButton = {
                TextButton(onClick = { if (!backupBusy) pendingImport = null }) {
                    Text(stringResource(R.string.backup_cancel))
                }
            },
        )
    }
}

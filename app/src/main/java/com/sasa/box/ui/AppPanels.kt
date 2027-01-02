package com.sasa.box.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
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
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        item {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = stringResource(R.string.general_title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(R.string.general_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        item { SettingsSectionHeader(stringResource(R.string.appearance_section)) }
        item {
            ListItem(
                headlineContent = { Text(stringResource(R.string.theme_seed_title)) },
                supportingContent = { Text(stringResource(R.string.theme_seed_sub)) },
            )
        }
        item {
            val themeOptions = listOf(
                UiSettings.THEME_WALLPAPER to stringResource(R.string.theme_seed_system),
                UiSettings.THEME_CUSTOM to stringResource(R.string.theme_seed_custom),
            )
            SingleChoiceSegmentedButtonRow(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            ) {
                themeOptions.forEachIndexed { index, (key, label) ->
                    SegmentedButton(
                        selected = UiSettings.themeSource == key,
                        onClick = { UiSettings.updateThemeSource(key) },
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = themeOptions.size),
                    ) { Text(label) }
                }
            }
        }
        if (UiSettings.themeSource == UiSettings.THEME_CUSTOM) {
            item {
                OutlinedTextField(
                    value = customAccent,
                    onValueChange = {
                        customAccent = it
                        if (it.removePrefix("#").length == 6) UiSettings.updateCustomAccent(it)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    label = { Text(stringResource(R.string.theme_custom_accent_title)) },
                    placeholder = { Text(stringResource(R.string.theme_custom_accent_sub)) },
                    singleLine = true,
                )
            }
        }
        item {
            ListItem(headlineContent = { Text(stringResource(R.string.library_layout_title)) })
        }
        item {
            val layoutOptions = listOf(
                "comfortable" to stringResource(R.string.library_layout_comfortable),
                "gallery" to stringResource(R.string.library_layout_gallery),
                "list" to stringResource(R.string.library_layout_list),
            )
            SingleChoiceSegmentedButtonRow(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            ) {
                layoutOptions.forEachIndexed { index, (key, label) ->
                    SegmentedButton(
                        selected = UiSettings.libraryLayout == key ||
                            (key == "gallery" && UiSettings.libraryLayout == "compact"),
                        onClick = { UiSettings.updateLibraryLayout(key) },
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = layoutOptions.size),
                    ) { Text(label) }
                }
            }
        }
        item {
            SettingSwitch(
                stringResource(R.string.pure_black_title),
                stringResource(R.string.pure_black_sub),
                UiSettings.pureBlack,
                UiSettings::updatePureBlack,
            )
        }
        if (BuildConfig.DEBUG) {
            item {
                SettingSwitch(
                    stringResource(R.string.design_gallery_title),
                    stringResource(R.string.design_gallery_sub),
                    showGallery,
                ) { showGallery = it }
            }
        }
        item {
            SettingSwitch(
                stringResource(R.string.edge_swipe_title),
                stringResource(R.string.edge_swipe_sub),
                UiSettings.edgeOnlyPageSwipe,
                UiSettings::updateEdgeOnlyPageSwipe,
            )
        }

        item { SettingsSectionHeader(stringResource(R.string.http_whitelist_title)) }
        item {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    stringResource(R.string.http_whitelist_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (bridgeError != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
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
                    )
                }
                if (pendingHosts.isNotEmpty()) {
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
            }
        }

        item { SettingsSectionHeader(stringResource(R.string.encryption_title)) }
        item {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (encryptionIssues.isEmpty()) {
                    Text(
                        stringResource(R.string.encryption_ok),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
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
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    FilledTonalButton(
                        onClick = { EncryptionHealth.retryAll() },
                        modifier = Modifier.padding(vertical = 4.dp),
                    ) { Text(stringResource(R.string.encryption_retry)) }
                }
            }
        }

        item { SettingsSectionHeader(stringResource(R.string.backup_title)) }
        item {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    stringResource(R.string.backup_desc),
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
                    )
                }
            }
        }

        item {
            ListItem(
                headlineContent = { Text(stringResource(R.string.diag_title)) },
                supportingContent = { Text(stringResource(R.string.diag_desc)) },
                trailingContent = {
                    TextButton(onClick = { showDiagnostics = true }) {
                        Text(stringResource(R.string.diag_open))
                    }
                },
            )
        }

        item { SettingsSectionHeader(stringResource(R.string.about_title)) }
        item {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                MetaRow(stringResource(R.string.about_version), "v${BuildConfig.VERSION_NAME}")
                HorizontalDivider(Modifier.padding(vertical = 6.dp))
                MetaRow(stringResource(R.string.about_kernel), kernelVersion)
                HorizontalDivider(Modifier.padding(vertical = 6.dp))
                MetaRow(stringResource(R.string.about_plugins), stringResource(R.string.about_plugins_count, manifests.size))
                HorizontalDivider(Modifier.padding(vertical = 6.dp))
                MetaRow(stringResource(R.string.about_package), BuildConfig.APPLICATION_ID)
            }
        }
        item {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Row(
                    Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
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
        BackupImportDialog(
            parsed = parsed,
            busy = backupBusy,
            context = context,
            onDismiss = { if (!backupBusy) pendingImport = null },
            onApply = { p, mode -> applyImport(p, mode) },
        )
    }
}

package com.sasa.box.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import com.sasa.box.ui.calm.Calm
import com.sasa.box.ui.calm.CalmBadge
import com.sasa.box.ui.calm.CalmBanner
import com.sasa.box.ui.calm.CalmButton
import com.sasa.box.ui.calm.CalmButtonVariant
import com.sasa.box.ui.calm.CalmCard
import com.sasa.box.ui.calm.CalmDensity
import com.sasa.box.ui.calm.CalmDialog
import com.sasa.box.ui.calm.CalmDivider
import com.sasa.box.ui.calm.CalmGalleryScreen
import com.sasa.box.ui.calm.CalmSectionHeader
import com.sasa.box.ui.calm.CalmSeed
import com.sasa.box.ui.calm.CalmSegmented
import com.sasa.box.ui.calm.CalmSettingSwitch
import com.sasa.box.ui.calm.CalmSettingsGroup
import com.sasa.box.ui.calm.CalmSurface
import com.sasa.box.ui.calm.CalmTextField
import com.sasa.box.ui.calm.CalmTone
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
            CalmSettingsGroup(title = stringResource(R.string.appearance_section)) {
                Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        stringResource(R.string.theme_seed_title),
                        style = MaterialTheme.typography.bodyLarge,
                        color = Calm.colors.text,
                    )
                    Text(
                        stringResource(R.string.theme_seed_sub),
                        style = MaterialTheme.typography.bodySmall,
                        color = Calm.colors.text2,
                    )
                    // 六套种子 + 跟随壁纸 + 自定义
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CalmSeed.entries.forEach { seed ->
                                SeedSwatch(
                                    seed = seed,
                                    selected = UiSettings.seed == seed.key,
                                    onClick = { UiSettings.updateSeed(seed.key) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                        CalmSegmented(
                            options = listOf(
                                UiSettings.SEED_SYSTEM to stringResource(R.string.theme_seed_system),
                                "custom" to stringResource(R.string.theme_seed_custom),
                            ),
                            selectedKey = if (UiSettings.seed == UiSettings.SEED_SYSTEM || UiSettings.seed == "custom") {
                                UiSettings.seed
                            } else {
                                ""
                            },
                            onSelect = { UiSettings.updateSeed(it) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (UiSettings.seed == "custom") {
                            CalmTextField(
                                value = customAccent,
                                onValueChange = {
                                    customAccent = it
                                    if (it.length == 7 || it.length == 4) UiSettings.updateCustomAccent(it)
                                },
                                modifier = Modifier.fillMaxWidth(),
                                label = stringResource(R.string.theme_custom_accent_title),
                                placeholder = stringResource(R.string.theme_custom_accent_sub),
                                singleLine = true,
                            )
                        }
                    }
                    CalmDivider(Modifier.padding(vertical = 4.dp))
                    Text(
                        stringResource(R.string.theme_density_title),
                        style = MaterialTheme.typography.bodyLarge,
                        color = Calm.colors.text,
                    )
                    CalmSegmented(
                        options = listOf(
                            CalmDensity.Compact.key to stringResource(R.string.theme_density_compact),
                            CalmDensity.Comfortable.key to stringResource(R.string.theme_density_comfortable),
                        ),
                        selectedKey = UiSettings.density,
                        onSelect = UiSettings::updateDensity,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                CalmDivider()
                CalmSettingSwitch(
                    title = stringResource(R.string.dynamic_color_title),
                    subtitle = stringResource(R.string.dynamic_color_sub),
                    checked = UiSettings.dynamicColor,
                    onCheckedChange = UiSettings::updateDynamicColor,
                )
                CalmDivider()
                CalmSettingSwitch(
                    title = stringResource(R.string.pure_black_title),
                    subtitle = stringResource(R.string.pure_black_sub),
                    checked = UiSettings.pureBlack,
                    onCheckedChange = UiSettings::updatePureBlack,
                )
                CalmDivider()
                CalmSettingSwitch(
                    title = stringResource(R.string.edge_swipe_title),
                    subtitle = stringResource(R.string.edge_swipe_sub),
                    checked = UiSettings.edgeOnlyPageSwipe,
                    onCheckedChange = UiSettings::updateEdgeOnlyPageSwipe,
                )
                if (BuildConfig.DEBUG) {
                    CalmDivider()
                    CalmSettingSwitch(
                        title = stringResource(R.string.design_gallery_title),
                        subtitle = stringResource(R.string.design_gallery_sub),
                        checked = showGallery,
                        onCheckedChange = { showGallery = it },
                    )
                }
            }
        }

        item {
            CalmSettingsGroup(title = stringResource(R.string.http_whitelist_title)) {
                Text(
                    text = stringResource(R.string.http_whitelist_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = Calm.colors.text2,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
                if (bridgeError != null) {
                    CalmBanner(
                        text = stringResource(R.string.http_bridge_failed, bridgeError.orEmpty()),
                        tone = CalmTone.Danger,
                    )
                } else if (bridgeInstalled) {
                    CalmBadge(text = stringResource(R.string.http_bridge_active), tone = CalmTone.Success)
                }
                if (pendingHosts.isEmpty() && allowedHosts.isEmpty()) {
                    Text(
                        text = stringResource(R.string.http_no_domains),
                        style = MaterialTheme.typography.bodySmall,
                        color = Calm.colors.text3,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                }
                if (pendingHosts.isNotEmpty()) {
                    Spacer(Modifier.padding(top = 4.dp))
                    Text(
                        stringResource(R.string.http_pending),
                        style = MaterialTheme.typography.labelMedium,
                        color = Calm.colors.warning,
                    )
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
                    Text(
                        stringResource(R.string.http_allowed),
                        style = MaterialTheme.typography.labelMedium,
                        color = Calm.colors.success,
                    )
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

        item {
            CalmSettingsGroup(title = stringResource(R.string.encryption_title)) {
                if (encryptionIssues.isEmpty()) {
                    Text(
                        text = stringResource(R.string.encryption_ok),
                        style = MaterialTheme.typography.bodySmall,
                        color = Calm.colors.text2,
                        modifier = Modifier.padding(vertical = 12.dp),
                    )
                } else {
                    CalmBanner(
                        text = stringResource(R.string.encryption_failed_desc),
                        tone = CalmTone.Danger,
                    )
                    encryptionIssues.forEach { issue ->
                        Text(
                            text = "${issue.fileName}：${issue.reason}",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = Calm.colors.danger,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                    CalmButton(
                        text = stringResource(R.string.encryption_retry),
                        onClick = { EncryptionHealth.retryAll() },
                        variant = CalmButtonVariant.Tonal,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                }
            }
        }

        item {
            CalmSettingsGroup(title = stringResource(R.string.backup_title)) {
                Text(
                    text = stringResource(R.string.backup_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = Calm.colors.text2,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CalmButton(
                        text = stringResource(R.string.backup_export),
                        onClick = {
                            val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
                            exportLauncher.launch("dockbox-backup-$stamp.dockbox-backup")
                        },
                        enabled = !backupBusy,
                        variant = CalmButtonVariant.Primary,
                    )
                    CalmButton(
                        text = stringResource(R.string.backup_import),
                        onClick = {
                            importLauncher.launch(arrayOf("application/zip", "application/octet-stream", "*/*"))
                        },
                        enabled = !backupBusy,
                        variant = CalmButtonVariant.Secondary,
                    )
                    if (backupBusy) {
                        Text(
                            stringResource(R.string.backup_processing),
                            style = MaterialTheme.typography.labelSmall,
                            color = Calm.colors.text2,
                        )
                    }
                }
                backupStatus?.let { status ->
                    Text(
                        text = status,
                        style = MaterialTheme.typography.bodySmall,
                        color = Calm.colors.text2,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                }
            }
        }

        item {
            CalmSettingsGroup(title = stringResource(R.string.diag_title)) {
                Text(
                    text = stringResource(R.string.diag_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = Calm.colors.text2,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
                CalmButton(
                    text = stringResource(R.string.diag_open),
                    onClick = { showDiagnostics = true },
                    variant = CalmButtonVariant.Tonal,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }
        }

        item {
            CalmSettingsGroup(title = stringResource(R.string.about_title)) {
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
        item {
            CalmBanner(text = stringResource(R.string.general_hint), tone = CalmTone.Neutral)
        }
    }

    if (showDiagnostics) {
        DiagnosticsDialog(onDismiss = { showDiagnostics = false })
    }
    if (showGallery && BuildConfig.DEBUG) {
        androidx.compose.ui.window.Dialog(onDismissRequest = { showGallery = false }) {
            androidx.compose.material3.Surface(color = Calm.colors.bg, shape = CalmShapesDialog) {
                CalmGalleryScreen()
            }
        }
    }

    pendingImport?.let { parsed ->
        CalmDialog(
            title = stringResource(R.string.backup_dialog_title),
            onDismiss = { if (!backupBusy) pendingImport = null },
            confirmLabel = stringResource(R.string.backup_merge),
            onConfirm = { applyImport(parsed, BackupImportMode.MERGE) },
            dismissLabel = stringResource(R.string.backup_cancel),
            confirmEnabled = !backupBusy,
        ) {
            BackupManager.previewLines(context, parsed.bundle).forEach { line ->
                Text(line, style = MaterialTheme.typography.bodySmall, color = Calm.colors.text2)
            }
            CalmBanner(
                text = stringResource(R.string.backup_preview_confirm_desc),
                tone = CalmTone.Danger,
            )
            CalmButton(
                text = stringResource(R.string.backup_overwrite),
                onClick = { applyImport(parsed, BackupImportMode.OVERWRITE) },
                enabled = !backupBusy,
                variant = CalmButtonVariant.Danger,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

private val CalmShapesDialog = androidx.compose.foundation.shape.RoundedCornerShape(20.dp)

@Composable
private fun SeedSwatch(
    seed: CalmSeed,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(CalmShapesDialog)
            .clickable(onClick = onClick)
            .padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(seed.swatch)
                .border(
                    width = if (selected) 2.dp else 1.dp,
                    color = if (selected) Calm.colors.text else Calm.colors.borderStrong,
                    shape = CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Text("✓", color = Calm.colors.surface, style = MaterialTheme.typography.labelSmall)
            }
        }
        Text(
            text = seed.label,
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) Calm.colors.accent else Calm.colors.text3,
        )
    }
}

@Composable
private fun HostRow(
    host: String,
    actionLabel: String,
    onAction: () -> Unit,
    secondLabel: String? = null,
    onSecond: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = host,
            fontFamily = FontFamily.Monospace,
            style = MaterialTheme.typography.bodySmall,
            color = Calm.colors.text,
            modifier = Modifier.weight(1f),
        )
        if (secondLabel != null && onSecond != null) {
            CalmButton(
                text = secondLabel,
                onClick = onSecond,
                variant = CalmButtonVariant.Ghost,
            )
        }
        CalmButton(
            text = actionLabel,
            onClick = onAction,
            variant = CalmButtonVariant.Tonal,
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
    CalmSettingSwitch(title, subtitle, checked, onCheckedChange)
}

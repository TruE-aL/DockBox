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
import androidx.compose.ui.unit.dp
import com.sasa.box.BuildConfig
import com.sasa.box.backup.BackupArchive
import com.sasa.box.backup.BackupImportMode
import com.sasa.box.backup.BackupManager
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
                        "已导出：书架 ${s.shelfCount} / 历史 ${s.historyCount} / 进度 ${s.progressCount} / " +
                            "源配置 ${s.sourceConfigCount} / 插件 ${s.pluginCount}"
                    },
                    onFailure = { "导出失败：${it.message ?: it.javaClass.simpleName}" },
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
                    .onFailure { backupStatus = "读取备份失败：${it.message ?: it.javaClass.simpleName}" }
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
                onFailure = { "导入失败：${it.message ?: it.javaClass.simpleName}" },
            )
        }
    }
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            HeroCard(
                title = "通用",
                body = "DockBox 的总配置。外观、存储与内核信息都集中在这里，不跟具体插件绑定。",
                count = manifests.size,
            )
        }
        item { SectionTitle("外观与手势") }
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                ),
            ) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    SettingSwitch(
                        title = "动态取色",
                        subtitle = "跟随壁纸生成 Material You 配色（Android 12+）",
                        checked = UiSettings.dynamicColor,
                        onCheckedChange = UiSettings::updateDynamicColor,
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    SettingSwitch(
                        title = "纯黑模式",
                        subtitle = "深色模式下用纯黑背景，OLED 省电",
                        checked = UiSettings.pureBlack,
                        onCheckedChange = UiSettings::updatePureBlack,
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    SettingSwitch(
                        title = "仅边缘滑动切页",
                        subtitle = "关闭时整页可左右拖动切换 Dock；开启后只响应左右边缘 ~24dp 起手（兜底模式）",
                        checked = UiSettings.edgeOnlyPageSwipe,
                        onCheckedChange = UiSettings::updateEdgeOnlyPageSwipe,
                    )
                }
            }
        }
        item { SectionTitle("HTTP 明文白名单") }
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                ),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "默认禁止明文 HTTP。导入源检测到 http:// 域名时会进入待确认列表，确认后仅对这些域名放行（WebView 仍遵循系统禁止明文策略）。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (bridgeError != null) {
                        Text(
                            text = "明文白名单桥接未生效：$bridgeError。已确认的 http 域名仍会被系统拦截（详见日志 DockBox/Net）。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    } else if (bridgeInstalled) {
                        Text(
                            text = "明文白名单桥接已生效（仅放行下方已允许的域名）。",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    if (pendingHosts.isEmpty() && allowedHosts.isEmpty()) {
                        Text(
                            text = "没有待确认或已允许的域名",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (pendingHosts.isNotEmpty()) {
                        Text("待确认", style = MaterialTheme.typography.labelMedium)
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
                                TextButton(onClick = { CleartextAllowlist.approve(host) }) { Text("允许") }
                                TextButton(onClick = { CleartextAllowlist.deny(host) }) { Text("拒绝") }
                            }
                        }
                    }
                    if (allowedHosts.isNotEmpty()) {
                        Text("已允许", style = MaterialTheme.typography.labelMedium)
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
                                TextButton(onClick = { CleartextAllowlist.revoke(host) }) { Text("移除") }
                            }
                        }
                    }
                }
            }
        }
        item { SectionTitle("敏感数据加密") }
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
                            text = "所有敏感数据文件均已加密落盘。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Text(
                            text = "以下敏感数据文件加密失败，目前以明文保留（避免丢失登录态）。请排查后重试加密：",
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
                            Text("重试加密")
                        }
                    }
                }
            }
        }
        item { SectionTitle("备份与恢复") }
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                ),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "导出单个 .dockbox-backup（zip）：书架/历史/进度、源配置密文、插件清单与启停、市场索引、界面设置、TOFU 信任库。不包含私钥与 Cookie/登录态明文；换机后源配置通常需重新登录。",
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
                        ) { Text("导出备份") }
                        Button(
                            onClick = { importLauncher.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) },
                            enabled = !backupBusy,
                        ) { Text("导入备份") }
                        if (backupBusy) {
                            Text("处理中…", style = MaterialTheme.typography.labelSmall)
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
        item { SectionTitle("关于") }
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                ),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    MetaRow("DockBox", "v${BuildConfig.VERSION_NAME}")
                    MetaRow("内核", kernelVersion)
                    MetaRow("已装插件", "${manifests.size} 个")
                    MetaRow("包名", BuildConfig.APPLICATION_ID)
                }
            }
        }
        item { HintCard("侧边栏顺序可在抽屉右上角的铅笔按钮里调整；整页左右拖动切换 Dock，纵向滚动不会触发切页。") }
    }

    pendingImport?.let { parsed ->
        AlertDialog(
            onDismissRequest = { if (!backupBusy) pendingImport = null },
            title = { Text("导入备份") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    BackupManager.previewLines(parsed.bundle).forEach { line ->
                        Text(line, style = MaterialTheme.typography.bodySmall)
                    }
                    Text(
                        text = "请选择「合并导入」（保留现有数据）或「覆盖导入」（清空现有书架/历史/进度后恢复）。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(enabled = !backupBusy, onClick = { applyImport(parsed, BackupImportMode.MERGE) }) {
                        Text("合并导入")
                    }
                    TextButton(enabled = !backupBusy, onClick = { applyImport(parsed, BackupImportMode.OVERWRITE) }) {
                        Text("覆盖导入")
                    }
                }
            },
            dismissButton = {
                TextButton(enabled = !backupBusy, onClick = { pendingImport = null }) { Text("取消") }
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

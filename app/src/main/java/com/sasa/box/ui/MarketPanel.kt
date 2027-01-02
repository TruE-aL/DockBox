package com.sasa.box.ui

import android.os.Build
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sasa.box.R
import com.sasa.box.diagnostics.DiagnosticLevel
import com.sasa.box.diagnostics.Diagnostics
import com.sasa.box.diagnostics.ErrorReport
import com.sasa.box.diagnostics.ErrorReports
import com.sasa.box.diagnostics.ExceptionFormatter
import com.sasa.box.kernel.plugin.PluginManifest
import com.sasa.box.kernel.security.PluginSignature
import com.sasa.box.market.MarketCatalog
import com.sasa.box.market.MarketEntry
import com.sasa.box.market.MarketLoadResult
import com.sasa.box.market.MarketPlugin
import com.sasa.box.market.MarketRepository
import com.sasa.box.market.MarketSettings
import com.sasa.box.plugin.PluginBootstrap
import com.sasa.box.plugin.PluginTrustDecision
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * 应用内插件市场：多索引抓取 + 缓存、按内核/ABI 过滤、依赖闭包解析、
 * 下载进度与强制 SHA-256 校验、批量安装/更新、未签名风险提示。
 */
@Composable
internal fun MarketPanel(
    ready: PluginBootstrap.State.Ready,
    manifests: List<PluginManifest>,
) {
    val context = LocalContext.current
    val language = remember { Locale.getDefault().language }
    val scope = rememberCoroutineScope()
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val kernelVersion = ready.kernel.kernelVersion
    val deviceAbis = remember { Build.SUPPORTED_ABIS.toList() }
    val installedVersions = remember(manifests) {
        manifests.associate { it.id to it.version }
    }

    var tab by remember { mutableStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var loadResult by remember { mutableStateOf<MarketLoadResult?>(null) }
    var loadTick by remember { mutableStateOf(0) }
    var showSettings by remember { mutableStateOf(false) }
    var preparing by remember { mutableStateOf(false) }
    var progressText by remember { mutableStateOf("") }
    var preparedBatch by remember { mutableStateOf<List<PluginBootstrap.PreparedPackage>?>(null) }
    var installing by remember { mutableStateOf(false) }
    var lastFailure by remember { mutableStateOf<ErrorReport?>(null) }
    var showFailureDialog by remember { mutableStateOf(false) }

    fun refresh(forceRefresh: Boolean) {
        if (loading) return
        loading = true
        scope.launch {
            val result = runCatching { MarketRepository.load(context, forceRefresh) }
                .getOrElse { error ->
                    if (error is CancellationException) {
                        loading = false
                        throw error
                    }
                    Diagnostics.log(
                        DiagnosticLevel.ERROR,
                        "market",
                        "load",
                        "加载市场索引失败：${ExceptionFormatter.summary(error)}",
                        error,
                    )
                    MarketLoadResult(
                        plugins = emptyList(),
                        sourceErrors = listOf(ExceptionFormatter.summary(error)),
                    )
                }
            loadResult = result
            loading = false
        }
    }

    LaunchedEffect(loadTick) {
        refresh(forceRefresh = false)
    }

    val entries = remember(loadResult?.plugins, installedVersions, kernelVersion, deviceAbis) {
        MarketCatalog.entries(
            plugins = loadResult?.plugins.orEmpty(),
            kernelVersion = kernelVersion,
            deviceAbis = deviceAbis,
            installedVersions = installedVersions,
        )
    }
    val recommended = remember(entries) {
        entries.filter { it.plugin.group == "recommend" }
    }
    val installedEntries = remember(loadResult?.plugins, installedVersions, kernelVersion, deviceAbis) {
        MarketCatalog.installedEntries(
            plugins = loadResult?.plugins.orEmpty(),
            kernelVersion = kernelVersion,
            deviceAbis = deviceAbis,
            installedVersions = installedVersions,
        )
    }

    fun startInstall(plugin: MarketPlugin) {
        if (preparing || installing) return
        val resolution = MarketCatalog.resolve(
            selectedId = plugin.id,
            plugins = loadResult?.plugins.orEmpty(),
            installedVersions = installedVersions,
            kernelVersion = kernelVersion,
            deviceAbis = deviceAbis,
        )
        if (resolution.errors.isNotEmpty()) {
            val failure = ErrorReports.fromMessage(
                summary = resolution.errors.joinToString("；"),
                operation = "plugin.market.resolve",
                pluginId = plugin.id,
                pluginVersion = plugin.version,
                failedItems = resolution.errors,
            )
            lastFailure = failure
            showFailureDialog = true
            return
        }
        if (resolution.items.isEmpty()) {
            Toast.makeText(context, "${plugin.displayTitle} 已是最新版本", Toast.LENGTH_SHORT).show()
            return
        }
        preparing = true
        lastFailure = null
        showFailureDialog = false
        progressText = context.getString(R.string.market_prepare_progress, resolution.items.size)
        scope.launch {
            val prepared = mutableListOf<PluginBootstrap.PreparedPackage>()
            var failure: ErrorReport? = null
            for ((index, item) in resolution.items.withIndex()) {
                val title = item.displayTitle(language)
                progressText = "下载 ${index + 1}/${resolution.items.size}：$title"
                val fileResult = MarketRepository.downloadPackage(context, item) { done, total ->
                    val text = if (total > 0) {
                        "下载 ${index + 1}/${resolution.items.size}：$title ${done * 100 / total}%"
                    } else {
                        "下载 ${index + 1}/${resolution.items.size}：$title ${done / 1024}KB"
                    }
                    mainHandler.post { progressText = text }
                }
                val file = fileResult.getOrNull()
                if (file == null) {
                    failure = ErrorReports.fromThrowable(
                        error = fileResult.exceptionOrNull() ?: IllegalStateException("下载失败"),
                        operation = "plugin.market.download",
                        pluginId = item.id,
                        pluginVersion = item.version,
                        category = "market",
                    )
                    break
                }
                progressText = "校验并准备：$title"
                val prepResult = PluginBootstrap.prepareDownloadedPackage(
                    context = context,
                    packageFile = file,
                    displayName = "${item.id}-${item.version}.sasap",
                    expectedSha256 = item.sha256,
                )
                val prep = prepResult.getOrNull()
                if (prep == null) {
                    failure = ErrorReports.fromThrowable(
                        error = prepResult.exceptionOrNull() ?: IllegalStateException("准备安装包失败"),
                        operation = "plugin.market.prepare",
                        pluginId = item.id,
                        pluginVersion = item.version,
                        category = "market",
                    )
                    break
                }
                if (prep.manifest.id != item.id || prep.manifest.version != item.version) {
                    val mismatch = "市场索引与安装包不一致：期望 ${item.id} v${item.version}，" +
                        "实际 ${prep.manifest.id} v${prep.manifest.version}"
                    failure = ErrorReports.fromMessage(
                        summary = mismatch,
                        operation = "plugin.market.verify",
                        pluginId = item.id,
                        pluginVersion = item.version,
                        failedItems = listOf(mismatch),
                    )
                    prep.cleanup()
                    break
                }
                prepared += prep
            }
            preparing = false
            val report = failure
            if (report == null) {
                preparedBatch = prepared
            } else {
                prepared.forEach { runCatching { it.cleanup() } }
                lastFailure = report
                showFailureDialog = true
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.market_title),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = loadResult?.let {
                            "${it.plugins.size} 个条目" +
                                if (it.fromCache) " · 来自缓存" else ""
                        } ?: "索引源 ${MarketSettings.indexUrls(context).size} 个",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(
                    onClick = { refresh(forceRefresh = true) },
                    enabled = !loading && !preparing,
                ) {
                    if (loading) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(
                            Icons.Default.Refresh,
                            contentDescription = stringResource(R.string.market_refresh_desc),
                        )
                    }
                }
                IconButton(onClick = { showSettings = true }, enabled = !preparing) {
                    Icon(
                        Icons.Default.Settings,
                        contentDescription = stringResource(R.string.market_settings_desc),
                    )
                }
            }
            TabRow(selectedTabIndex = tab) {
                Tab(
                    selected = tab == 0,
                    onClick = { tab = 0 },
                    text = { Text(stringResource(R.string.market_tab_recommend)) },
                )
                Tab(
                    selected = tab == 1,
                    onClick = { tab = 1 },
                    text = { Text(stringResource(R.string.market_tab_all)) },
                )
                Tab(
                    selected = tab == 2,
                    onClick = { tab = 2 },
                    text = {
                        val updateCount = installedEntries.count { it.hasUpdate }
                        Text(
                            if (updateCount > 0) {
                                stringResource(R.string.market_tab_installed_updates, updateCount)
                            } else {
                                stringResource(R.string.market_tab_installed)
                            },
                        )
                    },
                )
            }
            when {
                loading && loadResult == null -> Box(
                    Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator()
                        Spacer(Modifier.size(12.dp))
                        Text(stringResource(R.string.market_loading))
                    }
                }
                else -> {
                    val visibleEntries = when (tab) {
                        0 -> recommended
                        1 -> entries
                        else -> installedEntries
                    }
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        val result = loadResult
                        lastFailure?.let { failure ->
                            item {
                                ErrorReportCard(
                                    report = failure,
                                    onView = { showFailureDialog = true },
                                    onClear = {
                                        lastFailure = null
                                        showFailureDialog = false
                                    },
                                )
                            }
                        }
                        if (result != null && result.sourceErrors.isNotEmpty()) {
                            item { MarketMessageCard(result.sourceErrors.joinToString("\n"), isError = result.hasError) }
                        }
                        if (result != null && result.warnings.isNotEmpty()) {
                            item {
                                MarketMessageCard(
                                    result.warnings.take(5).joinToString("\n"),
                                    isError = false,
                                )
                            }
                        }
                        if (tab == 0 && visibleEntries.isEmpty()) {
                            item { HintCard(stringResource(R.string.market_no_recommend)) }
                        } else if (visibleEntries.isEmpty()) {
                            item {
                                HintCard(
                                    stringResource(
                                        if (tab == 2) R.string.market_no_installed else R.string.market_no_plugins,
                                    ),
                                )
                            }
                        } else {
                            items(visibleEntries, key = { it.plugin.id }) { entry ->
                                MarketEntryCard(
                                    entry = entry,
                                    busy = preparing || installing,
                                    showUpdateAction = tab == 2,
                                    onInstall = { plugin -> startInstall(plugin) },
                                )
                            }
                        }
                    }
                }
            }
        }

        if (preparing) {
            AlertDialog(
                onDismissRequest = {},
                title = { Text(stringResource(R.string.market_prepare_title)) },
                text = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(12.dp))
                        Text(progressText, style = MaterialTheme.typography.bodyMedium)
                    }
                },
                confirmButton = {},
            )
        }
    }

    preparedBatch?.let { packages ->
        BatchInstallDialog(
            packages = packages,
            installing = installing,
            onDismiss = {
                if (!installing) {
                    packages.forEach { runCatching { it.cleanup() } }
                    preparedBatch = null
                }
            },
            onConfirm = { allowKeyChange ->
                if (installing) return@BatchInstallDialog
                installing = true
                scope.launch {
                    val preparedNames = packages.associate { it.manifest.id to it.manifest.name }
                    val outcome = runCatching {
                        PluginBootstrap.importPreparedPackages(context, packages, allowKeyChange)
                    }.getOrElse { error ->
                        if (error is CancellationException) {
                            packages.forEach { runCatching { it.cleanup() } }
                            installing = false
                            preparedBatch = null
                            throw error
                        }
                        val report = ErrorReports.fromThrowable(error, "plugin.batch-import")
                        PluginBootstrap.BatchImportOutcome(
                            success = false,
                            message = report.summary,
                            results = listOf(
                                PluginBootstrap.ImportOutcome(
                                    success = false,
                                    message = report.summary,
                                    technicalDetail = report.technicalDetail,
                                    reportId = report.reportId,
                                ),
                            ),
                            reportId = report.reportId,
                            technicalDetail = report.technicalDetail,
                        )
                    }
                    packages.forEach { runCatching { it.cleanup() } }
                    installing = false
                    preparedBatch = null
                    if (outcome.success) {
                        Toast.makeText(context, outcome.message, Toast.LENGTH_SHORT).show()
                    } else {
                        lastFailure = ErrorReports.fromImportOutcome(outcome, preparedNames)
                        showFailureDialog = true
                    }
                }
            },
        )
    }

    lastFailure?.takeIf { showFailureDialog }?.let { failure ->
        ErrorDetailDialog(
            report = failure,
            onDismiss = { showFailureDialog = false },
        )
    }

    if (showSettings) {
        MarketIndexSettingsDialog(
            initial = MarketSettings.indexUrls(context),
            onDismiss = { showSettings = false },
            onSave = { urls ->
                MarketSettings.setIndexUrls(context, urls)
                showSettings = false
                loadResult = null
                loadTick += 1
            },
        )
    }
}

@Composable
private fun MarketMessageCard(text: String, isError: Boolean) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isError) {
                MaterialTheme.colorScheme.errorContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerHigh
            },
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
            Icon(Icons.Default.Warning, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = if (isError) {
                    MaterialTheme.colorScheme.onErrorContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }
    }
}

@Composable
private fun MarketEntryCard(
    entry: MarketEntry,
    busy: Boolean,
    showUpdateAction: Boolean,
    onInstall: (MarketPlugin) -> Unit,
) {
    val plugin = entry.plugin
    val context = LocalContext.current
    val language = remember { Locale.getDefault().language }
    val unsigned = plugin.signature.isNullOrBlank()
    val known = plugin.kind == "HOST" || plugin.kind == "ADDON"
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = plugin.displayTitle(language),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                if (known) {
                    MarketBadge(
                        text = plugin.kind,
                        container = MaterialTheme.colorScheme.secondaryContainer,
                    )
                }
                Spacer(Modifier.width(6.dp))
                if (unsigned) {
                    MarketBadge(
                        text = stringResource(R.string.market_badge_unsigned),
                        container = MaterialTheme.colorScheme.errorContainer,
                        content = MaterialTheme.colorScheme.onErrorContainer,
                    )
                } else {
                    MarketBadge(
                        text = stringResource(R.string.market_badge_signed),
                        container = MaterialTheme.colorScheme.primaryContainer,
                        content = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
            Text(
                text = plugin.id + " · v${plugin.version}",
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.primary,
            )
            val summary = plugin.localizedBenefit(language)
            if (summary != null) {
                Text(text = summary, style = MaterialTheme.typography.bodyMedium)
            }
            plugin.localizedNeed(language)?.takeIf { it.isNotBlank() }?.let { need ->
                Text(
                    text = stringResource(R.string.market_need_prefix, need),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val installedVersion = entry.installedVersion
            if (installedVersion != null) {
                Text(
                    text = if (entry.hasUpdate) {
                        stringResource(R.string.market_update_available, installedVersion, plugin.version)
                    } else {
                        stringResource(R.string.market_installed_version, installedVersion)
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = if (entry.hasUpdate) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
            entry.incompatibleReason?.let { reason ->
                Text(
                    text = reason,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            if (plugin.permissions.isNotEmpty()) {
                Text(
                    text = context.getString(R.string.market_permissions_prefix) +
                        plugin.permissions.joinToString("、") { permissionInfo(context, it).title },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                when {
                    !known -> TextButton(onClick = {}, enabled = false) {
                        Text(stringResource(R.string.market_action_index_missing))
                    }
                    !entry.compatible -> TextButton(onClick = {}, enabled = false) {
                        Text(stringResource(R.string.market_action_not_compatible))
                    }
                    showUpdateAction && entry.installed && entry.hasUpdate -> Button(
                        onClick = { onInstall(plugin) },
                        enabled = !busy,
                    ) { Text(stringResource(R.string.market_action_update)) }
                    showUpdateAction && entry.installed -> TextButton(onClick = {}, enabled = false) {
                        Text(stringResource(R.string.market_action_installed_latest))
                    }
                    entry.installed && !entry.hasUpdate -> TextButton(
                        onClick = { onInstall(plugin) },
                        enabled = !busy,
                    ) { Text(stringResource(R.string.market_action_reinstall)) }
                    entry.hasUpdate -> Button(
                        onClick = { onInstall(plugin) },
                        enabled = !busy,
                    ) { Text(stringResource(R.string.market_action_update)) }
                    else -> Button(
                        onClick = { onInstall(plugin) },
                        enabled = !busy,
                    ) { Text(stringResource(R.string.market_action_install)) }
                }
            }
        }
    }
}

@Composable
private fun MarketBadge(
    text: String,
    container: androidx.compose.ui.graphics.Color,
    content: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSecondaryContainer,
) {
    Surface(shape = RoundedCornerShape(8.dp), color = container) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            style = MaterialTheme.typography.labelSmall,
            fontFamily = FontFamily.Monospace,
            color = content,
        )
    }
}

@Composable
private fun BatchInstallDialog(
    packages: List<PluginBootstrap.PreparedPackage>,
    installing: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (allowKeyChange: Boolean) -> Unit,
) {
    val context = LocalContext.current
    val keyChanged = packages.any { it.trustDecision is PluginTrustDecision.KeyChanged }
    val hasUnsigned = packages.any { it.signature !is PluginSignature.VerifyResult.Verified }
    var acknowledged by remember(packages) { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { if (!installing) onDismiss() },
        icon = { Icon(Icons.Default.Warning, contentDescription = null) },
        title = { Text(stringResource(R.string.market_batch_title, packages.size)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                packages.forEach { pkg ->
                    val manifest = pkg.manifest
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = manifest.name,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = if (pkg.installedVersion != null) {
                                        "v${pkg.installedVersion} → v${manifest.version}"
                                    } else {
                                        "v${manifest.version}"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                )
                            }
                            Text(
                                text = manifest.id,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = stringResource(
                                    R.string.market_batch_signature_prefix,
                                    pkg.signature.displayStatus,
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (pkg.signature is PluginSignature.VerifyResult.Verified) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.error
                                },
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
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            when (val trust = pkg.trustDecision) {
                                PluginTrustDecision.Unsigned -> Text(
                                    text = stringResource(R.string.market_batch_unsigned_detail),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                                is PluginTrustDecision.Trusted -> Unit
                                is PluginTrustDecision.FirstUse -> Text(
                                    text = stringResource(R.string.market_batch_first_use, trust.pubkeyId),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                is PluginTrustDecision.KeyChanged -> Text(
                                    text = stringResource(R.string.market_batch_key_changed, trust.pubkeyId),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                }
                if (keyChanged) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = acknowledged,
                            onCheckedChange = { acknowledged = it },
                            enabled = !installing,
                        )
                        Text(
                            text = stringResource(R.string.market_batch_key_change_ack),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Text(
                    text = stringResource(
                        if (hasUnsigned) R.string.market_batch_unsigned_warning
                        else R.string.market_batch_install_warning,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (hasUnsigned) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = !installing && (!keyChanged || acknowledged),
                onClick = { onConfirm(acknowledged) },
            ) {
                Text(
                    stringResource(
                        if (installing) R.string.market_batch_installing else R.string.market_batch_agree,
                    ),
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !installing) {
                Text(stringResource(R.string.market_batch_cancel))
            }
        },
    )
}

@Composable
private fun MarketIndexSettingsDialog(
    initial: List<String>,
    onDismiss: () -> Unit,
    onSave: (List<String>) -> Unit,
) {
    val context = LocalContext.current
    var urls by remember(initial) { mutableStateOf(initial) }
    var newUrl by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.market_index_settings_title)) },
        text = {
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
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = { urls = urls - url }) {
                            Icon(Icons.Default.Delete, contentDescription = "移除索引源")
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
                    ) { Icon(Icons.Default.Add, contentDescription = "添加索引源") }
                }
                error?.let {
                    Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                }
                Text(
                    text = stringResource(R.string.market_index_default, MarketSettings.DEFAULT_INDEX_URL),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = { urls = listOf(MarketSettings.DEFAULT_INDEX_URL) }) {
                    Text(stringResource(R.string.market_index_reset))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(urls) }) { Text(stringResource(R.string.market_index_save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.market_index_cancel)) }
        },
    )
}

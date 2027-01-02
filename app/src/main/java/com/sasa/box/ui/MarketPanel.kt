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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sasa.box.R
import com.sasa.box.diagnostics.DiagnosticLevel
import com.sasa.box.diagnostics.Diagnostics
import com.sasa.box.diagnostics.ErrorReport
import com.sasa.box.diagnostics.ErrorReports
import com.sasa.box.diagnostics.ExceptionFormatter
import com.sasa.box.kernel.plugin.PluginManifest
import com.sasa.box.market.MarketCatalog
import com.sasa.box.market.MarketEntry
import com.sasa.box.market.MarketLoadResult
import com.sasa.box.market.MarketPlugin
import com.sasa.box.market.MarketRepository
import com.sasa.box.market.MarketSettings
import com.sasa.box.plugin.PluginBootstrap
import com.sasa.box.ui.common.EmptyState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * 应用内插件市场：多索引抓取 + 缓存、按内核/ABI 过滤、依赖闭包解析、
 * 下载进度与强制 SHA-256 校验、批量安装/更新、未签名风险提示。
 *
 * 页面已拆分为：本文件（状态与列表）+ MarketEntrySection.kt（卡片/详情）+ MarketDialogs.kt（批量/设置）。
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
    var detailEntry by remember { mutableStateOf<MarketEntry?>(null) }

    fun refresh(forceRefresh: Boolean) {
        if (loading) return
        loading = true
        scope.launch {
            val previous = loadResult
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
                    val summary = ExceptionFormatter.summary(error)
                    // 保留已加载的旧内容，只显示局部错误 Banner；仅首次空白加载失败才显示空态
                    if (previous != null && previous.plugins.isNotEmpty()) {
                        previous.copy(
                            sourceErrors = (previous.sourceErrors + "刷新失败：$summary").distinct(),
                            fromCache = true,
                        )
                    } else {
                        MarketLoadResult(
                            plugins = emptyList(),
                            sourceErrors = listOf(summary),
                        )
                    }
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
    val recommended = remember(entries) { entries.filter { it.plugin.group == "recommend" } }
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

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = stringResource(R.string.market_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = loadResult?.let {
                        "${it.plugins.size} 个条目" + if (it.fromCache) " · 来自缓存" else ""
                    } ?: "索引源 ${MarketSettings.indexUrls(context).size} 个",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(
                onClick = { refresh(forceRefresh = true) },
                enabled = !loading && !preparing,
            ) {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = stringResource(R.string.market_refresh_desc),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
            IconButton(
                onClick = { showSettings = true },
                enabled = !preparing,
            ) {
                Icon(
                    imageVector = Icons.Default.Settings,
                    contentDescription = stringResource(R.string.market_settings_desc),
                )
            }
        }
        val segmentOptions = listOf(
            "recommend" to stringResource(R.string.market_tab_recommend),
            "all" to stringResource(R.string.market_tab_all),
            "installed" to run {
                val updateCount = installedEntries.count { it.hasUpdate }
                if (updateCount > 0) {
                    stringResource(R.string.market_tab_installed_updates, updateCount)
                } else {
                    stringResource(R.string.market_tab_installed)
                }
            },
        )
        val selectedKey = when (tab) {
            0 -> "recommend"
            1 -> "all"
            else -> "installed"
        }
        SingleChoiceSegmentedButtonRow(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            segmentOptions.forEachIndexed { index, (key, label) ->
                SegmentedButton(
                    selected = key == selectedKey,
                    onClick = {
                        tab = when (key) {
                            "recommend" -> 0
                            "all" -> 1
                            else -> 2
                        }
                    },
                    shape = SegmentedButtonDefaults.itemShape(
                        index = index,
                        count = segmentOptions.size,
                    ),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        when {
            loading && loadResult == null -> Box(
                modifier = Modifier.fillMaxSize().padding(16.dp),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator()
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
                        item {
                            MarketMessageCard(
                                result.sourceErrors.joinToString("\n"),
                                isError = result.hasError,
                            )
                        }
                    }
                    if (result != null && result.warnings.isNotEmpty()) {
                        item {
                            MarketMessageCard(result.warnings.take(5).joinToString("\n"), isError = false)
                        }
                    }
                    if (visibleEntries.isEmpty()) {
                        item {
                            EmptyState(
                                title = stringResource(
                                    when {
                                        tab == 0 -> R.string.market_no_recommend
                                        tab == 2 -> R.string.market_no_installed
                                        else -> R.string.market_no_plugins
                                    },
                                ),
                                description = if (preparing) progressText else null,
                            )
                        }
                    } else {
                        items(visibleEntries, key = { it.plugin.id }) { entry ->
                            MarketEntryCard(
                                entry = entry,
                                busy = preparing || installing,
                                showUpdateAction = tab == 2,
                                onInstall = { plugin -> startInstall(plugin) },
                                onOpenDetail = { detailEntry = entry },
                            )
                        }
                    }
                }
            }
        }
    }

    detailEntry?.let { entry ->
        PluginDetailSheet(
            entry = entry,
            busy = preparing || installing,
            onDismiss = { detailEntry = null },
            onInstall = { plugin ->
                detailEntry = null
                startInstall(plugin)
            },
        )
    }

    if (preparing) {
        MarketDownloadProgressDialog(progressText)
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

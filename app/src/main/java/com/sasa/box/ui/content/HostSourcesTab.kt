package com.sasa.box.ui.content

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sasa.box.kernel.SasaKernel
import com.sasa.box.kernel.model.ContentType
import com.sasa.box.kernel.source.ContentSource
import com.sasa.box.ui.common.EmptyState
import kotlinx.coroutines.launch

@Composable
fun HostSourcesTab(
    kernel: SasaKernel,
    hostId: String,
    contentType: ContentType,
    revision: Long,
    onOpenDiscover: () -> Unit,
) {
    val context = LocalContext.current
    val sourceRevision by SourceRepository.revision.collectAsStateWithLifecycle()
    val sources = remember(kernel, contentType, revision, sourceRevision) {
        SourceRepository.sourcesOf(contentType)
    }
    val factories = remember(kernel, hostId, revision) {
        SourceRepository.factoriesOf(hostId)
    }
    val scope = rememberCoroutineScope()

    var importing by remember { mutableStateOf(false) }
    var pendingEngine by remember { mutableStateOf<String?>(null) }
    var textEngine by remember { mutableStateOf<String?>(null) }
    var textValue by remember { mutableStateOf("") }
    var urlEngine by remember { mutableStateOf<String?>(null) }
    var urlValue by remember { mutableStateOf("") }
    var repoOpen by remember { mutableStateOf(false) }
    var repoLoading by remember { mutableStateOf(false) }
    var repoError by remember { mutableStateOf<String?>(null) }
    var repoData by remember { mutableStateOf<SourceRepository.RemoteExtensionRepo?>(null) }
    var repoCustomUrl by remember { mutableStateOf("") }
    var repoQuery by remember { mutableStateOf("") }
    var repoInstalling by remember { mutableStateOf<String?>(null) }
    var repoEngine by remember { mutableStateOf("mihon") }
    var settingsSource by remember { mutableStateOf<ContentSource?>(null) }

    fun loadRepository(url: String, mirror: String?) {
        repoLoading = true
        repoError = null
        scope.launch {
            val result = SourceRepository.fetchExtensionRepo(url, mirror)
            repoLoading = false
            result.onSuccess {
                repoData = it
                repoEngine = it.engine
            }.onFailure { repoError = it.message ?: "仓库加载失败" }
        }
    }

    val fileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        val engine = pendingEngine
        pendingEngine = null
        if (uri != null && engine != null) {
            importing = true
            scope.launch {
                val displayName = uri.lastPathSegment ?: "source.bin"
                val outcome = SourceRepository.importFromUri(hostId, engine, uri, displayName)
                importing = false
                Toast.makeText(context, outcome.message, Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun startImport(engine: String) {
        if (importing) return
        if (engine == "mihon" || engine == "legado" || engine == "venera") {
            pendingEngine = engine
            fileLauncher.launch(arrayOf("*/*"))
        } else {
            textValue = ""
            textEngine = engine
        }
    }

    Column(Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp).fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = "导入内容源",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (factories.isEmpty()) {
                            Text(
                                text = "这个插件没有注册源工厂",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        factories.forEach { factory ->
                            val defaultRepo = runCatching { factory.defaultRepository }.getOrNull()
                            val label = when (factory.engine) {
                                "mihon" -> "Mihon 源 APK"
                                "venera" -> "Venera 源 JS"
                                "legado" -> "Legado 书源 JSON"
                                "hipy" -> "hipy / CatVod 源"
                                else -> factory.engine
                            }
                            val hint = when (factory.engine) {
                                "mihon" -> "选择源 APK 文件，或输入 APK 的下载地址"
                                "venera" -> "选择源 JS 文件，或输入脚本地址 / 官方仓库"
                                "legado" -> "选择书源 JSON 文件，或输入订阅地址"
                                "hipy" -> "输入源地址 / 本地脚本路径 / 内联代码"
                                else -> "输入 ${factory.engine} 源配置"
                            }
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            fontWeight = FontWeight.Medium,
                                        )
                                        Text(
                                            text = hint,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    if (importing) {
                                        CircularProgressIndicator(
                                            Modifier.size(18.dp),
                                            strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    } else if (factory.engine == "mihon" ||
                                        factory.engine == "legado" ||
                                        factory.engine == "venera"
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            FilledTonalButton(onClick = { startImport(factory.engine) }) {
                                                Text("文件")
                                            }
                                            TextButton(
                                                onClick = {
                                                    urlValue = ""
                                                    urlEngine = factory.engine
                                                },
                                            ) {
                                                Text("网络")
                                            }
                                            if (defaultRepo != null) {
                                                TextButton(
                                                    onClick = {
                                                        repoOpen = true
                                                        repoQuery = ""
                                                        repoCustomUrl = ""
                                                        repoError = null
                                                        repoEngine = factory.engine
                                                        if (repoData == null || repoData?.engine != factory.engine) {
                                                            repoData = null
                                                            loadRepository(defaultRepo.indexUrl, defaultRepo.mirrorUrl)
                                                        }
                                                    },
                                                ) {
                                                    Text("仓库")
                                                }
                                            }
                                        }
                                    } else {
                                        FilledTonalButton(onClick = { startImport(factory.engine) }) {
                                            Text("导入")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "已导入的源",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "${sources.size}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (sources.isNotEmpty()) {
                        TextButton(onClick = onOpenDiscover) {
                            Text("去发现", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }

            if (sources.isEmpty()) {
                item {
                    EmptyState(
                        title = "还没有导入内容源",
                        description = "从上方选择文件、网络地址或官方仓库导入",
                    )
                }
            } else {
                items(sources, key = { it.id }) { source ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Text(
                                    text = source.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Surface(
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                    ) {
                                        Text(
                                            text = source.meta.engine,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            maxLines = 1,
                                        )
                                    }
                                    Surface(
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.surfaceVariant,
                                    ) {
                                        Text(
                                            text = "${source.capabilities.size} 项能力",
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                        )
                                    }
                                }
                                Text(
                                    text = source.id,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            IconButton(onClick = { settingsSource = source }) {
                                Icon(
                                    imageVector = Icons.Default.Settings,
                                    contentDescription = "源设置与登录",
                                    tint = LocalContentColor.current,
                                )
                            }
                            IconButton(
                                onClick = {
                                    SourceRepository.remove(source.id)
                                    Toast.makeText(
                                        context,
                                        "已移除 ${source.name}",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                },
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Delete,
                                    contentDescription = "移除源",
                                    tint = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    urlEngine?.let { engine ->
        SourceUrlImportDialog(
            engine = engine,
            value = urlValue,
            importing = importing,
            onValueChange = { urlValue = it },
            onDismiss = { if (!importing) urlEngine = null },
            onConfirm = {
                val url = urlValue.trim()
                urlEngine = null
                importing = true
                scope.launch {
                    val outcome = SourceRepository.importFromUrl(hostId, engine, url)
                    importing = false
                    Toast.makeText(context, outcome.message, Toast.LENGTH_LONG).show()
                }
            },
        )
    }

    textEngine?.let { engine ->
        SourceTextImportDialog(
            engine = engine,
            value = textValue,
            importing = importing,
            onValueChange = { textValue = it },
            onDismiss = { textEngine = null },
            onConfirm = {
                val raw = textValue.trim()
                textEngine = null
                importing = true
                scope.launch {
                    val outcome = SourceRepository.importRaw(hostId, engine, raw)
                    importing = false
                    Toast.makeText(context, outcome.message, Toast.LENGTH_SHORT).show()
                }
            },
        )
    }

    if (repoOpen) {
        val repo = repoData
        val activeEngine = repo?.engine ?: repoEngine
        val defaultRepo = factories.firstOrNull { it.engine == activeEngine }
            ?.let { runCatching { it.defaultRepository }.getOrNull() }
            ?: factories.firstOrNull { it.engine == "mihon" }
                ?.let { runCatching { it.defaultRepository }.getOrNull() }
        SourceRepoDialog(
            repo = repo,
            defaultRepo = defaultRepo,
            loading = repoLoading,
            error = repoError,
            query = repoQuery,
            onQueryChange = { repoQuery = it },
            customUrl = repoCustomUrl,
            onCustomUrlChange = { repoCustomUrl = it },
            installingUrl = repoInstalling,
            sources = sources,
            onReloadDefault = {
                if (defaultRepo != null) {
                    loadRepository(defaultRepo.indexUrl, defaultRepo.mirrorUrl)
                }
            },
            onLoadCustom = {
                val url = repoCustomUrl.trim()
                if (!url.startsWith("http://") && !url.startsWith("https://")) {
                    repoError = "请输入 http(s) 开头的仓库地址"
                } else {
                    loadRepository(url, null)
                }
            },
            onInstall = { entry ->
                repoInstalling = entry.apkUrl
                scope.launch {
                    val outcome = SourceRepository.importFromRepository(hostId, entry)
                    repoInstalling = null
                    Toast.makeText(context, outcome.message, Toast.LENGTH_LONG).show()
                }
            },
            onClose = { repoOpen = false },
        )
    }

    settingsSource?.let { source ->
        SourceSettingsDialog(
            source = source,
            onDismiss = { settingsSource = null },
        )
    }
}

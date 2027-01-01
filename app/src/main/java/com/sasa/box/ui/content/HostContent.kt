package com.sasa.box.ui.content

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.items as listItems
import androidx.compose.foundation.lazy.itemsIndexed as listItemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sasa.box.kernel.SasaKernel
import com.sasa.box.kernel.model.Capability
import com.sasa.box.kernel.model.Chapter
import com.sasa.box.kernel.model.ContentType
import com.sasa.box.kernel.model.MediaDetail
import com.sasa.box.kernel.model.MediaItem
import com.sasa.box.kernel.source.ContentSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * HOST 插件的内容消费页面：发现 / 搜索 / 内容源。
 *
 * 页面只依赖内核的 ContentSource，不关心具体生态是 Mihon、Legado 还是 hipy。
 * 源导入通过 HOST 注册的 SourceFactory 完成，因此新增生态时 UI 不需要改。
 */

// ────────────────────────────────────────────────
// 发现
// ────────────────────────────────────────────────

@Composable
fun HostDiscoverTab(
    kernel: SasaKernel,
    hostId: String,
    hostName: String,
    hostDescription: String?,
    contentType: ContentType,
    revision: Long,
    onOpenSources: () -> Unit,
) {
    val sourceRevision by SourceRepository.revision.collectAsStateWithLifecycle()
    val sources = remember(kernel, contentType, revision, sourceRevision) {
        SourceRepository.sourcesOf(contentType)
    }

    var selectedSourceId by remember(hostId) { mutableStateOf<String?>(null) }
    val selectedSource = sources.firstOrNull { it.id == selectedSourceId } ?: sources.firstOrNull()

    LaunchedEffect(sources, selectedSourceId) {
        if (selectedSourceId != null && sources.none { it.id == selectedSourceId }) {
            selectedSourceId = sources.firstOrNull()?.id
        }
    }

    var reload by remember(selectedSource?.id) { mutableStateOf(0) }
    var items by remember(selectedSource?.id) { mutableStateOf<List<MediaItem>>(emptyList()) }
    var loading by remember(selectedSource?.id) { mutableStateOf(false) }
    var error by remember(selectedSource?.id) { mutableStateOf<String?>(null) }
    var detailTarget by remember { mutableStateOf<Pair<ContentSource, MediaItem>?>(null) }

    LaunchedEffect(selectedSource?.id, reload) {
        val source = selectedSource ?: return@LaunchedEffect
        loading = true
        error = null
        try {
            items = withContext(Dispatchers.IO) { source.home() }
            loading = false
        } catch (ce: CancellationException) {
            // 离开 composition / 切换源 / 刷新导致的取消不是错误，交给协程正常结束
            throw ce
        } catch (t: Throwable) {
            error = t.message ?: t.javaClass.simpleName
            items = emptyList()
            loading = false
        }
    }

    if (sources.isEmpty()) {
        EmptySourcesHint(
            hostName = hostName,
            description = hostDescription,
            onOpenSources = onOpenSources,
        )
    } else {
        Column(Modifier.fillMaxSize()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listItems(sources, key = { it.id }) { source ->
                    FilterChip(
                        selected = source.id == selectedSource?.id,
                        onClick = { selectedSourceId = source.id },
                        label = {
                            Text(
                                text = source.name,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = hostDescription ?: "来自 ${selectedSource?.name ?: hostName} 的发现",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                IconButton(onClick = { reload += 1 }) {
                    Icon(Icons.Default.Refresh, contentDescription = "刷新")
                }
            }

            when {
                loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                error != null -> Box(
                    modifier = Modifier.fillMaxSize().padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("加载失败", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = error.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = { reload += 1 }) { Text("重试") }
                    }
                }
                items.isEmpty() -> Box(
                    modifier = Modifier.fillMaxSize().padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "这个源暂时没有返回内容",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                else -> LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 118.dp),
                    contentPadding = PaddingValues(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    gridItemsIndexed(
                        items = items,
                        key = { idx, item -> "${selectedSource?.id.orEmpty()}:${item.id}#$idx" },
                    ) { _, item ->
                        MediaCard(
                            item = item,
                            sourceName = selectedSource?.name,
                            onClick = {
                                selectedSource?.let { detailTarget = it to item }
                            },
                        )
                    }
                }
            }
        }
    }

    detailTarget?.let { (source, item) ->
        ContentDetailDialog(
            kernel = kernel,
            source = source,
            item = item,
            onDismiss = { detailTarget = null },
        )
    }
}

@Composable
private fun MediaCard(
    item: MediaItem,
    sourceName: String?,
    onClick: () -> Unit,
) {
    Column(Modifier.clickable(onClick = onClick)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        ) {
            val cover = item.cover
            if (!cover.isNullOrBlank()) {
                CoverImage(
                    url = cover,
                    modifier = Modifier.fillMaxSize(),
                    headers = item.coverHeaders,
                )
            } else {
                Icon(
                    imageVector = Icons.Default.MenuBook,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.Center),
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = item.title,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        val subtitle = item.subtitle ?: sourceName
        if (!subtitle.isNullOrBlank()) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

// ────────────────────────────────────────────────
// 搜索
// ────────────────────────────────────────────────

@Composable
fun HostSearchTab(
    kernel: SasaKernel,
    hostId: String,
    hostName: String,
    hostDescription: String?,
    contentType: ContentType,
    revision: Long,
    onOpenSources: () -> Unit,
) {
    val sourceRevision by SourceRepository.revision.collectAsStateWithLifecycle()
    val sources = remember(kernel, contentType, revision, sourceRevision) {
        SourceRepository.sourcesOf(contentType)
    }
    val searchable = remember(sources) { sources.filter { it.supports(Capability.SEARCH) } }

    var query by rememberSaveable(hostId) { mutableStateOf("") }
    var results by remember(hostId) { mutableStateOf<List<Pair<ContentSource, MediaItem>>>(emptyList()) }
    var searched by remember(hostId) { mutableStateOf(false) }
    var loading by remember(hostId) { mutableStateOf(false) }
    var error by remember(hostId) { mutableStateOf<String?>(null) }
    var detailTarget by remember { mutableStateOf<Pair<ContentSource, MediaItem>?>(null) }
    val scope = rememberCoroutineScope()

    fun runSearch() {
        val keyword = query.trim()
        if (keyword.isEmpty() || loading) return
        loading = true
        error = null
        searched = true
        scope.launch {
            val found = try {
                coroutineScope {
                    searchable.map { source ->
                        async(Dispatchers.IO) {
                            try {
                                source.search(keyword, 1).items.map { source to it }
                            } catch (ce: CancellationException) {
                                throw ce
                            } catch (t: Throwable) {
                                emptyList()
                            }
                        }
                    }.awaitAll().flatten()
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                error = t.message ?: t.javaClass.simpleName
                emptyList()
            }
            results = found
            loading = false
        }
    }

    if (sources.isEmpty()) {
        EmptySourcesHint(
            hostName = hostName,
            description = hostDescription,
            onOpenSources = onOpenSources,
        )
        return
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.weight(1f),
                label = { Text("搜索 ${hostName}") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { runSearch() }),
            )
            Spacer(Modifier.width(8.dp))
            Button(onClick = { runSearch() }, enabled = query.isNotBlank() && !loading) {
                Text("搜索")
            }
        }

        when {
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            error != null -> Box(
                modifier = Modifier.fillMaxSize().padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = error.orEmpty(),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            searched && results.isEmpty() -> Box(
                modifier = Modifier.fillMaxSize().padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (searchable.isEmpty()) "当前的内容源不支持搜索" else "没有搜索到结果",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            else -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listItemsIndexed(
                    items = results,
                    key = { idx, (source, item) -> "${source.id}:${item.id}#$idx" },
                ) { _, (source, item) ->
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { detailTarget = source to item },
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(56.dp)
                                    .height(78.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                            ) {
                                val cover = item.cover
                                if (!cover.isNullOrBlank()) {
                                    CoverImage(
                                        url = cover,
                                        modifier = Modifier.fillMaxSize(),
                                        headers = item.coverHeaders,
                                    )
                                }
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                item.subtitle?.takeIf { it.isNotBlank() }?.let {
                                    Text(
                                        text = it,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Text(
                                    text = source.name,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    detailTarget?.let { (source, item) ->
        ContentDetailDialog(
            kernel = kernel,
            source = source,
            item = item,
            onDismiss = { detailTarget = null },
        )
    }
}

// ────────────────────────────────────────────────
// 内容源管理
// ────────────────────────────────────────────────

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
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = "导入内容源",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (factories.isEmpty()) {
                            Text(
                                text = "这个插件没有注册源工厂",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        factories.forEach { factory ->
                            // 旧版外部插件可能没有实现新增的默认仓库属性，安全读取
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
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceContainer,
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.bodyMedium,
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
                                        )
                                    } else if (factory.engine == "mihon" ||
                                        factory.engine == "legado" ||
                                        factory.engine == "venera"
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            TextButton(onClick = { startImport(factory.engine) }) {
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
                                        TextButton(onClick = { startImport(factory.engine) }) {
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
                        text = "已导入的源（${sources.size}）",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    if (sources.isNotEmpty()) {
                        TextButton(onClick = onOpenDiscover) { Text("去发现") }
                    }
                }
            }

            if (sources.isEmpty()) {
                item {
                    Text(
                        text = "还没有导入内容源",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                listItems(sources, key = { it.id }) { source ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = source.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${source.meta.engine} · ${source.capabilities.size} 项能力",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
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
                                Icon(Icons.Default.Settings, contentDescription = "源设置与登录")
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
                                Icon(Icons.Default.Delete, contentDescription = "移除源")
                            }
                        }
                    }
                }
            }
        }
    }

    urlEngine?.let { engine ->
        val isMihon = engine == "mihon"
        val isVenera = engine == "venera"
        AlertDialog(
            onDismissRequest = { if (!importing) urlEngine = null },
            title = {
                Text(
                    when {
                        isMihon -> "从网络导入 Mihon 源"
                        isVenera -> "从网络导入 Venera 源"
                        else -> "从网络导入书源"
                    },
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = urlValue,
                        onValueChange = { urlValue = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = {
                            Text(
                                when {
                                    isMihon -> "APK 下载地址"
                                    isVenera -> "JS 脚本地址"
                                    else -> "书源订阅地址"
                                },
                            )
                        },
                        placeholder = {
                            Text(
                                when {
                                    isMihon -> "https://example.com/source.apk"
                                    isVenera -> "https://example.com/copy_manga.js"
                                    else -> "https://example.com/sources.json"
                                },
                            )
                        },
                        singleLine = true,
                    )
                    Text(
                        text = when {
                            isMihon -> "APK 会下载到应用私有目录，下载完成后立即加载；需要 arm64 可用且兼容当前 Mihon 兼容层。"
                            isVenera -> "下载 Venera ComicSource JS 脚本并导入；脚本会保存到应用私有目录，离线也能恢复。"
                            else -> "从该地址拉取书源 JSON 并导入。"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = urlValue.isNotBlank() && !importing,
                    onClick = {
                        val url = urlValue.trim()
                        urlEngine = null
                        importing = true
                        scope.launch {
                            val outcome = SourceRepository.importFromUrl(hostId, engine, url)
                            importing = false
                            Toast.makeText(context, outcome.message, Toast.LENGTH_LONG).show()
                        }
                    },
                ) { Text("下载并导入") }
            },
            dismissButton = {
                TextButton(enabled = !importing, onClick = { urlEngine = null }) { Text("取消") }
            },
        )
    }

    textEngine?.let { engine ->
        AlertDialog(
            onDismissRequest = { textEngine = null },
            title = { Text("导入源") },
            text = {
                OutlinedTextField(
                    value = textValue,
                    onValueChange = { textValue = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(if (engine == "hipy") "源地址 / 内联代码" else "源配置") },
                    minLines = 2,
                    maxLines = 6,
                )
            },
            confirmButton = {
                TextButton(
                    enabled = textValue.isNotBlank() && !importing,
                    onClick = {
                        val raw = textValue.trim()
                        textEngine = null
                        importing = true
                        scope.launch {
                            val outcome = SourceRepository.importRaw(hostId, engine, raw)
                            importing = false
                            Toast.makeText(context, outcome.message, Toast.LENGTH_SHORT).show()
                        }
                    },
                ) { Text("导入") }
            },
            dismissButton = {
                TextButton(onClick = { textEngine = null }) { Text("取消") }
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
        val query = repoQuery.trim().lowercase()
        val filtered = if (repo == null) {
            emptyList()
        } else if (query.isEmpty()) {
            repo.entries
        } else {
            repo.entries.filter { entry ->
                entry.name.lowercase().contains(query) ||
                    entry.lang.lowercase().contains(query) ||
                    entry.description.lowercase().contains(query) ||
                    entry.sources.any { it.lowercase().contains(query) }
            }
        }
        Dialog(
            onDismissRequest = {
                if (repoInstalling == null && !repoLoading) repoOpen = false
            },
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "漫画源仓库",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (defaultRepo != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = "内置：${defaultRepo.name}",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                                Text(
                                    text = defaultRepo.description.orEmpty(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            TextButton(
                                enabled = !repoLoading && repoInstalling == null,
                                onClick = { loadRepository(defaultRepo.indexUrl, defaultRepo.mirrorUrl) },
                            ) { Text("重载") }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedTextField(
                            value = repoCustomUrl,
                            onValueChange = { repoCustomUrl = it },
                            modifier = Modifier.weight(1f),
                            label = { Text("自定义仓库地址") },
                            placeholder = { Text("https://.../index.min.json") },
                            singleLine = true,
                        )
                        TextButton(
                            enabled = !repoLoading && repoCustomUrl.isNotBlank(),
                            onClick = {
                                val url = repoCustomUrl.trim()
                                if (!url.startsWith("http://") && !url.startsWith("https://")) {
                                    repoError = "请输入 http(s) 开头的仓库地址"
                                } else {
                                    loadRepository(url, null)
                                }
                            },
                        ) { Text("加载") }
                    }
                    if (repoLoading) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            Text("正在加载仓库索引…", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    repoError?.let { error ->
                        Text(
                            text = "加载失败：$error",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    if (repo != null && repo.entries.isNotEmpty()) {
                        Text(
                            text = "${repo.name} · 共 ${repo.entries.size} 个源，匹配 ${filtered.size} 个",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        OutlinedTextField(
                            value = repoQuery,
                            onValueChange = { repoQuery = it },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("搜索源名称 / 语言 / 描述") },
                            singleLine = true,
                        )
                        LazyColumn(
                            modifier = Modifier.fillMaxWidth().height(320.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            listItems(filtered, key = { entry -> "${entry.engine}:${entry.packageName.ifBlank { entry.apkUrl }}" }) { entry ->
                                val installingEntry = repoInstalling == entry.apkUrl
                                val installed = sources.any { src ->
                                    if (src.meta.engine != entry.engine) {
                                        false
                                    } else if (entry.engine == "venera") {
                                        src.meta.extra["sourceKey"] == entry.packageName ||
                                            src.name == entry.name
                                    } else {
                                        src.name == entry.name || src.name in entry.sources
                                    }
                                }
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                text = entry.name,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                text = buildString {
                                                    append(
                                                        entry.lang.ifBlank {
                                                            if (entry.engine == "venera") "Venera" else "?"
                                                        },
                                                    )
                                                    if (entry.version.isNotBlank()) append(" · v${entry.version}")
                                                    if (entry.nsfw) append(" · NSFW")
                                                    if (entry.engine == "venera" && entry.description.isNotBlank()) {
                                                        append(" · ${entry.description}")
                                                    } else if (entry.sources.isNotEmpty()) {
                                                        append(" · ${entry.sources.take(2).joinToString("/")}")
                                                    }
                                                },
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        TextButton(
                                            enabled = repoInstalling == null && !installed,
                                            onClick = {
                                                repoInstalling = entry.apkUrl
                                                scope.launch {
                                                    val outcome = SourceRepository.importFromRepository(hostId, entry)
                                                    repoInstalling = null
                                                    Toast.makeText(context, outcome.message, Toast.LENGTH_LONG).show()
                                                }
                                            },
                                        ) {
                                            Text(
                                                when {
                                                    installingEntry -> "安装中…"
                                                    installed -> "已安装"
                                                    else -> "安装"
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    } else if (!repoLoading && repoError == null && repo != null) {
                        Text(
                            text = "仓库里没有可安装的源",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        TextButton(
                            enabled = repoInstalling == null && !repoLoading,
                            onClick = { repoOpen = false },
                        ) { Text("关闭") }
                    }
                }
            }
        }
    }

    settingsSource?.let { source ->
        SourceSettingsDialog(
            source = source,
            onDismiss = { settingsSource = null },
        )
    }
}

@Composable
private fun EmptySourcesHint(
    hostName: String,
    description: String?,
    onOpenSources: () -> Unit,
) {
    Box(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(hostName, style = MaterialTheme.typography.titleLarge)
            if (!description.isNullOrBlank()) {
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text("还没有内容源", style = MaterialTheme.typography.titleMedium)
            Text(
                text = "导入一个源后，这里会显示它的内容。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(onClick = onOpenSources) { Text("去导入源") }
        }
    }
}

// ────────────────────────────────────────────────
// 详情
// ────────────────────────────────────────────────

@Composable
fun ContentDetailDialog(
    kernel: SasaKernel,
    source: ContentSource,
    item: MediaItem,
    onDismiss: () -> Unit,
) {
    var detail by remember(source.id, item.id) { mutableStateOf<MediaDetail?>(null) }
    var chapters by remember(source.id, item.id) { mutableStateOf<List<Chapter>>(emptyList()) }
    var loading by remember(source.id, item.id) { mutableStateOf(true) }
    var error by remember(source.id, item.id) { mutableStateOf<String?>(null) }
    var reload by remember(source.id, item.id) { mutableStateOf(0) }
    var viewerIndex by remember(source.id, item.id) { mutableStateOf<Int?>(null) }

    LaunchedEffect(source.id, item.id, reload) {
        loading = true
        error = null
        try {
            val (loadedDetail, loadedChapters) = withContext(Dispatchers.IO) {
                val detailResult = source.detail(item.id)
                val chaptersResult = detailResult?.chapters?.takeIf { it.isNotEmpty() }
                    ?: source.chapters(item.id)
                detailResult to chaptersResult
            }
            detail = loadedDetail
            chapters = loadedChapters
            loading = false
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            error = t.message ?: t.javaClass.simpleName
            loading = false
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 4.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "返回")
                    }
                    Text(
                        text = "详情",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f),
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                when {
                    loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                    error != null && detail == null -> Column(
                        modifier = Modifier.fillMaxSize().padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text("加载详情失败", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = error.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = { reload += 1 }) { Text("重试") }
                    }
                    else -> {
                        val shown = detail?.item ?: item
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            item {
                                Row(verticalAlignment = Alignment.Top) {
                                    Box(
                                        modifier = Modifier
                                            .width(110.dp)
                                            .aspectRatio(2f / 3f)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                                    ) {
                                        val cover = shown.cover
                                        if (!cover.isNullOrBlank()) {
                                            CoverImage(
                                                url = cover,
                                                modifier = Modifier.fillMaxSize(),
                                                headers = shown.coverHeaders,
                                            )
                                        }
                                    }
                                    Spacer(Modifier.width(14.dp))
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            text = shown.title,
                                            style = MaterialTheme.typography.titleLarge,
                                            fontWeight = FontWeight.Bold,
                                        )
                                        val subtitle = shown.subtitle
                                        if (!subtitle.isNullOrBlank()) {
                                            Text(
                                                text = subtitle,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        Text(
                                            text = "源：${source.name}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        detail?.metadata?.forEach { (key, value) ->
                                            if (key != "作者" && value.isNotBlank()) {
                                                Text(
                                                    text = "$key：$value",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            val description = shown.description
                            if (!description.isNullOrBlank()) {
                                item {
                                    Text(
                                        text = description,
                                        style = MaterialTheme.typography.bodyMedium,
                                        lineHeight = 22.sp,
                                    )
                                }
                            }

                            if (shown.tags.isNotEmpty()) {
                                item {
                                    Text(
                                        text = shown.tags.joinToString(" · "),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }

                            item {
                                Text(
                                    text = "章节（${chapters.size}）",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }

                            if (chapters.isEmpty()) {
                                item {
                                    Text(
                                        text = "没有可用的章节列表",
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            } else {
                                listItemsIndexed(
                                    items = chapters,
                                    key = { idx, chapter -> "${chapter.id}#$idx" },
                                ) { idx, chapter ->
                                    Surface(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { viewerIndex = idx },
                                        shape = RoundedCornerShape(12.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainer,
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Column(Modifier.weight(1f)) {
                                                Text(
                                                    text = chapter.title,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                chapter.group?.takeIf { it.isNotBlank() }?.let {
                                                    Text(
                                                        text = it,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    )
                                                }
                                            }
                                            Text(
                                                text = "${idx + 1}",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontFamily = FontFamily.Monospace,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    val customViewProvider = remember(source.id, kernel) {
        kernel.contentViewProviderFor(source.id)
    }
    viewerIndex?.let { idx ->
        ContentViewerDialog(
            source = source,
            item = item,
            chapters = chapters,
            initialIndex = idx,
            onDismiss = { viewerIndex = null },
            customViewProvider = customViewProvider,
        )
    }
}

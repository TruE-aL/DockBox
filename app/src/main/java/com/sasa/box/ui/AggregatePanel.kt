package com.sasa.box.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sasa.box.R
import com.sasa.box.download.OfflineDownloadStore
import com.sasa.box.kernel.SasaKernel
import com.sasa.box.kernel.model.Capability
import com.sasa.box.kernel.model.MediaItem
import com.sasa.box.kernel.source.ContentSource
import com.sasa.box.library.HistoryRecord
import com.sasa.box.library.LibraryItem
import com.sasa.box.library.LibraryStore
import com.sasa.box.library.ShelfRecord
import com.sasa.box.ui.common.DockBoxCover
import com.sasa.box.ui.common.EmptyState
import com.sasa.box.ui.content.ContentDetailDialog
import com.sasa.box.ui.content.SourceRepository
import com.sasa.box.ui.theme.UiSettings
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AggregatePanel(
    kernel: SasaKernel,
    revision: Long,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    val context = LocalContext.current
    val sourceRevision by SourceRepository.revision.collectAsStateWithLifecycle()
    val libraryRevision by LibraryStore.revision.collectAsStateWithLifecycle()
    val offlineRevision by OfflineDownloadStore.revision.collectAsStateWithLifecycle()
    val offlineTotal = remember(offlineRevision, context) {
        OfflineDownloadStore.totalSizeBytes(context)
    }
    val sources = remember(kernel, revision, sourceRevision) { SourceRepository.allSources() }
    val searchable = remember(sources) { sources.filter { it.supports(Capability.SEARCH) } }
    val scope = rememberCoroutineScope()

    var query by rememberSaveable { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var searched by remember { mutableStateOf(false) }
    var refreshTick by remember { mutableStateOf(0) }
    var rows by remember { mutableStateOf<List<AggregateRow>>(emptyList()) }
    var sourceErrors by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }

    var shelf by remember { mutableStateOf<List<ShelfRecord>>(emptyList()) }
    var history by remember { mutableStateOf<List<HistoryRecord>>(emptyList()) }
    var downloadedCounts by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    var sourceLangs by remember { mutableStateOf<Map<String, String?>>(emptyMap()) }
    var detailTarget by remember { mutableStateOf<Triple<ContentSource, MediaItem, String?>?>(null) }
    val libraryLayout = UiSettings.libraryLayout
    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val shelfColumns = remember(libraryLayout, screenWidthDp) {
        shelfColumnCount(libraryLayout, screenWidthDp)
    }

    LaunchedEffect(libraryRevision, kernel, refreshTick) {
        val loaded = withContext(ioDispatcher) {
            runCatching {
                LibraryStore.shelf(context) to LibraryStore.history(context, 40)
            }.getOrElse { emptyList<ShelfRecord>() to emptyList<HistoryRecord>() }
        }
        shelf = loaded.first
        history = loaded.second
    }

    // 真实下载数 / 来源语言：IO 层查询 OfflineDownloadStore 与 SourceMeta，不在主线程扫文件；
    // 无数据时不显示徽章（不伪造未读/语言）。
    LaunchedEffect(shelf, offlineRevision, kernel, revision, sourceRevision) {
        val (counts, langs) = withContext(ioDispatcher) {
            val countMap = mutableMapOf<String, Int>()
            val langMap = mutableMapOf<String, String?>()
            shelf.forEach { record ->
                val key = "${record.item.sourceId}|${record.item.itemId}"
                val source = SourceRepository.sourceById(record.item.sourceId)
                if (source != null) {
                    langMap[key] = source.meta.lang
                    countMap[key] = runCatching {
                        OfflineDownloadStore.downloadedChapterIds(
                            context = context,
                            kernel = kernel,
                            source = source,
                            itemId = record.item.itemId,
                        ).size
                    }.getOrDefault(0)
                }
            }
            countMap to langMap
        }
        downloadedCounts = counts
        sourceLangs = langs
    }

    fun openRecord(record: LibraryItem, chapterId: String? = null) {
        val source = SourceRepository.sourceById(record.sourceId) ?: return
        detailTarget = Triple(
            source,
            MediaItem(
                id = record.itemId,
                title = record.title,
                cover = record.cover,
                subtitle = record.subtitle,
                sourceId = record.sourceId,
            ),
            chapterId,
        )
    }

    fun runAggregateSearch() {
        val keyword = query.trim()
        if (keyword.isEmpty() || searching) return
        searching = true
        searched = true
        rows = emptyList()
        sourceErrors = emptyList()
        scope.launch {
            try {
                val result = runAggregateSearch(searchable, keyword)
                rows = result.rows
                sourceErrors = result.errors
            } finally {
                searching = false
            }
        }
    }

    PullToRefreshBox(
        isRefreshing = false,
        onRefresh = { refreshTick += 1 },
        modifier = Modifier.fillMaxSize(),
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().testTag("aggregate_list"),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                    ),
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    "内容聚合",
                                    style = MaterialTheme.typography.titleLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    "书架、继续阅读与跨内容源搜索",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    "${sources.size}",
                                    style = MaterialTheme.typography.titleLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    "个内容源",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        if (offlineTotal > 0L) {
                            Spacer(Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                AggregateBadge(
                                    text = stringResource(
                                        R.string.offline_total,
                                        OfflineDownloadStore.formatBytes(offlineTotal),
                                    ),
                                    modifier = Modifier.weight(1f),
                                    containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                                )
                                TextButton(onClick = { OfflineDownloadStore.clearAll(context) }) {
                                    Text(stringResource(R.string.offline_clear_all))
                                }
                            }
                        }
                    }
                }
            }

            // 继续阅读大卡：封面 + 进度 + 一键续读
            val lastRead = history.firstOrNull()
            if (lastRead != null) {
                item {
                    Card(
                        onClick = { openRecord(lastRead.item, lastRead.chapterId) },
                        modifier = Modifier.fillMaxWidth().testTag("continue_big_card"),
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            DockBoxCover(
                                modifier = Modifier.width(72.dp).aspectRatio(3f / 4f),
                                url = lastRead.item.cover,
                                contentDescription = lastRead.item.title,
                            )
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                AggregateBadge(
                                    text = "继续阅读",
                                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                                Text(
                                    text = lastRead.item.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = lastRead.chapterTitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (lastRead.total > 0) {
                                    Text(
                                        "第 ${lastRead.page + 1}/${lastRead.total} 页",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                    LinearProgressIndicator(
                                        progress = {
                                            ((lastRead.page + 1).toFloat() / lastRead.total.toFloat())
                                                .coerceIn(0f, 1f)
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            aggregateSearchItems(
                query = query,
                onQueryChange = { query = it },
                searching = searching,
                searched = searched,
                rows = rows,
                sourceErrors = sourceErrors,
                onSearch = { runAggregateSearch() },
                onItemClick = { source, item -> detailTarget = Triple(source, item, null) },
            )

            item {
                AggregateSectionHeader(title = "最近阅读", countText = "${history.size}")
            }
            if (history.isEmpty()) {
                item {
                    EmptyState(
                        icon = Icons.Default.MenuBook,
                        title = "还没有阅读记录",
                        description = "打开任意章节阅读后会自动记录进度。",
                    )
                }
            } else {
                items(
                    items = history.take(8),
                    key = { record -> "continue_${record.item.sourceId}_${record.item.itemId}" },
                ) { record ->
                    ContinueRow(record = record, onClick = { openRecord(record.item, record.chapterId) })
                }
            }

            item {
                AggregateSectionHeader(title = "书架", countText = "${shelf.size}")
            }
            item {
                val options = listOf(
                    "compact" to "紧凑",
                    "comfortable" to "舒适",
                    "list" to "列表",
                )
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    options.forEachIndexed { index, (key, label) ->
                        SegmentedButton(
                            selected = key == libraryLayout,
                            onClick = { UiSettings.updateLibraryLayout(key) },
                            shape = SegmentedButtonDefaults.itemShape(
                                index = index,
                                count = options.size,
                            ),
                        ) {
                            Text(label)
                        }
                    }
                }
            }
            if (shelf.isEmpty()) {
                item {
                    EmptyState(
                        icon = Icons.Default.MenuBook,
                        title = "书架为空",
                        description = "在内容详情页点击「加入书架」即可收藏。",
                    )
                }
            } else if (libraryLayout == "list") {
                items(
                    items = shelf,
                    key = { record -> "shelf_${record.item.sourceId}_${record.item.itemId}" },
                ) { record ->
                    val key = "${record.item.sourceId}|${record.item.itemId}"
                    ShelfListRow(
                        record = record,
                        downloadedCount = downloadedCounts[key] ?: 0,
                        sourceLang = sourceLangs[key],
                        onClick = { openRecord(record.item, null) },
                        onRemove = {
                            scope.launch(Dispatchers.IO) {
                                runCatching {
                                    LibraryStore.setOnShelf(
                                        context = context,
                                        item = MediaItem(
                                            id = record.item.itemId,
                                            title = record.item.title,
                                            cover = record.item.cover,
                                            subtitle = record.item.subtitle,
                                            sourceId = record.item.sourceId,
                                        ),
                                        sourceId = record.item.sourceId,
                                        contentType = record.item.contentType,
                                        sourceName = record.item.sourceName,
                                        onShelf = false,
                                    )
                                }
                            }
                        },
                    )
                }
            } else {
                val columns = shelfColumns
                items(
                    items = shelf.chunked(columns),
                    key = { row -> "shelf_row_${row.first().item.sourceId}|${row.first().item.itemId}" },
                ) { rowRecords ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        rowRecords.forEach { record ->
                            val key = "${record.item.sourceId}|${record.item.itemId}"
                            ShelfCoverCard(
                                record = record,
                                showTitle = libraryLayout != "compact",
                                modifier = Modifier.weight(1f),
                                downloadedCount = downloadedCounts[key] ?: 0,
                                sourceLang = sourceLangs[key],
                                onClick = { openRecord(record.item, null) },
                            )
                        }
                        repeat(columns - rowRecords.size) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }

            if (history.isNotEmpty()) {
                item {
                    AggregateSectionHeader(title = "阅读历史", countText = "${history.size}")
                }
                items(
                    items = history,
                    key = { record -> "history_${record.item.sourceId}_${record.item.itemId}" },
                ) { record ->
                    AggregateItemRow(
                        title = record.item.title,
                        subtitle = buildString {
                            append(record.chapterTitle)
                            if (record.total > 0) {
                                append(" · 第 ${record.page + 1}/${record.total} 页")
                            }
                        },
                        cover = record.item.cover,
                        coverHeaders = emptyMap(),
                        sourceName = record.item.sourceName,
                        onClick = { openRecord(record.item, record.chapterId) },
                    )
                }
            }
        }
    }

    detailTarget?.let { (source, item, chapterId) ->
        ContentDetailDialog(
            kernel = kernel,
            source = source,
            item = item,
            onDismiss = { detailTarget = null },
            initialChapterId = chapterId,
        )
    }
}

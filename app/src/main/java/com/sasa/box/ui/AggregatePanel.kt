package com.sasa.box.ui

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sasa.box.R
import com.sasa.box.diagnostics.Diagnostics
import com.sasa.box.diagnostics.ExceptionFormatter
import com.sasa.box.download.OfflineDownloadStore
import com.sasa.box.kernel.SasaKernel
import com.sasa.box.kernel.model.Capability
import com.sasa.box.kernel.model.ContentType
import com.sasa.box.kernel.model.MediaItem
import com.sasa.box.kernel.source.ContentSource
import com.sasa.box.library.HistoryRecord
import com.sasa.box.library.LibraryItem
import com.sasa.box.library.LibraryStore
import com.sasa.box.library.ShelfRecord
import com.sasa.box.ui.calm.Calm
import com.sasa.box.ui.calm.CalmBadge
import com.sasa.box.ui.calm.CalmBanner
import com.sasa.box.ui.calm.CalmButton
import com.sasa.box.ui.calm.CalmButtonVariant
import com.sasa.box.ui.calm.CalmCard
import com.sasa.box.ui.calm.CalmCover
import com.sasa.box.ui.calm.CalmEmptyState
import com.sasa.box.ui.calm.CalmIconButton
import com.sasa.box.ui.calm.CalmListItem
import com.sasa.box.ui.calm.CalmPullRefresh
import com.sasa.box.ui.calm.CalmSectionHeader
import com.sasa.box.ui.calm.CalmSegmented
import com.sasa.box.ui.calm.CalmSkeletonGrid
import com.sasa.box.ui.calm.CalmSurface
import com.sasa.box.ui.calm.CalmTextField
import com.sasa.box.ui.calm.CalmTone
import com.sasa.box.ui.content.ContentDetailDialog
import com.sasa.box.ui.content.CoverImage
import com.sasa.box.ui.content.SourceErrors
import com.sasa.box.ui.content.SourceRepository
import com.sasa.box.ui.theme.UiSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class AggregateRow(
    val source: ContentSource,
    val items: List<MediaItem>,
)

@Composable
internal fun AggregatePanel(kernel: SasaKernel, revision: Long) {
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
    var detailTarget by remember { mutableStateOf<Triple<ContentSource, MediaItem, String?>?>(null) }
    val libraryLayout = UiSettings.libraryLayout

    LaunchedEffect(libraryRevision, kernel, refreshTick) {
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                LibraryStore.shelf(context) to LibraryStore.history(context, 40)
            }.getOrElse { emptyList<ShelfRecord>() to emptyList<HistoryRecord>() }
        }
        shelf = loaded.first
        history = loaded.second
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
            val outcomes = try {
                coroutineScope {
                    searchable.map { source ->
                        async(Dispatchers.IO) {
                            try {
                                Triple(source, source.search(keyword, 1).items, null as String?)
                            } catch (ce: CancellationException) {
                                throw ce
                            } catch (t: Throwable) {
                                Diagnostics.warn(
                                    "source",
                                    "aggregate-search",
                                    "聚合搜索失败 source=${source.id}：${ExceptionFormatter.summary(t)}",
                                    t,
                                    pluginId = source.id,
                                )
                                Triple(source, emptyList<MediaItem>(), SourceErrors.userMessage(t))
                            }
                        }
                    }.awaitAll()
                }
            } catch (ce: CancellationException) {
                searching = false
                throw ce
            }
            rows = outcomes
                .filter { it.second.isNotEmpty() }
                .map { AggregateRow(it.first, it.second) }
            sourceErrors = outcomes.mapNotNull { outcome ->
                outcome.third?.let { outcome.first.name to it }
            }
            searching = false
        }
    }

    CalmPullRefresh(
        refreshing = false,
        onRefresh = { refreshTick += 1 },
        modifier = Modifier.fillMaxSize(),
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                CalmCard(color = Calm.colors.surface) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("内容聚合", style = MaterialTheme.typography.titleLarge, color = Calm.colors.text)
                            Text(
                                "书架、继续阅读与跨内容源搜索",
                                style = MaterialTheme.typography.bodySmall,
                                color = Calm.colors.text2,
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                "${sources.size}",
                                style = MaterialTheme.typography.titleLarge,
                                color = Calm.colors.accent,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text("个内容源", style = MaterialTheme.typography.labelSmall, color = Calm.colors.text3)
                        }
                    }
                    if (offlineTotal > 0L) {
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            CalmBadge(
                                text = stringResource(
                                    R.string.offline_total,
                                    OfflineDownloadStore.formatBytes(offlineTotal),
                                ),
                                tone = CalmTone.Success,
                                modifier = Modifier.weight(1f),
                            )
                            CalmButton(
                                text = stringResource(R.string.offline_clear_all),
                                onClick = { OfflineDownloadStore.clearAll(context) },
                                variant = CalmButtonVariant.Ghost,
                            )
                        }
                    }
                }
            }

            // 继续阅读大卡：封面 + 进度 + 一键续读
            val lastRead = history.firstOrNull()
            if (lastRead != null) {
                item {
                    CalmCard(onClick = { openRecord(lastRead.item, lastRead.chapterId) }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CalmCover(
                                modifier = Modifier.width(72.dp).aspectRatio(3f / 4f),
                            ) {
                                val cover = lastRead.item.cover
                                if (!cover.isNullOrBlank()) {
                                    CoverImage(
                                        url = cover,
                                        modifier = Modifier.fillMaxSize(),
                                        headers = emptyMap(),
                                    )
                                } else {
                                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                        Icon(
                                            Icons.Default.MenuBook,
                                            contentDescription = null,
                                            tint = Calm.colors.text3,
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                CalmBadge("继续阅读", tone = CalmTone.Accent)
                                Text(
                                    text = lastRead.item.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = Calm.colors.text,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = lastRead.chapterTitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Calm.colors.text2,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (lastRead.total > 0) {
                                    Text(
                                        "第 ${lastRead.page + 1}/${lastRead.total} 页",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Calm.colors.accent,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item {
                CalmCard {
                    Text(
                        "跨源聚合搜索",
                        style = MaterialTheme.typography.titleSmall,
                        color = Calm.colors.text,
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CalmTextField(
                            value = query,
                            onValueChange = { query = it },
                            modifier = Modifier.weight(1f),
                            placeholder = "输入关键词，并发查询所有源",
                            singleLine = true,
                        )
                        Spacer(Modifier.width(8.dp))
                        CalmButton(
                            text = if (searching) "搜索中" else "搜索",
                            onClick = { runAggregateSearch() },
                            enabled = query.isNotBlank() && !searching,
                            loading = searching,
                            variant = CalmButtonVariant.Primary,
                        )
                    }
                    if (searching) {
                        Spacer(Modifier.height(10.dp))
                        CalmSkeletonGrid(count = 3)
                    }
                    sourceErrors.forEach { (sourceName, message) ->
                        Spacer(Modifier.height(8.dp))
                        CalmBanner(text = "$sourceName：$message", tone = CalmTone.Warning)
                    }
                    if (searched && !searching && rows.isEmpty() && sourceErrors.isEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        CalmEmptyState(
                            icon = Icons.Default.MenuBook,
                            title = "没有搜索到结果",
                            description = "换个关键词试试，或确认已安装并启用内容源",
                        )
                    }
                }
            }

            rows.forEach { row ->
                item(key = "search_header_${row.source.id}") {
                    CalmSectionHeader(
                        title = row.source.name,
                        countText = "${row.items.size}",
                    )
                }
                items(
                    items = row.items,
                    key = { item -> "search_${row.source.id}_${item.id}" },
                ) { item ->
                    AggregateItemRow(
                        title = item.title,
                        subtitle = item.subtitle ?: row.source.name,
                        cover = item.cover,
                        coverHeaders = item.coverHeaders,
                        sourceName = row.source.name,
                        onClick = { detailTarget = Triple(row.source, item, null) },
                    )
                }
            }

            item {
                CalmSectionHeader(title = "最近阅读", countText = "${history.size}")
            }
            if (history.isEmpty()) {
                item {
                    CalmEmptyState(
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
                CalmSectionHeader(
                    title = "书架",
                    countText = "${shelf.size}",
                )
            }
            item {
                CalmSegmented(
                    options = listOf(
                        "compact" to "紧凑",
                        "comfortable" to "舒适",
                        "list" to "列表",
                    ),
                    selectedKey = libraryLayout,
                    onSelect = UiSettings::updateLibraryLayout,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (shelf.isEmpty()) {
                item {
                    CalmEmptyState(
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
                    ShelfListRow(
                        record = record,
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
                val columns = if (libraryLayout == "compact") 4 else 3
                items(
                    items = shelf.chunked(columns),
                    key = { row -> "shelf_row_${row.joinToString("|") { it.item.itemId }}" },
                ) { rowRecords ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        rowRecords.forEach { record ->
                            ShelfCoverCard(
                                record = record,
                                showTitle = libraryLayout != "compact",
                                modifier = Modifier.weight(1f),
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
                    CalmSectionHeader(title = "阅读历史", countText = "${history.size}")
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

@Composable
private fun AggregateItemRow(
    title: String,
    subtitle: String?,
    cover: String?,
    coverHeaders: Map<String, String>,
    sourceName: String?,
    onClick: () -> Unit,
    trailing: (@Composable () -> Unit)? = null,
) {
    CalmSurface(
        modifier = Modifier.fillMaxWidth(),
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CalmCover(modifier = Modifier.width(48.dp).height(66.dp)) {
                if (!cover.isNullOrBlank()) {
                    CoverImage(
                        url = cover,
                        modifier = Modifier.fillMaxSize(),
                        headers = coverHeaders,
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Calm.colors.text,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = Calm.colors.text2,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (!sourceName.isNullOrBlank()) {
                    CalmBadge(text = sourceName, tone = CalmTone.Neutral)
                }
            }
            trailing?.invoke()
        }
    }
}

@Composable
private fun ShelfCoverCard(
    record: ShelfRecord,
    showTitle: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    CalmSurface(
        modifier = modifier,
        shadow = true,
        onClick = onClick,
    ) {
        Column {
            CalmCover(
                modifier = Modifier.fillMaxWidth().aspectRatio(3f / 4f),
                badgeEnd = {
                    CalmBadge(
                        text = when (record.item.contentType) {
                            ContentType.COMIC -> "漫"
                            ContentType.NOVEL -> "文"
                            ContentType.VIDEO -> "影"
                            ContentType.MUSIC -> "音"
                            else -> "内"
                        },
                        tone = CalmTone.Neutral,
                    )
                },
            ) {
                if (!record.item.cover.isNullOrBlank()) {
                    CoverImage(
                        url = record.item.cover,
                        modifier = Modifier.fillMaxSize(),
                        headers = emptyMap(),
                    )
                }
            }
            if (showTitle) {
                Text(
                    text = record.item.title,
                    style = MaterialTheme.typography.bodySmall,
                    color = Calm.colors.text,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun ShelfListRow(
    record: ShelfRecord,
    onClick: () -> Unit,
    onRemove: () -> Unit,
) {
    CalmSurface(modifier = Modifier.fillMaxWidth(), onClick = onClick) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CalmCover(modifier = Modifier.width(48.dp).height(64.dp)) {
                if (!record.item.cover.isNullOrBlank()) {
                    CoverImage(
                        url = record.item.cover,
                        modifier = Modifier.fillMaxSize(),
                        headers = emptyMap(),
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    record.item.title,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Calm.colors.text,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    listOfNotNull(record.item.subtitle, record.item.sourceName)
                        .joinToString(" · ")
                        .ifBlank { record.item.sourceId },
                    style = MaterialTheme.typography.labelSmall,
                    color = Calm.colors.text2,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            CalmIconButton(
                icon = Icons.Default.Delete,
                contentDescription = "移出书架",
                onClick = onRemove,
                tint = Calm.colors.danger,
            )
        }
    }
}

@Composable
private fun ContinueRow(record: HistoryRecord, onClick: () -> Unit) {
    val progressText = if (record.total > 0) {
        "第 ${record.page + 1}/${record.total} 页"
    } else {
        "从开头继续"
    }
    CalmSurface(modifier = Modifier.fillMaxWidth(), onClick = onClick) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = record.item.title,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Calm.colors.text,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${record.chapterTitle} · $progressText",
                    style = MaterialTheme.typography.labelSmall,
                    color = Calm.colors.accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            record.item.sourceName?.let {
                CalmBadge(text = it, tone = CalmTone.Neutral)
            }
        }
    }
}

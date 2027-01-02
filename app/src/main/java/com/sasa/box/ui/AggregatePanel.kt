package com.sasa.box.ui

import com.sasa.box.diagnostics.Diagnostics
import com.sasa.box.diagnostics.ExceptionFormatter
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sasa.box.R
import com.sasa.box.kernel.SasaKernel
import com.sasa.box.kernel.model.Capability
import com.sasa.box.kernel.model.MediaItem
import com.sasa.box.download.OfflineDownloadStore
import com.sasa.box.kernel.source.ContentSource
import com.sasa.box.library.HistoryRecord
import com.sasa.box.library.LibraryItem
import com.sasa.box.library.LibraryStore
import com.sasa.box.library.ShelfRecord
import com.sasa.box.ui.content.ContentDetailDialog
import com.sasa.box.ui.content.CoverImage
import com.sasa.box.ui.content.SourceErrors
import com.sasa.box.ui.content.SourceRepository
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
    var rows by remember { mutableStateOf<List<AggregateRow>>(emptyList()) }
    var sourceErrors by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }

    var shelf by remember { mutableStateOf<List<ShelfRecord>>(emptyList()) }
    var history by remember { mutableStateOf<List<HistoryRecord>>(emptyList()) }
    var detailTarget by remember { mutableStateOf<Triple<ContentSource, MediaItem, String?>?>(null) }

    LaunchedEffect(libraryRevision, kernel) {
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

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            HeroCard(
                title = "聚合",
                body = "书架、阅读历史、继续阅读与跨内容源的聚合搜索。",
                count = sources.size,
                countLabel = "个内容源",
            )
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(
                        R.string.offline_total,
                        OfflineDownloadStore.formatBytes(offlineTotal),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                if (offlineTotal > 0L) {
                    TextButton(onClick = { OfflineDownloadStore.clearAll(context) }) {
                        Text(stringResource(R.string.offline_clear_all))
                    }
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                ),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it },
                            modifier = Modifier.weight(1f),
                            label = { Text("跨源聚合搜索") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(onSearch = { runAggregateSearch() }),
                        )
                        Spacer(Modifier.width(8.dp))
                        Button(
                            onClick = { runAggregateSearch() },
                            enabled = query.isNotBlank() && !searching,
                        ) { Text(if (searching) "搜索中…" else "搜索") }
                    }
                    if (searching) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                            Text(
                                "并发查询 ${searchable.size} 个支持搜索的源…",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    sourceErrors.forEach { (sourceName, message) ->
                        Text(
                            text = "$sourceName：$message",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    if (searched && !searching && rows.isEmpty() && sourceErrors.isEmpty()) {
                        Text(
                            text = "没有搜索到结果",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        rows.forEach { row ->
            item(key = "search_header_${row.source.id}") {
                Text(
                    text = "${row.source.name}（${row.items.size}）",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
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
                    onClick = { detailTarget = Triple(row.source, item, null) },
                )
            }
        }

        item { SectionTitle("继续阅读") }
        if (history.isEmpty()) {
            item { HintCard("还没有阅读记录。打开任意章节阅读后会自动记录进度。") }
        } else {
            items(
                items = history.take(6),
                key = { record -> "continue_${record.item.sourceId}_${record.item.itemId}" },
            ) { record ->
                ContinueRow(record = record, onClick = { openRecord(record.item, record.chapterId) })
            }
        }

        item { SectionTitle("书架（${shelf.size}）") }
        if (shelf.isEmpty()) {
            item { HintCard("书架为空。在内容详情页点击「加入书架」即可收藏。") }
        } else {
            items(
                items = shelf,
                key = { record -> "shelf_${record.item.sourceId}_${record.item.itemId}" },
            ) { record ->
                AggregateItemRow(
                    title = record.item.title,
                    subtitle = listOfNotNull(record.item.subtitle, record.item.sourceName)
                        .joinToString(" · ")
                        .ifBlank { record.item.sourceId },
                    cover = record.item.cover,
                    coverHeaders = emptyMap(),
                    onClick = { openRecord(record.item, null) },
                    trailing = {
                        IconButton(
                            onClick = {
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
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = "移出书架")
                        }
                    },
                )
            }
        }

        item { SectionTitle("阅读历史（${history.size}）") }
        if (history.isEmpty()) {
            item { HintCard("暂无阅读历史") }
        } else {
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
                    onClick = { openRecord(record.item, record.chapterId) },
                )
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
    onClick: () -> Unit,
    trailing: (@Composable () -> Unit)? = null,
) {
    Surface(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .width(48.dp)
                    .height(66.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            ) {
                if (!cover.isNullOrBlank()) {
                    CoverImage(
                        url = cover,
                        modifier = Modifier.fillMaxSize(),
                        headers = coverHeaders,
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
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
            trailing?.invoke()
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
    Surface(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = record.item.title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${record.chapterTitle} · $progressText",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = record.item.sourceName ?: record.item.sourceId,
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

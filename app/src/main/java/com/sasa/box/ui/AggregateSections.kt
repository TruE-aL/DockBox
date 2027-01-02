package com.sasa.box.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sasa.box.R
import com.sasa.box.library.HistoryRecord
import com.sasa.box.library.ShelfRecord
import com.sasa.box.ui.common.DockBoxCover
import com.sasa.box.ui.common.EmptyState

@Composable
internal fun AggregateOverviewRow(
    sourceCount: Int,
    shelfCount: Int,
    offlineTotal: Long,
    onClearOffline: () -> Unit,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "内容聚合",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "$sourceCount 个内容源 · 书架 $shelfCount 本",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = "$sourceCount",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
            )
        }
        if (offlineTotal > 0L) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AggregateBadge(
                    text = stringResource(
                        R.string.offline_total,
                        com.sasa.box.download.OfflineDownloadStore.formatBytes(offlineTotal),
                    ),
                    modifier = Modifier.weight(1f),
                    containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                )
                TextButton(onClick = onClearOffline) {
                    Text(stringResource(R.string.offline_clear_all))
                }
            }
        }
    }
}

@Composable
internal fun ContinueReadingCard(record: HistoryRecord, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().testTag("continue_big_card"),
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DockBoxCover(
                modifier = Modifier.width(72.dp).aspectRatio(3f / 4f),
                url = record.item.cover,
                contentDescription = record.item.title,
            )
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                AggregateBadge(
                    text = "继续阅读",
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                Text(
                    text = record.item.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = record.chapterTitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (record.total > 0) {
                    Text(
                        "第 ${record.page + 1}/${record.total} 页",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    LinearProgressIndicator(
                        progress = {
                            ((record.page + 1).toFloat() / record.total.toFloat())
                                .coerceIn(0f, 1f)
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

internal fun LazyGridScope.aggregateContinueItems(
    history: List<HistoryRecord>,
    onOpen: (HistoryRecord) -> Unit,
) {
    item(span = { GridItemSpan(maxLineSpan) }, key = "recent_header") {
        AggregateSectionHeader(title = "最近阅读", countText = "${history.size}")
    }
    if (history.isEmpty()) {
        item(span = { GridItemSpan(maxLineSpan) }, key = "recent_empty") {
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
            span = { GridItemSpan(maxLineSpan) },
        ) { record ->
            ContinueRow(record = record, onClick = { onOpen(record) })
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
internal fun LazyGridScope.aggregateShelfItems(
    shelf: List<ShelfRecord>,
    layout: String,
    downloadedCounts: Map<String, Int>,
    sourceLangs: Map<String, String?>,
    onOpen: (ShelfRecord) -> Unit,
    onRemove: (ShelfRecord) -> Unit,
    onLayoutChange: (String) -> Unit,
) {
    item(span = { GridItemSpan(maxLineSpan) }, key = "shelf_header") {
        AggregateSectionHeader(title = "书架", countText = "${shelf.size}")
    }
    item(span = { GridItemSpan(maxLineSpan) }, key = "shelf_layout") {
        val options = listOf(
            "comfortable" to stringResource(R.string.library_layout_comfortable),
            "gallery" to stringResource(R.string.library_layout_gallery),
            "list" to stringResource(R.string.library_layout_list),
        )
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            options.forEachIndexed { index, (key, label) ->
                SegmentedButton(
                    selected = key == layout || (key == "gallery" && layout == "compact"),
                    onClick = { onLayoutChange(key) },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                ) {
                    Text(label)
                }
            }
        }
    }
    if (shelf.isEmpty()) {
        item(span = { GridItemSpan(maxLineSpan) }, key = "shelf_empty") {
            EmptyState(
                icon = Icons.Default.MenuBook,
                title = "书架为空",
                description = "在内容详情页点击「加入书架」即可收藏。",
            )
        }
    } else if (layout == "list") {
        items(
            items = shelf,
            key = { record -> "shelf_row_${record.item.sourceId}_${record.item.itemId}" },
            span = { GridItemSpan(maxLineSpan) },
        ) { record ->
            val key = "${record.item.sourceId}|${record.item.itemId}"
            ShelfListRow(
                record = record,
                downloadedCount = downloadedCounts[key] ?: 0,
                sourceLang = sourceLangs[key],
                onClick = { onOpen(record) },
                onRemove = { onRemove(record) },
            )
        }
    } else {
        val detailed = layout == "comfortable"
        items(
            items = shelf,
            key = { record -> "shelf_${record.item.sourceId}_${record.item.itemId}" },
        ) { record ->
            val key = "${record.item.sourceId}|${record.item.itemId}"
            ShelfCoverCard(
                record = record,
                detailed = detailed,
                downloadedCount = downloadedCounts[key] ?: 0,
                sourceLang = sourceLangs[key],
                onClick = { onOpen(record) },
            )
        }
    }
}

internal fun LazyGridScope.aggregateHistoryItems(
    history: List<HistoryRecord>,
    onOpen: (HistoryRecord) -> Unit,
) {
    if (history.isEmpty()) return
    item(span = { GridItemSpan(maxLineSpan) }, key = "history_header") {
        AggregateSectionHeader(title = "阅读历史", countText = "${history.size}")
    }
    items(
        items = history,
        key = { record -> "history_${record.item.sourceId}_${record.item.itemId}" },
        span = { GridItemSpan(maxLineSpan) },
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
            onClick = { onOpen(record) },
        )
    }
}

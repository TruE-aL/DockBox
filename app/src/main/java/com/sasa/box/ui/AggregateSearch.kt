package com.sasa.box.ui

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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sasa.box.diagnostics.Diagnostics
import com.sasa.box.diagnostics.ExceptionFormatter
import com.sasa.box.kernel.model.MediaItem
import com.sasa.box.kernel.source.ContentSource
import com.sasa.box.ui.common.EmptyState
import com.sasa.box.ui.content.SourceErrors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

internal data class AggregateRow(
    val source: ContentSource,
    val items: List<MediaItem>,
)

internal data class AggregateSearchResult(
    val rows: List<AggregateRow>,
    val errors: List<Pair<String, String>>,
)

/** 并发查询所有支持搜索的源；单源失败只记录局部错误，不中断其他源。 */
internal suspend fun runAggregateSearch(
    searchable: List<ContentSource>,
    keyword: String,
): AggregateSearchResult {
    val outcomes = coroutineScope {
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
    val rows = outcomes
        .filter { it.second.isNotEmpty() }
        .map { AggregateRow(it.first, it.second) }
    val errors = outcomes.mapNotNull { outcome ->
        outcome.third?.let { outcome.first.name to it }
    }
    return AggregateSearchResult(rows, errors)
}

/** 聚合搜索结果网格：每源标题占整行，结果按 DockBoxCover 两种模式展示。 */
internal fun LazyGridScope.aggregateSearchItems(
    searching: Boolean,
    searched: Boolean,
    rows: List<AggregateRow>,
    sourceErrors: List<Pair<String, String>>,
    detailed: Boolean,
    onItemClick: (ContentSource, MediaItem) -> Unit,
) {
    val showStatus = searching || sourceErrors.isNotEmpty() ||
        (searched && rows.isEmpty())
    if (showStatus) {
        item(
            span = { GridItemSpan(maxLineSpan) },
            key = "aggregate_search_status",
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (searching) {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                sourceErrors.forEach { (sourceName, message) ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Default.Warning, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "$sourceName：$message",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
                if (searched && !searching && rows.isEmpty() && sourceErrors.isEmpty()) {
                    EmptyState(
                        icon = Icons.Default.MenuBook,
                        title = "没有搜索到结果",
                        description = "换个关键词试试，或确认已安装并启用内容源",
                    )
                }
            }
        }
    }
    rows.forEach { row ->
        item(
            span = { GridItemSpan(maxLineSpan) },
            key = "search_header_${row.source.id}",
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = row.source.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${row.items.size}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        items(
            items = row.items,
            key = { item -> "search_${row.source.id}_${item.id}" },
        ) { item ->
            MediaCoverCard(
                title = item.title,
                cover = item.cover,
                coverHeaders = item.coverHeaders,
                subtitle = item.subtitle ?: row.source.name,
                badge = row.source.name,
                detailed = detailed,
                onClick = { onItemClick(row.source, item) },
            )
        }
    }
}

@Composable
internal fun AggregateSearchOverlay(
    query: String,
    onQueryChange: (String) -> Unit,
    searching: Boolean,
    searched: Boolean,
    rows: List<AggregateRow>,
    sourceErrors: List<Pair<String, String>>,
    detailed: Boolean,
    onSearch: () -> Unit,
    onDismiss: () -> Unit,
    onItemClick: (ContentSource, MediaItem) -> Unit,
) {
    DockSearchOverlay(
        query = query,
        onQueryChange = onQueryChange,
        placeholder = "输入关键词，并发查询所有源",
        searching = searching,
        inputEnabled = true,
        onSearch = onSearch,
        onDismiss = onDismiss,
    ) {
        if (!searched && !searching) {
            EmptyState(
                icon = Icons.Default.Search,
                title = "跨源聚合搜索",
                description = "输入关键词，同时查询所有支持搜索的内容源",
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 128.dp),
                modifier = Modifier.fillMaxSize().testTag("aggregate_search_results"),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                aggregateSearchItems(
                    searching = searching,
                    searched = searched,
                    rows = rows,
                    sourceErrors = sourceErrors,
                    detailed = detailed,
                    onItemClick = onItemClick,
                )
            }
        }
    }
}

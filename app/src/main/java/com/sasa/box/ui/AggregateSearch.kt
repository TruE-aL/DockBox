package com.sasa.box.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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

/** 聚合页的跨源搜索卡片与搜索结果区块。 */
internal fun LazyListScope.aggregateSearchItems(
    query: String,
    onQueryChange: (String) -> Unit,
    searching: Boolean,
    searched: Boolean,
    rows: List<AggregateRow>,
    sourceErrors: List<Pair<String, String>>,
    onSearch: () -> Unit,
    onItemClick: (ContentSource, MediaItem) -> Unit,
) {
    item {
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surface,
            ),
        ) {
            Column(Modifier.padding(16.dp)) {
                Text(
                    "跨源聚合搜索",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        modifier = Modifier.weight(1f),
                        placeholder = { Text("输入关键词，并发查询所有源") },
                        singleLine = true,
                    )
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = onSearch,
                        enabled = query.isNotBlank() && !searching,
                    ) {
                        if (searching) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = LocalContentColor.current,
                            )
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(if (searching) "搜索中" else "搜索")
                    }
                }
                if (searching) {
                    Spacer(Modifier.height(10.dp))
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                sourceErrors.forEach { (sourceName, message) ->
                    Spacer(Modifier.height(8.dp))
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
                    Spacer(Modifier.height(8.dp))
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
        item(key = "search_header_${row.source.id}") {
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
            AggregateItemRow(
                title = item.title,
                subtitle = item.subtitle ?: row.source.name,
                cover = item.cover,
                coverHeaders = item.coverHeaders,
                sourceName = row.source.name,
                onClick = { onItemClick(row.source, item) },
            )
        }
    }
}

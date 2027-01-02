package com.sasa.box.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sasa.box.diagnostics.Diagnostics
import com.sasa.box.diagnostics.ExceptionFormatter
import com.sasa.box.kernel.model.MediaItem
import com.sasa.box.kernel.source.ContentSource
import com.sasa.box.ui.calm.Calm
import com.sasa.box.ui.calm.CalmBanner
import com.sasa.box.ui.calm.CalmButton
import com.sasa.box.ui.calm.CalmButtonVariant
import com.sasa.box.ui.calm.CalmCard
import com.sasa.box.ui.calm.CalmEmptyState
import com.sasa.box.ui.calm.CalmSectionHeader
import com.sasa.box.ui.calm.CalmSkeletonGrid
import com.sasa.box.ui.calm.CalmTextField
import com.sasa.box.ui.calm.CalmTone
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
                    onValueChange = onQueryChange,
                    modifier = Modifier.weight(1f),
                    placeholder = "输入关键词，并发查询所有源",
                    singleLine = true,
                )
                Spacer(Modifier.width(8.dp))
                CalmButton(
                    text = if (searching) "搜索中" else "搜索",
                    onClick = onSearch,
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
                onClick = { onItemClick(row.source, item) },
            )
        }
    }
}

package com.sasa.box.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sasa.box.R
import com.sasa.box.library.HistoryRecord
import com.sasa.box.library.ShelfRecord
import com.sasa.box.ui.common.DockBoxCover

/**
 * 响应式书架列数：compact 最小单元 96dp，comfortable 最小单元 128dp，
 * 可用宽度扣除页面左右 padding（32dp），至少 2 列；list 模式不使用本函数。
 */
internal fun shelfColumnCount(layout: String, screenWidthDp: Int): Int {
    val minCellDp = if (layout == "compact") 96 else 128
    val availableDp = (screenWidthDp - 32).coerceAtLeast(0)
    val spacingDp = 10
    return ((availableDp + spacingDp) / (minCellDp + spacingDp)).coerceAtLeast(2)
}

@Composable
internal fun AggregateBadge(
    text: String,
    modifier: Modifier = Modifier,
    containerColor: Color,
    contentColor: Color,
) {
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = containerColor,
        contentColor = contentColor,
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
        )
    }
}

@Composable
internal fun AggregateSectionHeader(
    title: String,
    countText: String? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (!countText.isNullOrBlank()) {
            Text(
                text = countText,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun AggregateItemRow(
    title: String,
    subtitle: String?,
    cover: String?,
    coverHeaders: Map<String, String>,
    sourceName: String?,
    onClick: () -> Unit,
    trailing: (@Composable () -> Unit)? = null,
) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DockBoxCover(
                modifier = Modifier.width(48.dp).height(66.dp),
                url = cover,
                headers = coverHeaders,
                contentDescription = title,
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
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
                if (!sourceName.isNullOrBlank()) {
                    AggregateBadge(
                        text = sourceName,
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            trailing?.invoke()
        }
    }
}

/** 封面网格单元：detailed（封面+标题+作者+角标）与 gallery（仅封面+角标）。 */
@Composable
internal fun ShelfCoverCard(
    record: ShelfRecord,
    detailed: Boolean = true,
    modifier: Modifier = Modifier,
    downloadedCount: Int = 0,
    sourceLang: String? = null,
    onClick: () -> Unit,
) {
    val downloadedLabel = stringResource(R.string.badge_downloaded, downloadedCount)
    val sourceLangLabel = sourceLang?.takeIf { it.isNotBlank() }?.let {
        stringResource(R.string.badge_source_lang, it)
    }
    val colors = MaterialTheme.colorScheme
    Card(
        onClick = onClick,
        modifier = modifier.testTag("shelf_grid_${record.item.sourceId}_${record.item.itemId}"),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Column {
            DockBoxCover(
                modifier = Modifier.fillMaxWidth().aspectRatio(3f / 4f),
                url = record.item.cover,
                headers = emptyMap(),
                contentDescription = record.item.title,
                badgeStart = if (downloadedCount > 0) {
                    {
                        AggregateBadge(
                            text = downloadedLabel,
                            containerColor = colors.tertiaryContainer,
                            contentColor = colors.onTertiaryContainer,
                        )
                    }
                } else {
                    null
                },
                badgeEnd = sourceLangLabel?.let { label ->
                    {
                        AggregateBadge(
                            text = label,
                            containerColor = colors.surfaceVariant,
                            contentColor = colors.onSurfaceVariant,
                        )
                    }
                },
            )
            if (detailed) {
                Column(Modifier.padding(horizontal = 8.dp, vertical = 8.dp)) {
                    Text(
                        text = record.item.title,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val authorOrSource = record.item.subtitle?.takeIf { it.isNotBlank() }
                        ?: record.item.sourceName?.takeIf { it.isNotBlank() }
                    if (authorOrSource != null) {
                        Text(
                            text = authorOrSource,
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun MediaCoverCard(
    title: String,
    cover: String?,
    coverHeaders: Map<String, String>,
    subtitle: String?,
    badge: String?,
    detailed: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Card(
        onClick = onClick,
        modifier = modifier,
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Column {
            DockBoxCover(
                modifier = Modifier.fillMaxWidth().aspectRatio(3f / 4f),
                url = cover,
                headers = coverHeaders,
                contentDescription = title,
                badgeEnd = badge?.takeIf { it.isNotBlank() }?.let { label ->
                    {
                        AggregateBadge(
                            text = label,
                            containerColor = colors.surfaceVariant,
                            contentColor = colors.onSurfaceVariant,
                        )
                    }
                },
            )
            if (detailed) {
                Column(Modifier.padding(horizontal = 8.dp, vertical = 8.dp)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun ShelfListRow(
    record: ShelfRecord,
    downloadedCount: Int = 0,
    sourceLang: String? = null,
    onClick: () -> Unit,
    onRemove: () -> Unit,
) {
    val downloadedLabel = stringResource(R.string.badge_downloaded, downloadedCount)
    val sourceLangLabel = sourceLang?.takeIf { it.isNotBlank() }?.let {
        stringResource(R.string.badge_source_lang, it)
    }
    val colors = MaterialTheme.colorScheme
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().testTag("shelf_list_${record.item.sourceId}_${record.item.itemId}"),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DockBoxCover(
                modifier = Modifier.width(48.dp).height(64.dp),
                url = record.item.cover,
                headers = emptyMap(),
                contentDescription = record.item.title,
                badgeStart = if (downloadedCount > 0) {
                    {
                        AggregateBadge(
                            text = downloadedLabel,
                            containerColor = colors.tertiaryContainer,
                            contentColor = colors.onTertiaryContainer,
                        )
                    }
                } else {
                    null
                },
                badgeEnd = sourceLangLabel?.let { label ->
                    {
                        AggregateBadge(
                            text = label,
                            containerColor = colors.surfaceVariant,
                            contentColor = colors.onSurfaceVariant,
                        )
                    }
                },
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    record.item.title,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    listOfNotNull(record.item.subtitle, record.item.sourceName)
                        .joinToString(" · ")
                        .ifBlank { record.item.sourceId },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = onRemove) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = "移出书架",
                    tint = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@Composable
internal fun ContinueRow(record: HistoryRecord, onClick: () -> Unit) {
    val progressText = if (record.total > 0) {
        "第 ${record.page + 1}/${record.total} 页"
    } else {
        "从开头继续"
    }
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column {
            Row(
                modifier = Modifier.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = record.item.title,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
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
                record.item.sourceName?.let {
                    AggregateBadge(
                        text = it,
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (record.total > 0) {
                val ratio = ((record.page + 1).toFloat() / record.total.toFloat()).coerceIn(0f, 1f)
                LinearProgressIndicator(
                    progress = { ratio },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 12.dp, bottom = 10.dp),
                )
            }
        }
    }
}

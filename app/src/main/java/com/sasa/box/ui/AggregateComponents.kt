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
import androidx.compose.ui.platform.testTag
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
import com.sasa.box.ui.calm.CalmProgress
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
internal fun AggregateItemRow(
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
            CalmCover(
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
internal fun ShelfCoverCard(
    record: ShelfRecord,
    showTitle: Boolean,
    modifier: Modifier = Modifier,
    downloadedCount: Int = 0,
    sourceLang: String? = null,
    onClick: () -> Unit,
) {
    val downloadedLabel = stringResource(R.string.badge_downloaded, downloadedCount)
    val sourceLangLabel = sourceLang?.takeIf { it.isNotBlank() }?.let {
        stringResource(R.string.badge_source_lang, it)
    }
    CalmSurface(
        modifier = modifier.testTag("shelf_grid_${record.item.sourceId}_${record.item.itemId}"),
        shadow = true,
        onClick = onClick,
    ) {
        Column {
            CalmCover(
                modifier = Modifier.fillMaxWidth().aspectRatio(3f / 4f),
                url = record.item.cover,
                headers = emptyMap(),
                contentDescription = record.item.title,
                badgeStart = if (downloadedCount > 0) {
                    { CalmBadge(text = downloadedLabel, tone = CalmTone.Success) }
                } else {
                    null
                },
                badgeEnd = sourceLangLabel?.let { label ->
                    { CalmBadge(text = label, tone = CalmTone.Neutral) }
                },
            )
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
    CalmSurface(
        modifier = Modifier.fillMaxWidth().testTag("shelf_list_${record.item.sourceId}_${record.item.itemId}"),
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CalmCover(
                modifier = Modifier.width(48.dp).height(64.dp),
                url = record.item.cover,
                headers = emptyMap(),
                contentDescription = record.item.title,
                badgeStart = if (downloadedCount > 0) {
                    { CalmBadge(text = downloadedLabel, tone = CalmTone.Success) }
                } else {
                    null
                },
                badgeEnd = sourceLangLabel?.let { label ->
                    { CalmBadge(text = label, tone = CalmTone.Neutral) }
                },
            )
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
internal fun ContinueRow(record: HistoryRecord, onClick: () -> Unit) {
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
        if (record.total > 0) {
            val ratio = ((record.page + 1).toFloat() / record.total.toFloat()).coerceIn(0f, 1f)
            CalmProgress(
                progress = ratio,
                modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 10.dp),
            )
        }
    }
}

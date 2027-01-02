package com.sasa.box.ui.content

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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.items as listItems
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sasa.box.diagnostics.ExceptionFormatter
import com.sasa.box.kernel.SasaKernel
import com.sasa.box.kernel.model.ContentType
import com.sasa.box.kernel.model.MediaItem
import com.sasa.box.kernel.source.ContentSource
import com.sasa.box.ui.calm.Calm
import com.sasa.box.ui.calm.CalmBadge
import com.sasa.box.ui.calm.CalmBanner
import com.sasa.box.ui.calm.CalmChip
import com.sasa.box.ui.calm.CalmCover
import com.sasa.box.ui.calm.CalmEmptyState
import com.sasa.box.ui.calm.CalmErrorState
import com.sasa.box.ui.calm.CalmIconButton
import com.sasa.box.ui.calm.CalmPullRefresh
import com.sasa.box.ui.calm.CalmSkeletonGrid
import com.sasa.box.ui.calm.CalmTone
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun HostDiscoverTab(
    kernel: SasaKernel,
    hostId: String,
    hostName: String,
    hostDescription: String?,
    contentType: ContentType,
    revision: Long,
    onOpenSources: () -> Unit,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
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
    var refreshing by remember(selectedSource?.id) { mutableStateOf(false) }
    var items by remember(selectedSource?.id) { mutableStateOf<List<MediaItem>>(emptyList()) }
    var loading by remember(selectedSource?.id) { mutableStateOf(false) }
    var error by remember(selectedSource?.id) { mutableStateOf<String?>(null) }
    var detailTarget by remember { mutableStateOf<Pair<ContentSource, MediaItem>?>(null) }

    LaunchedEffect(selectedSource?.id, reload) {
        val source = selectedSource ?: return@LaunchedEffect
        loading = true
        error = null
        try {
            items = withContext(ioDispatcher) { source.home() }
            loading = false
            refreshing = false
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            SourceErrors.logFailure(
                operation = "home",
                message = "加载首页失败 source=${source.id}：${ExceptionFormatter.summary(t)}",
                throwable = t,
                pluginId = source.id,
            )
            error = SourceErrors.userMessage(t)
            items = emptyList()
            loading = false
            refreshing = false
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
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listItems(sources, key = { it.id }) { source ->
                    CalmChip(
                        text = source.name,
                        selected = source.id == selectedSource?.id,
                        onClick = { selectedSourceId = source.id },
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
                    color = Calm.colors.text2,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                CalmIconButton(
                    icon = Icons.Default.Refresh,
                    contentDescription = "刷新",
                    onClick = {
                        refreshing = true
                        reload += 1
                    },
                )
            }

            CalmPullRefresh(
                refreshing = refreshing,
                onRefresh = {
                    refreshing = true
                    reload += 1
                },
                modifier = Modifier.fillMaxSize(),
            ) {
                when {
                    loading && items.isEmpty() -> Column(
                        Modifier.fillMaxSize().padding(16.dp),
                    ) {
                        CalmSkeletonGrid()
                    }
                    error != null && items.isEmpty() -> CalmErrorState(
                        message = error.orEmpty(),
                        title = androidx.compose.ui.res.stringResource(com.sasa.box.R.string.ui_load_failed),
                        retryLabel = androidx.compose.ui.res.stringResource(com.sasa.box.R.string.ui_retry),
                        onRetry = { reload += 1 },
                        modifier = Modifier.fillMaxSize(),
                    )
                    items.isEmpty() -> CalmEmptyState(
                        icon = Icons.Default.MenuBook,
                        title = "这个源暂时没有返回内容",
                        description = "下拉刷新或切换其他源试试",
                        modifier = Modifier.fillMaxSize(),
                    )
                    else -> Column(Modifier.fillMaxSize()) {
                        if (error != null) {
                            CalmBanner(
                                text = "刷新失败，已保留上次内容：${error.orEmpty()}",
                                tone = CalmTone.Warning,
                                actionLabel = "重试",
                                onAction = { reload += 1 },
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                            )
                        }
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(minSize = 112.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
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
internal fun MediaCard(
    item: MediaItem,
    sourceName: String?,
    onClick: () -> Unit,
) {
    val colors = Calm.colors
    Column(Modifier.clickable(onClick = onClick)) {
        CalmCover(
            modifier = Modifier.fillMaxWidth().aspectRatio(3f / 4f),
            url = item.cover,
            headers = item.coverHeaders,
            contentDescription = item.title,
        )
        Spacer(Modifier.height(7.dp))
        Text(
            text = item.title,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.text,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        val subtitle = item.subtitle ?: sourceName
        if (!subtitle.isNullOrBlank()) {
            Spacer(Modifier.height(3.dp))
            CalmBadge(text = subtitle, tone = CalmTone.Neutral)
        }
    }
}

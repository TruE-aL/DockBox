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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.items as listItems
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sasa.box.ui.theme.UiSettings
import com.sasa.box.diagnostics.ExceptionFormatter
import com.sasa.box.kernel.SasaKernel
import com.sasa.box.kernel.model.ContentType
import com.sasa.box.kernel.model.MediaItem
import com.sasa.box.kernel.source.ContentSource
import com.sasa.box.ui.common.DockBoxCover
import com.sasa.box.ui.common.EmptyState
import com.sasa.box.ui.common.ErrorState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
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
                    FilterChip(
                        selected = source.id == selectedSource?.id,
                        onClick = { selectedSourceId = source.id },
                        label = { Text(source.name) },
                    )
                }
            }

            val layout = UiSettings.libraryLayout
            val detailed = layout != "gallery" && layout != "compact"
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = hostDescription ?: "来自 ${selectedSource?.name ?: hostName} 的发现",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                IconButton(
                    onClick = {
                        UiSettings.updateLibraryLayout(if (detailed) "gallery" else "comfortable")
                    },
                ) {
                    Icon(
                        imageVector = Icons.Default.GridView,
                        contentDescription = stringResource(com.sasa.box.R.string.cover_layout_toggle),
                        tint = LocalContentColor.current,
                    )
                }
                IconButton(
                    onClick = {
                        refreshing = true
                        reload += 1
                    },
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "刷新",
                        tint = LocalContentColor.current,
                    )
                }
            }

            PullToRefreshBox(
                isRefreshing = refreshing,
                onRefresh = {
                    refreshing = true
                    reload += 1
                },
                modifier = Modifier.fillMaxSize(),
            ) {
                when {
                    loading && items.isEmpty() -> Box(
                        Modifier.fillMaxSize().padding(16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                    error != null && items.isEmpty() -> ErrorState(
                        message = error.orEmpty(),
                        modifier = Modifier.fillMaxSize(),
                        title = androidx.compose.ui.res.stringResource(com.sasa.box.R.string.ui_load_failed),
                        onRetry = { reload += 1 },
                        retryLabel = androidx.compose.ui.res.stringResource(com.sasa.box.R.string.ui_retry),
                    )
                    items.isEmpty() -> EmptyState(
                        title = "这个源暂时没有返回内容",
                        modifier = Modifier.fillMaxSize(),
                        description = "下拉刷新或切换其他源试试",
                        icon = Icons.Default.MenuBook,
                    )
                    else -> Column(Modifier.fillMaxSize()) {
                        if (error != null) {
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 6.dp),
                                shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.tertiaryContainer,
                                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Warning,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = "刷新失败，已保留上次内容：${error.orEmpty()}",
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.weight(1f),
                                    )
                                    TextButton(onClick = { reload += 1 }) {
                                        Text("重试", style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                            }
                        }
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(minSize = 128.dp),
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
                                    detailed = detailed,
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
    detailed: Boolean = true,
    onClick: () -> Unit,
) {
    val subtitle = item.subtitle ?: sourceName
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        elevation = androidx.compose.material3.CardDefaults.cardElevation(defaultElevation = 1.dp),
        border = androidx.compose.foundation.BorderStroke(
            1.dp,
            MaterialTheme.colorScheme.outlineVariant,
        ),
    ) {
        Column {
            DockBoxCover(
                modifier = Modifier.fillMaxWidth().aspectRatio(3f / 4f),
                url = item.cover,
                headers = item.coverHeaders,
                contentDescription = item.title,
            )
            if (detailed) {
                Column(Modifier.padding(horizontal = 8.dp, vertical = 8.dp)) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.Medium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

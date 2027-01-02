package com.sasa.box.ui.content

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sasa.box.R
import com.sasa.box.diagnostics.Diagnostics
import com.sasa.box.diagnostics.ExceptionFormatter
import com.sasa.box.kernel.SasaKernel
import com.sasa.box.kernel.model.Capability
import com.sasa.box.kernel.model.ContentType
import com.sasa.box.kernel.model.MediaItem
import com.sasa.box.kernel.source.ContentSource
import com.sasa.box.ui.DockSearchOverlay
import com.sasa.box.ui.DockSearchPill
import com.sasa.box.ui.MediaCoverCard
import com.sasa.box.ui.common.EmptyState
import com.sasa.box.ui.common.ErrorState
import com.sasa.box.ui.theme.UiSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HostSearchTab(
    kernel: SasaKernel,
    hostId: String,
    hostName: String,
    hostDescription: String?,
    contentType: ContentType,
    revision: Long,
    onOpenSources: () -> Unit,
    focusSearchTick: Int = 0,
) {
    val sourceRevision by SourceRepository.revision.collectAsStateWithLifecycle()
    val sources = remember(kernel, contentType, revision, sourceRevision) {
        SourceRepository.sourcesOf(contentType)
    }
    val searchable = remember(sources) { sources.filter { it.supports(Capability.SEARCH) } }

    var query by rememberSaveable(hostId) { mutableStateOf("") }
    var results by remember(hostId) { mutableStateOf<List<Pair<ContentSource, MediaItem>>>(emptyList()) }
    var searched by remember(hostId) { mutableStateOf(false) }
    var loading by remember(hostId) { mutableStateOf(false) }
    var error by remember(hostId) { mutableStateOf<String?>(null) }
    var sourceErrors by remember(hostId) { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var detailTarget by remember { mutableStateOf<Pair<ContentSource, MediaItem>?>(null) }
    var refreshing by remember(hostId) { mutableStateOf(false) }
    var searchActive by rememberSaveable(hostId) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(focusSearchTick) {
        if (focusSearchTick > 0) searchActive = true
    }

    fun runSearch() {
        val keyword = query.trim()
        if (keyword.isEmpty() || loading) return
        loading = true
        error = null
        searched = true
        sourceErrors = emptyList()
        scope.launch {
            val outcomes = try {
                coroutineScope {
                    searchable.map { source ->
                        async(Dispatchers.IO) {
                            try {
                                Triple(
                                    source,
                                    source.search(keyword, 1).items.map { source to it },
                                    null as String?,
                                )
                            } catch (ce: CancellationException) {
                                throw ce
                            } catch (t: Throwable) {
                                SourceErrors.logFailure(
                                    operation = "search",
                                    message = "搜索失败 source=${source.id}：${ExceptionFormatter.summary(t)}",
                                    throwable = t,
                                    pluginId = source.id,
                                )
                                Triple(source, emptyList(), SourceErrors.userMessage(t))
                            }
                        }
                    }.awaitAll()
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Diagnostics.error(
                    "source",
                    "search",
                    "搜索任务失败：${ExceptionFormatter.summary(t)}",
                    t,
                )
                error = ExceptionFormatter.summary(t)
                emptyList()
            }
            results = outcomes.flatMap { it.second }
            sourceErrors = outcomes.mapNotNull { outcome ->
                outcome.third?.let { outcome.first.name to it }
            }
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
        return
    }

    val placeholder = stringResource(R.string.ui_search_host, hostName)
    val detailed = UiSettings.libraryLayout.let { it != "gallery" && it != "compact" }
    val resultsContent: @Composable () -> Unit = {
        HostSearchResults(
            loading = loading,
            error = error,
            searched = searched,
            searchableEmpty = searchable.isEmpty(),
            results = results,
            sourceErrors = sourceErrors,
            detailed = detailed,
            onRetry = { runSearch() },
            onOpen = { source, item -> detailTarget = source to item },
        )
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            DockSearchPill(
                placeholder = placeholder,
                onClick = { searchActive = true },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            )
            PullToRefreshBox(
                isRefreshing = refreshing,
                onRefresh = {
                    refreshing = true
                    runSearch()
                },
                modifier = Modifier.fillMaxSize(),
            ) {
                resultsContent()
            }
        }
        if (searchActive) {
            DockSearchOverlay(
                query = query,
                onQueryChange = { query = it },
                placeholder = placeholder,
                searching = loading,
                inputEnabled = !loading,
                onSearch = { runSearch() },
                onDismiss = { searchActive = false },
            ) {
                resultsContent()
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
private fun HostSearchResults(
    loading: Boolean,
    error: String?,
    searched: Boolean,
    searchableEmpty: Boolean,
    results: List<Pair<ContentSource, MediaItem>>,
    sourceErrors: List<Pair<String, String>>,
    detailed: Boolean,
    onRetry: () -> Unit,
    onOpen: (ContentSource, MediaItem) -> Unit,
) {
    when {
        loading -> Box(
            Modifier.fillMaxSize().padding(16.dp),
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator()
        }
        error != null -> ErrorState(
            message = error,
            modifier = Modifier.fillMaxSize(),
            title = stringResource(R.string.ui_load_failed),
            onRetry = onRetry,
            retryLabel = stringResource(R.string.ui_retry),
        )
        searched && results.isEmpty() && sourceErrors.isEmpty() -> EmptyState(
            title = if (searchableEmpty) "当前的内容源不支持搜索" else "没有搜索到结果",
            modifier = Modifier.fillMaxSize(),
            description = "换个关键词，或确认内容源支持搜索",
            icon = Icons.Default.Search,
        )
        !searched && results.isEmpty() && sourceErrors.isEmpty() -> EmptyState(
            title = "搜索内容",
            modifier = Modifier.fillMaxSize(),
            description = "点击上方搜索栏输入关键词",
            icon = Icons.Default.Search,
        )
        else -> LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 128.dp),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (sourceErrors.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                                    Icon(
                                        imageVector = Icons.Default.Warning,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = "$sourceName：$message",
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }
                }
            }
            itemsIndexed(
                items = results,
                key = { idx, (source, item) -> "${source.id}:${item.id}#$idx" },
            ) { _, (source, item) ->
                MediaCoverCard(
                    title = item.title,
                    cover = item.cover,
                    coverHeaders = item.coverHeaders,
                    subtitle = item.subtitle,
                    badge = source.name,
                    detailed = detailed,
                    onClick = { onOpen(source, item) },
                )
            }
        }
    }
}

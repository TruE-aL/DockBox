package com.sasa.box.ui.content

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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sasa.box.diagnostics.Diagnostics
import com.sasa.box.diagnostics.ExceptionFormatter
import com.sasa.box.kernel.SasaKernel
import com.sasa.box.kernel.model.Capability
import com.sasa.box.kernel.model.ContentType
import com.sasa.box.kernel.model.MediaItem
import com.sasa.box.kernel.source.ContentSource
import com.sasa.box.ui.common.DockBoxCover
import com.sasa.box.ui.common.EmptyState
import com.sasa.box.ui.common.ErrorState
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
    val scope = rememberCoroutineScope()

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

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.weight(1f),
                placeholder = {
                    Text(
                        androidx.compose.ui.res.stringResource(
                            com.sasa.box.R.string.ui_search_host,
                            hostName,
                        ),
                    )
                },
                singleLine = true,
                enabled = !loading,
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = null,
                    )
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { runSearch() }),
            )
            Spacer(Modifier.width(8.dp))
            Button(
                onClick = { runSearch() },
                enabled = query.isNotBlank() && !loading,
            ) {
                if (loading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = LocalContentColor.current,
                    )
                }
                Text("搜索")
            }
        }

        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = {
                refreshing = true
                runSearch()
            },
            modifier = Modifier.fillMaxSize(),
        ) {
            when {
                loading -> Box(
                    Modifier.fillMaxSize().padding(16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator()
                }
                error != null -> ErrorState(
                    message = error.orEmpty(),
                    modifier = Modifier.fillMaxSize(),
                    title = androidx.compose.ui.res.stringResource(com.sasa.box.R.string.ui_load_failed),
                    onRetry = { runSearch() },
                    retryLabel = androidx.compose.ui.res.stringResource(com.sasa.box.R.string.ui_retry),
                )
                searched && results.isEmpty() && sourceErrors.isEmpty() -> EmptyState(
                    title = if (searchable.isEmpty()) "当前的内容源不支持搜索" else "没有搜索到结果",
                    modifier = Modifier.fillMaxSize(),
                    description = "换个关键词，或确认内容源支持搜索",
                    icon = Icons.Default.Search,
                )
                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(sourceErrors, key = { "search-error-${it.first}" }) { (sourceName, message) ->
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
                    itemsIndexed(
                        items = results,
                        key = { idx, (source, item) -> "${source.id}:${item.id}#$idx" },
                    ) { _, (source, item) ->
                        Card(
                            onClick = { detailTarget = source to item },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                DockBoxCover(
                                    modifier = Modifier.width(52.dp).height(70.dp),
                                    url = item.cover,
                                    headers = item.coverHeaders,
                                    contentDescription = item.title,
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(
                                        text = item.title,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    item.subtitle?.takeIf { it.isNotBlank() }?.let {
                                        Text(
                                            text = it,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Surface(
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                    ) {
                                        Text(
                                            text = source.name,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            maxLines = 1,
                                        )
                                    }
                                }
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

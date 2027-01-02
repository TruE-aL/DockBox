package com.sasa.box.ui.content

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import com.sasa.box.ui.calm.Calm
import com.sasa.box.ui.calm.CalmBadge
import com.sasa.box.ui.calm.CalmBanner
import com.sasa.box.ui.calm.CalmButton
import com.sasa.box.ui.calm.CalmButtonVariant
import com.sasa.box.ui.calm.CalmCover
import com.sasa.box.ui.calm.CalmEmptyState
import com.sasa.box.ui.calm.CalmErrorState
import com.sasa.box.ui.calm.CalmPullRefresh
import com.sasa.box.ui.calm.CalmSearchBar
import com.sasa.box.ui.calm.CalmSkeleton
import com.sasa.box.ui.calm.CalmSurface
import com.sasa.box.ui.calm.CalmTone
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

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
            CalmSearchBar(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.weight(1f),
                placeholder = androidx.compose.ui.res.stringResource(com.sasa.box.R.string.ui_search_host, hostName),
                onSearch = { runSearch() },
                enabled = !loading,
            )
            Spacer(Modifier.width(8.dp))
            CalmButton(
                text = "搜索",
                onClick = { runSearch() },
                enabled = query.isNotBlank() && !loading,
                loading = loading,
                variant = CalmButtonVariant.Primary,
            )
        }

        CalmPullRefresh(
            refreshing = refreshing,
            onRefresh = {
                refreshing = true
                runSearch()
            },
            modifier = Modifier.fillMaxSize(),
        ) {
            when {
                loading -> Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    repeat(4) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CalmSkeleton(Modifier.width(56.dp).height(78.dp))
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                CalmSkeleton(Modifier.fillMaxWidth(0.7f).height(14.dp))
                                CalmSkeleton(Modifier.fillMaxWidth(0.45f).height(11.dp))
                            }
                        }
                    }
                }
                error != null -> CalmErrorState(
                    message = error.orEmpty(),
                    title = androidx.compose.ui.res.stringResource(com.sasa.box.R.string.ui_load_failed),
                    retryLabel = androidx.compose.ui.res.stringResource(com.sasa.box.R.string.ui_retry),
                    onRetry = { runSearch() },
                    modifier = Modifier.fillMaxSize(),
                )
                searched && results.isEmpty() && sourceErrors.isEmpty() -> CalmEmptyState(
                    icon = Icons.Default.Search,
                    title = if (searchable.isEmpty()) "当前的内容源不支持搜索" else "没有搜索到结果",
                    description = "换个关键词，或确认内容源支持搜索",
                    modifier = Modifier.fillMaxSize(),
                )
                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(sourceErrors, key = { "search-error-${it.first}" }) { (sourceName, message) ->
                        CalmBanner(
                            text = "$sourceName：$message",
                            tone = CalmTone.Warning,
                        )
                    }
                    itemsIndexed(
                        items = results,
                        key = { idx, (source, item) -> "${source.id}:${item.id}#$idx" },
                    ) { _, (source, item) ->
                        CalmSurface(
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { detailTarget = source to item },
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                CalmCover(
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
                                        color = Calm.colors.text,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    item.subtitle?.takeIf { it.isNotBlank() }?.let {
                                        Text(
                                            text = it,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Calm.colors.text2,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    CalmBadge(text = source.name, tone = CalmTone.Accent)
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

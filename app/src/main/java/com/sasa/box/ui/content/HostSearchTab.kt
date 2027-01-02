package com.sasa.box.ui.content

import com.sasa.box.diagnostics.Diagnostics
import com.sasa.box.diagnostics.ExceptionFormatter
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sasa.box.kernel.SasaKernel
import com.sasa.box.kernel.model.Capability
import com.sasa.box.kernel.model.ContentType
import com.sasa.box.kernel.model.MediaItem
import com.sasa.box.kernel.source.ContentSource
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
    var detailTarget by remember { mutableStateOf<Pair<ContentSource, MediaItem>?>(null) }
    val scope = rememberCoroutineScope()

    fun runSearch() {
        val keyword = query.trim()
        if (keyword.isEmpty() || loading) return
        loading = true
        error = null
        searched = true
        scope.launch {
            val found = try {
                coroutineScope {
                    searchable.map { source ->
                        async(Dispatchers.IO) {
                            try {
                                source.search(keyword, 1).items.map { source to it }
                            } catch (ce: CancellationException) {
                                throw ce
                            } catch (t: Throwable) {
                                Diagnostics.warn(
                                    "source",
                                    "search",
                                    "搜索失败 source=${source.id}：${ExceptionFormatter.summary(t)}",
                                    t,
                                    pluginId = source.id,
                                )
                                emptyList()
                            }
                        }
                    }.awaitAll().flatten()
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
            results = found
            loading = false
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
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.weight(1f),
                label = { Text("搜索 $hostName") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { runSearch() }),
            )
            Spacer(Modifier.width(8.dp))
            Button(onClick = { runSearch() }, enabled = query.isNotBlank() && !loading) {
                Text("搜索")
            }
        }

        when {
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            error != null -> Box(
                modifier = Modifier.fillMaxSize().padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = error.orEmpty(),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            searched && results.isEmpty() -> Box(
                modifier = Modifier.fillMaxSize().padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (searchable.isEmpty()) "当前的内容源不支持搜索" else "没有搜索到结果",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            else -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                itemsIndexed(
                    items = results,
                    key = { idx, (source, item) -> "${source.id}:${item.id}#$idx" },
                ) { _, (source, item) ->
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { detailTarget = source to item },
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(56.dp)
                                    .height(78.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                            ) {
                                val cover = item.cover
                                if (!cover.isNullOrBlank()) {
                                    CoverImage(
                                        url = cover,
                                        modifier = Modifier.fillMaxSize(),
                                        headers = item.coverHeaders,
                                    )
                                }
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.bodyMedium,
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
                                Text(
                                    text = source.name,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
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

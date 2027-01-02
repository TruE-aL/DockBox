package com.sasa.box.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sasa.box.download.OfflineDownloadStore
import com.sasa.box.kernel.SasaKernel
import com.sasa.box.kernel.model.Capability
import com.sasa.box.kernel.model.MediaItem
import com.sasa.box.kernel.source.ContentSource
import com.sasa.box.library.HistoryRecord
import com.sasa.box.library.LibraryItem
import com.sasa.box.library.LibraryStore
import com.sasa.box.library.ShelfRecord
import com.sasa.box.ui.content.ContentDetailDialog
import com.sasa.box.ui.content.SourceRepository
import com.sasa.box.ui.theme.UiSettings
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AggregatePanel(
    kernel: SasaKernel,
    revision: Long,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    focusSearchTick: Int = 0,
) {
    val context = LocalContext.current
    val sourceRevision by SourceRepository.revision.collectAsStateWithLifecycle()
    val libraryRevision by LibraryStore.revision.collectAsStateWithLifecycle()
    val offlineRevision by OfflineDownloadStore.revision.collectAsStateWithLifecycle()
    val offlineTotal = remember(offlineRevision, context) {
        OfflineDownloadStore.totalSizeBytes(context)
    }
    val sources = remember(kernel, revision, sourceRevision) { SourceRepository.allSources() }
    val searchable = remember(sources) { sources.filter { it.supports(Capability.SEARCH) } }
    val scope = rememberCoroutineScope()

    var query by rememberSaveable { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var searched by remember { mutableStateOf(false) }
    var searchActive by rememberSaveable { mutableStateOf(false) }
    var refreshTick by remember { mutableStateOf(0) }
    var rows by remember { mutableStateOf<List<AggregateRow>>(emptyList()) }
    var sourceErrors by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }

    var shelf by remember { mutableStateOf<List<ShelfRecord>>(emptyList()) }
    var history by remember { mutableStateOf<List<HistoryRecord>>(emptyList()) }
    var downloadedCounts by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    var sourceLangs by remember { mutableStateOf<Map<String, String?>>(emptyMap()) }
    var detailTarget by remember { mutableStateOf<Triple<ContentSource, MediaItem, String?>?>(null) }
    val libraryLayout = UiSettings.libraryLayout

    LaunchedEffect(focusSearchTick) {
        if (focusSearchTick > 0) searchActive = true
    }

    LaunchedEffect(libraryRevision, kernel, refreshTick) {
        val loaded = withContext(ioDispatcher) {
            runCatching {
                LibraryStore.shelf(context) to LibraryStore.history(context, 40)
            }.getOrElse { emptyList<ShelfRecord>() to emptyList<HistoryRecord>() }
        }
        shelf = loaded.first
        history = loaded.second
    }

    // 真实下载数 / 来源语言：IO 层查询 OfflineDownloadStore 与 SourceMeta，不在主线程扫文件；
    // 无数据时不显示徽章（不伪造未读/语言）。
    LaunchedEffect(shelf, offlineRevision, kernel, revision, sourceRevision) {
        val (counts, langs) = withContext(ioDispatcher) {
            val countMap = mutableMapOf<String, Int>()
            val langMap = mutableMapOf<String, String?>()
            shelf.forEach { record ->
                val key = "${record.item.sourceId}|${record.item.itemId}"
                val source = SourceRepository.sourceById(record.item.sourceId)
                if (source != null) {
                    langMap[key] = source.meta.lang
                    countMap[key] = runCatching {
                        OfflineDownloadStore.downloadedChapterIds(
                            context = context,
                            kernel = kernel,
                            source = source,
                            itemId = record.item.itemId,
                        ).size
                    }.getOrDefault(0)
                }
            }
            countMap to langMap
        }
        downloadedCounts = counts
        sourceLangs = langs
    }

    fun openRecord(record: LibraryItem, chapterId: String? = null) {
        val source = SourceRepository.sourceById(record.sourceId) ?: run {
            android.util.Log.w("DockBox/Detail", "openRecord missing source=${record.sourceId}")
            return
        }
        android.util.Log.i("DockBox/Detail", "openRecord item=${record.itemId} chapter=$chapterId source=${source.id}")
        detailTarget = Triple(
            source,
            MediaItem(
                id = record.itemId,
                title = record.title,
                cover = record.cover,
                subtitle = record.subtitle,
                sourceId = record.sourceId,
            ),
            chapterId,
        )
    }

    fun removeFromShelf(record: ShelfRecord) {
        scope.launch(Dispatchers.IO) {
            runCatching {
                LibraryStore.setOnShelf(
                    context = context,
                    item = MediaItem(
                        id = record.item.itemId,
                        title = record.item.title,
                        cover = record.item.cover,
                        subtitle = record.item.subtitle,
                        sourceId = record.item.sourceId,
                    ),
                    sourceId = record.item.sourceId,
                    contentType = record.item.contentType,
                    sourceName = record.item.sourceName,
                    onShelf = false,
                )
            }
        }
    }

    fun runAggregateSearch() {
        val keyword = query.trim()
        if (keyword.isEmpty() || searching) return
        searching = true
        searched = true
        rows = emptyList()
        sourceErrors = emptyList()
        scope.launch {
            try {
                val result = runAggregateSearch(searchable, keyword)
                rows = result.rows
                sourceErrors = result.errors
            } finally {
                searching = false
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        PullToRefreshBox(
            isRefreshing = false,
            onRefresh = { refreshTick += 1 },
            modifier = Modifier.fillMaxSize(),
        ) {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 128.dp),
                modifier = Modifier.fillMaxSize().testTag("aggregate_list"),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "aggregate_overview") {
                    AggregateOverviewRow(
                        sourceCount = sources.size,
                        shelfCount = shelf.size,
                        offlineTotal = offlineTotal,
                        onClearOffline = { OfflineDownloadStore.clearAll(context) },
                    )
                }
                item(span = { GridItemSpan(maxLineSpan) }, key = "aggregate_search_pill") {
                    DockSearchPill(
                        placeholder = "搜索全部内容源",
                        onClick = { searchActive = true },
                    )
                }
                if (searched && !searchActive) {
                    aggregateSearchItems(
                        searching = searching,
                        searched = searched,
                        rows = rows,
                        sourceErrors = sourceErrors,
                        detailed = libraryLayout == "comfortable",
                        onItemClick = { source, item -> detailTarget = Triple(source, item, null) },
                    )
                }
                history.firstOrNull()?.let { lastRead ->
                    item(span = { GridItemSpan(maxLineSpan) }, key = "continue_card") {
                        ContinueReadingCard(
                            record = lastRead,
                            onClick = { openRecord(lastRead.item, lastRead.chapterId) },
                        )
                    }
                }
                aggregateContinueItems(history) { record ->
                    openRecord(record.item, record.chapterId)
                }
                aggregateShelfItems(
                    shelf = shelf,
                    layout = libraryLayout,
                    downloadedCounts = downloadedCounts,
                    sourceLangs = sourceLangs,
                    onOpen = { record -> openRecord(record.item, null) },
                    onRemove = { record -> removeFromShelf(record) },
                    onLayoutChange = { UiSettings.updateLibraryLayout(it) },
                )
                aggregateHistoryItems(history) { record ->
                    openRecord(record.item, record.chapterId)
                }
            }
        }

        if (searchActive) {
            AggregateSearchOverlay(
                query = query,
                onQueryChange = { query = it },
                searching = searching,
                searched = searched,
                rows = rows,
                sourceErrors = sourceErrors,
                detailed = libraryLayout == "comfortable",
                onSearch = { runAggregateSearch() },
                onDismiss = { searchActive = false },
                onItemClick = { source, item -> detailTarget = Triple(source, item, null) },
            )
        }
    }

    detailTarget?.let { (source, item, chapterId) ->
        ContentDetailDialog(
            kernel = kernel,
            source = source,
            item = item,
            onDismiss = { detailTarget = null },
            initialChapterId = chapterId,
        )
    }
}

package com.sasa.box.ui.content

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.BookmarkRemove
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sasa.box.R
import com.sasa.box.diagnostics.ExceptionFormatter
import com.sasa.box.download.DownloadCoordinator
import com.sasa.box.download.OfflineDownloadStore
import com.sasa.box.kernel.SasaKernel
import com.sasa.box.kernel.model.Chapter
import com.sasa.box.kernel.model.MediaDetail
import com.sasa.box.kernel.model.MediaItem
import com.sasa.box.kernel.source.ContentSource
import com.sasa.box.library.LibraryStore
import com.sasa.box.ui.common.DockBoxCover
import com.sasa.box.ui.common.ErrorState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContentDetailDialog(
    kernel: SasaKernel,
    source: ContentSource,
    item: MediaItem,
    onDismiss: () -> Unit,
    initialChapterId: String? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var detail by remember(source.id, item.id) { mutableStateOf<MediaDetail?>(null) }
    var chapters by remember(source.id, item.id) { mutableStateOf<List<Chapter>>(emptyList()) }
    var loading by remember(source.id, item.id) { mutableStateOf(true) }
    var error by remember(source.id, item.id) { mutableStateOf<String?>(null) }
    var reload by remember(source.id, item.id) { mutableStateOf(0) }
    var viewerIndex by remember(source.id, item.id) { mutableStateOf<Int?>(null) }
    var onShelf by remember(source.id, item.id) {
        mutableStateOf(
            runCatching { LibraryStore.isOnShelf(context, source.id, item.id) }.getOrDefault(false),
        )
    }
    var restoredInitial by remember(source.id, item.id, initialChapterId) { mutableStateOf(false) }
    val offlineRevision by OfflineDownloadStore.revision.collectAsStateWithLifecycle()
    var offlineBusyChapter by remember(source.id, item.id) { mutableStateOf<String?>(null) }
    var offlineNotice by remember(source.id, item.id) { mutableStateOf<String?>(null) }
    val downloadedChapters = remember(source.id, item.id, offlineRevision) {
        OfflineDownloadStore.downloadedChapterIds(context, kernel, source, item.id)
    }
    val offlineSizeBytes = remember(source.id, item.id, offlineRevision) {
        OfflineDownloadStore.itemSizeBytes(context, kernel, source, item.id)
    }

    LaunchedEffect(chapters, initialChapterId) {
        if (!restoredInitial && !initialChapterId.isNullOrBlank() && chapters.isNotEmpty()) {
            restoredInitial = true
            val index = chapters.indexOfFirst { it.id == initialChapterId }
            if (index >= 0) viewerIndex = index
            android.util.Log.i("DockBox/Detail", "restore initial=$initialChapterId index=$index")
        }
    }

    LaunchedEffect(source.id, item.id, reload) {
        loading = true
        error = null
        android.util.Log.i("DockBox/Detail", "load detail source=${source.id} item=${item.id} initial=$initialChapterId")
        try {
            val (loadedDetail, loadedChapters) = withContext(Dispatchers.IO) {
                val detailResult = source.detail(item.id)
                val chaptersResult = detailResult?.chapters?.takeIf { it.isNotEmpty() }
                    ?: source.chapters(item.id)
                detailResult to chaptersResult
            }
            detail = loadedDetail
            chapters = loadedChapters
            loading = false
            android.util.Log.i("DockBox/Detail", "loaded detail chapters=${loadedChapters.size}")
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            SourceErrors.logFailure(
                operation = "detail",
                message = "读取详情失败 source=${source.id} item=${item.id}：${ExceptionFormatter.summary(t)}",
                throwable = t,
                pluginId = source.id,
            )
            error = SourceErrors.userMessage(t)
            loading = false
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
        ) {
            Column(Modifier.fillMaxSize()) {
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = onDismiss) {
                            Icon(
                                imageVector = Icons.Default.ArrowBack,
                                contentDescription = "返回",
                                tint = LocalContentColor.current,
                            )
                        }
                    },
                    title = {
                        Text(
                            text = "详情",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    },
                )
                HorizontalDivider()

                when {
                    loading -> DetailSkeleton()
                    error != null && detail == null -> ErrorState(
                        message = error.orEmpty(),
                        modifier = Modifier.fillMaxSize(),
                        title = stringResource(R.string.ui_load_detail_failed),
                        onRetry = { reload += 1 },
                        retryLabel = stringResource(R.string.ui_retry),
                    )
                    else -> {
                        val shown = detail?.item ?: item
                        val detailListState = androidx.compose.foundation.lazy.rememberLazyListState()
                        Box(Modifier.fillMaxSize()) {
                        LazyColumn(
                            state = detailListState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            item {
                                DetailHeader(shown, source.name, detail?.metadata.orEmpty())
                            }

                            item {
                                val toggleShelf: () -> Unit = {
                                    val target = !onShelf
                                    onShelf = target
                                    scope.launch(Dispatchers.IO) {
                                        runCatching {
                                            LibraryStore.setOnShelf(
                                                context = context,
                                                item = shown,
                                                sourceId = source.id,
                                                contentType = source.contentType,
                                                sourceName = source.name,
                                                onShelf = target,
                                            )
                                        }
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    if (onShelf) {
                                        OutlinedButton(
                                            onClick = toggleShelf,
                                            modifier = Modifier.weight(1f),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.BookmarkRemove,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp),
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            Text("移出书架")
                                        }
                                    } else {
                                        Button(
                                            onClick = toggleShelf,
                                            modifier = Modifier.weight(1f),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.BookmarkAdd,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp),
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            Text("加入书架")
                                        }
                                    }
                                }
                            }

                            val description = shown.description
                            if (!description.isNullOrBlank()) {
                                item {
                                    Card(modifier = Modifier.fillMaxWidth()) {
                                        Column(Modifier.padding(16.dp)) {
                                            Text(
                                                text = "简介",
                                                style = MaterialTheme.typography.titleSmall,
                                                color = MaterialTheme.colorScheme.onSurface,
                                            )
                                            Spacer(Modifier.height(6.dp))
                                            Text(
                                                text = description,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                            }

                            if (shown.tags.isNotEmpty()) {
                                item {
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        shown.tags.take(8).forEach { tag ->
                                            Surface(
                                                shape = CircleShape,
                                                color = MaterialTheme.colorScheme.surfaceVariant,
                                            ) {
                                                Text(
                                                    text = tag,
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            item {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = "章节",
                                            style = MaterialTheme.typography.titleMedium,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Text(
                                            text = "${chapters.size}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = stringResource(
                                                R.string.offline_chapter_summary,
                                                downloadedChapters.size,
                                                OfflineDownloadStore.formatBytes(offlineSizeBytes),
                                            ),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    offlineNotice?.let { notice ->
                                        Surface(
                                            modifier = Modifier.fillMaxWidth(),
                                            shape = MaterialTheme.shapes.medium,
                                            color = MaterialTheme.colorScheme.primaryContainer,
                                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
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
                                                    text = notice,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    modifier = Modifier.weight(1f),
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            if (chapters.isEmpty()) {
                                item {
                                    Card(modifier = Modifier.fillMaxWidth()) {
                                        Column(Modifier.padding(16.dp)) {
                                            Text(
                                                text = "没有可用的章节列表",
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                            } else {
                                itemsIndexed(
                                    items = chapters,
                                    key = { idx, chapter -> "${chapter.id}#$idx" },
                                ) { idx, chapter ->
                                    val cached = chapter.id in downloadedChapters
                                    Card(
                                        onClick = {
                                            scope.launch(Dispatchers.IO) {
                                                runCatching {
                                                    LibraryStore.recordHistory(
                                                        context = context,
                                                        item = shown,
                                                        sourceId = source.id,
                                                        contentType = source.contentType,
                                                        sourceName = source.name,
                                                        chapterId = chapter.id,
                                                        chapterTitle = chapter.title,
                                                    )
                                                }
                                            }
                                            viewerIndex = idx
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                text = "${idx + 1}",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontFamily = FontFamily.Monospace,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.width(30.dp),
                                            )
                                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                Text(
                                                    text = chapter.title,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                chapter.group?.takeIf { it.isNotBlank() }?.let {
                                                    Text(
                                                        text = it,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    )
                                                }
                                            }
                                            if (cached) {
                                                Surface(
                                                    shape = CircleShape,
                                                    color = MaterialTheme.colorScheme.tertiaryContainer,
                                                ) {
                                                    Text(
                                                        text = "已缓存",
                                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                                                        maxLines = 1,
                                                    )
                                                }
                                            }
                                            if (offlineBusyChapter == chapter.id) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(16.dp),
                                                    strokeWidth = 2.dp,
                                                    color = MaterialTheme.colorScheme.primary,
                                                )
                                            } else {
                                                IconButton(
                                                    onClick = {
                                                        if (cached) {
                                                            OfflineDownloadStore.deleteChapter(
                                                                context, kernel, source, item.id, chapter.id,
                                                            )
                                                            offlineNotice = context.getString(
                                                                R.string.offline_deleted,
                                                                chapter.title,
                                                            )
                                                        } else {
                                                            offlineBusyChapter = chapter.id
                                                            offlineNotice = context.getString(
                                                                R.string.offline_caching,
                                                                chapter.title,
                                                            )
                                                            scope.launch {
                                                                val (ok, downloaderName) = DownloadCoordinator.download(
                                                                    context = context,
                                                                    kernel = kernel,
                                                                    item = shown,
                                                                    chapters = listOf(chapter),
                                                                )
                                                                offlineBusyChapter = null
                                                                offlineNotice = context.getString(
                                                                    if (ok) R.string.offline_cached_ok else R.string.offline_cached_failed,
                                                                    downloaderName,
                                                                    chapter.title,
                                                                )
                                                            }
                                                        }
                                                    },
                                                    enabled = offlineBusyChapter == null,
                                                ) {
                                                    Icon(
                                                        imageVector = if (cached) Icons.Default.Delete else Icons.Default.Download,
                                                        contentDescription = stringResource(
                                                            if (cached) R.string.offline_action_delete else R.string.offline_action_cache,
                                                        ),
                                                        tint = if (cached) {
                                                            MaterialTheme.colorScheme.error
                                                        } else {
                                                            MaterialTheme.colorScheme.primary
                                                        },
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        com.sasa.box.ui.DockScrollbar(
                            state = detailListState,
                            modifier = Modifier.align(Alignment.CenterEnd),
                        )
                        }
                    }
                }
            }
        }
    }

    val customViewProvider = remember(source.id, kernel) {
        kernel.contentViewProviderFor(source.id)
    }
    viewerIndex?.let { idx ->
        ContentViewerDialog(
            source = source,
            item = item,
            chapters = chapters,
            initialIndex = idx,
            onDismiss = { viewerIndex = null },
            customViewProvider = customViewProvider,
        )
    }
}

@Composable
private fun DetailSkeleton() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
    }
}

@Composable
private fun DetailHeader(item: MediaItem, sourceName: String, metadata: Map<String, String>) {
    val scheme = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(
            Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.medium)
                .background(scheme.primaryContainer.copy(alpha = 0.55f))
                .padding(14.dp),
        ) {
            Row(verticalAlignment = Alignment.Top) {
                DockBoxCover(
                    modifier = Modifier.width(108.dp).aspectRatio(3f / 4f),
                    url = item.cover,
                    headers = item.coverHeaders,
                    contentDescription = item.title,
                )
                Spacer(Modifier.width(14.dp))
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.titleLarge,
                        color = scheme.onSurface,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    item.subtitle?.takeIf { it.isNotBlank() }?.let {
                        Text(
                            text = it,
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Surface(
                            shape = CircleShape,
                            color = scheme.primaryContainer,
                        ) {
                            Text(
                                text = sourceName,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = scheme.onPrimaryContainer,
                                maxLines = 1,
                            )
                        }
                        item.tags.firstOrNull()?.let {
                            Surface(
                                shape = CircleShape,
                                color = scheme.surfaceVariant,
                            ) {
                                Text(
                                    text = it,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = scheme.onSurfaceVariant,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                    metadata.forEach { (key, value) ->
                        if (key != "作者" && value.isNotBlank()) {
                            Text(
                                text = "$key：$value",
                                style = MaterialTheme.typography.labelSmall,
                                color = scheme.onSurfaceVariant,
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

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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sasa.box.R
import com.sasa.box.download.DownloadCoordinator
import com.sasa.box.download.OfflineDownloadStore
import com.sasa.box.kernel.SasaKernel
import com.sasa.box.kernel.model.Chapter
import com.sasa.box.kernel.model.MediaDetail
import com.sasa.box.kernel.model.MediaItem
import com.sasa.box.kernel.source.ContentSource
import com.sasa.box.library.LibraryStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
        }
    }

    LaunchedEffect(source.id, item.id, reload) {
        loading = true
        error = null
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
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 4.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "返回")
                    }
                    Text(
                        text = "详情",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f),
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                when {
                    loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                    error != null && detail == null -> Column(
                        modifier = Modifier.fillMaxSize().padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text("加载详情失败", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = error.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = { reload += 1 }) { Text("重试") }
                    }
                    else -> {
                        val shown = detail?.item ?: item
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            item {
                                Row(verticalAlignment = Alignment.Top) {
                                    Box(
                                        modifier = Modifier
                                            .width(110.dp)
                                            .aspectRatio(2f / 3f)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                                    ) {
                                        val cover = shown.cover
                                        if (!cover.isNullOrBlank()) {
                                            CoverImage(
                                                url = cover,
                                                modifier = Modifier.fillMaxSize(),
                                                headers = shown.coverHeaders,
                                            )
                                        }
                                    }
                                    Spacer(Modifier.width(14.dp))
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            text = shown.title,
                                            style = MaterialTheme.typography.titleLarge,
                                            fontWeight = FontWeight.Bold,
                                        )
                                        val subtitle = shown.subtitle
                                        if (!subtitle.isNullOrBlank()) {
                                            Text(
                                                text = subtitle,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        Text(
                                            text = "源：${source.name}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        detail?.metadata?.forEach { (key, value) ->
                                            if (key != "作者" && value.isNotBlank()) {
                                                Text(
                                                    text = "$key：$value",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            item {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Button(
                                        onClick = {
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
                                        },
                                    ) {
                                        Text(if (onShelf) "移出书架" else "加入书架")
                                    }
                                }
                            }

                            val description = shown.description
                            if (!description.isNullOrBlank()) {
                                item {
                                    Text(
                                        text = description,
                                        style = MaterialTheme.typography.bodyMedium,
                                        lineHeight = 22.sp,
                                    )
                                }
                            }

                            if (shown.tags.isNotEmpty()) {
                                item {
                                    Text(
                                        text = shown.tags.joinToString(" · "),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }

                            item {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "章节（${chapters.size}）",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.weight(1f),
                                    )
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
                                    Text(
                                        text = notice,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }

                            if (chapters.isEmpty()) {
                                item {
                                    Text(
                                        text = "没有可用的章节列表",
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            } else {
                                itemsIndexed(
                                    items = chapters,
                                    key = { idx, chapter -> "${chapter.id}#$idx" },
                                ) { idx, chapter ->
                                    Surface(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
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
                                        shape = RoundedCornerShape(12.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainer,
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Column(Modifier.weight(1f)) {
                                                Text(
                                                    text = chapter.title,
                                                    style = MaterialTheme.typography.bodyMedium,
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
                                            val cached = chapter.id in downloadedChapters
                                            TextButton(
                                                enabled = offlineBusyChapter == null,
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
                                            ) {
                                                if (offlineBusyChapter == chapter.id) {
                                                    CircularProgressIndicator(
                                                        modifier = Modifier.size(14.dp),
                                                        strokeWidth = 2.dp,
                                                    )
                                                } else {
                                                    Text(
                                                        text = stringResource(
                                                            if (cached) R.string.offline_action_delete else R.string.offline_action_cache,
                                                        ),
                                                        style = MaterialTheme.typography.labelSmall,
                                                    )
                                                }
                                            }
                                            Text(
                                                text = "${idx + 1}",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontFamily = FontFamily.Monospace,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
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

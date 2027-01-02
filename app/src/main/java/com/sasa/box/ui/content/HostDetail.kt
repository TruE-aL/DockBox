package com.sasa.box.ui.content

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.BookmarkRemove
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import com.sasa.box.ui.calm.Calm
import com.sasa.box.ui.calm.CalmBadge
import com.sasa.box.ui.calm.CalmBanner
import com.sasa.box.ui.calm.CalmButton
import com.sasa.box.ui.calm.CalmButtonVariant
import com.sasa.box.ui.calm.CalmCard
import com.sasa.box.ui.calm.CalmCover
import com.sasa.box.ui.calm.CalmDivider
import com.sasa.box.ui.calm.CalmErrorState
import com.sasa.box.ui.calm.CalmIconButton
import com.sasa.box.ui.calm.CalmSectionHeader
import com.sasa.box.ui.calm.CalmSkeleton
import com.sasa.box.ui.calm.CalmSurface
import com.sasa.box.ui.calm.CalmTextButton
import com.sasa.box.ui.calm.CalmTone
import com.sasa.box.ui.calm.CalmTopBar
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
        androidx.compose.material3.Surface(
            modifier = Modifier.fillMaxSize(),
            color = Calm.colors.bg,
        ) {
            Column(Modifier.fillMaxSize()) {
                CalmTopBar(
                    navigationIcon = {
                        CalmIconButton(
                            icon = Icons.Default.ArrowBack,
                            contentDescription = "返回",
                            onClick = onDismiss,
                        )
                    },
                    title = {
                        Text(
                            text = "详情",
                            style = MaterialTheme.typography.titleMedium,
                            color = Calm.colors.text,
                        )
                    },
                )
                CalmDivider()

                when {
                    loading -> DetailSkeleton()
                    error != null && detail == null -> CalmErrorState(
                        title = "加载详情失败",
                        message = error.orEmpty(),
                        onRetry = { reload += 1 },
                        modifier = Modifier.fillMaxSize(),
                    )
                    else -> {
                        val shown = detail?.item ?: item
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            item {
                                DetailHeader(shown, source.name, detail?.metadata.orEmpty())
                            }

                            item {
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    CalmButton(
                                        text = if (onShelf) "移出书架" else "加入书架",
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
                                        icon = if (onShelf) Icons.Default.BookmarkRemove else Icons.Default.BookmarkAdd,
                                        variant = if (onShelf) CalmButtonVariant.Secondary else CalmButtonVariant.Primary,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }

                            val description = shown.description
                            if (!description.isNullOrBlank()) {
                                item {
                                    CalmCard {
                                        Text(
                                            text = "简介",
                                            style = MaterialTheme.typography.titleSmall,
                                            color = Calm.colors.text,
                                        )
                                        Spacer(Modifier.height(6.dp))
                                        Text(
                                            text = description,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = Calm.colors.text2,
                                        )
                                    }
                                }
                            }

                            if (shown.tags.isNotEmpty()) {
                                item {
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        shown.tags.take(8).forEach { tag ->
                                            CalmBadge(text = tag, tone = CalmTone.Neutral)
                                        }
                                    }
                                }
                            }

                            item {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    CalmSectionHeader(
                                        title = "章节",
                                        countText = "${chapters.size}",
                                    )
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = stringResource(
                                                R.string.offline_chapter_summary,
                                                downloadedChapters.size,
                                                OfflineDownloadStore.formatBytes(offlineSizeBytes),
                                            ),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Calm.colors.text3,
                                        )
                                    }
                                    offlineNotice?.let { notice ->
                                        CalmBanner(text = notice, tone = CalmTone.Accent)
                                    }
                                }
                            }

                            if (chapters.isEmpty()) {
                                item {
                                    CalmCard {
                                        Text(
                                            text = "没有可用的章节列表",
                                            color = Calm.colors.text2,
                                        )
                                    }
                                }
                            } else {
                                itemsIndexed(
                                    items = chapters,
                                    key = { idx, chapter -> "${chapter.id}#$idx" },
                                ) { idx, chapter ->
                                    val cached = chapter.id in downloadedChapters
                                    CalmSurface(
                                        modifier = Modifier.fillMaxWidth(),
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
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                text = "${idx + 1}",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontFamily = FontFamily.Monospace,
                                                color = Calm.colors.text3,
                                                modifier = Modifier.width(30.dp),
                                            )
                                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                Text(
                                                    text = chapter.title,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = Calm.colors.text,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                chapter.group?.takeIf { it.isNotBlank() }?.let {
                                                    Text(
                                                        text = it,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = Calm.colors.text3,
                                                    )
                                                }
                                            }
                                            if (cached) {
                                                CalmBadge(text = "已缓存", tone = CalmTone.Success)
                                            }
                                            if (offlineBusyChapter == chapter.id) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(16.dp),
                                                    strokeWidth = 2.dp,
                                                    color = Calm.colors.accent,
                                                )
                                            } else {
                                                CalmIconButton(
                                                    icon = if (cached) Icons.Default.Delete else Icons.Default.Download,
                                                    contentDescription = stringResource(
                                                        if (cached) R.string.offline_action_delete else R.string.offline_action_cache,
                                                    ),
                                                    tint = if (cached) Calm.colors.danger else Calm.colors.accent,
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
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            CalmSkeleton(Modifier.width(110.dp).aspectRatio(3f / 4f))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                CalmSkeleton(Modifier.fillMaxWidth(0.8f).height(20.dp))
                CalmSkeleton(Modifier.fillMaxWidth(0.5f).height(14.dp))
                CalmSkeleton(Modifier.fillMaxWidth(0.6f).height(12.dp))
                CalmSkeleton(Modifier.fillMaxWidth().height(42.dp))
            }
        }
        repeat(4) { CalmSkeleton(Modifier.fillMaxWidth().height(56.dp)) }
    }
}

@Composable
private fun DetailHeader(item: MediaItem, sourceName: String, metadata: Map<String, String>) {
    val colors = Calm.colors
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(
            Modifier
                .fillMaxWidth()
                .clip(CalmShapesCard)
                .background(colors.accentSoft.copy(alpha = 0.55f))
                .padding(14.dp),
        ) {
            Row(verticalAlignment = Alignment.Top) {
                CalmCover(modifier = Modifier.width(108.dp).aspectRatio(3f / 4f)) {
                    val cover = item.cover
                    if (!cover.isNullOrBlank()) {
                        CoverImage(
                            url = cover,
                            modifier = Modifier.fillMaxSize(),
                            headers = item.coverHeaders,
                        )
                    }
                }
                Spacer(Modifier.width(14.dp))
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.text,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    item.subtitle?.takeIf { it.isNotBlank() }?.let {
                        Text(
                            text = it,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.text2,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        CalmBadge(text = sourceName, tone = CalmTone.Accent)
                        item.tags.firstOrNull()?.let { CalmBadge(text = it, tone = CalmTone.Neutral) }
                    }
                    metadata.forEach { (key, value) ->
                        if (key != "作者" && value.isNotBlank()) {
                            Text(
                                text = "$key：$value",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.text3,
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

private val CalmShapesCard = androidx.compose.foundation.shape.RoundedCornerShape(16.dp)

package com.sasa.box.plugin.comic.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import android.util.LruCache
import android.view.View
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sasa.box.kernel.model.ContentPayload
import com.sasa.box.kernel.model.ImagePage
import com.sasa.box.kernel.plugin.HostContentViewCallbacks
import com.sasa.box.kernel.plugin.HostContentViewRequest
import com.sasa.box.kernel.plugin.PluginContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * 漫画阅读器：纵向连续 / 左右翻页 / 日漫右翻，支持缩放、点击翻页、音量键、
 * 进度条跳页、邻页预加载与章节切换。
 */
@Composable
fun ComicReaderScreen(
    payload: ContentPayload.Images,
    itemTitle: String,
    chapterTitle: String,
    chapterPosition: String?,
    loading: Boolean,
    error: String?,
    onRetry: () -> Unit,
    onBack: () -> Unit,
    onPreviousChapter: (() -> Unit)?,
    onNextChapter: (() -> Unit)?,
    onProgress: (page: Int, total: Int) -> Unit = { _, _ -> },
) {
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val focusRequester = remember { FocusRequester() }

    var controlsVisible by remember { mutableStateOf(true) }
    var zoomed by remember { mutableStateOf(false) }
    var currentPage by remember { mutableStateOf(0) }
    var sliderValue by remember { mutableStateOf<Float?>(null) }

    val mode = ComicReaderSettings.readerMode
    val pageCount = payload.urls.size
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { pageCount.coerceAtLeast(1) })
    val listState = rememberLazyListState()

    DisposableEffect(Unit) {
        val previous = view.keepScreenOn
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = previous }
    }

    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    LaunchedEffect(mode, pageCount) {
        if (pageCount <= 0) return@LaunchedEffect
        val target = currentPage.coerceIn(0, pageCount - 1)
        if (mode == "vertical") {
            if (listState.firstVisibleItemIndex != target) listState.scrollToItem(target)
        } else {
            if (pagerState.currentPage != target) pagerState.scrollToPage(target)
        }
        zoomed = false
    }

    LaunchedEffect(mode, pagerState) {
        if (mode == "vertical") return@LaunchedEffect
        snapshotFlow { pagerState.currentPage }.collect { page ->
            if (page in 0 until pageCount) currentPage = page
            zoomed = false
        }
    }

    LaunchedEffect(currentPage, pageCount) {
        if (pageCount > 0) onProgress(currentPage, pageCount)
    }

    LaunchedEffect(mode, listState) {
        if (mode != "vertical") return@LaunchedEffect
        snapshotFlow { listState.firstVisibleItemIndex }.collect { index ->
            val page = index.coerceIn(0, (pageCount - 1).coerceAtLeast(0))
            if (pageCount > 0) currentPage = page
            zoomed = false
        }
    }

    LaunchedEffect(currentPage, payload, loading, error) {
        if (loading || error != null || pageCount <= 0) return@LaunchedEffect
        val targets = buildList {
            add(currentPage + 1)
            add(currentPage + 2)
            add(currentPage - 1)
            add(currentPage - 2)
        }.filter { it in 0 until pageCount }
        if (targets.isNotEmpty()) {
            launch(Dispatchers.IO) {
                targets.forEach { index ->
                    try {
                        ReaderImageCache.load(payload, index)
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (_: Throwable) {
                        // 预加载失败不影响当前阅读页
                    }
                }
            }
        }
    }

    fun jumpToPage(target: Int) {
        if (pageCount <= 0) return
        val clamped = target.coerceIn(0, pageCount - 1)
        zoomed = false
        scope.launch {
            if (mode == "vertical") {
                listState.scrollToItem(clamped)
            } else {
                pagerState.scrollToPage(clamped)
            }
        }
        currentPage = clamped
    }

    fun goNextPage() {
        if (currentPage >= pageCount - 1) {
            onNextChapter?.invoke()
        } else {
            jumpToPage(currentPage + 1)
        }
    }

    fun goPreviousPage() {
        if (currentPage <= 0) {
            onPreviousChapter?.invoke()
        } else {
            jumpToPage(currentPage - 1)
        }
    }

    fun handleTap(fraction: Float) {
        when {
            fraction < 0.3f -> {
                if (mode == "rtl") goNextPage() else goPreviousPage()
            }
            fraction > 0.7f -> {
                if (mode == "rtl") goPreviousPage() else goNextPage()
            }
            else -> controlsVisible = !controlsVisible
        }
    }

    val hasContent = !loading && error == null && pageCount > 0

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(focusRequester)
            .focusable()
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown || !hasContent) {
                    false
                } else {
                    when (event.key) {
                        Key.VolumeDown -> {
                            goNextPage()
                            true
                        }
                        Key.VolumeUp -> {
                            goPreviousPage()
                            true
                        }
                        else -> false
                    }
                }
            },
    ) {
        when {
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Color.White)
            }
            error != null -> Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("加载失败", color = Color.White, style = MaterialTheme.typography.titleMedium)
                Text(
                    text = error,
                    color = Color.White.copy(alpha = 0.7f),
                    style = MaterialTheme.typography.bodySmall,
                )
                Button(onClick = onRetry) { Text("重试") }
            }
            pageCount == 0 -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("源没有返回图片", color = Color.White.copy(alpha = 0.7f))
            }
            else -> {
                if (mode == "vertical") {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        userScrollEnabled = !zoomed,
                        contentPadding = PaddingValues(
                            top = if (controlsVisible) 64.dp else 0.dp,
                            bottom = if (controlsVisible) 144.dp else 24.dp,
                        ),
                    ) {
                        itemsIndexed(
                            items = payload.urls,
                            key = { index, url -> "$index-$url" },
                        ) { index, _ ->
                            Column(Modifier.fillMaxWidth()) {
                                ZoomableReaderPage(
                                    payload = payload,
                                    index = index,
                                    modifier = Modifier.fillMaxWidth(),
                                    fillWidth = true,
                                    isActive = currentPage == index,
                                    onZoomChanged = { value ->
                                        if (currentPage == index) zoomed = value
                                    },
                                    onTap = { fraction -> handleTap(fraction) },
                                )
                                payload.captions.getOrNull(index)
                                    ?.takeIf { it.isNotBlank() }
                                    ?.let { caption ->
                                        Text(
                                            text = caption,
                                            color = Color.White.copy(alpha = 0.75f),
                                            style = MaterialTheme.typography.labelSmall,
                                            modifier = Modifier.padding(8.dp),
                                        )
                                    }
                            }
                        }
                        if (onNextChapter != null) {
                            item(key = "__next_chapter_footer") {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 24.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    TextButton(onClick = onNextChapter) {
                                        Text("下一章", color = Color.White)
                                    }
                                }
                            }
                        }
                    }
                } else {
                    HorizontalPager(
                        state = pagerState,
                        modifier = Modifier.fillMaxSize(),
                        reverseLayout = mode == "rtl",
                        userScrollEnabled = !zoomed,
                    ) { page ->
                        if (page in payload.urls.indices) {
                            ZoomableReaderPage(
                                payload = payload,
                                index = page,
                                modifier = Modifier.fillMaxSize(),
                                fillWidth = false,
                                isActive = currentPage == page,
                                onZoomChanged = { value ->
                                    if (pagerState.currentPage == page) zoomed = value
                                },
                                onTap = { fraction -> handleTap(fraction) },
                            )
                        }
                    }
                }
            }
        }

        if (controlsVisible || loading || error != null || pageCount == 0) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.72f))
                    .statusBarsPadding()
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.Default.ArrowBack, contentDescription = "返回", tint = Color.White)
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        text = itemTitle,
                        color = Color.White,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = buildString {
                            append(chapterTitle)
                            if (!chapterPosition.isNullOrBlank()) append(" · $chapterPosition")
                            if (pageCount > 0) append(" · ${currentPage + 1}/${pageCount}")
                        },
                        color = Color.White.copy(alpha = 0.7f),
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                TextButton(
                    onClick = {
                        val next = when (ComicReaderSettings.readerMode) {
                            "vertical" -> "ltr"
                            "ltr" -> "rtl"
                            else -> "vertical"
                        }
                        ComicReaderSettings.update(next)
                    },
                ) {
                    Text(
                        text = when (mode) {
                            "vertical" -> "纵向"
                            "rtl" -> "右翻"
                            else -> "左翻"
                        },
                        color = Color.White,
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
                if (onPreviousChapter != null) {
                    IconButton(onClick = onPreviousChapter) {
                        Icon(
                            Icons.Default.KeyboardArrowLeft,
                            contentDescription = "上一章",
                            tint = Color.White,
                        )
                    }
                }
                if (onNextChapter != null) {
                    IconButton(onClick = onNextChapter) {
                        Icon(
                            Icons.Default.KeyboardArrowRight,
                            contentDescription = "下一章",
                            tint = Color.White,
                        )
                    }
                }
            }
        }

        if (hasContent && controlsVisible) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.72f))
                    .navigationBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "${currentPage + 1}",
                        color = Color.White,
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = FontFamily.Monospace,
                    )
                    Slider(
                        value = sliderValue ?: currentPage.toFloat(),
                        onValueChange = { sliderValue = it },
                        onValueChangeFinished = {
                            sliderValue?.let { jumpToPage(it.roundToInt()) }
                            sliderValue = null
                        },
                        valueRange = 0f..(pageCount - 1).coerceAtLeast(1).toFloat(),
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 8.dp),
                        colors = SliderDefaults.colors(
                            thumbColor = Color.White,
                            activeTrackColor = Color.White,
                            inactiveTrackColor = Color.White.copy(alpha = 0.3f),
                        ),
                    )
                    Text(
                        text = "$pageCount",
                        color = Color.White,
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = FontFamily.Monospace,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (onPreviousChapter != null) {
                        TextButton(onClick = onPreviousChapter) {
                            Text("上一章", color = Color.White)
                        }
                    } else {
                        Spacer(Modifier.width(1.dp))
                    }
                    Text(
                        text = "音量键翻页 · 双击缩放 · 中间轻点隐藏栏",
                        color = Color.White.copy(alpha = 0.55f),
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 11.sp,
                    )
                    if (onNextChapter != null) {
                        TextButton(onClick = onNextChapter) {
                            Text("下一章", color = Color.White)
                        }
                    } else {
                        Spacer(Modifier.width(1.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun ZoomableReaderPage(
    payload: ContentPayload.Images,
    index: Int,
    modifier: Modifier,
    fillWidth: Boolean,
    isActive: Boolean,
    onZoomChanged: (Boolean) -> Unit,
    onTap: (Float) -> Unit,
) {
    var attempt by remember(payload, index) { mutableIntStateOf(0) }
    var page by remember(payload, index) { mutableStateOf(ReaderImageCache.peek(payload, index)) }
    var error by remember(payload, index) { mutableStateOf<String?>(null) }
    var scale by remember(payload, index) { mutableStateOf(1f) }
    var offset by remember(payload, index) { mutableStateOf(Offset.Zero) }

    LaunchedEffect(payload, index, attempt) {
        if (page != null && attempt == 0) return@LaunchedEffect
        error = null
        try {
            page = ReaderImageCache.load(payload, index)
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            error = t.message ?: t.javaClass.simpleName
        }
    }

    val zoomed = scale > 1.01f
    LaunchedEffect(zoomed) { onZoomChanged(zoomed) }
    LaunchedEffect(isActive, payload, index) {
        if (!isActive) {
            scale = 1f
            offset = Offset.Zero
        }
    }

    val current = page
    val layoutModifier = if (current != null) {
        if (fillWidth) {
            modifier
                .fillMaxWidth()
                .aspectRatio(current.width.toFloat() / current.height.toFloat())
        } else {
            modifier.fillMaxSize()
        }
    } else if (fillWidth) {
        modifier.fillMaxWidth().height(240.dp)
    } else {
        modifier.fillMaxSize()
    }

    Box(
        modifier = layoutModifier
            .clipToBounds()
            .pointerInput(payload, index) {
                detectTapGestures(
                    onTap = { position ->
                        val fraction = if (size.width > 0) position.x / size.width else 0.5f
                        onTap(fraction)
                    },
                    onDoubleTap = { tap ->
                        if (scale > 1.01f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            val targetScale = 2.5f
                            val maxX = (targetScale - 1f) * size.width / 2f
                            val maxY = (targetScale - 1f) * size.height / 2f
                            val cx = size.width / 2f
                            val cy = size.height / 2f
                            scale = targetScale
                            offset = Offset(
                                ((cx - tap.x) * (targetScale - 1f)).coerceIn(-maxX, maxX),
                                ((cy - tap.y) * (targetScale - 1f)).coerceIn(-maxY, maxY),
                            )
                        }
                    },
                )
            }
            // 只有双指缩放或已经放大时才消费拖动；1x 单指拖动留给 LazyColumn / Pager
            .pointerInput(payload, index) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    while (true) {
                        val event = awaitPointerEvent()
                        val pressedCount = event.changes.count { it.pressed }
                        if (pressedCount > 1) {
                            val oldScale = scale
                            val zoomChange = event.calculateZoom()
                            val newScale = (oldScale * zoomChange).coerceIn(1f, MAX_READER_ZOOM)
                            if (newScale <= 1.001f) {
                                scale = 1f
                                offset = Offset.Zero
                            } else {
                                val maxX = (newScale - 1f) * size.width / 2f
                                val maxY = (newScale - 1f) * size.height / 2f
                                val centerX = size.width / 2f
                                val centerY = size.height / 2f
                                val active = event.changes.filter { it.pressed && it.previousPressed }
                                val newOffset = if (active.isNotEmpty() && oldScale > 0f) {
                                    val count = active.size.toFloat()
                                    val previous = active.fold(Offset.Zero) { acc, change ->
                                        acc + change.previousPosition
                                    } / count
                                    val current = active.fold(Offset.Zero) { acc, change ->
                                        acc + change.position
                                    } / count
                                    val pageX = (previous.x - centerX - offset.x) / oldScale + centerX
                                    val pageY = (previous.y - centerY - offset.y) / oldScale + centerY
                                    Offset(
                                        (current.x - centerX - (pageX - centerX) * newScale)
                                            .coerceIn(-maxX, maxX),
                                        (current.y - centerY - (pageY - centerY) * newScale)
                                            .coerceIn(-maxY, maxY),
                                    )
                                } else {
                                    val merged = offset + event.calculatePan()
                                    Offset(
                                        merged.x.coerceIn(-maxX, maxX),
                                        merged.y.coerceIn(-maxY, maxY),
                                    )
                                }
                                scale = newScale
                                offset = newOffset
                            }
                            event.changes.forEach { it.consume() }
                        } else if (scale > 1.01f) {
                            val panChange = event.calculatePan()
                            if (panChange != Offset.Zero) {
                                val maxX = (scale - 1f) * size.width / 2f
                                val maxY = (scale - 1f) * size.height / 2f
                                offset = Offset(
                                    (offset.x + panChange.x).coerceIn(-maxX, maxX),
                                    (offset.y + panChange.y).coerceIn(-maxY, maxY),
                                )
                            }
                            event.changes.forEach { it.consume() }
                        }
                        if (event.changes.none { it.pressed }) break
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        when {
            current != null -> Canvas(Modifier.fillMaxSize()) {
                val viewWidth = size.width
                val viewHeight = size.height
                val pageWidth = current.width.toFloat()
                val pageHeight = current.height.toFloat()
                val contentWidth: Float
                val contentHeight: Float
                val baseLeft: Float
                val baseTop: Float
                if (fillWidth) {
                    contentWidth = viewWidth
                    contentHeight = viewHeight
                    baseLeft = 0f
                    baseTop = 0f
                } else {
                    val fit = min(viewWidth / pageWidth, viewHeight / pageHeight)
                    contentWidth = pageWidth * fit
                    contentHeight = pageHeight * fit
                    baseLeft = (viewWidth - contentWidth) / 2f
                    baseTop = (viewHeight - contentHeight) / 2f
                }
                val centerX = viewWidth / 2f
                val centerY = viewHeight / 2f
                val baseRight = baseLeft + contentWidth
                val dstLeft = ((baseLeft - centerX) * scale + centerX + offset.x).roundToInt()
                val dstRight = ((baseRight - centerX) * scale + centerX + offset.x).roundToInt()
                if (dstRight <= 0 || dstLeft >= size.width.roundToInt() || dstRight <= dstLeft) {
                    return@Canvas
                }
                var srcTop = 0
                for (tile in current.tiles) {
                    val topFraction = srcTop.toFloat() / pageHeight
                    srcTop += tile.sourceRows
                    val bottomFraction = srcTop.toFloat() / pageHeight
                    val baseTileTop = baseTop + contentHeight * topFraction
                    val baseTileBottom = baseTop + contentHeight * bottomFraction
                    val dstTop = ((baseTileTop - centerY) * scale + centerY + offset.y).roundToInt()
                    val dstBottom = ((baseTileBottom - centerY) * scale + centerY + offset.y).roundToInt()
                    if (dstBottom <= 0 || dstTop >= size.height.roundToInt()) continue
                    if (dstBottom <= dstTop) continue
                    drawImage(
                        image = tile.imageBitmap,
                        srcOffset = IntOffset.Zero,
                        srcSize = IntSize(tile.bitmap.width, tile.bitmap.height),
                        dstOffset = IntOffset(dstLeft, dstTop),
                        dstSize = IntSize(dstRight - dstLeft, dstBottom - dstTop),
                        filterQuality = FilterQuality.Medium,
                    )
                }
            }
            error != null -> Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = error.orEmpty(),
                    color = Color.White.copy(alpha = 0.7f),
                    style = MaterialTheme.typography.bodySmall,
                )
                TextButton(onClick = { attempt += 1 }) {
                    Text("加载失败，点击重试", color = Color.White)
                }
            }
            else -> CircularProgressIndicator(
                modifier = Modifier.size(28.dp),
                strokeWidth = 2.dp,
                color = Color.White,
            )
        }
    }
}

private const val MAX_READER_ZOOM = 4f
private const val MAX_STRIP_BYTES = 4L * 1024 * 1024
private const val STRIP_WIDTH_LIMIT = 2048
private const val MAX_PAGE_BYTES = 64L * 1024 * 1024

private data class PageTile(
    val bitmap: Bitmap,
    val imageBitmap: ImageBitmap,
    val sourceRows: Int,
)

private data class PageImage(
    val width: Int,
    val height: Int,
    val tiles: List<PageTile>,
    val bytes: Long,
)

/**
 * 阅读器图片缓存 + 邻页预加载。
 *
 * 长条漫一页可能有上万像素高，直接整张 Bitmap 交给 GPU 会超过最大纹理尺寸，
 * 表现为分段/白带/错位（同 Mihon WebtoonStripImageView 的处理思路）。
 * 这里把整页切成约 4MB 的竖向 strip，绘制时只提交视口内可见的 strip。
 */
private object ReaderImageCache {

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .build()

    private val maxBytes: Int = run {
        val byMemory = (Runtime.getRuntime().maxMemory() / 4).coerceAtMost(96L * 1024 * 1024)
        byMemory.coerceAtLeast(16L * 1024 * 1024).toInt()
    }

    private val cache = object : LruCache<String, PageImage>(maxBytes) {
        override fun sizeOf(key: String, value: PageImage): Int =
            value.bytes.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    }

    private val inFlight = ConcurrentHashMap<String, CompletableDeferred<PageImage>>()
    private val decodePermit = Semaphore(1)

    fun peek(payload: ContentPayload.Images, index: Int): PageImage? {
        if (payload.resolveImage != null) return null
        val page = fallbackPage(payload, index)
        return cache.get(cacheKey(payload, index, page))
    }

    suspend fun load(payload: ContentPayload.Images, index: Int): PageImage {
        val page = resolvePage(payload, index)
        val key = cacheKey(payload, index, page)

        cache.get(key)?.let { return it }

        val deferred = CompletableDeferred<PageImage>()
        val existing = inFlight.putIfAbsent(key, deferred)
        if (existing != null) return existing.await()

        try {
            val pageImage = withContext(Dispatchers.IO) {
                var current = page
                var attempts = 0
                var loaded: PageImage? = null
                while (loaded == null) {
                    try {
                        loaded = fetchPageImage(current)
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (t: Throwable) {
                        val fallback = current.onLoadFailed
                        if (fallback != null && attempts < MAX_IMAGE_RETRIES) {
                            attempts++
                            current = fallback() ?: throw t
                        } else {
                            throw t
                        }
                    }
                }
                loaded!!
            }
            cache.put(key, pageImage)
            deferred.complete(pageImage)
            return pageImage
        } catch (t: Throwable) {
            deferred.completeExceptionally(t)
            throw t
        } finally {
            inFlight.remove(key)
        }
    }

    private suspend fun fetchPageImage(page: ImagePage): PageImage {
        val loader = page.loader
        var bytes = if (loader != null) {
            loader.invoke() ?: error("图片加载失败")
        } else {
            downloadImageBytes(page)
        }
        page.transform?.let { transform ->
            bytes = transform(bytes) ?: bytes
        }
        return decodePermit.withPermit { decodeTiles(bytes) }
    }

    private fun downloadImageBytes(page: ImagePage): ByteArray {
        val builder = Request.Builder().url(page.url)
        var hasUserAgent = false
        page.headers.forEach { (headerKey, headerValue) ->
            if (headerKey.isBlank() || headerValue.isBlank()) return@forEach
            // 与 Venera 一致：不让源脚本手写的 Accept-Encoding 阻止 OkHttp 透明解压
            if (headerKey.equals("Accept-Encoding", ignoreCase = true)) return@forEach
            if (headerKey.equals("User-Agent", ignoreCase = true)) hasUserAgent = true
            runCatching { builder.header(headerKey, headerValue) }
        }
        if (!hasUserAgent) builder.header("User-Agent", DEFAULT_IMAGE_UA)
        return client.newCall(builder.build()).execute().use { response ->
            if (!response.isSuccessful) error("HTTP ${response.code}")
            response.body.bytes()
        }
    }

    private fun decodeTiles(bytes: ByteArray): PageImage {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val srcWidth = bounds.outWidth
        val srcHeight = bounds.outHeight
        if (srcWidth <= 0 || srcHeight <= 0) error("图片解码失败")
        val targetWidth = targetWidthFor(srcWidth, srcHeight)

        val region = runCatching {
            BitmapRegionDecoder.newInstance(bytes, 0, bytes.size, false)
        }.getOrNull()
        if (region != null) {
            val tiles = ArrayList<PageTile>()
            try {
                val scale = targetWidth.toFloat() / srcWidth
                val maxRows = (MAX_STRIP_BYTES / (srcWidth.toLong() * 4)).coerceAtLeast(1L).toInt()
                var top = 0
                while (top < srcHeight) {
                    val rows = min(maxRows, srcHeight - top)
                    val options = BitmapFactory.Options().apply {
                        inPreferredConfig = Bitmap.Config.ARGB_8888
                    }
                    val decoded = region.decodeRegion(Rect(0, top, srcWidth, top + rows), options)
                        ?: error("图片解码失败")
                    val tileBitmap = if (decoded.width > targetWidth) {
                        val scaledHeight = max(1, (rows * scale).roundToInt())
                        val scaled = Bitmap.createScaledBitmap(decoded, targetWidth, scaledHeight, true)
                        if (scaled !== decoded) decoded.recycle()
                        scaled
                    } else {
                        decoded
                    }
                    tiles += PageTile(tileBitmap, tileBitmap.asImageBitmap(), rows)
                    top += rows
                }
                if (tiles.isNotEmpty()) {
                    val totalBytes = tiles.sumOf { it.bitmap.allocationByteCount.toLong() }
                    return PageImage(srcWidth, srcHeight, tiles, totalBytes)
                }
            } catch (_: Throwable) {
                tiles.forEach { runCatching { it.bitmap.recycle() } }
            } finally {
                runCatching { region.recycle() }
            }
        }
        return decodeFullAndSplit(bytes, targetWidth)
    }

    private fun targetWidthFor(srcWidth: Int, srcHeight: Int): Int {
        val fullBytes = srcWidth.toLong() * srcHeight * 4L
        val budgetScale = if (fullBytes > MAX_PAGE_BYTES) {
            sqrt(MAX_PAGE_BYTES.toDouble() / fullBytes.toDouble())
        } else {
            1.0
        }
        val byBudget = (srcWidth * budgetScale).toInt().coerceAtLeast(1)
        return minOf(srcWidth, STRIP_WIDTH_LIMIT, byBudget)
    }

    private fun decodeFullAndSplit(bytes: ByteArray, targetWidth: Int): PageImage {
        val options = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            ?: error("图片解码失败")
        val source = if (decoded.width > targetWidth) {
            val scaledHeight = max(1, (decoded.height.toLong() * targetWidth / decoded.width).toInt())
            val scaled = Bitmap.createScaledBitmap(decoded, targetWidth, scaledHeight, true)
            if (scaled !== decoded) decoded.recycle()
            scaled
        } else {
            decoded
        }
        val maxRows = (MAX_STRIP_BYTES / (source.width.toLong() * 4)).coerceAtLeast(1L).toInt()
        val pageWidth = source.width
        val pageHeight = source.height
        val tiles = ArrayList<PageTile>()
        var top = 0
        while (top < pageHeight) {
            val rows = min(maxRows, pageHeight - top)
            val tileBitmap = Bitmap.createBitmap(source, 0, top, pageWidth, rows)
            tiles += PageTile(tileBitmap, tileBitmap.asImageBitmap(), rows)
            top += rows
        }
        if (tiles.none { it.bitmap === source }) {
            source.recycle()
        }
        val totalBytes = tiles.sumOf { it.bitmap.allocationByteCount.toLong() }
        return PageImage(pageWidth, pageHeight, tiles, totalBytes)
    }

    private fun fallbackPage(payload: ContentPayload.Images, index: Int): ImagePage = ImagePage(
        url = payload.urls.getOrNull(index).orEmpty(),
        headers = payload.imageHeaders.getOrNull(index)
            ?.takeIf { it.isNotEmpty() }
            ?: payload.headers,
    )

    private fun cacheKey(payload: ContentPayload.Images, index: Int, page: ImagePage): String {
        val headersKey = page.headers.entries.sortedBy { it.key }
            .joinToString("&") { "${it.key}=${it.value}" }
        return "${System.identityHashCode(payload)}:$index:" +
            "${payload.urls.getOrNull(index).orEmpty()}|${page.url}|$headersKey"
    }

    private suspend fun resolvePage(payload: ContentPayload.Images, index: Int): ImagePage {
        val fallback = fallbackPage(payload, index)
        val resolver = payload.resolveImage ?: return fallback
        return withContext(Dispatchers.IO) {
            resolver(index)
        } ?: fallback
    }

    private const val MAX_IMAGE_RETRIES = 5
    private const val DEFAULT_IMAGE_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/119.0.0.0 Safari/537.36"
}

/**
 * 阅读模式由漫画插件自己保存（通过 PluginContext 写入宿主配置），
 * 不再依赖宿主 app 的 UiSettings。
 */
internal object ComicReaderSettings {

    private const val CONFIG_KEY = "host.comic.reader_mode"
    private val MODES = setOf("vertical", "ltr", "rtl")

    private var pluginContext: PluginContext? = null

    var readerMode by mutableStateOf("vertical")
        private set

    fun attach(context: PluginContext) {
        pluginContext = context
        readerMode = runCatching { context.config(CONFIG_KEY) }.getOrNull()
            ?.takeIf { it in MODES } ?: "vertical"
    }

    fun update(value: String) {
        readerMode = value
        pluginContext?.putConfig(CONFIG_KEY, value)
    }
}

/**
 * 插件内置漫画阅读器的入口：承担原先宿主 ContentViewerDialog 中的
 * 章节切换、取图加载/失败重试逻辑。
 */
@Composable
private fun ComicReaderRoute(
    request: HostContentViewRequest,
    callbacks: HostContentViewCallbacks,
) {
    var index by remember(request) {
        mutableIntStateOf(
            request.initialIndex.coerceIn(0, (request.chapters.size - 1).coerceAtLeast(0)),
        )
    }
    val chapter = request.chapters.getOrNull(index)

    var loading by remember(request.source.id, request.item.id, chapter?.id) { mutableStateOf(true) }
    var error by remember(request.source.id, request.item.id, chapter?.id) { mutableStateOf<String?>(null) }
    var payload by remember(request.source.id, request.item.id, chapter?.id) { mutableStateOf<ContentPayload?>(null) }
    var reload by remember(request.source.id, request.item.id, chapter?.id) { mutableIntStateOf(0) }

    LaunchedEffect(request.source.id, request.item.id, chapter?.id, reload) {
        if (chapter == null) {
            payload = ContentPayload.Empty
            error = null
            loading = false
            return@LaunchedEffect
        }
        loading = true
        error = null
        try {
            payload = withContext(Dispatchers.IO) {
                request.source.content(request.item.id, chapter.id)
            }
            loading = false
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            error = t.message ?: t.javaClass.simpleName
            payload = ContentPayload.Empty
            loading = false
        }
    }

    ComicReaderScreen(
        payload = (payload as? ContentPayload.Images) ?: ContentPayload.Images(emptyList()),
        itemTitle = request.item.title,
        chapterTitle = chapter?.title.orEmpty(),
        chapterPosition = if (request.chapters.size > 1) "${index + 1}/${request.chapters.size}" else null,
        loading = loading,
        error = error,
        onRetry = { reload += 1 },
        onBack = { callbacks.onDismiss() },
        onPreviousChapter = if (index > 0) {
            { index -= 1 }
        } else {
            null
        },
        onNextChapter = if (index < request.chapters.lastIndex) {
            { index += 1 }
        } else {
            null
        },
        onProgress = { page, total ->
            chapter?.let { callbacks.onProgress(it.id, page, total) }
        },
    )
}

/**
 * 给宿主 [HostContentViewProvider] 返回的原生 View。
 * 内部用 ComposeView 复用宿主 classloader 中的 Compose 运行时；
 * 插件打包时只带自己的代码，不重复打包 Compose。
 */
fun createComicReaderView(
    context: Context,
    request: HostContentViewRequest,
    callbacks: HostContentViewCallbacks,
): View = ComposeView(context).apply {
    setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindowOrReleasedFromPool)
    setContent {
        MaterialTheme(colorScheme = darkColorScheme()) {
            ComicReaderRoute(request, callbacks)
        }
    }
}

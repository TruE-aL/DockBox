package com.sasa.box.ui.content

import android.graphics.BitmapFactory
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.MenuBook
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.MediaItem as ExoMediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import com.sasa.box.kernel.model.Chapter
import com.sasa.box.kernel.model.ContentPayload
import com.sasa.box.kernel.model.MediaItem
import com.sasa.box.kernel.plugin.HostContentViewCallbacks
import com.sasa.box.kernel.plugin.HostContentViewProvider
import com.sasa.box.kernel.plugin.HostContentViewRequest
import com.sasa.box.kernel.source.ContentSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * 通用内容消费层：把内核的 [ContentPayload] 渲染成可阅读 / 可播放的界面。
 *
 * 所有内容类型共用一套查看器，HOST 插件只负责提供数据：
 * - Images → 纵向漫画阅读
 * - Text   → 纯文本 / HTML 阅读
 * - Video  → Media3 播放器（支持自定义请求头与 HLS）
 * - Web    → WebView 兜底
 *
 * 网络请求统一放到 IO 线程，避免某些源的阻塞式实现触发主线程网络异常。
 */

private val imageClient: OkHttpClient by lazy {
    OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()
}

private sealed interface BitmapState {
    data object Loading : BitmapState
    data class Ready(val bitmap: ImageBitmap) : BitmapState
    data object Failed : BitmapState
}

private suspend fun loadBitmap(url: String, headers: Map<String, String>): ImageBitmap {
    val builder = Request.Builder().url(url)
    headers.forEach { (key, value) ->
        if (key.isNotBlank()) builder.header(key, value)
    }
    imageClient.newCall(builder.build()).execute().use { response ->
        if (!response.isSuccessful) error("HTTP ${response.code}")
        val bytes = response.body.bytes()
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
            ?: error("图片解码失败")
    }
}

/** 列表 / 详情里的封面图。 */
@Composable
fun CoverImage(
    url: String,
    modifier: Modifier = Modifier,
    headers: Map<String, String> = emptyMap(),
) {
    var state by remember(url, headers) { mutableStateOf<BitmapState>(BitmapState.Loading) }
    LaunchedEffect(url, headers) {
        state = BitmapState.Loading
        state = try {
            BitmapState.Ready(withContext(Dispatchers.IO) { loadBitmap(url, headers) })
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            BitmapState.Failed
        }
    }
    when (val current = state) {
        BitmapState.Loading -> Box(modifier, contentAlignment = Alignment.Center) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        }
        BitmapState.Failed -> Box(modifier, contentAlignment = Alignment.Center) {
            Icon(
                imageVector = Icons.Default.MenuBook,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        is BitmapState.Ready -> Image(
            bitmap = current.bitmap,
            contentDescription = null,
            modifier = modifier,
            contentScale = ContentScale.Crop,
        )
    }
}

@Composable
fun ContentViewerDialog(
    source: ContentSource,
    item: MediaItem,
    chapters: List<Chapter>,
    initialIndex: Int,
    onDismiss: () -> Unit,
    /** 所属 HOST 可选提供的自定义消费界面（如漫画插件内置阅读器） */
    customViewProvider: HostContentViewProvider? = null,
) {
    val context = LocalContext.current
    val currentOnDismiss by rememberUpdatedState(onDismiss)
    val pluginView = remember(
        source.id,
        item.id,
        initialIndex,
        customViewProvider,
    ) {
        customViewProvider?.let { provider ->
            runCatching {
                provider.createContentView(
                    context,
                    HostContentViewRequest(
                        source = source,
                        item = item,
                        chapters = chapters,
                        initialIndex = initialIndex,
                    ),
                    object : HostContentViewCallbacks {
                        override fun onDismiss() {
                            currentOnDismiss()
                        }
                    },
                )
            }.getOrNull()
        }
    }

    var index by remember(chapters, initialIndex) {
        mutableStateOf(initialIndex.coerceIn(0, (chapters.size - 1).coerceAtLeast(0)))
    }
    val chapter = chapters.getOrNull(index)

    var loading by remember(source.id, item.id, chapter?.id) { mutableStateOf(true) }
    var error by remember(source.id, item.id, chapter?.id) { mutableStateOf<String?>(null) }
    var payload by remember(source.id, item.id, chapter?.id) { mutableStateOf<ContentPayload?>(null) }
    var reload by remember(source.id, item.id, chapter?.id) { mutableStateOf(0) }

    LaunchedEffect(source.id, item.id, chapter?.id, reload, pluginView) {
        if (pluginView != null) {
            loading = false
            error = null
            return@LaunchedEffect
        }
        if (chapter == null) {
            payload = ContentPayload.Empty
            error = null
            loading = false
            return@LaunchedEffect
        }
        loading = true
        error = null
        try {
            payload = withContext(Dispatchers.IO) { source.content(item.id, chapter.id) }
            loading = false
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            error = t.message ?: t.javaClass.simpleName
            payload = ContentPayload.Empty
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
            if (pluginView != null) {
                AndroidView(
                    factory = { pluginView },
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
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
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.titleSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        chapter?.let {
                            Text(
                                text = it.title,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (chapters.size > 1) {
                        IconButton(onClick = { index -= 1 }, enabled = index > 0) {
                            Icon(Icons.Default.KeyboardArrowLeft, contentDescription = "上一章")
                        }
                        Text(
                            text = "${index + 1}/${chapters.size}",
                            style = MaterialTheme.typography.labelMedium,
                            fontFamily = FontFamily.Monospace,
                        )
                        IconButton(
                            onClick = { index += 1 },
                            enabled = index < chapters.lastIndex,
                        ) {
                            Icon(Icons.Default.KeyboardArrowRight, contentDescription = "下一章")
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .navigationBarsPadding(),
                ) {
                    when {
                        loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                        error != null -> Column(
                            modifier = Modifier.align(Alignment.Center).padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text("加载失败", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = error.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                            Button(onClick = { reload += 1 }) { Text("重试") }
                        }
                        else -> PayloadView(payload ?: ContentPayload.Empty)
                    }
                }
                }
            }
        }
    }
}

@Composable
private fun PayloadView(payload: ContentPayload) {
    when (payload) {
        is ContentPayload.Images -> ImagesViewer(payload)
        is ContentPayload.Text -> TextViewer(payload)
        is ContentPayload.Video -> VideoPlayer(payload.url, payload.headers)
        is ContentPayload.Audio -> VideoPlayer(payload.url, payload.headers)
        is ContentPayload.Web -> WebViewer(payload.url, payload.headers)
        ContentPayload.Empty -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                text = "源没有返回可显示的内容",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

// ────────────────────────────────────────────────
// 图片
// ────────────────────────────────────────────────

@Composable
private fun ImagesViewer(payload: ContentPayload.Images) {
    if (payload.urls.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("源没有返回图片", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    LazyColumn(Modifier.fillMaxSize()) {
        itemsIndexed(
            items = payload.urls,
            key = { idx, url -> "$idx-$url" },
        ) { idx, url ->
            Column(Modifier.fillMaxWidth()) {
                ComicPageImage(url = url, headers = payload.headers)
                val caption = payload.captions.getOrNull(idx)?.takeIf { it.isNotBlank() }
                if (caption != null) {
                    Text(
                        text = caption,
                        modifier = Modifier.fillMaxWidth().padding(8.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun ComicPageImage(url: String, headers: Map<String, String>) {
    var attempt by remember(url) { mutableStateOf(0) }
    var state by remember(url, headers, attempt) { mutableStateOf<BitmapState>(BitmapState.Loading) }

    LaunchedEffect(url, headers, attempt) {
        state = BitmapState.Loading
        state = try {
            BitmapState.Ready(withContext(Dispatchers.IO) { loadBitmap(url, headers) })
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            BitmapState.Failed
        }
    }

    when (val current = state) {
        BitmapState.Loading -> Box(
            modifier = Modifier.fillMaxWidth().height(240.dp),
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.dp)
        }
        BitmapState.Failed -> Box(
            modifier = Modifier.fillMaxWidth().height(140.dp),
            contentAlignment = Alignment.Center,
        ) {
            TextButton(onClick = { attempt += 1 }) { Text("加载失败，点击重试") }
        }
        is BitmapState.Ready -> Image(
            bitmap = current.bitmap,
            contentDescription = null,
            modifier = Modifier.fillMaxWidth(),
            contentScale = ContentScale.FillWidth,
        )
    }
}

// ────────────────────────────────────────────────
// 文本
// ────────────────────────────────────────────────

@Composable
private fun TextViewer(payload: ContentPayload.Text) {
    if (payload.isHtml) {
        val dark = isSystemInDarkTheme()
        val html = remember(payload.content, dark) { wrapHtml(payload.content, dark) }
        key(payload.content, dark) {
            AndroidView(
                factory = { context ->
                    WebView(context).apply {
                        settings.javaScriptEnabled = false
                        settings.loadWithOverviewMode = true
                        settings.useWideViewPort = true
                        setBackgroundColor(android.graphics.Color.TRANSPARENT)
                        loadDataWithBaseURL(null, html, "text/html", "utf-8", null)
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
    } else {
        val scroll = rememberScrollState()
        SelectionContainer {
            Text(
                text = payload.content,
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scroll)
                    .padding(20.dp),
                fontSize = 18.sp,
                lineHeight = 30.sp,
            )
        }
    }
}

private fun wrapHtml(content: String, dark: Boolean): String {
    val background = if (dark) "#111111" else "#ffffff"
    val foreground = if (dark) "#dddddd" else "#222222"
    return """
        <html><head><meta name="viewport" content="width=device-width, initial-scale=1">
        <style>
        body { margin: 0; padding: 18px; background: $background; color: $foreground;
               font-size: 18px; line-height: 1.8; word-break: break-word; }
        img { max-width: 100%; height: auto; }
        a { color: #4f9cf9; }
        </style></head><body>$content</body></html>
    """.trimIndent()
}

// ────────────────────────────────────────────────
// 视频 / 音频
// ────────────────────────────────────────────────

@Composable
private fun VideoPlayer(url: String, headers: Map<String, String>) {
    val context = LocalContext.current
    var error by remember(url) { mutableStateOf<String?>(null) }

    val exoPlayer = remember(url, headers) {
        val dataSourceFactory = DefaultHttpDataSource.Factory()
            .setDefaultRequestProperties(headers)
            .setAllowCrossProtocolRedirects(true)
        val mediaItem = ExoMediaItem.fromUri(url)
        val mediaSource = if (url.contains(".m3u8", ignoreCase = true)) {
            HlsMediaSource.Factory(dataSourceFactory).createMediaSource(mediaItem)
        } else {
            DefaultMediaSourceFactory(dataSourceFactory).createMediaSource(mediaItem)
        }
        ExoPlayer.Builder(context).build().apply {
            setMediaSource(mediaSource)
        }
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onPlayerError(e: PlaybackException) {
                error = e.message ?: e.errorCodeName
            }
        }
        exoPlayer.addListener(listener)
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
        onDispose {
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply { this.player = exoPlayer }
            },
            modifier = Modifier.fillMaxSize(),
        )
        error?.let {
            Text(
                text = it,
                color = Color.White,
                modifier = Modifier.align(Alignment.BottomCenter).padding(24.dp),
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

// ────────────────────────────────────────────────
// Web 兜底
// ────────────────────────────────────────────────

@Composable
private fun WebViewer(url: String, headers: Map<String, String>) {
    key(url) {
        AndroidView(
            factory = { context ->
                WebView(context).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.loadWithOverviewMode = true
                    settings.useWideViewPort = true
                    webViewClient = WebViewClient()
                    if (headers.isEmpty()) {
                        loadUrl(url)
                    } else {
                        loadUrl(url, headers)
                    }
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

package com.sasa.box.ui.content

import com.sasa.box.diagnostics.Diagnostics
import com.sasa.box.diagnostics.ExceptionFormatter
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
import com.sasa.box.ui.calm.Calm
import com.sasa.box.ui.calm.CalmDivider
import com.sasa.box.ui.calm.CalmErrorState
import com.sasa.box.ui.calm.CalmIconButton
import com.sasa.box.ui.calm.CalmSkeleton
import com.sasa.box.ui.calm.CalmTopBar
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

internal sealed interface BitmapState {
    data object Loading : BitmapState
    data class Ready(val bitmap: ImageBitmap) : BitmapState
    data object Failed : BitmapState
}

internal suspend fun loadBitmap(url: String, headers: Map<String, String>): ImageBitmap {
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
        BitmapState.Loading -> CalmSkeleton(modifier)
        BitmapState.Failed -> Box(modifier, contentAlignment = Alignment.Center) {
            Icon(
                imageVector = Icons.Default.MenuBook,
                contentDescription = null,
                tint = Calm.colors.text3,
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

                        override fun onProgress(chapterId: String, page: Int, total: Int) {
                            runCatching {
                                com.sasa.box.library.LibraryStore.saveProgress(
                                    context = context,
                                    sourceId = source.id,
                                    itemId = item.id,
                                    chapterId = chapterId,
                                    page = page,
                                    total = total,
                                )
                            }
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
            SourceErrors.logFailure(
                operation = "content",
                message = "读取内容失败 source=${source.id} item=${item.id} chapter=${chapter.id}：" +
                    ExceptionFormatter.summary(t),
                throwable = t,
                pluginId = source.id,
                category = "reader",
            )
            error = SourceErrors.userMessage(t)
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
        Surface(modifier = Modifier.fillMaxSize(), color = Calm.colors.bg) {
            if (pluginView != null) {
                AndroidView(
                    factory = { pluginView },
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Column(Modifier.fillMaxSize().statusBarsPadding()) {
                    CalmTopBar(
                        navigationIcon = {
                            CalmIconButton(
                                icon = Icons.Default.ArrowBack,
                                contentDescription = "返回",
                                onClick = onDismiss,
                            )
                        },
                        title = {
                            Column {
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = Calm.colors.text,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                chapter?.let {
                                    Text(
                                        text = it.title,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Calm.colors.text3,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        },
                        actions = {
                            if (chapters.size > 1) {
                                CalmIconButton(
                                    icon = Icons.Default.KeyboardArrowLeft,
                                    contentDescription = "上一章",
                                    onClick = { index -= 1 },
                                    enabled = index > 0,
                                )
                                Text(
                                    text = "${index + 1}/${chapters.size}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontFamily = FontFamily.Monospace,
                                    color = Calm.colors.text2,
                                )
                                CalmIconButton(
                                    icon = Icons.Default.KeyboardArrowRight,
                                    contentDescription = "下一章",
                                    onClick = { index += 1 },
                                    enabled = index < chapters.lastIndex,
                                )
                            }
                        },
                    )
                    CalmDivider()
                    Box(
                        Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .navigationBarsPadding(),
                    ) {
                        when {
                            loading -> CalmSkeleton(Modifier.fillMaxSize().padding(16.dp))
                            error != null -> CalmErrorState(
                                message = error.orEmpty(),
                                onRetry = { reload += 1 },
                                modifier = Modifier.align(Alignment.Center),
                            )
                            else -> PayloadView(payload ?: ContentPayload.Empty)
                        }
                    }
                }
            }
        }
    }
}


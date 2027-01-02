package com.sasa.box.ui.common

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.sasa.box.network.DockBoxImageLoader

/** 封面：承载 headers 加载、占位与角标 slot（纯 M3 视觉，不使用自定义视觉令牌）。 */
@Composable
fun DockBoxCover(modifier: Modifier = Modifier, url: String? = null, headers: Map<String, String> = emptyMap(), contentDescription: String? = null, contentScale: ContentScale = ContentScale.Crop, progress: Float? = null, badgeStart: (@Composable () -> Unit)? = null, badgeEnd: (@Composable () -> Unit)? = null, placeholder: (@Composable BoxScope.() -> Unit)? = null) {
    val shape = RoundedCornerShape(12.dp)
    val scheme = MaterialTheme.colorScheme
    var bitmap by remember(url, headers) { mutableStateOf<ImageBitmap?>(null) }
    var loading by remember(url, headers) { mutableStateOf(!url.isNullOrBlank() && DockBoxImageLoader.cached(url, headers) == null) }
    LaunchedEffect(url, headers) {
        val target = url?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
        bitmap = DockBoxImageLoader.cached(target, headers)
        if (bitmap != null) { loading = false; return@LaunchedEffect }
        loading = true
        runCatching { DockBoxImageLoader.load(target, headers) }.onSuccess { bitmap = it; loading = false }.onFailure { loading = false }
    }
    Box(modifier.clip(shape).background(scheme.surfaceVariant).border(1.dp, scheme.outlineVariant, shape)) {
        when {
            bitmap != null -> Image(bitmap!!, contentDescription, Modifier.fillMaxSize(), contentScale = contentScale)
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) }
            placeholder != null -> placeholder()
            else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Icon(Icons.Default.MenuBook, contentDescription, Modifier.size(24.dp), tint = scheme.onSurfaceVariant) }
        }
        badgeStart?.let { Box(Modifier.align(Alignment.TopStart).padding(6.dp)) { it() } }
        badgeEnd?.let { Box(Modifier.align(Alignment.TopEnd).padding(6.dp)) { it() } }
        progress?.let { Box(Modifier.align(Alignment.BottomCenter).padding(6.dp)) { LinearProgressIndicator(progress = { it.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth(0.9f)) } }
    }
}

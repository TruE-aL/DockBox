package com.sasa.box.ui.calm

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarVisuals
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch

@Composable
fun CalmEmptyState(
    icon: ImageVector = Icons.Default.Inbox,
    title: String,
    description: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val colors = Calm.colors
    Column(
        modifier = modifier.fillMaxWidth().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            Modifier.size(56.dp).clip(CircleShape).background(colors.surface2),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = colors.text3, modifier = Modifier.size(28.dp))
        }
        Text(title, style = MaterialTheme.typography.titleMedium, color = colors.text)
        if (!description.isNullOrBlank()) {
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = colors.text2,
            )
        }
        if (actionLabel != null && onAction != null) {
            CalmButton(text = actionLabel, onClick = onAction, variant = CalmButtonVariant.Tonal)
        }
    }
}

@Composable
fun CalmErrorState(
    message: String,
    onRetry: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    title: String = "Load failed",
    retryLabel: String = "Retry",
    detailLabel: String? = null,
    onDetail: (() -> Unit)? = null,
) {
    val colors = Calm.colors
    Column(
        modifier = modifier.fillMaxWidth().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            Modifier.size(56.dp).clip(CircleShape).background(colors.dangerSoft),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = colors.danger, modifier = Modifier.size(28.dp))
        }
        Text(title, style = MaterialTheme.typography.titleMedium, color = colors.text)
        Text(message, style = MaterialTheme.typography.bodySmall, color = colors.danger)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (onRetry != null) {
                CalmButton(text = retryLabel, onClick = onRetry, variant = CalmButtonVariant.Primary)
            }
            if (onDetail != null && detailLabel != null) {
                CalmButton(text = detailLabel, onClick = onDetail, variant = CalmButtonVariant.Secondary)
            }
        }
    }
}

@Composable
private fun shimmerBrushAlpha(): Float {
    val transition = rememberInfiniteTransition(label = "calmShimmer")
    val alpha by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.75f,
        animationSpec = infiniteRepeatable(
            animation = tween(900),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "calmShimmerAlpha",
    )
    return alpha
}

@Composable
fun CalmSkeleton(
    modifier: Modifier = Modifier,
    shape: RoundedCornerShape = CalmShapes.button,
) {
    val alpha = shimmerBrushAlpha()
    Box(modifier.clip(shape).background(Calm.colors.surface2.copy(alpha = alpha)))
}

@Composable
fun CalmSkeletonListItem(modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.fillMaxWidth().padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CalmSkeleton(Modifier.width(48.dp).height(64.dp), CalmShapes.coverSmall)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            CalmSkeleton(Modifier.fillMaxWidth(0.7f).height(14.dp))
            CalmSkeleton(Modifier.fillMaxWidth(0.45f).height(11.dp))
        }
    }
}

@Composable
fun CalmSkeletonGrid(modifier: Modifier = Modifier, count: Int = 6) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        repeat((count + 2) / 3) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                repeat(3) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        CalmSkeleton(Modifier.fillMaxWidth().aspectRatio(3f / 4f), CalmShapes.cover)
                        CalmSkeleton(Modifier.fillMaxWidth(0.85f).height(12.dp))
                    }
                }
            }
        }
    }
}

@Composable
fun CalmBanner(
    text: String,
    modifier: Modifier = Modifier,
    tone: CalmTone = CalmTone.Warning,
    icon: ImageVector = Icons.Default.Warning,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val colors = Calm.colors
    val (bg, fg) = when (tone) {
        CalmTone.Accent -> colors.accentSoft to colors.accent
        CalmTone.Success -> colors.successSoft to colors.success
        CalmTone.Warning -> colors.warningSoft to colors.warning
        CalmTone.Danger -> colors.dangerSoft to colors.danger
        CalmTone.Neutral -> colors.surface2 to colors.text2
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(CalmShapes.button)
            .background(bg)
            .border(1.dp, fg.copy(alpha = 0.22f), CalmShapes.button)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = fg, modifier = Modifier.weight(1f))
        if (actionLabel != null && onAction != null) {
            TextButton(onClick = onAction) {
                Text(actionLabel, color = fg, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
fun CalmSnackbarHost(hostState: SnackbarHostState, modifier: Modifier = Modifier) {
    SnackbarHost(hostState = hostState, modifier = modifier) { data ->
        val colors = Calm.colors
        Surface(
            shape = CalmShapes.button,
            color = colors.text,
            contentColor = colors.bg,
            modifier = Modifier.padding(12.dp),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = data.visuals.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.bg,
                    modifier = Modifier.weight(1f),
                )
                data.visuals.actionLabel?.let { label ->
                    val action = (data.visuals as? SnackbarVisuals)?.actionLabel
                    if (action != null) {
                        TextButton(onClick = { hostState.currentSnackbarData?.performAction() }) {
                            Text(label, color = colors.accent, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalmSheet(
    onDismiss: () -> Unit,
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = Calm.colors
    val width = LocalConfiguration.current.screenWidthDp
    if (width < 600) {
        val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = onDismiss,
            sheetState = state,
            shape = CalmShapes.sheet,
            containerColor = colors.surface,
            contentColor = colors.text,
            dragHandle = {
                Box(
                    Modifier.padding(top = 10.dp, bottom = 6.dp)
                        .width(36.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(colors.borderStrong),
                )
            },
        ) {
            Column(
                modifier = modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(title, style = MaterialTheme.typography.titleLarge, color = colors.text)
                content()
            }
        }
    } else {
        Dialog(
            onDismissRequest = onDismiss,
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            CalmSurface(
                modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(24.dp),
                shape = CalmShapes.dialog,
                color = colors.surface,
                border = false,
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(title, style = MaterialTheme.typography.titleLarge, color = colors.text)
                    content()
                }
            }
        }
    }
}

@Composable
fun CalmDialog(
    title: String,
    onDismiss: () -> Unit,
    confirmLabel: String,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
    dismissLabel: String? = "Cancel",
    confirmEnabled: Boolean = true,
    danger: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = Calm.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = modifier,
        containerColor = colors.surface,
        shape = CalmShapes.dialog,
        title = { Text(title, style = MaterialTheme.typography.titleLarge, color = colors.text) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = confirmEnabled) {
                Text(
                    confirmLabel,
                    color = if (danger) colors.danger else colors.accent,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        },
        dismissButton = dismissLabel?.let {
            {
                TextButton(onClick = onDismiss, enabled = confirmEnabled) {
                    Text(it, color = colors.text2)
                }
            }
        },
    )
}

@Composable
fun CalmConfirmDialog(
    title: String,
    message: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    dismissLabel: String = "Cancel",
    danger: Boolean = false,
) {
    CalmDialog(
        title = title,
        onDismiss = onDismiss,
        confirmLabel = confirmLabel,
        dismissLabel = dismissLabel,
        onConfirm = onConfirm,
        danger = danger,
    ) {
        Text(message, style = MaterialTheme.typography.bodyMedium, color = Calm.colors.text2)
    }
}

@Composable
fun CalmProgress(
    modifier: Modifier = Modifier,
    progress: Float? = null,
    color: Color = Calm.colors.accent,
) {
    if (progress == null) {
        LinearProgressIndicator(
            modifier = modifier.fillMaxWidth().height(3.dp),
            color = color,
            trackColor = Calm.colors.surface2,
        )
    } else {
        LinearProgressIndicator(
            progress = { progress.coerceIn(0f, 1f) },
            modifier = modifier.fillMaxWidth().height(3.dp),
            color = color,
            trackColor = Calm.colors.surface2,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalmPullRefresh(
    refreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    androidx.compose.material3.pulltorefresh.PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = onRefresh,
        modifier = modifier,
        content = content,
    )
}

data class CalmNavItem(
    val title: String,
    val icon: ImageVector,
)

@Composable
fun CalmTopBar(
    title: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    navigationIcon: (@Composable () -> Unit)? = null,
    actions: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {},
) {
    val colors = Calm.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(60.dp)
            .background(colors.bg)
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (navigationIcon != null) {
            Box(Modifier.padding(horizontal = 2.dp)) { navigationIcon() }
        } else {
            Spacer(Modifier.width(10.dp))
        }
        Box(Modifier.weight(1f)) { title() }
        Row(verticalAlignment = Alignment.CenterVertically, content = actions)
    }
}

@Composable
fun CalmNavBar(
    items: List<CalmNavItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    accentColor: Color? = null,
) {
    val colors = Calm.colors
    val accent = accentColor ?: colors.accent
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = colors.surface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
    ) {
        Column {
            CalmDivider()
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                items.forEachIndexed { index, item ->
                    val selected = index == selectedIndex
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(CalmShapes.button)
                            .clickable { onSelect(index) }
                            .padding(vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(if (selected) accent.copy(alpha = 0.16f) else Color.Transparent)
                                .padding(horizontal = 14.dp, vertical = 4.dp),
                        ) {
                            Icon(
                                imageVector = item.icon,
                                contentDescription = item.title,
                                tint = if (selected) accent else colors.text3,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (selected) accent else colors.text3,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun CalmCover(
    modifier: Modifier = Modifier,
    url: String? = null,
    headers: Map<String, String> = emptyMap(),
    contentDescription: String? = null,
    contentScale: ContentScale = ContentScale.Crop,
    progress: Float? = null,
    badgeStart: (@Composable () -> Unit)? = null,
    badgeEnd: (@Composable () -> Unit)? = null,
    placeholder: (@Composable BoxScope.() -> Unit)? = null,
) {
    val colors = Calm.colors
    var bitmap by remember(url, headers) { mutableStateOf<ImageBitmap?>(null) }
    var failed by remember(url, headers) { mutableStateOf(false) }
    var loading by remember(url, headers) {
        mutableStateOf(!url.isNullOrBlank() && CalmImageLoader.cached(url, headers) == null)
    }
    LaunchedEffect(url, headers) {
        val target = url?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
        bitmap = CalmImageLoader.cached(target, headers)
        if (bitmap != null) {
            failed = false
            loading = false
            return@LaunchedEffect
        }
        loading = true
        failed = false
        runCatching { CalmImageLoader.load(target, headers) }
            .onSuccess {
                bitmap = it
                loading = false
            }
            .onFailure {
                failed = true
                loading = false
            }
    }
    Box(
        modifier = modifier
            .clip(CalmShapes.cover)
            .background(colors.surface2)
            .border(1.dp, colors.border, CalmShapes.cover),
    ) {
        val current = bitmap
        when {
            current != null -> Image(
                bitmap = current,
                contentDescription = contentDescription,
                modifier = Modifier.fillMaxSize(),
                contentScale = contentScale,
            )
            loading -> CalmSkeleton(Modifier.fillMaxSize(), CalmShapes.cover)
            else -> {
                if (placeholder != null) {
                    placeholder()
                } else {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        androidx.compose.material3.Icon(
                            imageVector = Icons.Default.MenuBook,
                            contentDescription = contentDescription,
                            tint = colors.text3,
                            modifier = Modifier.size(if (failed) 24.dp else 28.dp),
                        )
                    }
                }
            }
        }
        if (badgeStart != null) {
            Box(Modifier.align(Alignment.TopStart).padding(6.dp)) { badgeStart() }
        }
        if (badgeEnd != null) {
            Box(Modifier.align(Alignment.TopEnd).padding(6.dp)) { badgeEnd() }
        }
        if (progress != null) {
            Box(Modifier.align(Alignment.BottomCenter).padding(6.dp)) {
                CalmProgress(progress = progress)
            }
        }
    }
}

@Composable
fun CalmFastScroller(
    listState: LazyListState,
    modifier: Modifier = Modifier,
    contentDescriptionUp: String = "Scroll up",
    contentDescriptionDown: String = "Scroll down",
) {
    val colors = Calm.colors
    Box(
        modifier = modifier
            .width(20.dp)
            .fillMaxSize(),
        contentAlignment = Alignment.CenterEnd,
    ) {
        val scope = rememberCoroutineScope()
        Box(
            Modifier
                .width(4.dp)
                .height(80.dp)
                .clip(CircleShape)
                .background(colors.borderStrong)
                .semantics { contentDescription = "$contentDescriptionUp / $contentDescriptionDown" }
                .pointerInput(listState) {
                    detectVerticalDragGestures { change, dragAmount ->
                        change.consume()
                        val total = listState.layoutInfo.totalItemsCount
                        if (total > 0) {
                            val target = (listState.firstVisibleItemIndex + (dragAmount / 12f).toInt())
                                .coerceIn(0, total - 1)
                            scope.launch { listState.scrollToItem(target) }
                        }
                    }
                },
        )
    }
}

@Composable
fun CalmSectionCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) = CalmCard(modifier = modifier, content = content)

@Composable
fun CalmScreenState(
    loading: Boolean,
    error: String?,
    onRetry: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    when {
        loading -> Column(modifier.fillMaxWidth().padding(16.dp)) { CalmSkeletonGrid() }
        error != null -> CalmErrorState(message = error, onRetry = onRetry, modifier = modifier)
        else -> content()
    }
}



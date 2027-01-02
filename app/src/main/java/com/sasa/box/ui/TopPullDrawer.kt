package com.sasa.box.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarState
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sasa.box.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/** 抽屉边缘：顶部（从顶栏下拉）与底部（从底部手柄上拉）。 */
internal enum class DrawerEdge { TOP, BOTTOM }

/** 通用上下拉抽屉状态：锚点 0f（关闭）与 1f（打开），动画 200–250ms FastOutSlowIn。 */
@Stable
internal class PullDrawerState {
    private val anim = Animatable(0f)
    private var job: Job? = null
    private var dragProgress by mutableStateOf<Float?>(null)

    var isOpen by mutableStateOf(false)
        private set

    /** 打开前回调：两个抽屉互斥时用于先关闭另一个。 */
    var beforeOpen: (() -> Unit)? = null

    val progress: Float get() = dragProgress ?: anim.value

    fun open(scope: CoroutineScope) {
        beforeOpen?.invoke()
        val start = progress
        isOpen = true
        job?.cancel()
        job = scope.launch {
            anim.snapTo(start)
            dragProgress = null
            anim.animateTo(1f, tween(220, easing = FastOutSlowInEasing))
        }
    }

    fun close(scope: CoroutineScope) {
        val start = progress
        job?.cancel()
        job = scope.launch {
            anim.snapTo(start)
            dragProgress = null
            anim.animateTo(0f, tween(200, easing = FastOutSlowInEasing))
            isOpen = false
        }
    }

    fun dragTo(fraction: Float) {
        if (isOpen) isOpen = false
        dragProgress = fraction.coerceIn(0f, 1f)
    }
}

/**
 * 上下拉抽屉手势：仅在挂载区域识别，纵向位移 > 横向位移 1.5 倍且超过触摸阈值才认定。
 * - TOP：向下拉（totalY > 0），顶栏折叠后禁用；
 * - BOTTOM：向上拉（totalY < 0），由调用方只挂在底部手柄区域。
 * 松手超过阈值打开抽屉，否则回弹关闭。横滑/斜滑不消费，交给子组件与 Pager。
 */
internal fun Modifier.pullDrawerGesture(
    state: PullDrawerState,
    scope: CoroutineScope,
    edge: DrawerEdge,
    drawerHeightPx: Float,
    openThresholdPx: Float,
    topBarState: TopAppBarState? = null,
    enabled: Boolean = true,
): Modifier = if (!enabled) {
    this
} else {
    pointerInput(state, scope, edge, topBarState, drawerHeightPx, openThresholdPx) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            if (edge == DrawerEdge.TOP && topBarState != null) {
                val collapsed = topBarState.heightOffsetLimit != 0f &&
                    topBarState.heightOffset <= topBarState.heightOffsetLimit + 2f
                if (collapsed) return@awaitEachGesture
            }
            val slop = viewConfiguration.touchSlop
            var totalX = 0f
            var totalY = 0f
            var vertical = false
            var canceled = false
            var lastPos = down.position
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                val delta = change.position - lastPos
                lastPos = change.position
                totalX += delta.x
                totalY += delta.y
                if (!change.pressed) break
                if (!vertical && !canceled && (abs(totalX) > slop || abs(totalY) > slop)) {
                    val along = if (edge == DrawerEdge.TOP) totalY else -totalY
                    vertical = along > 0f && along > abs(totalX) * 1.5f
                    if (!vertical) canceled = true
                }
                if (vertical) {
                    change.consume()
                    val along = if (edge == DrawerEdge.TOP) totalY else -totalY
                    state.dragTo(along / drawerHeightPx.coerceAtLeast(1f))
                } else if (canceled) {
                    // 非纵向拉抽屉的拖动：消费移动以取消子 clickable 的按压，
                    // 避免整条横滑/斜滑在松手时被当成点击（横向滑过手柄不应打开抽屉）。
                    change.consume()
                }
            }
            val along = if (edge == DrawerEdge.TOP) totalY else -totalY
            if (vertical && along >= openThresholdPx && along > abs(totalX) * 1.5f) {
                state.open(scope)
            } else if (vertical) {
                state.close(scope)
            }
        }
    }
}

/**
 * 通用抽屉面板：顶部/底部共用同一套内容（FlowRow 芯片、编辑顺序、长按拖动 + 上下移兜底）。
 *
 * @param edge TOP=从顶部滑入、圆角在底部两角、scrim 在下方；
 *             BOTTOM=从底部滑入、圆角在顶部两角（24dp）、底部避开系统手势条。
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
internal fun PullDrawerPanel(
    state: PullDrawerState,
    edge: DrawerEdge,
    destinations: List<Destination>,
    currentId: String,
    editing: Boolean,
    drawerHeight: Dp,
    onSelect: (Destination) -> Unit,
    onToggleEditing: () -> Unit,
    onMove: (from: Int, to: Int) -> Unit,
) {
    val progress = state.progress
    if (progress <= 0.001f && !state.isOpen) return
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val heightPx = with(density) { drawerHeight.toPx() }
    val isTop = edge == DrawerEdge.TOP
    val rootTag = if (isTop) "top_pull_drawer_root" else "bottom_pull_drawer_root"
    val scrimTag = if (isTop) "drawer_scrim" else "bottom_drawer_scrim"
    val panelTag = if (isTop) "top_pull_drawer" else "bottom_pull_drawer"
    BackHandler(enabled = state.isOpen || progress > 0.01f) {
        state.close(scope)
    }
    Box(Modifier.fillMaxSize().testTag(rootTag)) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.scrim.copy(alpha = 0.45f * progress))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { state.close(scope) },
                )
                .testTag(scrimTag),
        )
        Surface(
            modifier = Modifier
                .align(if (isTop) Alignment.TopCenter else Alignment.BottomCenter)
                .fillMaxWidth()
                .height(drawerHeight)
                .graphicsLayer {
                    translationY = (if (isTop) -1f else 1f) * (1f - progress) * heightPx
                }
                .testTag(panelTag),
            shape = if (isTop) {
                RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp)
            } else {
                RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
            },
            color = colors.surfaceContainer,
            tonalElevation = 3.dp,
            shadowElevation = 6.dp,
        ) {
            Column(
                Modifier
                    .fillMaxSize()
                    .then(if (isTop) Modifier.statusBarsPadding() else Modifier.navigationBarsPadding())
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = if (isTop) "DockBox" else stringResource(R.string.nav_bottom_drawer_title),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSurface,
                        )
                        Text(
                            text = if (editing) {
                                stringResource(R.string.drawer_drag_hint)
                            } else {
                                "${destinations.size} 个入口"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                    val columns = if (maxWidth >= 480.dp) 4 else 3
                    val cellWidthPx = with(density) {
                        ((maxWidth - 10.dp * (columns - 1)) / columns).toPx().coerceAtLeast(1f)
                    }
                    val cellHeightPx = with(density) { 56.dp.toPx() }
                    FlowRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                        maxItemsInEachRow = columns,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        destinations.forEachIndexed { index, destination ->
                            DrawerChip(
                                destination = destination,
                                selected = destination.id == currentId,
                                editing = editing,
                                canMoveUp = index > 0,
                                canMoveDown = index < destinations.lastIndex,
                                onSelect = { onSelect(destination) },
                                onMoveUp = { onMove(index, index - 1) },
                                onMoveDown = { onMove(index, index + 1) },
                                onDragEnd = { dx, dy ->
                                    val stepsX = (dx / cellWidthPx).roundToInt()
                                    val stepsY = (dy / cellHeightPx).roundToInt()
                                    val target = (index + stepsX + stepsY * columns)
                                        .coerceIn(0, destinations.lastIndex)
                                    if (target != index) onMove(index, target)
                                },
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = onToggleEditing) {
                        Text(
                            if (editing) {
                                stringResource(R.string.drawer_edit_done)
                            } else {
                                stringResource(R.string.drawer_edit_order)
                            },
                        )
                    }
                }
            }
        }
    }
}

/** 顶部下拉抽屉（与底部抽屉共用 [PullDrawerPanel]）。 */
@Composable
internal fun TopPullDrawer(
    state: PullDrawerState,
    destinations: List<Destination>,
    currentId: String,
    editing: Boolean,
    drawerHeight: Dp,
    onSelect: (Destination) -> Unit,
    onToggleEditing: () -> Unit,
    onMove: (from: Int, to: Int) -> Unit,
) {
    PullDrawerPanel(
        state = state,
        edge = DrawerEdge.TOP,
        destinations = destinations,
        currentId = currentId,
        editing = editing,
        drawerHeight = drawerHeight,
        onSelect = onSelect,
        onToggleEditing = onToggleEditing,
        onMove = onMove,
    )
}

/** 底部上拉抽屉（手机形态由底部手柄上拉或点击打开）。 */
@Composable
internal fun BottomPullDrawer(
    state: PullDrawerState,
    destinations: List<Destination>,
    currentId: String,
    editing: Boolean,
    drawerHeight: Dp,
    onSelect: (Destination) -> Unit,
    onToggleEditing: () -> Unit,
    onMove: (from: Int, to: Int) -> Unit,
) {
    PullDrawerPanel(
        state = state,
        edge = DrawerEdge.BOTTOM,
        destinations = destinations,
        currentId = currentId,
        editing = editing,
        drawerHeight = drawerHeight,
        onSelect = onSelect,
        onToggleEditing = onToggleEditing,
        onMove = onMove,
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DrawerChip(
    destination: Destination,
    selected: Boolean,
    editing: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onSelect: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onDragEnd: (dx: Float, dy: Float) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.large
    var drag by remember { mutableStateOf(Offset.Zero) }
    var dragging by remember { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    Column(
        modifier = Modifier
            .graphicsLayer {
                translationX = drag.x
                translationY = drag.y
                val scale = if (dragging) 1.05f else 1f
                scaleX = scale
                scaleY = scale
                shadowElevation = if (dragging) 8.dp.toPx() else 0f
            }
            .then(
                if (editing) {
                    Modifier.pointerInput(destination.id, editing) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = { dragging = true },
                            onDrag = { change, amount ->
                                change.consume()
                                drag += amount
                            },
                            onDragEnd = {
                                dragging = false
                                onDragEnd(drag.x, drag.y)
                                drag = Offset.Zero
                            },
                            onDragCancel = {
                                dragging = false
                                drag = Offset.Zero
                            },
                        )
                    }
                } else {
                    Modifier
                },
            ),
    ) {
        Surface(
            modifier = Modifier
                .testTag("sidebar_row_${destination.id}")
                .clip(shape)
                .clickable(
                    interactionSource = interaction,
                    indication = ripple(),
                    onClick = onSelect,
                ),
            shape = shape,
            color = if (selected) colors.secondaryContainer else colors.surfaceContainerHigh,
            contentColor = if (selected) colors.onSecondaryContainer else colors.onSurface,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(destination.icon, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = destination.title,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (editing) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onMoveUp, enabled = canMoveUp, modifier = Modifier.size(28.dp)) {
                    Icon(
                        imageVector = Icons.Default.KeyboardArrowUp,
                        contentDescription = stringResource(R.string.ui_move_up),
                        modifier = Modifier.size(18.dp),
                    )
                }
                IconButton(onClick = onMoveDown, enabled = canMoveDown, modifier = Modifier.size(28.dp)) {
                    Icon(
                        imageVector = Icons.Default.KeyboardArrowDown,
                        contentDescription = stringResource(R.string.ui_move_down),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

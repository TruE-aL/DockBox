package com.sasa.box.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * 右侧可拖拽滚动条（Adapted from Venera-Next scroll.dart 的平滑拖拽意图，GPL-3.0）。
 * 由 LazyListState 驱动，拖动时直接 scrollToItem，不引入第三方库。
 */
@Composable
internal fun DockScrollbar(state: LazyListState, modifier: Modifier = Modifier) {
    val total by remember { derivedStateOf { state.layoutInfo.totalItemsCount } }
    val visibleCount by remember { derivedStateOf { state.layoutInfo.visibleItemsInfo.size } }
    if (total <= 0) return
    val scope = rememberCoroutineScope()
    val color = MaterialTheme.colorScheme.primary
    BoxWithConstraints(modifier.fillMaxHeight().width(20.dp)) {
        val thumbFraction = (visibleCount.toFloat() / total).coerceIn(0.08f, 1f)
        val ratio by remember(total) {
            derivedStateOf {
                val info = state.layoutInfo
                val first = info.visibleItemsInfo.firstOrNull() ?: return@derivedStateOf 0f
                val itemHeight = first.size.coerceAtLeast(1)
                ((first.index + (-first.offset).toFloat() / itemHeight) / total).coerceIn(0f, 1f)
            }
        }
        val thumbHeight = maxHeight * thumbFraction
        val trackHeight = maxHeight - thumbHeight
        val boxHeightPx = constraints.maxHeight.toFloat().coerceAtLeast(1f)
        val thumbHeightPx = boxHeightPx * thumbFraction
        Box(
            Modifier
                .align(Alignment.CenterEnd)
                .width(20.dp)
                .fillMaxHeight()
                .pointerInput(total) {
                    detectVerticalDragGestures { change, drag ->
                        change.consume()
                        val trackPx = (boxHeightPx - thumbHeightPx).coerceAtLeast(1f)
                        val next = (ratio + drag.y / trackPx).coerceIn(0f, 1f)
                        val target = (next * (total - 1)).toInt().coerceIn(0, total - 1)
                        scope.launch { state.scrollToItem(target) }
                    }
                },
        ) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .offset { IntOffset(0, (trackHeight * ratio).roundToPx()) }
                    .width(4.dp)
                    .height(thumbHeight)
                    .background(color.copy(alpha = 0.4f), CircleShape),
            )
        }
    }
}

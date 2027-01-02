package com.sasa.box.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.sasa.box.R
import kotlinx.coroutines.CoroutineScope

/**
 * 手机形态底部常驻手柄：
 * - 44dp 视觉高度（外层 48dp 触控目标），胶囊提示可上拉 + 当前页标题；
 * - 点击打开底部抽屉，在非系统手势条区域向上拖动手势打开底部抽屉；
 * - 作为 Scaffold bottomBar 占据布局空间，不遮挡内容；
 * - navigationBarsPadding 放在手势区外层，系统手势条区域不参与识别。
 */
@Composable
internal fun BottomNavHandle(
    currentTitle: String,
    onOpen: () -> Unit,
    state: PullDrawerState,
    scope: CoroutineScope,
    drawerHeightPx: Float,
    openThresholdPx: Float,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val description = stringResource(R.string.nav_handle_desc, currentTitle)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(colors.surfaceContainer),
    ) {
        HorizontalDivider(color = colors.outlineVariant)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .height(48.dp)
                .pullDrawerGesture(
                    state = state,
                    scope = scope,
                    edge = DrawerEdge.BOTTOM,
                    drawerHeightPx = drawerHeightPx,
                    openThresholdPx = openThresholdPx,
                )
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = ripple(bounded = false),
                    onClick = onOpen,
                )
                .semantics { contentDescription = description }
                .testTag("nav_handle"),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(vertical = 2.dp),
            ) {
                Box(
                    Modifier
                        .width(36.dp)
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(colors.onSurfaceVariant.copy(alpha = 0.6f)),
                )
                Text(
                    text = currentTitle,
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

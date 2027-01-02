package com.sasa.box.ui

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sasa.box.kernel.plugin.PluginKind
import com.sasa.box.kernel.plugin.PluginManifest
import com.sasa.box.plugin.PluginBootstrap
import com.sasa.box.ui.calm.Calm
import com.sasa.box.ui.calm.CalmBadge
import com.sasa.box.ui.calm.CalmButton
import com.sasa.box.ui.calm.CalmButtonVariant
import com.sasa.box.ui.calm.CalmCard
import com.sasa.box.ui.calm.CalmDivider
import com.sasa.box.ui.calm.CalmEmptyState
import com.sasa.box.ui.calm.CalmErrorState
import com.sasa.box.ui.calm.CalmSectionHeader
import com.sasa.box.ui.calm.CalmSkeleton
import com.sasa.box.ui.calm.CalmSwitch
import com.sasa.box.ui.calm.CalmTone
import kotlin.math.abs

@Composable
internal fun BootStatus(state: PluginBootstrap.State) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        when (state) {
            PluginBootstrap.State.Initializing -> Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                CircularProgressIndicator(color = Calm.colors.accent)
                Text("正在装载 DockBox 内核…", color = Calm.colors.text2)
            }
            is PluginBootstrap.State.Failed -> CalmErrorState(
                title = androidx.compose.ui.res.stringResource(com.sasa.box.R.string.ui_kernel_start_failed),
                retryLabel = androidx.compose.ui.res.stringResource(com.sasa.box.R.string.ui_retry),
                message = state.message,
            )
            is PluginBootstrap.State.Ready -> Unit
        }
    }
}

@Composable
internal fun SectionTitle(text: String) {
    CalmSectionHeader(title = text)
}

@Composable
internal fun PluginCard(
    manifest: PluginManifest,
    warnings: List<String>,
    enabled: Boolean = true,
    onEnabledChange: ((Boolean) -> Unit)? = null,
    onUninstall: (() -> Unit)? = null,
    onManageSources: (() -> Unit)? = null,
) {
    val colors = Calm.colors
    CalmCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = manifest.name,
                style = MaterialTheme.typography.titleMedium,
                color = colors.text,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            PluginKindBadge(manifest.kind)
        }
        Column(Modifier.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = manifest.id,
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodySmall,
                color = colors.accent,
            )
            CalmDivider(Modifier.padding(vertical = 6.dp))
            MetaRow("版本", "v${manifest.version} · api ${manifest.apiVersion}")
            MetaRow("关系", manifest.parentId?.let { "$it / ${manifest.extensionPointId ?: "?"}" } ?: "root")
            MetaRow("引擎", manifest.engine)
            if (manifest.extensionPoints.isNotEmpty()) {
                MetaRow("扩展点", manifest.extensionPoints.joinToString { it.id })
            }
            manifest.description?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.text2,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            warnings.forEach { warning ->
                CalmBadge(text = warning, tone = CalmTone.Danger)
            }
            if (onEnabledChange != null) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (enabled) "已启用" else "已停用（源与扩展点隐藏）",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (enabled) colors.text2 else colors.danger,
                        modifier = Modifier.weight(1f),
                    )
                    CalmSwitch(checked = enabled, onCheckedChange = onEnabledChange)
                }
            }
            if (onUninstall != null || onManageSources != null) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    horizontalArrangement = Arrangement.End,
                ) {
                    if (onManageSources != null) {
                        CalmButton(
                            text = "源管理",
                            onClick = onManageSources,
                            variant = CalmButtonVariant.Ghost,
                        )
                    }
                    if (onUninstall != null) {
                        CalmButton(
                            text = "卸载",
                            onClick = onUninstall,
                            variant = CalmButtonVariant.Danger,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun PluginKindBadge(kind: PluginKind) {
    CalmBadge(
        text = kind.name,
        tone = if (kind == PluginKind.HOST) CalmTone.Accent else CalmTone.Neutral,
    )
}

@Composable
internal fun MetaRow(label: String, value: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = Calm.colors.text3,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            color = Calm.colors.text2,
        )
    }
}

@Composable
internal fun HeroCard(
    title: String,
    body: String,
    count: Int,
    countLabel: String = "个插件",
) {
    val colors = Calm.colors
    CalmCard(color = colors.surface) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.text,
                )
                Text(body, style = MaterialTheme.typography.bodyMedium, color = colors.text2)
            }
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.padding(start = 12.dp),
            ) {
                Text(
                    text = "$count",
                    style = MaterialTheme.typography.headlineSmall,
                    color = colors.accent,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = countLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.text3,
                )
            }
        }
    }
}

@Composable
internal fun HintCard(text: String) {
    CalmEmptyState(title = text)
}

@Composable
internal fun LoadingListSkeleton() {
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        repeat(4) {
            CalmSkeleton(Modifier.fillMaxWidth().height(72.dp))
        }
    }
}

internal fun parseAccentColor(hex: String?): Color? {
    val raw = hex?.trim()?.removePrefix("#") ?: return null
    if (raw.length != 6 && raw.length != 8) return null
    val value = raw.toLongOrNull(16) ?: return null
    return if (raw.length == 6) {
        Color((0xFF000000L or value).toInt())
    } else {
        Color(value.toInt())
    }
}

/**
 * 兜底模式：仅屏幕左右边缘 ~24dp 起手才切换 Dock 页（类似系统手势切换 App）。
 * 手势参数与 v0.2.2 完全一致，未改动。
 */
@Composable
internal fun EdgePageSwipeOverlay(
    currentPage: Int,
    pageCount: Int,
    onRequestPage: (Int) -> Unit,
) {
    if (pageCount <= 1) return
    val thresholdPx = with(LocalDensity.current) { 48.dp.toPx() }
    val latestRequest by rememberUpdatedState(onRequestPage)
    Box(Modifier.fillMaxSize()) {
        val sides = buildList {
            if (currentPage > 0) add(Alignment.CenterStart)
            if (currentPage < pageCount - 1) add(Alignment.CenterEnd)
        }
        sides.forEach { alignment ->
            Box(
                modifier = Modifier
                    .align(alignment)
                    .fillMaxHeight()
                    .width(EDGE_SWIPE_WIDTH)
                    .pointerInput(currentPage, pageCount) {
                        var total = 0f
                        detectHorizontalDragGestures(
                            onDragStart = { total = 0f },
                            onDragEnd = {
                                if (abs(total) > thresholdPx) {
                                    val delta = if (total > 0f) -1 else 1
                                    val target = (currentPage + delta)
                                        .coerceIn(0, pageCount - 1)
                                    if (target != currentPage) latestRequest(target)
                                }
                                total = 0f
                            },
                            onDragCancel = { total = 0f },
                        ) { change, dragAmount ->
                            total += dragAmount
                            change.consume()
                        }
                    },
            )
        }
    }
}

private val EDGE_SWIPE_WIDTH = 24.dp

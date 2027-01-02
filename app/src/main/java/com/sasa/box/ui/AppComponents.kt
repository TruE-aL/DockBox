package com.sasa.box.ui

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sasa.box.R
import com.sasa.box.kernel.plugin.PluginKind
import com.sasa.box.kernel.plugin.PluginManifest
import com.sasa.box.plugin.PluginBootstrap
import com.sasa.box.ui.common.EmptyState
import com.sasa.box.ui.common.ErrorState
import kotlin.math.abs

@Composable
internal fun BootStatus(state: PluginBootstrap.State) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        when (state) {
            PluginBootstrap.State.Initializing -> Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                Text("正在装载 DockBox 内核…", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            is PluginBootstrap.State.Failed -> ErrorState(
                message = state.message,
                title = stringResource(R.string.ui_kernel_start_failed),
                retryLabel = stringResource(R.string.ui_retry),
            )
            is PluginBootstrap.State.Ready -> Unit
        }
    }
}

@Composable
internal fun SectionTitle(text: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = text,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f),
        )
    }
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
    val colors = MaterialTheme.colorScheme
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = manifest.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.onSurface,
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
                    color = colors.primary,
                )
                HorizontalDivider(Modifier.padding(vertical = 6.dp))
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
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                warnings.forEach { warning ->
                    Surface(shape = CircleShape, color = colors.errorContainer) {
                        Text(
                            text = warning,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onErrorContainer,
                        )
                    }
                }
                if (onEnabledChange != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = if (enabled) "已启用" else "已停用（源与扩展点隐藏）",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (enabled) colors.onSurfaceVariant else colors.error,
                            modifier = Modifier.weight(1f),
                        )
                        Switch(checked = enabled, onCheckedChange = onEnabledChange)
                    }
                }
                if (onUninstall != null || onManageSources != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        if (onManageSources != null) {
                            TextButton(onClick = onManageSources) { Text("源管理") }
                        }
                        if (onUninstall != null) {
                            Button(
                                onClick = onUninstall,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = colors.error,
                                    contentColor = colors.onError,
                                ),
                            ) { Text("卸载") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun PluginKindBadge(kind: PluginKind) {
    val isHost = kind == PluginKind.HOST
    Surface(
        shape = CircleShape,
        color = if (isHost) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Text(
            text = kind.name,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            style = MaterialTheme.typography.labelSmall,
            color = if (isHost) {
                MaterialTheme.colorScheme.onPrimaryContainer
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
    }
}

@Composable
internal fun MetaRow(label: String, value: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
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
    val colors = MaterialTheme.colorScheme
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.onSurface,
                    )
                    Text(body, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                }
                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.padding(start = 12.dp),
                ) {
                    Text(
                        text = "$count",
                        style = MaterialTheme.typography.headlineSmall,
                        color = colors.primary,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = countLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
internal fun HintCard(text: String) {
    EmptyState(title = text)
}

@Composable
internal fun LoadingListSkeleton() {
    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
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

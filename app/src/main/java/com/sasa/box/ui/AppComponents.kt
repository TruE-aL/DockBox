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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sasa.box.kernel.plugin.PluginKind
import com.sasa.box.kernel.plugin.PluginManifest
import com.sasa.box.plugin.PluginBootstrap
import kotlin.math.abs

@Composable
internal fun BootStatus(state: PluginBootstrap.State) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        when (state) {
            PluginBootstrap.State.Initializing -> Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                CircularProgressIndicator()
                Text("正在装载 DockBox 内核…")
            }
            is PluginBootstrap.State.Failed -> Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(Icons.Default.Warning, contentDescription = null, modifier = Modifier.size(36.dp))
                Text("内核启动失败", style = MaterialTheme.typography.titleLarge)
                Text(
                    state.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            is PluginBootstrap.State.Ready -> Unit
        }
    }
}

@Composable
internal fun SectionTitle(text: String) {
    Text(text = text, style = MaterialTheme.typography.titleLarge)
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
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = manifest.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                PluginKindBadge(manifest.kind)
            }
            Text(
                text = manifest.id,
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            MetaRow("版本", "v${manifest.version} · api ${manifest.apiVersion}")
            MetaRow("关系", manifest.parentId?.let { "$it / ${manifest.extensionPointId ?: "?"}" } ?: "root")
            MetaRow("引擎", manifest.engine)
            if (manifest.extensionPoints.isNotEmpty()) {
                MetaRow("扩展点", manifest.extensionPoints.joinToString { it.id })
            }
            manifest.description?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium)
            }
            warnings.forEach { warning ->
                Text(
                    text = warning,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            if (onEnabledChange != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (enabled) "已启用" else "已停用（源与扩展点隐藏）",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (enabled) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.error
                        },
                        modifier = Modifier.weight(1f),
                    )
                    Switch(checked = enabled, onCheckedChange = onEnabledChange)
                }
            }
            if (onUninstall != null || onManageSources != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    if (onManageSources != null) {
                        TextButton(onClick = onManageSources) { Text("源管理") }
                    }
                    if (onUninstall != null) {
                        TextButton(onClick = onUninstall) {
                            Text("卸载", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun PluginKindBadge(kind: PluginKind) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (kind == PluginKind.HOST) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.secondaryContainer
        },
    ) {
        Text(
            text = kind.name,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            style = MaterialTheme.typography.labelMedium,
            fontFamily = FontFamily.Monospace,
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
    Card(
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
        ),
    ) {
        Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            Text(body, style = MaterialTheme.typography.bodyMedium)
            Text(
                text = "$count $countLabel",
                style = MaterialTheme.typography.labelMedium,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
internal fun HintCard(text: String) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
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

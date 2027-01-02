package com.sasa.box.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sasa.box.kernel.plugin.PluginKind
import com.sasa.box.kernel.plugin.PluginManifest
import com.sasa.box.plugin.PluginBootstrap
import com.sasa.box.runtime.python.PythonRuntimeProbe
import com.sasa.box.runtime.python.PythonRuntimeService
import com.sasa.box.ui.common.EmptyState

@Composable
private fun DashboardSectionHeader(
    title: String,
    countText: String? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (!countText.isNullOrBlank()) {
            Text(
                text = countText,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun PluginDashboard(
    ready: PluginBootstrap.State.Ready,
    manifests: List<PluginManifest>,
    importing: Boolean,
    onImport: () -> Unit,
    onUninstall: (PluginManifest) -> Unit,
    onSetEnabled: (PluginManifest, Boolean) -> Unit,
    onOpenSources: (PluginManifest) -> Unit,
) {
    val tree = remember(manifests) { buildTreeRows(manifests) }
    val runtimes = remember(ready.revision) { ready.kernel.runtimes() }
    val context = LocalContext.current
    var runtimeProbeTick by remember { mutableStateOf(0) }
    val pythonRuntimeStatus = remember(ready.revision, runtimeProbeTick) {
        PythonRuntimeProbe.inspect(context)
    }
    val colors = MaterialTheme.colorScheme

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            HeroCard(
                title = "把内容装进 Dock",
                body = "DockBox 只提供内核、插件树和扩展点。漫画、影视、小说、音乐都由 HOST 插件接入，能力由 ADDON 叠加。",
                count = manifests.size,
            )
        }
        item {
            Button(
                onClick = onImport,
                enabled = !importing,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (importing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = LocalContentColor.current,
                    )
                    Spacer(Modifier.width(8.dp))
                } else {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                }
                Text(if (importing) "正在导入…" else "导入 .sasap / .zip 插件包")
            }
        }
        if (ready.warnings.isNotEmpty()) {
            item {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    color = colors.errorContainer,
                    contentColor = colors.onErrorContainer,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Default.Warning, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "启动警告：" + ready.warnings.joinToString("；"),
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
        item { DashboardSectionHeader(title = "内置运行时服务", countText = "${runtimes.size}") }
        if (runtimes.isEmpty()) {
            item { EmptyState(title = "没有注册内置运行时服务", description = "插件运行所需的内置服务会显示在这里") }
        } else {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        runtimes.forEachIndexed { index, runtime ->
                            if (index > 0) HorizontalDivider(Modifier.padding(vertical = 10.dp))
                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = runtime.name,
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = colors.onSurface,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Surface(
                                        shape = CircleShape,
                                        color = if (runtime.builtin) {
                                            colors.surfaceVariant
                                        } else {
                                            colors.primaryContainer
                                        },
                                        contentColor = if (runtime.builtin) {
                                            colors.onSurfaceVariant
                                        } else {
                                            colors.onPrimaryContainer
                                        },
                                    ) {
                                        Text(
                                            text = if (runtime.builtin) "内置 · 不可卸载" else "可更新",
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1,
                                        )
                                    }
                                }
                                Text(
                                    text = "${runtime.id} · ${runtime.version}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = colors.onSurfaceVariant,
                                )
                                runtime.description?.takeIf { it.isNotBlank() }?.let { desc ->
                                    Text(
                                        text = desc,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.onSurfaceVariant,
                                    )
                                }
                                if (runtime.id == PythonRuntimeService.RUNTIME_ID) {
                                    Surface(
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = MaterialTheme.shapes.medium,
                                        color = colors.tertiaryContainer,
                                        contentColor = colors.onTertiaryContainer,
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Icon(Icons.Default.Warning, contentDescription = null)
                                            Spacer(Modifier.width(8.dp))
                                            Text(
                                                text = if (pythonRuntimeStatus.compatible) {
                                                    "外部组件：已安装 ${pythonRuntimeStatus.versionName ?: ""} (${pythonRuntimeStatus.versionCode})"
                                                } else {
                                                    "外部组件：${pythonRuntimeStatus.message}"
                                                },
                                                style = MaterialTheme.typography.bodySmall,
                                                modifier = Modifier.weight(1f),
                                            )
                                        }
                                    }
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        TextButton(onClick = { runtimeProbeTick += 1 }) {
                                            Text("重新检测")
                                        }
                                        if (!pythonRuntimeStatus.compatible) {
                                            FilledTonalButton(
                                                onClick = {
                                                    runCatching {
                                                        context.startActivity(
                                                            Intent(
                                                                Intent.ACTION_VIEW,
                                                                Uri.parse(DOCKBOX_RELEASE_URL),
                                                            ),
                                                        )
                                                    }
                                                },
                                            ) {
                                                Text("打开下载页")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        item { DashboardSectionHeader(title = "插件依赖树", countText = "${manifests.size}") }
        item {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    if (tree.isEmpty()) {
                        EmptyState(title = "还没有安装插件", description = "从市场安装或用右上角导入插件包")
                    } else {
                        tree.forEach { row -> TreeRowView(row) }
                    }
                }
            }
        }
        item { DashboardSectionHeader(title = "已安装插件", countText = "${manifests.size}") }
        if (manifests.isEmpty()) {
            item { EmptyState(title = "还没有安装任何插件") }
        } else {
            items(manifests, key = { it.id }) { manifest ->
                val enabled = ready.kernel.isEnabled(manifest.id)
                PluginCard(
                    manifest = manifest,
                    warnings = ready.warnings.filter { it.contains(manifest.id) },
                    enabled = enabled,
                    onEnabledChange = { checked -> onSetEnabled(manifest, checked) },
                    onUninstall = if (manifest.engine == "dex") {
                        { onUninstall(manifest) }
                    } else {
                        null
                    },
                    onManageSources = if (manifest.kind == PluginKind.HOST && enabled) {
                        { onOpenSources(manifest) }
                    } else {
                        null
                    },
                )
            }
        }
    }
}

internal data class TreeRow(
    val manifest: PluginManifest,
    val depth: Int,
    val prefix: String,
)

internal fun buildTreeRows(manifests: List<PluginManifest>): List<TreeRow> {
    if (manifests.isEmpty()) return emptyList()
    val ids = manifests.map { it.id }.toSet()
    val byParent = manifests.groupBy { it.parentId }
    val roots = manifests
        .filter { it.parentId == null || it.parentId !in ids }
        .sortedBy { it.id }

    val rows = mutableListOf<TreeRow>()

    fun walk(parent: PluginManifest, ancestorLast: List<Boolean>) {
        val children = byParent[parent.id].orEmpty().sortedBy { it.id }
        children.forEachIndexed { index, child ->
            val last = index == children.lastIndex
            val prefix = buildString {
                ancestorLast.forEach { wasLast -> append(if (wasLast) "   " else "│  ") }
                append(if (last) "└─ " else "├─ ")
            }
            rows += TreeRow(child, ancestorLast.size + 1, prefix)
            walk(child, ancestorLast + last)
        }
    }

    roots.forEachIndexed { index, root ->
        rows += TreeRow(root, 0, "")
        walk(root, listOf(index == roots.lastIndex))
    }
    return rows
}

@Composable
internal fun TreeRowView(row: TreeRow) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = row.prefix,
            fontFamily = FontFamily.Monospace,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = row.manifest.name,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = row.manifest.id +
                    (row.manifest.extensionPointId?.let { " · $it" } ?: ""),
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        PluginKindBadge(row.manifest.kind)
    }
}

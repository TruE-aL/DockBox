package com.sasa.box.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.unit.dp
import com.sasa.box.kernel.plugin.HostDockProvider
import com.sasa.box.kernel.plugin.PluginKind
import com.sasa.box.kernel.plugin.PluginManifest
import com.sasa.box.plugin.PluginBootstrap
import com.sasa.box.runtime.python.PythonRuntimeProbe
import com.sasa.box.runtime.python.PythonRuntimeService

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

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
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
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(Modifier.size(10.dp))
                    Text("正在导入…")
                } else {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Spacer(Modifier.size(10.dp))
                    Text("导入 .sasap / .zip 插件包")
                }
            }
        }
        if (ready.warnings.isNotEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                    ),
                    shape = RoundedCornerShape(18.dp),
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Warning, contentDescription = null)
                            Spacer(Modifier.size(8.dp))
                            Text("启动警告", fontWeight = FontWeight.SemiBold)
                        }
                        ready.warnings.forEach { warning ->
                            Text(warning, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
        item { SectionTitle("内置运行时服务") }
        if (runtimes.isEmpty()) {
            item { HintCard("没有注册内置运行时服务") }
        } else {
            item {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        runtimes.forEach { runtime ->
                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = runtime.name,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Text(
                                        text = if (runtime.builtin) "内置 · 不可卸载" else "可更新",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontFamily = FontFamily.Monospace,
                                    )
                                }
                                Text(
                                    text = "${runtime.id} · ${runtime.version}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                runtime.description?.takeIf { it.isNotBlank() }?.let { desc ->
                                    Text(
                                        text = desc,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (runtime.id == PythonRuntimeService.RUNTIME_ID) {
                                    Text(
                                        text = if (pythonRuntimeStatus.compatible) {
                                            "外部组件：已安装 ${pythonRuntimeStatus.versionName ?: ""} (${pythonRuntimeStatus.versionCode})"
                                        } else {
                                            "外部组件：${pythonRuntimeStatus.message}"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (pythonRuntimeStatus.compatible) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.error
                                        },
                                    )
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        TextButton(onClick = { runtimeProbeTick += 1 }) {
                                            Text("重新检测")
                                        }
                                        if (!pythonRuntimeStatus.compatible) {
                                            TextButton(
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
                                            ) { Text("打开下载页") }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        item { SectionTitle("插件依赖树") }
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                ),
            ) {
                if (tree.isEmpty()) {
                    Box(
                        Modifier.fillMaxWidth().padding(24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "还没有安装插件",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    Column(Modifier.padding(vertical = 12.dp, horizontal = 12.dp)) {
                        tree.forEach { row -> TreeRowView(row) }
                    }
                }
            }
        }
        item { SectionTitle("已安装插件") }
        if (manifests.isEmpty()) {
            item { HintCard("还没有安装任何插件") }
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
                    // 自定义 Dock 会隐藏默认四 Tab，宿主在控制台提供源管理兜底入口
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
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = row.prefix,
            fontFamily = FontFamily.Monospace,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Column(Modifier.weight(1f)) {
            Text(
                text = row.manifest.name,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = row.manifest.id +
                    (row.manifest.extensionPointId?.let { " · $it" } ?: ""),
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        PluginKindBadge(row.manifest.kind)
    }
}

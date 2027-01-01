package com.sasa.box.ui.content

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.sasa.box.kernel.source.ContentSource

@Composable
internal fun SourceUrlImportDialog(
    engine: String,
    value: String,
    importing: Boolean,
    onValueChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val isMihon = engine == "mihon"
    val isVenera = engine == "venera"
    AlertDialog(
        onDismissRequest = { if (!importing) onDismiss() },
        title = {
            Text(
                when {
                    isMihon -> "从网络导入 Mihon 源"
                    isVenera -> "从网络导入 Venera 源"
                    else -> "从网络导入书源"
                },
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = value,
                    onValueChange = onValueChange,
                    modifier = Modifier.fillMaxWidth(),
                    label = {
                        Text(
                            when {
                                isMihon -> "APK 下载地址"
                                isVenera -> "JS 脚本地址"
                                else -> "书源订阅地址"
                            },
                        )
                    },
                    placeholder = {
                        Text(
                            when {
                                isMihon -> "https://example.com/source.apk"
                                isVenera -> "https://example.com/copy_manga.js"
                                else -> "https://example.com/sources.json"
                            },
                        )
                    },
                    singleLine = true,
                )
                Text(
                    text = when {
                        isMihon -> "APK 会下载到应用私有目录，下载完成后立即加载；需要 arm64 可用且兼容当前 Mihon 兼容层。"
                        isVenera -> "下载 Venera ComicSource JS 脚本并导入；脚本会保存到应用私有目录，离线也能恢复。"
                        else -> "从该地址拉取书源 JSON 并导入。"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = value.isNotBlank() && !importing,
                onClick = onConfirm,
            ) { Text("下载并导入") }
        },
        dismissButton = {
            TextButton(enabled = !importing, onClick = onDismiss) { Text("取消") }
        },
    )
}

@Composable
internal fun SourceTextImportDialog(
    engine: String,
    value: String,
    importing: Boolean,
    onValueChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("导入源") },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier.fillMaxWidth(),
                label = { Text(if (engine == "hipy") "源地址 / 内联代码" else "源配置") },
                minLines = 2,
                maxLines = 6,
            )
        },
        confirmButton = {
            TextButton(
                enabled = value.isNotBlank() && !importing,
                onClick = onConfirm,
            ) { Text("导入") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

@Composable
internal fun SourceRepoDialog(
    repo: SourceRepository.RemoteExtensionRepo?,
    defaultRepo: com.sasa.box.kernel.source.SourceRepository?,
    loading: Boolean,
    error: String?,
    query: String,
    onQueryChange: (String) -> Unit,
    customUrl: String,
    onCustomUrlChange: (String) -> Unit,
    installingUrl: String?,
    sources: List<ContentSource>,
    onReloadDefault: () -> Unit,
    onLoadCustom: () -> Unit,
    onInstall: (SourceRepository.RemoteExtension) -> Unit,
    onClose: () -> Unit,
) {
    val normalized = query.trim().lowercase()
    val filtered = when {
        repo == null -> emptyList()
        normalized.isEmpty() -> repo.entries
        else -> repo.entries.filter { entry ->
            entry.name.lowercase().contains(normalized) ||
                entry.lang.lowercase().contains(normalized) ||
                entry.description.lowercase().contains(normalized) ||
                entry.sources.any { it.lowercase().contains(normalized) }
        }
    }

    Dialog(onDismissRequest = { if (installingUrl == null && !loading) onClose() }) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "漫画源仓库",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                if (defaultRepo != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = "内置：${defaultRepo.name}",
                                style = MaterialTheme.typography.bodySmall,
                            )
                            Text(
                                text = defaultRepo.description.orEmpty(),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        TextButton(
                            enabled = !loading && installingUrl == null,
                            onClick = onReloadDefault,
                        ) { Text("重载") }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = customUrl,
                        onValueChange = onCustomUrlChange,
                        modifier = Modifier.weight(1f),
                        label = { Text("自定义仓库地址") },
                        placeholder = { Text("https://.../index.min.json") },
                        singleLine = true,
                    )
                    TextButton(
                        enabled = !loading && customUrl.isNotBlank(),
                        onClick = onLoadCustom,
                    ) { Text("加载") }
                }
                if (loading) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text("正在加载仓库索引…", style = MaterialTheme.typography.bodySmall)
                    }
                }
                error?.let { message ->
                    Text(
                        text = "加载失败：$message",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                if (repo != null && repo.entries.isNotEmpty()) {
                    Text(
                        text = "${repo.name} · 共 ${repo.entries.size} 个源，匹配 ${filtered.size} 个",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("搜索源名称 / 语言 / 描述") },
                        singleLine = true,
                    )
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().height(320.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(
                            items = filtered,
                            key = { entry ->
                                "${entry.engine}:${entry.packageName.ifBlank { entry.apkUrl }}"
                            },
                        ) { entry ->
                            val installingEntry = installingUrl == entry.apkUrl
                            val installed = sources.any { src ->
                                if (src.meta.engine != entry.engine) {
                                    false
                                } else if (entry.engine == "venera") {
                                    src.meta.extra["sourceKey"] == entry.packageName ||
                                        src.name == entry.name
                                } else {
                                    src.name == entry.name || src.name in entry.sources
                                }
                            }
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            text = entry.name,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = buildString {
                                                append(
                                                    entry.lang.ifBlank {
                                                        if (entry.engine == "venera") "Venera" else "?"
                                                    },
                                                )
                                                if (entry.version.isNotBlank()) append(" · v${entry.version}")
                                                if (entry.nsfw) append(" · NSFW")
                                                if (entry.engine == "venera" && entry.description.isNotBlank()) {
                                                    append(" · ${entry.description}")
                                                } else if (entry.sources.isNotEmpty()) {
                                                    append(" · ${entry.sources.take(2).joinToString("/")}")
                                                }
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    TextButton(
                                        enabled = installingUrl == null && !installed,
                                        onClick = { onInstall(entry) },
                                    ) {
                                        Text(
                                            when {
                                                installingEntry -> "安装中…"
                                                installed -> "已安装"
                                                else -> "安装"
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else if (!loading && error == null && repo != null) {
                    Text(
                        text = "仓库里没有可安装的源",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(
                        enabled = installingUrl == null && !loading,
                        onClick = onClose,
                    ) { Text("关闭") }
                }
            }
        }
    }
}

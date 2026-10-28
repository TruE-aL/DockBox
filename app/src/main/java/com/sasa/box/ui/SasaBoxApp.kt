package com.sasa.box.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sasa.box.kernel.SasaKernel
import com.sasa.box.kernel.model.ContentType
import com.sasa.box.plugin.PluginBootstrap

/**
 * sasaBox 主界面。
 *
 * 设计上沿用 AVBox 的形态：
 * - 底部导航栏切换内容模块
 * - 模块内容在 Compose 内部状态切换（不用 NavHost，与 AVBox 一致）
 * - 导航项由已安装的主插件动态生成，装了什么模块就显示什么标签
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SasaBoxApp() {
    val kernel = PluginBootstrap.kernel()
    val hosts = remember(kernel) { kernel?.installed().orEmpty() }

    // 导航项 = 已安装的主插件
    val tabs = remember(hosts) {
        hosts.filter { it.contentType != null }
            .map { manifest ->
                TabItem(
                    id = manifest.id,
                    title = manifest.name,
                    icon = iconFor(manifest.contentType!!),
                    contentType = manifest.contentType,
                )
            }
    }

    // 没有任何模块时的兜底项
    val effectiveTabs = if (tabs.isEmpty()) {
        listOf(
            TabItem("host.video", "影视", Icons.Default.Movie, ContentType.VIDEO),
            TabItem("host.comic", "漫画", Icons.Default.MenuBook, ContentType.COMIC),
            TabItem("host.novel", "小说", Icons.Default.MenuBook, ContentType.NOVEL),
            TabItem("host.music", "音乐", Icons.Default.MusicNote, ContentType.MUSIC),
        )
    } else {
        tabs
    }

    var selected by remember { mutableIntStateOf(0) }
    val current = effectiveTabs[selected.coerceIn(0, effectiveTabs.lastIndex)]

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = current.title,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                },
            )
        },
        bottomBar = {
            NavigationBar {
                effectiveTabs.forEachIndexed { index, tab ->
                    NavigationBarItem(
                        selected = index == selected,
                        onClick = { selected = index },
                        icon = { Icon(tab.icon, contentDescription = tab.title) },
                        label = { Text(tab.title) },
                    )
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            ModulePlaceholder(kernel, current)
        }
    }
}

/** 模块内容占位。后续由各模块插件提供真实界面 */
@Composable
private fun ModulePlaceholder(kernel: SasaKernel?, tab: TabItem) {
    val sources = remember(kernel, tab.contentType) {
        kernel?.sourcesOf(tab.contentType).orEmpty()
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text(
                text = "已安装插件",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }

        if (kernel == null) {
            item { HintCard("内核尚未初始化") }
        } else {
            val plugins = kernel.installed()
            if (plugins.isEmpty()) {
                item { HintCard("还没有安装任何插件") }
            } else {
                items(plugins) { m ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        ),
                    ) {
                        Column(Modifier.padding(16.dp)) {
                            Text(m.name, fontWeight = FontWeight.Medium)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "${m.id} · v${m.version} · ${m.kind}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            m.description?.let {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = it,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }

            item {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "内容源",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            if (sources.isEmpty()) {
                item { HintCard("这个模块还没有导入源") }
            } else {
                items(sources) { s ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainer,
                        ),
                    ) {
                        Column(Modifier.padding(16.dp)) {
                            Text(s.name, fontWeight = FontWeight.Medium)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = s.meta.engine + " · " + s.capabilities.size + " 项能力",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HintCard(text: String) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
        ),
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

private fun iconFor(type: ContentType): ImageVector = when (type) {
    ContentType.VIDEO, ContentType.LIVE -> Icons.Default.Movie
    ContentType.COMIC, ContentType.NOVEL -> Icons.Default.MenuBook
    ContentType.MUSIC -> Icons.Default.MusicNote
}

private data class TabItem(
    val id: String,
    val title: String,
    val icon: ImageVector,
    val contentType: ContentType,
)
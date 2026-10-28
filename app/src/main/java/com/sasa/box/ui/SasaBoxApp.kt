package com.sasa.box.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sasa.box.kernel.SasaKernel
import com.sasa.box.kernel.model.ContentType
import com.sasa.box.kernel.plugin.PluginKind
import com.sasa.box.kernel.plugin.PluginManifest
import com.sasa.box.plugin.PluginBootstrap
import kotlinx.coroutines.launch

/**
 * DockBox 主界面。
 *
 * 导航由已安装的 HOST 插件动态生成，末尾固定保留插件控制台。
 * 宽屏使用 NavigationRail，手机使用底部 NavigationBar。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SasaBoxApp() {
    val state by PluginBootstrap.state.collectAsStateWithLifecycle()
    val ready = state as? PluginBootstrap.State.Ready
    val manifests = remember(ready?.revision) {
        ready?.kernel?.installed().orEmpty()
    }
    val context = androidx.compose.ui.platform.LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var selectedTabId by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingImport by remember { mutableStateOf<Uri?>(null) }
    var importing by remember { mutableStateOf(false) }
    var pendingUninstall by remember { mutableStateOf<PluginManifest?>(null) }
    var uninstalling by remember { mutableStateOf(false) }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) pendingImport = uri
    }

    val tabs = remember(manifests) {
        manifests.mapNotNull { manifest ->
            val type = manifest.contentType ?: return@mapNotNull null
            if (manifest.kind != PluginKind.HOST) return@mapNotNull null
            DockTab(
                id = manifest.id,
                title = manifest.name,
                icon = iconFor(type),
                contentType = type,
            )
        } + DockTab(
            id = DOCK_TAB_ID,
            title = "插件",
            icon = Icons.Default.Settings,
            contentType = null,
        )
    }
    val current = tabs.firstOrNull { it.id == selectedTabId } ?: tabs.first()

    val openImport = {
        if (ready != null && !importing) importLauncher.launch(arrayOf("*/*"))
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 760.dp
        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "DOCK",
                                color = MaterialTheme.colorScheme.primary,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Black,
                            )
                            Text(
                                text = "BOX",
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Light,
                            )
                            Spacer(Modifier.size(12.dp))
                            Text(
                                text = current.title,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                    actions = {
                        IconButton(onClick = openImport, enabled = ready != null && !importing) {
                            if (importing) {
                                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Default.Add, contentDescription = "导入插件包")
                            }
                        }
                    },
                )
            },
            bottomBar = {
                if (!wide) {
                    NavigationBar {
                        tabs.forEach { tab ->
                            NavigationBarItem(
                                selected = tab.id == current.id,
                                onClick = { selectedTabId = tab.id },
                                icon = { Icon(tab.icon, contentDescription = tab.title) },
                                label = { Text(tab.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            )
                        }
                    }
                }
            },
        ) { padding ->
            Row(Modifier.fillMaxSize().padding(padding)) {
                if (wide) {
                    NavigationRail {
                        tabs.forEach { tab ->
                            NavigationRailItem(
                                selected = tab.id == current.id,
                                onClick = { selectedTabId = tab.id },
                                icon = { Icon(tab.icon, contentDescription = tab.title) },
                                label = { Text(tab.title) },
                            )
                        }
                    }
                }
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    when {
                        ready == null -> BootStatus(state)
                        current.contentType == null -> PluginDashboard(
                            ready = ready,
                            manifests = manifests,
                            importing = importing,
                            onImport = openImport,
                            onUninstall = { pendingUninstall = it },
                        )
                        else -> HostModule(
                            kernel = ready.kernel,
                            tab = current,
                            revision = ready.revision,
                            warnings = ready.warnings,
                        )
                    }
                }
            }
        }
    }

    pendingImport?.let { uri ->
        AlertDialog(
            onDismissRequest = { if (!importing) pendingImport = null },
            icon = { Icon(Icons.Default.Warning, contentDescription = null) },
            title = { Text("导入外部插件？") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("插件包中的 DEX 代码会在 DockBox 进程内执行，拥有与宿主相同的应用权限。只导入你信任的来源。")
                    Text(
                        text = uri.lastPathSegment ?: "所选文件",
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text("导入不会覆盖同 id 的现有插件。")
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !importing,
                    onClick = {
                        pendingImport = null
                        importing = true
                        scope.launch {
                            val outcome = runCatching {
                                PluginBootstrap.importPackage(context.applicationContext, uri)
                            }.getOrElse {
                                PluginBootstrap.ImportOutcome(
                                    false,
                                    it.message ?: it.javaClass.simpleName,
                                )
                            }
                            importing = false
                            snackbarHostState.showSnackbar(outcome.message)
                        }
                    },
                ) { Text(if (importing) "导入中…" else "继续导入") }
            },
            dismissButton = {
                TextButton(onClick = { pendingImport = null }, enabled = !importing) {
                    Text("取消")
                }
            },
        )
    }

    pendingUninstall?.let { manifest ->
        AlertDialog(
            onDismissRequest = { if (!uninstalling) pendingUninstall = null },
            title = { Text("卸载 ${manifest.name}？") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("会级联卸载挂在它下面的子插件，并删除插件目录。之后可以重新导入。")
                    Text(
                        text = manifest.id,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !uninstalling,
                    onClick = {
                        pendingUninstall = null
                        uninstalling = true
                        scope.launch {
                            val outcome = runCatching {
                                PluginBootstrap.uninstallPlugin(context.applicationContext, manifest.id)
                            }.getOrElse {
                                PluginBootstrap.ImportOutcome(
                                    false,
                                    it.message ?: it.javaClass.simpleName,
                                )
                            }
                            uninstalling = false
                            snackbarHostState.showSnackbar(outcome.message)
                        }
                    },
                ) { Text(if (uninstalling) "卸载中…" else "卸载") }
            },
            dismissButton = {
                TextButton(onClick = { pendingUninstall = null }, enabled = !uninstalling) {
                    Text("取消")
                }
            },
        )
    }
}

@Composable
private fun BootStatus(state: PluginBootstrap.State) {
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
private fun PluginDashboard(
    ready: PluginBootstrap.State.Ready,
    manifests: List<PluginManifest>,
    importing: Boolean,
    onImport: () -> Unit,
    onUninstall: (PluginManifest) -> Unit,
) {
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
        item {
            Text(
                text = "已安装插件",
                style = MaterialTheme.typography.titleLarge,
                fontFamily = FontFamily.Serif,
            )
        }
        if (manifests.isEmpty()) {
            item { HintCard("还没有安装任何插件") }
        } else {
            items(manifests) { manifest ->
                PluginCard(
                    manifest = manifest,
                    warnings = ready.warnings.filter { it.contains(manifest.id) },
                    onUninstall = if (manifest.engine == "dex") {
                        { onUninstall(manifest) }
                    } else {
                        null
                    },
                )
            }
        }
    }
}

@Composable
private fun HostModule(
    kernel: SasaKernel,
    tab: DockTab,
    revision: Long,
    warnings: List<String>,
) {
    val contentType = tab.contentType ?: return
    val sources = remember(kernel, contentType, revision) {
        kernel.sourcesOf(contentType)
    }
    val host = remember(kernel, tab.id, revision) {
        kernel.manifest(tab.id)
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            HeroCard(
                title = host?.name ?: tab.title,
                body = host?.description ?: "这个模块还没有提供描述。",
                count = sources.size,
                countLabel = "个内容源",
            )
        }
        val hostWarnings = warnings.filter { it.contains(tab.id) }
        if (hostWarnings.isNotEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                    ),
                    shape = RoundedCornerShape(18.dp),
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("模块警告", fontWeight = FontWeight.SemiBold)
                        hostWarnings.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
                    }
                }
            }
        }
        item {
            Text(
                text = "内容源",
                style = MaterialTheme.typography.titleLarge,
                fontFamily = FontFamily.Serif,
            )
        }
        if (sources.isEmpty()) {
            item { HintCard("这个模块还没有导入源。后续源导入会由 HOST 插件提供。") }
        } else {
            items(sources) { source ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Text(source.name, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "${source.meta.engine} · ${source.capabilities.size} 项能力",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PluginCard(
    manifest: PluginManifest,
    warnings: List<String>,
    onUninstall: (() -> Unit)? = null,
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
            if (onUninstall != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(onClick = onUninstall) {
                        Text("卸载", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
}

@Composable
private fun PluginKindBadge(kind: PluginKind) {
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
private fun MetaRow(label: String, value: String) {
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
private fun HeroCard(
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
                fontFamily = FontFamily.Serif,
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
private fun HintCard(text: String) {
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

private fun iconFor(type: ContentType): ImageVector = when (type) {
    ContentType.VIDEO, ContentType.LIVE -> Icons.Default.Movie
    ContentType.COMIC, ContentType.NOVEL -> Icons.Default.MenuBook
    ContentType.MUSIC -> Icons.Default.MusicNote
}

private data class DockTab(
    val id: String,
    val title: String,
    val icon: ImageVector,
    val contentType: ContentType?,
)

private const val DOCK_TAB_ID = "__dock"

package com.sasa.box.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.sasa.box.kernel.SasaKernel
import com.sasa.box.kernel.model.ContentType
import com.sasa.box.kernel.plugin.HostCustomScreen
import com.sasa.box.kernel.plugin.HostDockProvider
import com.sasa.box.kernel.plugin.HostDockViewLifecycle
import com.sasa.box.kernel.plugin.HostUiProvider
import com.sasa.box.kernel.plugin.PluginContext
import com.sasa.box.kernel.plugin.PluginManifest
import com.sasa.box.plugin.HostViewPolicy
import com.sasa.box.ui.content.HostDiscoverTab
import com.sasa.box.ui.content.HostSearchTab
import com.sasa.box.ui.content.HostSourcesTab

internal const val BASE_HOST_TABS = 4

internal data class HostSubTabDef(val title: String, val icon: ImageVector)

internal fun hostSubTabs(
    type: ContentType,
    customScreens: List<HostCustomScreen> = emptyList(),
): List<HostSubTabDef> {
    val sourceLabel = sourceLabel(type)
    return listOf(
        HostSubTabDef("发现", Icons.Default.Explore),
        HostSubTabDef("搜索", Icons.Default.Search),
        HostSubTabDef(sourceLabel, Icons.Default.MenuBook),
        HostSubTabDef("设置", Icons.Default.Settings),
    ) + customScreens.map { screen ->
        HostSubTabDef(screen.title, Icons.Default.Extension)
    }
}

@Composable
internal fun HostModule(
    kernel: SasaKernel,
    destination: Destination,
    subTab: Int,
    revision: Long,
    warnings: List<String>,
    onUninstall: (PluginManifest) -> Unit,
    onSelectSubTab: (Int) -> Unit,
) {
    val contentType = destination.contentType ?: return
    val hostId = destination.hostId ?: return
    val context = LocalContext.current
    val host = remember(kernel, hostId, revision) { kernel.manifest(hostId) }

    // 可选：插件提供整页自定义 Dock（返回 null 或异常回退默认骨架）
    val dockView = remember(kernel, hostId, revision) {
        val provider = kernel.plugin(hostId) as? HostDockProvider ?: return@remember null
        val created = runCatching { provider.createDockView(context, kernel.pluginContext) }
            .onFailure { error ->
                kernel.pluginContext.log(
                    hostId,
                    "HostDockProvider 创建失败，回退默认骨架：${error.message ?: error.javaClass.simpleName}",
                )
            }
            .getOrNull() ?: return@remember null
        val blocked = HostViewPolicy.webViewBlockedReason(
            kernel.manifest(hostId),
            containsWebView(created),
        )
        if (blocked != null) {
            kernel.pluginContext.log(hostId, blocked)
            null
        } else {
            created
        }
    }
    if (dockView != null) {
        AndroidView(
            factory = { dockView },
            onRelease = { view ->
                runCatching { (view as? HostDockViewLifecycle)?.onRelease() }
                    .onFailure { error ->
                        kernel.pluginContext.log(
                            hostId,
                            "自定义 Dock 释放失败：${error.message ?: error.javaClass.simpleName}",
                        )
                    }
            },
            modifier = Modifier.fillMaxSize(),
        )
        return
    }

    val customScreens = remember(kernel, hostId, revision) {
        (kernel.plugin(hostId) as? HostUiProvider)?.customScreens().orEmpty()
    }
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f)) {
            val customIndex = subTab - BASE_HOST_TABS
            if (customIndex in customScreens.indices) {
                HostCustomScreenView(customScreens[customIndex], kernel.pluginContext, hostId, host)
                return@Box
            }
            val effectiveSubTab = if (subTab >= BASE_HOST_TABS) 0 else subTab
            when (effectiveSubTab) {
                0 -> HostDiscoverTab(
                    kernel = kernel,
                    hostId = hostId,
                    hostName = host?.uiHint?.title?.takeIf { it.isNotBlank() }
                        ?: host?.name ?: destination.title,
                    hostDescription = host?.description,
                    contentType = contentType,
                    revision = revision,
                    onOpenSources = { onSelectSubTab(2) },
                )
                1 -> HostSearchTab(
                    kernel = kernel,
                    hostId = hostId,
                    hostName = host?.uiHint?.title?.takeIf { it.isNotBlank() }
                        ?: host?.name ?: destination.title,
                    hostDescription = host?.description,
                    contentType = contentType,
                    revision = revision,
                    onOpenSources = { onSelectSubTab(2) },
                )
                2 -> HostSourcesTab(
                    kernel = kernel,
                    hostId = hostId,
                    contentType = contentType,
                    revision = revision,
                    onOpenDiscover = { onSelectSubTab(0) },
                )
                else -> HostSettingsTab(
                    kernel = kernel,
                    host = host,
                    destination = destination,
                    revision = revision,
                    warnings = warnings.filter { it.contains(hostId) },
                    onUninstall = onUninstall,
                )
            }
        }
        HostBottomBar(
            kernel = kernel,
            hostId = hostId,
            revision = revision,
            contentType = contentType,
            selected = subTab,
            accentColor = destination.accentColor,
            onSelect = onSelectSubTab,
        )
    }
}

@Composable
private fun HostBottomBar(
    kernel: SasaKernel,
    hostId: String?,
    revision: Long,
    contentType: ContentType?,
    selected: Int,
    accentColor: String?,
    onSelect: (Int) -> Unit,
) {
    val customScreens = remember(kernel, hostId, revision) {
        hostId?.let { id -> (kernel.plugin(id) as? HostUiProvider)?.customScreens().orEmpty() }
            .orEmpty()
    }
    val tabs = remember(contentType, customScreens) {
        hostSubTabs(contentType ?: ContentType.COMIC, customScreens)
    }
    val safeSelected = selected.coerceIn(0, (tabs.size - 1).coerceAtLeast(0))
    val accent = parseAccentColor(accentColor)
    NavigationBar {
        tabs.forEachIndexed { index, tab ->
            NavigationBarItem(
                selected = index == safeSelected,
                onClick = { onSelect(index) },
                icon = { Icon(tab.icon, contentDescription = tab.title) },
                label = { Text(tab.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                colors = if (accent != null) {
                    NavigationBarItemDefaults.colors(
                        selectedIconColor = accent,
                        selectedTextColor = accent,
                        indicatorColor = accent.copy(alpha = 0.18f),
                    )
                } else {
                    NavigationBarItemDefaults.colors()
                },
            )
        }
    }
}

@Composable
private fun HostCustomScreenView(
    screen: HostCustomScreen,
    pluginContext: PluginContext,
    hostId: String,
    host: PluginManifest?,
) {
    AndroidView(
        factory = { context ->
            val view = runCatching { screen.createView(context, pluginContext) }
                .getOrElse { error ->
                    android.widget.TextView(context).apply {
                        text = "自定义界面创建失败：${error.message ?: error.javaClass.simpleName}"
                        setPadding(48, 48, 48, 48)
                    }
                }
            val blocked = HostViewPolicy.webViewBlockedReason(host, containsWebView(view))
            if (blocked != null) {
                pluginContext.log(hostId, blocked)
                android.widget.TextView(context).apply {
                    text = blocked
                    setPadding(48, 48, 48, 48)
                }
            } else {
                view
            }
        },
        onRelease = { view ->
            runCatching { (view as? HostDockViewLifecycle)?.onRelease() }
                .onFailure { error ->
                    pluginContext.log(
                        hostId,
                        "自定义页面 ${screen.id} 释放失败：${error.message ?: error.javaClass.simpleName}",
                    )
                }
        },
        modifier = Modifier.fillMaxSize(),
    )
}

private fun containsWebView(view: android.view.View?): Boolean {
    if (view == null) return false
    if (view is android.webkit.WebView) return true
    if (view is android.view.ViewGroup) {
        for (i in 0 until view.childCount) {
            if (containsWebView(view.getChildAt(i))) return true
        }
    }
    return false
}

@Composable
private fun HostSettingsTab(
    kernel: SasaKernel,
    host: PluginManifest?,
    destination: Destination,
    revision: Long,
    warnings: List<String>,
    onUninstall: (PluginManifest) -> Unit,
) {
    val children = remember(kernel, destination.hostId, revision) {
        destination.hostId?.let { kernel.childrenOf(it) }.orEmpty()
    }
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { SectionTitle("插件信息") }
        item {
            if (host == null) {
                HintCard("找不到插件清单")
            } else {
                PluginCard(
                    manifest = host,
                    warnings = warnings,
                    onUninstall = if (host.engine == "dex") {
                        { onUninstall(host) }
                    } else {
                        null
                    },
                )
            }
        }
        item { SectionTitle("挂载的子插件") }
        if (children.isEmpty()) {
            item { HintCard("没有子插件挂在这个主插件上") }
        } else {
            items(children, key = { it }) { id ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                ) {
                    Text(
                        text = id,
                        modifier = Modifier.padding(16.dp),
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
    }
}

package com.sasa.box.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sasa.box.R
import com.sasa.box.market.MarketEntry
import com.sasa.box.market.MarketPlugin
import java.util.Locale

@Composable
internal fun MarketMessageCard(text: String, isError: Boolean) {
    val colors = MaterialTheme.colorScheme
    Surface(
        color = if (isError) colors.errorContainer else colors.tertiaryContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Default.Warning, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
internal fun MarketEntryCard(
    entry: MarketEntry,
    busy: Boolean,
    showUpdateAction: Boolean,
    onInstall: (MarketPlugin) -> Unit,
    onOpenDetail: () -> Unit,
) {
    val plugin = entry.plugin
    val context = LocalContext.current
    val language = remember { Locale.getDefault().language }
    val colors = MaterialTheme.colorScheme
    val unsigned = plugin.signature.isNullOrBlank()
    val known = plugin.kind == "HOST" || plugin.kind == "ADDON"
    Card(
        onClick = onOpenDetail,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = if (unsigned) colors.tertiaryContainer else colors.primaryContainer,
                    modifier = Modifier.size(40.dp),
                ) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.Extension,
                            contentDescription = null,
                            tint = if (unsigned) colors.onTertiaryContainer else colors.onPrimaryContainer,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = plugin.displayTitle(language),
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.onSurface,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "${plugin.author ?: "DockBox"} · ${plugin.id} · v${plugin.version}",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = colors.onSurfaceVariant,
                    )
                }
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (known) {
                        Surface(shape = CircleShape, color = colors.primaryContainer) {
                            Text(
                                text = plugin.kind,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onPrimaryContainer,
                            )
                        }
                    }
                    Surface(
                        shape = CircleShape,
                        color = if (unsigned) colors.errorContainer else colors.tertiaryContainer,
                    ) {
                        Text(
                            text = stringResource(
                                if (unsigned) R.string.market_badge_unsigned else R.string.market_badge_signed,
                            ),
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (unsigned) colors.onErrorContainer else colors.onTertiaryContainer,
                        )
                    }
                }
            }
            val summary = plugin.localizedBenefit(language)
            if (!summary.isNullOrBlank()) {
                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            entry.installedVersion?.let { installedVersion ->
                Spacer(Modifier.width(8.dp))
                Surface(
                    shape = CircleShape,
                    color = if (entry.hasUpdate) colors.tertiaryContainer else colors.surfaceVariant,
                    modifier = Modifier.padding(top = 6.dp),
                ) {
                    Text(
                        text = if (entry.hasUpdate) {
                            stringResource(R.string.market_update_available, installedVersion, plugin.version)
                        } else {
                            stringResource(R.string.market_installed_version, installedVersion)
                        },
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (entry.hasUpdate) colors.onTertiaryContainer else colors.onSurfaceVariant,
                    )
                }
            }
            entry.incompatibleReason?.let { reason ->
                Surface(
                    color = colors.tertiaryContainer,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.padding(top = 8.dp).fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Default.Warning, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = reason,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
            if (plugin.permissions.isNotEmpty()) {
                Text(
                    text = context.getString(R.string.market_permissions_prefix) +
                        plugin.permissions.joinToString("、") { permissionInfo(context, it).title },
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                when {
                    !known -> Surface(shape = CircleShape, color = colors.surfaceVariant) {
                        Text(
                            text = stringResource(R.string.market_action_index_missing),
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant,
                        )
                    }
                    !entry.compatible -> Surface(shape = CircleShape, color = colors.errorContainer) {
                        Text(
                            text = stringResource(R.string.market_action_not_compatible),
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onErrorContainer,
                        )
                    }
                    showUpdateAction && entry.installed && entry.hasUpdate -> Button(
                        onClick = { onInstall(plugin) },
                        enabled = !busy,
                    ) {
                        Text(stringResource(R.string.market_action_update))
                    }
                    showUpdateAction && entry.installed -> Surface(
                        shape = CircleShape,
                        color = colors.tertiaryContainer,
                    ) {
                        Text(
                            text = stringResource(R.string.market_action_installed_latest),
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onTertiaryContainer,
                        )
                    }
                    entry.installed && !entry.hasUpdate -> OutlinedButton(
                        onClick = { onInstall(plugin) },
                        enabled = !busy,
                    ) {
                        Text(stringResource(R.string.market_action_reinstall))
                    }
                    entry.hasUpdate -> Button(
                        onClick = { onInstall(plugin) },
                        enabled = !busy,
                    ) {
                        Text(stringResource(R.string.market_action_update))
                    }
                    else -> Button(
                        onClick = { onInstall(plugin) },
                        enabled = !busy,
                    ) {
                        Text(stringResource(R.string.market_action_install))
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PluginDetailSheet(
    entry: MarketEntry,
    busy: Boolean,
    onDismiss: () -> Unit,
    onInstall: (MarketPlugin) -> Unit,
) {
    val plugin = entry.plugin
    val context = LocalContext.current
    val language = remember { Locale.getDefault().language }
    val colors = MaterialTheme.colorScheme
    val signatures = when {
        plugin.signature.isNullOrBlank() -> "未签名"
        else -> "已签名" + (plugin.pubkeyId?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: "")
    }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.surface,
        contentColor = colors.onSurface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = plugin.displayTitle(language),
                style = MaterialTheme.typography.titleLarge,
                color = colors.onSurface,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = colors.primaryContainer,
                    modifier = Modifier.size(40.dp),
                ) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.Extension,
                            contentDescription = null,
                            tint = colors.onPrimaryContainer,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        plugin.id,
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = FontFamily.Monospace,
                        color = colors.primary,
                    )
                    Text(
                        "${plugin.kind} · v${plugin.version} · ${plugin.engine} · 最低内核 ${plugin.minKernel}",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val unsigned = plugin.signature.isNullOrBlank()
                Surface(
                    shape = CircleShape,
                    color = if (unsigned) colors.errorContainer else colors.tertiaryContainer,
                ) {
                    Text(
                        text = signatures,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (unsigned) colors.onErrorContainer else colors.onTertiaryContainer,
                    )
                }
                if (entry.installed) {
                    Surface(shape = CircleShape, color = colors.surfaceVariant) {
                        Text(
                            text = "已安装 v${entry.installedVersion}",
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
                if (entry.hasUpdate) {
                    Surface(shape = CircleShape, color = colors.tertiaryContainer) {
                        Text(
                            text = "有更新",
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onTertiaryContainer,
                        )
                    }
                }
            }
            HorizontalDivider()
            plugin.localizedBenefit(language)?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.onSurface)
            }
            plugin.description?.takeIf { it.isNotBlank() && it != plugin.localizedBenefit(language) }?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            plugin.userSteps?.takeIf { it.isNotBlank() }?.let {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text("使用步骤", style = MaterialTheme.typography.titleSmall, color = colors.onSurface)
                        Text(it, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    }
                }
            }
            plugin.userNeed?.takeIf { it.isNotBlank() }?.let {
                Text(
                    text = stringResource(R.string.market_need_prefix, it),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                )
            }
            if (plugin.permissions.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("权限", style = MaterialTheme.typography.titleSmall, color = colors.onSurface)
                    plugin.permissions.forEach { id ->
                        val info = permissionInfo(context, id)
                        Text(
                            text = "· ${info.title}：${info.description}",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
            }
            if (plugin.size > 0) {
                Text(
                    "包大小：${formatMarketSize(plugin.size)} · SHA-256：${plugin.sha256.take(16)}…",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = colors.onSurfaceVariant,
                )
            }
            entry.incompatibleReason?.let {
                Surface(
                    color = colors.errorContainer,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Default.Warning, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = it,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("关闭")
                }
                val canInstall = entry.compatible && busy.not()
                Button(
                    onClick = { onInstall(plugin) },
                    enabled = canInstall,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        when {
                            entry.hasUpdate -> stringResource(R.string.market_action_update)
                            entry.installed -> stringResource(R.string.market_action_reinstall)
                            else -> stringResource(R.string.market_action_install)
                        },
                    )
                }
            }
        }
    }
}

private fun formatMarketSize(bytes: Long): String = when {
    bytes >= 1024 * 1024 -> "%.2f MB".format(bytes / 1024.0 / 1024.0)
    bytes >= 1024 -> "%.1f KB".format(bytes / 1024.0)
    else -> "$bytes B"
}

package com.sasa.box.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import com.sasa.box.kernel.security.PluginSignature
import com.sasa.box.market.MarketEntry
import com.sasa.box.market.MarketPlugin
import com.sasa.box.ui.calm.Calm
import com.sasa.box.ui.calm.CalmAvatar
import com.sasa.box.ui.calm.CalmBadge
import com.sasa.box.ui.calm.CalmBanner
import com.sasa.box.ui.calm.CalmButton
import com.sasa.box.ui.calm.CalmButtonVariant
import com.sasa.box.ui.calm.CalmCard
import com.sasa.box.ui.calm.CalmDivider
import com.sasa.box.ui.calm.CalmSheet
import com.sasa.box.ui.calm.CalmTone
import java.util.Locale

@Composable
internal fun MarketMessageCard(text: String, isError: Boolean) {
    CalmBanner(
        text = text,
        tone = if (isError) CalmTone.Danger else CalmTone.Warning,
        icon = Icons.Default.Warning,
    )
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
    val unsigned = plugin.signature.isNullOrBlank()
    val known = plugin.kind == "HOST" || plugin.kind == "ADDON"
    CalmCard(
        onClick = onOpenDetail,
        padding = androidx.compose.foundation.layout.PaddingValues(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CalmAvatar(Icons.Default.Extension, tone = if (unsigned) CalmTone.Warning else CalmTone.Accent)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = plugin.displayTitle(language),
                    style = MaterialTheme.typography.titleMedium,
                    color = Calm.colors.text,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "${plugin.author ?: "DockBox"} · ${plugin.id} · v${plugin.version}",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = Calm.colors.text3,
                )
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (known) {
                    CalmBadge(text = plugin.kind, tone = CalmTone.Accent)
                }
                CalmBadge(
                    text = stringResource(
                        if (unsigned) R.string.market_badge_unsigned else R.string.market_badge_signed,
                    ),
                    tone = if (unsigned) CalmTone.Danger else CalmTone.Success,
                )
            }
        }
        val summary = plugin.localizedBenefit(language)
        if (!summary.isNullOrBlank()) {
            Text(
                text = summary,
                style = MaterialTheme.typography.bodyMedium,
                color = Calm.colors.text2,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        entry.installedVersion?.let { installedVersion ->
            Spacer(Modifier.width(8.dp))
            CalmBadge(
                text = if (entry.hasUpdate) {
                    stringResource(R.string.market_update_available, installedVersion, plugin.version)
                } else {
                    stringResource(R.string.market_installed_version, installedVersion)
                },
                tone = if (entry.hasUpdate) CalmTone.Warning else CalmTone.Neutral,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
        entry.incompatibleReason?.let { reason ->
            CalmBanner(
                text = reason,
                tone = CalmTone.Warning,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        if (plugin.permissions.isNotEmpty()) {
            Text(
                text = context.getString(R.string.market_permissions_prefix) +
                    plugin.permissions.joinToString("、") { permissionInfo(context, it).title },
                style = MaterialTheme.typography.labelSmall,
                color = Calm.colors.text3,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            when {
                !known -> CalmBadge(text = stringResource(R.string.market_action_index_missing), tone = CalmTone.Neutral)
                !entry.compatible -> CalmBadge(text = stringResource(R.string.market_action_not_compatible), tone = CalmTone.Danger)
                showUpdateAction && entry.installed && entry.hasUpdate -> CalmButton(
                    text = stringResource(R.string.market_action_update),
                    onClick = { onInstall(plugin) },
                    enabled = !busy,
                    variant = CalmButtonVariant.Primary,
                )
                showUpdateAction && entry.installed -> CalmBadge(
                    text = stringResource(R.string.market_action_installed_latest),
                    tone = CalmTone.Success,
                )
                entry.installed && !entry.hasUpdate -> CalmButton(
                    text = stringResource(R.string.market_action_reinstall),
                    onClick = { onInstall(plugin) },
                    enabled = !busy,
                    variant = CalmButtonVariant.Secondary,
                )
                entry.hasUpdate -> CalmButton(
                    text = stringResource(R.string.market_action_update),
                    onClick = { onInstall(plugin) },
                    enabled = !busy,
                    variant = CalmButtonVariant.Primary,
                )
                else -> CalmButton(
                    text = stringResource(R.string.market_action_install),
                    onClick = { onInstall(plugin) },
                    enabled = !busy,
                    variant = CalmButtonVariant.Primary,
                )
            }
        }
    }
}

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
    val signatures = when {
        plugin.signature.isNullOrBlank() -> "未签名"
        else -> "已签名" + (plugin.pubkeyId?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: "")
    }
    CalmSheet(onDismiss = onDismiss, title = plugin.displayTitle(language)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CalmAvatar(Icons.Default.Extension, tone = CalmTone.Accent)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    plugin.id,
                    style = MaterialTheme.typography.labelMedium,
                    fontFamily = FontFamily.Monospace,
                    color = Calm.colors.accent,
                )
                Text(
                    "${plugin.kind} · v${plugin.version} · ${plugin.engine} · 最低内核 ${plugin.minKernel}",
                    style = MaterialTheme.typography.labelSmall,
                    color = Calm.colors.text3,
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            CalmBadge(text = signatures, tone = if (plugin.signature.isNullOrBlank()) CalmTone.Danger else CalmTone.Success)
            if (entry.installed) CalmBadge(text = "已安装 v${entry.installedVersion}", tone = CalmTone.Neutral)
            if (entry.hasUpdate) CalmBadge(text = "有更新", tone = CalmTone.Warning)
        }
        CalmDivider()
        plugin.localizedBenefit(language)?.takeIf { it.isNotBlank() }?.let {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = Calm.colors.text)
        }
        plugin.description?.takeIf { it.isNotBlank() && it != plugin.localizedBenefit(language) }?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = Calm.colors.text2)
        }
        plugin.userSteps?.takeIf { it.isNotBlank() }?.let {
            CalmCard {
                Text("使用步骤", style = MaterialTheme.typography.titleSmall, color = Calm.colors.text)
                Text(it, style = MaterialTheme.typography.bodySmall, color = Calm.colors.text2)
            }
        }
        plugin.userNeed?.takeIf { it.isNotBlank() }?.let {
            Text(
                text = stringResource(R.string.market_need_prefix, it),
                style = MaterialTheme.typography.labelSmall,
                color = Calm.colors.text2,
            )
        }
        if (plugin.permissions.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("权限", style = MaterialTheme.typography.titleSmall, color = Calm.colors.text)
                plugin.permissions.forEach { id ->
                    val info = permissionInfo(context, id)
                    Text(
                        text = "· ${info.title}：${info.description}",
                        style = MaterialTheme.typography.bodySmall,
                        color = Calm.colors.text2,
                    )
                }
            }
        }
        if (plugin.size > 0) {
            Text(
                "包大小：${formatMarketSize(plugin.size)} · SHA-256：${plugin.sha256.take(16)}…",
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = Calm.colors.text3,
            )
        }
        entry.incompatibleReason?.let {
            CalmBanner(text = it, tone = CalmTone.Danger, icon = Icons.Default.Warning)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            CalmButton(
                text = "关闭",
                onClick = onDismiss,
                variant = CalmButtonVariant.Secondary,
                modifier = Modifier.weight(1f),
            )
            val canInstall = entry.compatible && busy.not()
            CalmButton(
                text = when {
                    entry.hasUpdate -> stringResource(R.string.market_action_update)
                    entry.installed -> stringResource(R.string.market_action_reinstall)
                    else -> stringResource(R.string.market_action_install)
                },
                onClick = { onInstall(plugin) },
                enabled = canInstall,
                variant = CalmButtonVariant.Primary,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

private fun formatMarketSize(bytes: Long): String = when {
    bytes >= 1024 * 1024 -> "%.2f MB".format(bytes / 1024.0 / 1024.0)
    bytes >= 1024 -> "%.1f KB".format(bytes / 1024.0)
    else -> "$bytes B"
}

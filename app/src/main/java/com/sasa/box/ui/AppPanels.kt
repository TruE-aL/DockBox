package com.sasa.box.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sasa.box.BuildConfig
import com.sasa.box.kernel.plugin.PluginKind
import com.sasa.box.kernel.plugin.PluginManifest
import com.sasa.box.network.CleartextAllowlist
import com.sasa.box.ui.theme.UiSettings

@Composable
internal fun GeneralPanel(manifests: List<PluginManifest>, kernelVersion: String) {
    val networkRevision by CleartextAllowlist.revision.collectAsState()
    val allowedHosts = remember(networkRevision) { CleartextAllowlist.allowedHosts().sorted() }
    val pendingHosts = remember(networkRevision) { CleartextAllowlist.pendingHosts().sorted() }
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            HeroCard(
                title = "通用",
                body = "DockBox 的总配置。外观、存储与内核信息都集中在这里，不跟具体插件绑定。",
                count = manifests.size,
            )
        }
        item { SectionTitle("外观与手势") }
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                ),
            ) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    SettingSwitch(
                        title = "动态取色",
                        subtitle = "跟随壁纸生成 Material You 配色（Android 12+）",
                        checked = UiSettings.dynamicColor,
                        onCheckedChange = UiSettings::updateDynamicColor,
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    SettingSwitch(
                        title = "纯黑模式",
                        subtitle = "深色模式下用纯黑背景，OLED 省电",
                        checked = UiSettings.pureBlack,
                        onCheckedChange = UiSettings::updatePureBlack,
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    SettingSwitch(
                        title = "仅边缘滑动切页",
                        subtitle = "关闭时整页可左右拖动切换 Dock；开启后只响应左右边缘 ~24dp 起手（兜底模式）",
                        checked = UiSettings.edgeOnlyPageSwipe,
                        onCheckedChange = UiSettings::updateEdgeOnlyPageSwipe,
                    )
                }
            }
        }
        item { SectionTitle("HTTP 明文白名单") }
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                ),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "默认禁止明文 HTTP。导入源检测到 http:// 域名时会进入待确认列表，确认后仅对这些域名放行（WebView 仍遵循系统禁止明文策略）。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (pendingHosts.isEmpty() && allowedHosts.isEmpty()) {
                        Text(
                            text = "没有待确认或已允许的域名",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (pendingHosts.isNotEmpty()) {
                        Text("待确认", style = MaterialTheme.typography.labelMedium)
                        pendingHosts.forEach { host ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = host,
                                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = { CleartextAllowlist.approve(host) }) { Text("允许") }
                                TextButton(onClick = { CleartextAllowlist.deny(host) }) { Text("拒绝") }
                            }
                        }
                    }
                    if (allowedHosts.isNotEmpty()) {
                        Text("已允许", style = MaterialTheme.typography.labelMedium)
                        allowedHosts.forEach { host ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = host,
                                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = { CleartextAllowlist.revoke(host) }) { Text("移除") }
                            }
                        }
                    }
                }
            }
        }
        item { SectionTitle("关于") }
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                ),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    MetaRow("DockBox", "v${BuildConfig.VERSION_NAME}")
                    MetaRow("内核", kernelVersion)
                    MetaRow("已装插件", "${manifests.size} 个")
                    MetaRow("包名", BuildConfig.APPLICATION_ID)
                }
            }
        }
        item { HintCard("侧边栏顺序可在抽屉右上角的铅笔按钮里调整；整页左右拖动切换 Dock，纵向滚动不会触发切页。") }
    }
}

@Composable
internal fun SettingSwitch(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

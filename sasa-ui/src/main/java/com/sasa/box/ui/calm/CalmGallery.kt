package com.sasa.box.ui.calm

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp

/** 组件画廊：浅/深/AMOLED × 六套种子视觉评审入口（debug 可用）。 */
@Composable
fun CalmGalleryScreen() {
    LazyColumn(
        modifier = Modifier.fillMaxSize().background(Calm.colors.bg),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Calm 设计系统", style = MaterialTheme.typography.titleLarge, color = Calm.colors.text)
                Text(
                    "Compose × Breeze Calm × Mihon 交互范式",
                    style = MaterialTheme.typography.bodySmall,
                    color = Calm.colors.text2,
                )
            }
        }
        item {
            CalmCard {
                Text("色板", style = MaterialTheme.typography.titleMedium, color = Calm.colors.text)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Swatch("accent", Calm.colors.accent)
                    Swatch("success", Calm.colors.success)
                    Swatch("warning", Calm.colors.warning)
                    Swatch("danger", Calm.colors.danger)
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Swatch("bg", Calm.colors.bg)
                    Swatch("surface", Calm.colors.surface)
                    Swatch("surface2", Calm.colors.surface2)
                    Swatch("border", Calm.colors.borderStrong)
                }
            }
        }
        item {
            CalmSectionHeader(title = "按钮", countText = "5 种语义")
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CalmButton("主按钮", {}, variant = CalmButtonVariant.Primary)
                CalmButton(" tonal", {}, variant = CalmButtonVariant.Tonal)
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CalmButton("次按钮", {}, variant = CalmButtonVariant.Secondary)
                CalmButton("文字", {}, variant = CalmButtonVariant.Ghost)
                CalmButton("危险", {}, variant = CalmButtonVariant.Danger)
            }
        }
        item {
            CalmSectionHeader(title = "徽章与标签")
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CalmBadge("HOST", tone = CalmTone.Accent)
                CalmBadge("已签名", tone = CalmTone.Success)
                CalmBadge("有更新", tone = CalmTone.Warning)
                CalmBadge("未签名", tone = CalmTone.Danger)
                CalmBadge("1.6.1", tone = CalmTone.Neutral)
            }
        }
        item {
            CalmSectionHeader(title = "输入与筛选")
            Spacer(Modifier.height(8.dp))
            CalmSearchBar(value = "", onValueChange = {}, placeholder = "搜索插件 / 源 / 章节")
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CalmChip("全部", selected = true, onClick = {})
                CalmChip("漫画", selected = false, onClick = {})
                CalmChip("小说", selected = false, onClick = {})
            }
        }
        item {
            CalmSettingsGroup(title = "设置分组") {
                CalmSettingSwitch("动态取色", "跟随壁纸生成 Calm 色板", true, {})
                CalmDivider()
                CalmSettingSwitch("AMOLED 纯黑", "仅压暗画布，浮层保留极夜蓝灰", false, {})
            }
        }
        item {
            CalmSectionHeader(title = "状态组件")
            Spacer(Modifier.height(8.dp))
            CalmBanner("发现 1 个未签名插件", tone = CalmTone.Warning)
            Spacer(Modifier.height(8.dp))
            CalmEmptyState(
                icon = Icons.Default.MenuBook,
                title = "还没有内容源",
                description = "导入 Mihon / Venera / Legado 源后从这里开始浏览",
                actionLabel = "去导入源",
                onAction = {},
            )
        }
        item {
            CalmSkeletonGrid()
        }
        item {
            CalmCard {
                Text("封面与徽章", style = MaterialTheme.typography.titleMedium, color = Calm.colors.text)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    repeat(3) { index ->
                        CalmCover(
                            modifier = Modifier.weight(1f).height(120.dp),
                            progress = if (index == 1) 0.42f else null,
                            badgeStart = {
                                CalmBadge(if (index == 0) "3 未读" else "已下载", tone = if (index == 0) CalmTone.Accent else CalmTone.Success)
                            },
                        ) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                androidx.compose.material3.Icon(
                                    Icons.Default.Extension,
                                    contentDescription = null,
                                    tint = Calm.colors.text3,
                                    modifier = Modifier.size(28.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
        item {
            CalmSectionHeader(title = "导航")
            Spacer(Modifier.height(8.dp))
            CalmNavBar(
                items = listOf(
                    CalmNavItem("发现", Icons.Default.MenuBook),
                    CalmNavItem("搜索", Icons.Default.Search),
                    CalmNavItem("设置", Icons.Default.Settings),
                ),
                selectedIndex = 0,
                onSelect = {},
            )
        }
    }
}

@Composable
private fun Swatch(label: String, color: Color) {
    Column(Modifier.width(64.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .size(44.dp)
                .background(color, RoundedCornerShape(12.dp)),
        )
        Text(label, style = MaterialTheme.typography.labelSmall, color = Calm.colors.text3)
    }
}

@Preview(showBackground = true, backgroundColor = 0xFFF6F9FD)
@Composable
private fun CalmGalleryLightPreview() {
    CalmTheme(darkTheme = false, seed = CalmSeed.Sky) { CalmGalleryScreen() }
}

@Preview(showBackground = true, backgroundColor = 0xFF131823)
@Composable
private fun CalmGalleryDarkPreview() {
    CalmTheme(darkTheme = true, seed = CalmSeed.Sky) { CalmGalleryScreen() }
}

@Preview(showBackground = true, backgroundColor = 0xFF000000)
@Composable
private fun CalmGalleryAmoledPreview() {
    CalmTheme(darkTheme = true, seed = CalmSeed.Iris, amoled = true) { CalmGalleryScreen() }
}

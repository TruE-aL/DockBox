package com.sasa.box.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sasa.box.BuildConfig
import com.sasa.box.ui.calm.Calm
import com.sasa.box.ui.calm.CalmBadge
import com.sasa.box.ui.calm.CalmDivider
import com.sasa.box.ui.calm.CalmIconButton
import com.sasa.box.ui.calm.CalmReorderButtons
import com.sasa.box.ui.calm.CalmSurface
import com.sasa.box.ui.calm.CalmTone

@Composable
internal fun SidebarContent(
    destinations: List<Destination>,
    currentId: String,
    editing: Boolean,
    kernelVersion: String?,
    onSelect: (Destination) -> Unit,
    onToggleEditing: () -> Unit,
    onMove: (from: Int, to: Int) -> Unit,
) {
    val colors = Calm.colors
    Column(Modifier.fillMaxSize().background(colors.bg)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 22.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "DOCK",
                        style = MaterialTheme.typography.titleLarge,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Black,
                        color = colors.accent,
                    )
                    Text(
                        text = "BOX",
                        style = MaterialTheme.typography.titleLarge,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Light,
                        color = colors.text,
                    )
                }
                Text(
                    text = if (editing) "调整顺序：↑ ↓" else "Calm 插件宿主",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.text2,
                )
            }
            CalmIconButton(
                icon = if (editing) Icons.Default.Done else Icons.Default.Edit,
                contentDescription = if (editing) "完成排序" else "调整侧边栏顺序",
                onClick = onToggleEditing,
            )
        }

        Spacer(Modifier.height(14.dp))
        CalmDivider()
        Spacer(Modifier.height(8.dp))

        LazyColumn(
            modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items(count = destinations.size, key = { destinations[it].id }) { index ->
                val dest = destinations[index]
                SidebarRow(
                    destination = dest,
                    selected = dest.id == currentId,
                    editing = editing,
                    canMoveUp = index > 0,
                    canMoveDown = index < destinations.lastIndex,
                    onSelect = { onSelect(dest) },
                    onMoveUp = { onMove(index, index - 1) },
                    onMoveDown = { onMove(index, index + 1) },
                )
            }
        }

        CalmDivider()
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "v${BuildConfig.VERSION_NAME} · 内核 ${kernelVersion ?: "-"}",
                style = MaterialTheme.typography.labelSmall,
                color = colors.text3,
                modifier = Modifier.weight(1f),
            )
            CalmBadge(
                text = "${destinations.count { it.kind == DestinationKind.HOST }} 个主插件",
                tone = CalmTone.Neutral,
            )
        }
    }
}

@Composable
private fun SidebarRow(
    destination: Destination,
    selected: Boolean,
    editing: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onSelect: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
) {
    val colors = Calm.colors
    if (editing) {
        CalmSurface(
            modifier = Modifier.fillMaxWidth(),
            color = if (selected) colors.accentSoft else colors.surface,
            border = selected,
            shadow = false,
        ) {
            Row(
                modifier = Modifier.padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(destination.icon, contentDescription = null, tint = colors.accent)
                Spacer(Modifier.width(14.dp))
                Text(
                    text = destination.title,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                CalmReorderButtons(
                    canMoveUp = canMoveUp,
                    canMoveDown = canMoveDown,
                    onMoveUp = onMoveUp,
                    onMoveDown = onMoveDown,
                    moveUpLabel = androidx.compose.ui.res.stringResource(com.sasa.box.R.string.ui_move_up),
                    moveDownLabel = androidx.compose.ui.res.stringResource(com.sasa.box.R.string.ui_move_down),
                )
            }
        }
    } else {
        CalmSurface(
            modifier = Modifier.fillMaxWidth().testTag("sidebar_row_${destination.id}"),
            color = if (selected) colors.accentSoft else androidx.compose.ui.graphics.Color.Transparent,
            border = selected,
            shadow = false,
            onClick = onSelect,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = destination.icon,
                    contentDescription = null,
                    tint = if (selected) colors.accent else colors.text2,
                )
                Spacer(Modifier.width(14.dp))
                Text(
                    text = destination.title,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (selected) colors.accent else colors.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (selected) {
                    CalmBadge(text = "当前", tone = CalmTone.Accent)
                }
            }
        }
    }
}

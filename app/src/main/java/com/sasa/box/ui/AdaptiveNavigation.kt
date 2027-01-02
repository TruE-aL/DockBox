package com.sasa.box.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.PermanentDrawerSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** 导航形态（对应 Venera-Next NaviPane 的断点 600 / 1300dp）。 */
internal enum class NavForm { PHONE, MEDIUM, EXPANDED }

internal fun navFormForWidth(widthDp: Float): NavForm = when {
    widthDp < 600f -> NavForm.PHONE
    widthDp < 1300f -> NavForm.MEDIUM
    else -> NavForm.EXPANDED
}

@Composable
internal fun PhoneNavigationBar(
    destinations: List<Destination>,
    currentId: String,
    onSelect: (Destination) -> Unit,
) {
    NavigationBar(modifier = Modifier.testTag("nav_bar_phone")) {
        destinations.forEach { destination ->
            NavigationBarItem(
                selected = destination.id == currentId,
                onClick = { onSelect(destination) },
                icon = { Icon(destination.icon, contentDescription = destination.title) },
                label = {
                    Text(
                        text = destination.title,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                modifier = Modifier.testTag("nav_item_${destination.id}"),
            )
        }
    }
}

@Composable
internal fun DockNavigationRail(
    destinations: List<Destination>,
    currentId: String,
    onSelect: (Destination) -> Unit,
    modifier: Modifier = Modifier,
) {
    NavigationRail(modifier = modifier.testTag("nav_rail_medium")) {
        destinations.forEach { destination ->
            NavigationRailItem(
                selected = destination.id == currentId,
                onClick = { onSelect(destination) },
                icon = {
                    Icon(destination.icon, contentDescription = destination.title)
                },
                modifier = Modifier.testTag("nav_item_${destination.id}"),
            )
        }
    }
}

@Composable
internal fun DockExpandedSidebar(
    destinations: List<Destination>,
    currentId: String,
    onSelect: (Destination) -> Unit,
    modifier: Modifier = Modifier,
) {
    PermanentDrawerSheet(
        modifier = modifier.fillMaxHeight().width(240.dp).testTag("nav_drawer_expanded"),
        drawerContainerColor = MaterialTheme.colorScheme.surfaceContainer,
        drawerContentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(
            Modifier
                .padding(horizontal = 12.dp, vertical = 16.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            Text(
                text = "DockBox",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            )
            destinations.forEach { destination ->
                NavigationDrawerItem(
                    label = {
                        Text(
                            text = destination.title,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    selected = destination.id == currentId,
                    onClick = { onSelect(destination) },
                    icon = { Icon(destination.icon, contentDescription = null) },
                    modifier = Modifier
                        .padding(vertical = 2.dp)
                        .testTag("sidebar_row_${destination.id}"),
                )
            }
        }
    }
}

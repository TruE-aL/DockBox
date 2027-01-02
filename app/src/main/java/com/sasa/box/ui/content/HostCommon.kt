package com.sasa.box.ui.content

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sasa.box.ui.common.EmptyState

@Composable
internal fun EmptySourcesHint(
    hostName: String,
    description: String?,
    onOpenSources: () -> Unit,
) {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
    ) {
        Text(
            text = hostName,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
        if (!description.isNullOrBlank()) {
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        EmptyState(
            title = "还没有内容源",
            description = "导入一个源后，这里会显示它的内容。",
            icon = Icons.Default.MenuBook,
            actionLabel = "去导入源",
            onAction = onOpenSources,
        )
    }
}

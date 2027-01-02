package com.sasa.box.ui.content

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sasa.box.ui.calm.Calm
import com.sasa.box.ui.calm.CalmEmptyState

@Composable
internal fun EmptySourcesHint(
    hostName: String,
    description: String?,
    onOpenSources: () -> Unit,
) {
    androidx.compose.foundation.layout.Column(
        Modifier.fillMaxSize().padding(24.dp),
    ) {
        Text(
            text = hostName,
            style = MaterialTheme.typography.titleLarge,
            color = Calm.colors.text,
        )
        if (!description.isNullOrBlank()) {
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = Calm.colors.text2,
            )
        }
        CalmEmptyState(
            icon = Icons.Default.MenuBook,
            title = "还没有内容源",
            description = "导入一个源后，这里会显示它的内容。",
            actionLabel = "去导入源",
            onAction = onOpenSources,
        )
    }
}

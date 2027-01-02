package com.sasa.box.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sasa.box.R
import com.sasa.box.diagnostics.DiagnosticEntry
import com.sasa.box.diagnostics.DiagnosticExporter
import com.sasa.box.diagnostics.DiagnosticLevel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun DiagnosticEntryCard(entry: DiagnosticEntry) {
    val context = LocalContext.current
    var expanded by remember(entry.reportId, entry.timestampMs) { mutableStateOf(false) }
    var copied by remember(entry.reportId, entry.timestampMs) { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val (badgeContainer, badgeContent) = when (entry.level) {
        DiagnosticLevel.ERROR -> colors.errorContainer to colors.onErrorContainer
        DiagnosticLevel.WARN -> colors.tertiaryContainer to colors.onTertiaryContainer
        else -> colors.primaryContainer to colors.onPrimaryContainer
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (entry.level == DiagnosticLevel.ERROR) {
                colors.errorContainer.copy(alpha = 0.45f)
            } else {
                colors.surface
            },
        ),
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = CircleShape,
                    color = badgeContainer,
                    contentColor = badgeContent,
                ) {
                    Text(
                        text = entry.level.name,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                    )
                }
                Text(
                    text = "${entry.category}/${entry.operation}",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurface,
                    modifier = Modifier.weight(1f).padding(start = 8.dp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = entry.timestampUtc.substringAfter('T').substringBefore('Z'),
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = colors.onSurfaceVariant,
                )
            }
            Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    entry.timestampUtc,
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = colors.onSurfaceVariant,
                )
                Text(
                    entry.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurface,
                )
                Text(
                    text = "ID: ${entry.reportId}" +
                        if (!entry.pluginId.isNullOrBlank()) " · ${entry.pluginId} v${entry.pluginVersion ?: "?"}" else "",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = colors.onSurfaceVariant,
                )
                if (expanded && !entry.throwable.isNullOrBlank()) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = colors.background),
                    ) {
                        Column(Modifier.padding(8.dp)) {
                            Text(
                                text = entry.throwable,
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                color = colors.onSurfaceVariant,
                            )
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (!entry.throwable.isNullOrBlank()) {
                        TextButton(onClick = { expanded = !expanded }) {
                            Text(
                                text = stringResource(
                                    if (expanded) R.string.error_hide_details else R.string.error_view_details,
                                ),
                            )
                        }
                    }
                    TextButton(
                        onClick = {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            clipboard?.setPrimaryClip(
                                ClipData.newPlainText(
                                    "DockBox diagnostic report",
                                    DiagnosticExporter.entryReport(entry),
                                ),
                            )
                            copied = true
                        },
                    ) {
                        Text(text = stringResource(R.string.error_copy_report))
                    }
                    if (copied) {
                        Text(
                            text = stringResource(R.string.error_report_copied),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.primary,
                            modifier = Modifier.padding(start = 4.dp),
                        )
                    }
                }
            }
        }
    }
}

internal fun diagnosticStamp(): String =
    SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())

package com.sasa.box.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import com.sasa.box.ui.calm.Calm
import com.sasa.box.ui.calm.CalmBadge
import com.sasa.box.ui.calm.CalmCard
import com.sasa.box.ui.calm.CalmTextButton
import com.sasa.box.ui.calm.CalmTone
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun DiagnosticEntryCard(entry: DiagnosticEntry) {
    val context = LocalContext.current
    var expanded by remember(entry.reportId, entry.timestampMs) { mutableStateOf(false) }
    var copied by remember(entry.reportId, entry.timestampMs) { mutableStateOf(false) }
    val tone = when (entry.level) {
        DiagnosticLevel.ERROR -> CalmTone.Danger
        DiagnosticLevel.WARN -> CalmTone.Warning
        else -> CalmTone.Accent
    }
    CalmCard(
        padding = PaddingValues(12.dp),
        color = if (entry.level == DiagnosticLevel.ERROR) {
            Calm.colors.dangerSoft.copy(alpha = 0.45f)
        } else {
            Calm.colors.surface
        },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CalmBadge(text = entry.level.name, tone = tone)
            Text(
                text = "${entry.category}/${entry.operation}",
                style = MaterialTheme.typography.labelMedium,
                color = Calm.colors.text,
                modifier = Modifier.weight(1f).padding(start = 8.dp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = entry.timestampUtc.substringAfter('T').substringBefore('Z'),
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = Calm.colors.text3,
            )
        }
        Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                entry.timestampUtc,
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = Calm.colors.text3,
            )
            Text(
                entry.message,
                style = MaterialTheme.typography.bodySmall,
                color = Calm.colors.text,
            )
            Text(
                text = "ID: ${entry.reportId}" +
                    if (!entry.pluginId.isNullOrBlank()) " · ${entry.pluginId} v${entry.pluginVersion ?: "?"}" else "",
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = Calm.colors.text3,
            )
            if (expanded && !entry.throwable.isNullOrBlank()) {
                CalmCard(
                    color = Calm.colors.bg,
                    padding = PaddingValues(8.dp),
                ) {
                    Text(
                        text = entry.throwable,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = Calm.colors.text2,
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!entry.throwable.isNullOrBlank()) {
                    CalmTextButton(
                        text = stringResource(
                            if (expanded) R.string.error_hide_details else R.string.error_view_details,
                        ),
                        onClick = { expanded = !expanded },
                    )
                }
                CalmTextButton(
                    text = stringResource(R.string.error_copy_report),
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
                )
                if (copied) {
                    Text(
                        text = stringResource(R.string.error_report_copied),
                        style = MaterialTheme.typography.labelSmall,
                        color = Calm.colors.accent,
                        modifier = Modifier.padding(start = 4.dp),
                    )
                }
            }
        }
    }
}

internal fun diagnosticStamp(): String =
    SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())

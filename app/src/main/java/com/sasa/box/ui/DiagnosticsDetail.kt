package com.sasa.box.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.sasa.box.R
import com.sasa.box.diagnostics.DiagnosticEntry
import com.sasa.box.diagnostics.DiagnosticLevel
import com.sasa.box.diagnostics.Diagnostics
import com.sasa.box.diagnostics.ErrorReport
import com.sasa.box.diagnostics.ErrorReports
import com.sasa.box.diagnostics.ExceptionFormatter
import com.sasa.box.ui.calm.Calm
import com.sasa.box.ui.calm.CalmBadge
import com.sasa.box.ui.calm.CalmBanner
import com.sasa.box.ui.calm.CalmButton
import com.sasa.box.ui.calm.CalmButtonVariant
import com.sasa.box.ui.calm.CalmCard
import com.sasa.box.ui.calm.CalmChip
import com.sasa.box.ui.calm.CalmConfirmDialog
import com.sasa.box.ui.calm.CalmDivider
import com.sasa.box.ui.calm.CalmEmptyState
import com.sasa.box.ui.calm.CalmIconButton
import com.sasa.box.ui.calm.CalmSectionHeader
import com.sasa.box.ui.calm.CalmSheet
import com.sasa.box.ui.calm.CalmTextButton
import com.sasa.box.ui.calm.CalmTone
import com.sasa.box.ui.calm.CalmTopBar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun ErrorReportCard(
    report: ErrorReport,
    onView: () -> Unit,
    onClear: () -> Unit,
) {
    val context = LocalContext.current
    CalmCard(color = Calm.colors.dangerSoft.copy(alpha = 0.55f)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CalmBadge(text = "错误", tone = CalmTone.Danger)
            Text(
                text = stringResource(R.string.error_detail_title),
                style = MaterialTheme.typography.titleSmall,
                color = Calm.colors.danger,
                modifier = Modifier.padding(start = 8.dp).weight(1f),
            )
            CalmTextButton(text = stringResource(R.string.action_close), onClick = onClear)
        }
        Text(
            text = report.summary,
            style = MaterialTheme.typography.bodySmall,
            color = Calm.colors.text,
            modifier = Modifier.padding(top = 6.dp),
        )
        Text(
            text = stringResource(R.string.error_report_id, report.reportId),
            style = MaterialTheme.typography.labelSmall,
            fontFamily = FontFamily.Monospace,
            color = Calm.colors.text3,
            modifier = Modifier.padding(top = 4.dp),
        )
        Row(
            modifier = Modifier.padding(top = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            CalmButton(
                text = stringResource(R.string.error_view_details),
                onClick = onView,
                variant = CalmButtonVariant.Tonal,
            )
            CalmButton(
                text = stringResource(R.string.error_copy_report),
                onClick = {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    clipboard?.setPrimaryClip(
                        ClipData.newPlainText("DockBox error report", ErrorReports.copyText(report)),
                    )
                },
                variant = CalmButtonVariant.Secondary,
            )
        }
    }
}

@Composable
internal fun ErrorDetailDialog(
    report: ErrorReport,
    onDismiss: () -> Unit,
    title: String? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val dialogTitle = title ?: stringResource(R.string.error_detail_title)
    var expanded by remember(report.reportId) { mutableStateOf(false) }
    var copied by remember(report.reportId) { mutableStateOf(false) }
    var exportStatus by remember(report.reportId) { mutableStateOf<String?>(null) }
    var exportError by remember(report.reportId) { mutableStateOf<String?>(null) }

    val textLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                Diagnostics.exportToUri(context, uri, asZip = false).fold(
                    onSuccess = {
                        exportStatus = context.getString(R.string.diag_export_ok)
                        exportError = null
                    },
                    onFailure = { error ->
                        exportError = context.getString(
                            R.string.diag_export_failed,
                            ExceptionFormatter.summary(error),
                        )
                    },
                )
            }
        }
    }
    val zipLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                Diagnostics.exportToUri(context, uri, asZip = true).fold(
                    onSuccess = {
                        exportStatus = context.getString(R.string.diag_export_ok)
                        exportError = null
                    },
                    onFailure = { error ->
                        exportError = context.getString(
                            R.string.diag_export_failed,
                            ExceptionFormatter.summary(error),
                        )
                    },
                )
            }
        }
    }

    CalmSheet(onDismiss = onDismiss, title = dialogTitle) {
        Column(
            modifier = Modifier.verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CalmBanner(text = report.summary, tone = CalmTone.Danger)
            Text(
                text = stringResource(R.string.error_report_id, report.reportId),
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = Calm.colors.text3,
            )
            if (!report.pluginId.isNullOrBlank()) {
                Text(
                    text = stringResource(
                        R.string.error_plugin_line,
                        report.pluginId.orEmpty(),
                        report.pluginVersion.orEmpty(),
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = Calm.colors.text3,
                )
            }
            if (report.successItems.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.batch_success_items) + report.successItems.joinToString("、"),
                    style = MaterialTheme.typography.bodySmall,
                    color = Calm.colors.text2,
                )
            }
            if (report.failedItems.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.batch_failed_items) + report.failedItems.joinToString("；"),
                    style = MaterialTheme.typography.bodySmall,
                    color = Calm.colors.danger,
                )
            }
            if (report.remainingItems.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.batch_remaining_items) + report.remainingItems.joinToString("、"),
                    style = MaterialTheme.typography.bodySmall,
                    color = Calm.colors.text3,
                )
            }
            CalmTextButton(
                text = stringResource(
                    if (expanded) R.string.error_hide_details else R.string.error_view_details,
                ),
                onClick = { expanded = !expanded },
            )
            if (expanded) {
                CalmCard(color = Calm.colors.surface2, padding = PaddingValues(10.dp)) {
                    Text(
                        text = report.technicalDetail,
                        modifier = Modifier
                            .heightIn(max = 260.dp)
                            .verticalScroll(rememberScrollState()),
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = Calm.colors.text2,
                    )
                }
            }
            CalmDivider()
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                CalmButton(
                    text = stringResource(R.string.error_copy_report),
                    onClick = {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        clipboard?.setPrimaryClip(
                            ClipData.newPlainText("DockBox error report", ErrorReports.copyText(report)),
                        )
                        copied = true
                    },
                    variant = CalmButtonVariant.Secondary,
                )
                CalmButton(
                    text = stringResource(R.string.diag_export_text),
                    onClick = { textLauncher.launch("dockbox-diagnostics-${report.reportId}.txt") },
                    variant = CalmButtonVariant.Secondary,
                )
                CalmButton(
                    text = stringResource(R.string.diag_export_zip),
                    onClick = { zipLauncher.launch("dockbox-diagnostics-${report.reportId}.zip") },
                    variant = CalmButtonVariant.Secondary,
                )
            }
            if (copied) {
                Text(
                    text = stringResource(R.string.error_report_copied),
                    style = MaterialTheme.typography.labelSmall,
                    color = Calm.colors.accent,
                )
            }
            exportStatus?.let {
                Text(it, style = MaterialTheme.typography.labelSmall, color = Calm.colors.accent)
            }
            exportError?.let {
                Text(it, style = MaterialTheme.typography.labelSmall, color = Calm.colors.danger)
            }
            Text(
                text = stringResource(R.string.diag_privacy_notice),
                style = MaterialTheme.typography.labelSmall,
                color = Calm.colors.text3,
            )
            CalmButton(
                text = stringResource(R.string.action_close),
                onClick = onDismiss,
                variant = CalmButtonVariant.Ghost,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
internal fun CrashNoticeDialog(entry: DiagnosticEntry, onDismiss: () -> Unit) {
    val report = remember(entry.reportId) { ErrorReports.fromDiagnosticEntry(entry) }
    ErrorDetailDialog(
        report = report,
        title = stringResource(R.string.crash_notice_title),
        onDismiss = {
            Diagnostics.acknowledgeCrash()
            onDismiss()
        },
    )
}

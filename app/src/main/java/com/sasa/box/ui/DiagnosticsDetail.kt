package com.sasa.box.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import com.sasa.box.R
import com.sasa.box.diagnostics.DiagnosticEntry
import com.sasa.box.diagnostics.Diagnostics
import com.sasa.box.diagnostics.ErrorReport
import com.sasa.box.diagnostics.ErrorReports
import com.sasa.box.diagnostics.ExceptionFormatter
import kotlinx.coroutines.launch

@Composable
internal fun ErrorReportCard(
    report: ErrorReport,
    onView: () -> Unit,
    onClear: () -> Unit,
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = colors.errorContainer.copy(alpha = 0.55f),
        ),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = CircleShape,
                    color = colors.errorContainer,
                    contentColor = colors.onErrorContainer,
                ) {
                    Text(
                        text = "错误",
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                    )
                }
                Text(
                    text = stringResource(R.string.error_detail_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.error,
                    modifier = Modifier.padding(start = 8.dp).weight(1f),
                )
                TextButton(onClick = onClear) {
                    Text(stringResource(R.string.action_close))
                }
            }
            Text(
                text = report.summary,
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurface,
                modifier = Modifier.padding(top = 6.dp),
            )
            Text(
                text = stringResource(R.string.error_report_id, report.reportId),
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
            Row(
                modifier = Modifier.padding(top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                FilledTonalButton(onClick = onView) {
                    Text(stringResource(R.string.error_view_details))
                }
                OutlinedButton(
                    onClick = {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        clipboard?.setPrimaryClip(
                            ClipData.newPlainText("DockBox error report", ErrorReports.copyText(report)),
                        )
                    },
                ) {
                    Text(stringResource(R.string.error_copy_report))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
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

    val colors = MaterialTheme.colorScheme
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = dialogTitle,
                style = MaterialTheme.typography.titleLarge,
                color = colors.onSurface,
            )
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    color = colors.errorContainer,
                    contentColor = colors.onErrorContainer,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Default.Warning, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = report.summary,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                Text(
                    text = stringResource(R.string.error_report_id, report.reportId),
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = colors.onSurfaceVariant,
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
                        color = colors.onSurfaceVariant,
                    )
                }
                if (report.successItems.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.batch_success_items) + report.successItems.joinToString("、"),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
                if (report.failedItems.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.batch_failed_items) + report.failedItems.joinToString("；"),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.error,
                    )
                }
                if (report.remainingItems.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.batch_remaining_items) + report.remainingItems.joinToString("、"),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
                TextButton(onClick = { expanded = !expanded }) {
                    Text(
                        stringResource(
                            if (expanded) R.string.error_hide_details else R.string.error_view_details,
                        ),
                    )
                }
                if (expanded) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = colors.surfaceVariant),
                    ) {
                        Column(Modifier.padding(10.dp)) {
                            Text(
                                text = report.technicalDetail,
                                modifier = Modifier
                                    .heightIn(max = 260.dp)
                                    .verticalScroll(rememberScrollState()),
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                color = colors.onSurfaceVariant,
                            )
                        }
                    }
                }
                HorizontalDivider()
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    OutlinedButton(
                        onClick = {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            clipboard?.setPrimaryClip(
                                ClipData.newPlainText("DockBox error report", ErrorReports.copyText(report)),
                            )
                            copied = true
                        },
                    ) {
                        Text(stringResource(R.string.error_copy_report))
                    }
                    OutlinedButton(
                        onClick = { textLauncher.launch("dockbox-diagnostics-${report.reportId}.txt") },
                    ) {
                        Text(stringResource(R.string.diag_export_text))
                    }
                    OutlinedButton(
                        onClick = { zipLauncher.launch("dockbox-diagnostics-${report.reportId}.zip") },
                    ) {
                        Text(stringResource(R.string.diag_export_zip))
                    }
                }
                if (copied) {
                    Text(
                        text = stringResource(R.string.error_report_copied),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.primary,
                    )
                }
                exportStatus?.let {
                    Text(it, style = MaterialTheme.typography.labelSmall, color = colors.primary)
                }
                exportError?.let {
                    Text(it, style = MaterialTheme.typography.labelSmall, color = colors.error)
                }
                Text(
                    text = stringResource(R.string.diag_privacy_notice),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                )
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.action_close))
                }
            }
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

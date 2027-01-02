package com.sasa.box.ui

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.sasa.box.R
import com.sasa.box.diagnostics.DiagnosticEntry
import com.sasa.box.diagnostics.DiagnosticLevel
import com.sasa.box.diagnostics.Diagnostics
import com.sasa.box.diagnostics.ExceptionFormatter
import com.sasa.box.ui.common.EmptyState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DiagnosticsDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var entries by remember { mutableStateOf<List<DiagnosticEntry>>(emptyList()) }
    var refreshTick by remember { mutableStateOf(0) }
    var levelFilter by remember { mutableStateOf<DiagnosticLevel?>(null) }
    var categoryFilter by remember { mutableStateOf<String?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var errorText by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(refreshTick) {
        entries = withContext(Dispatchers.IO) { Diagnostics.entries(500) }
    }

    val textLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                Diagnostics.exportToUri(context, uri, asZip = false).fold(
                    onSuccess = {
                        status = context.getString(R.string.diag_export_ok)
                        errorText = null
                    },
                    onFailure = {
                        errorText = context.getString(R.string.diag_export_failed, ExceptionFormatter.summary(it))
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
                        status = context.getString(R.string.diag_export_ok)
                        errorText = null
                    },
                    onFailure = {
                        errorText = context.getString(R.string.diag_export_failed, ExceptionFormatter.summary(it))
                    },
                )
            }
        }
    }

    val categories = remember(entries) { entries.map { it.category }.distinct().sorted() }
    val filtered = remember(entries, levelFilter, categoryFilter) {
        entries.filter { entry ->
            (levelFilter == null || entry.level == levelFilter) &&
                (categoryFilter == null || entry.category == categoryFilter)
        }
    }
    val colors = MaterialTheme.colorScheme

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(Modifier.fillMaxSize(), color = colors.background) {
            Column(Modifier.fillMaxSize()) {
                TopAppBar(
                    navigationIcon = {
                        TextButton(onClick = onDismiss) {
                            Text(stringResource(R.string.action_close))
                        }
                    },
                    title = {
                        Column {
                            Text(
                                text = stringResource(R.string.diag_title),
                                style = MaterialTheme.typography.titleLarge,
                                color = colors.onSurface,
                            )
                            Text(
                                text = stringResource(R.string.diag_count, entries.size),
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onSurfaceVariant,
                            )
                        }
                    },
                    actions = {
                        IconButton(onClick = { refreshTick++ }) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = stringResource(R.string.diag_refresh),
                                tint = colors.primary,
                            )
                        }
                        IconButton(onClick = { confirmClear = true }) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = stringResource(R.string.diag_clear),
                                tint = colors.error,
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = colors.background,
                    ),
                )
                HorizontalDivider()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    FilterChip(
                        selected = levelFilter == null,
                        onClick = { levelFilter = null },
                        label = { Text(stringResource(R.string.diag_filter_all_levels)) },
                    )
                    DiagnosticLevel.entries.forEach { level ->
                        FilterChip(
                            selected = levelFilter == level,
                            onClick = { levelFilter = if (levelFilter == level) null else level },
                            label = { Text(level.name) },
                        )
                    }
                }
                if (categories.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        FilterChip(
                            selected = categoryFilter == null,
                            onClick = { categoryFilter = null },
                            label = { Text(stringResource(R.string.diag_filter_all_categories)) },
                        )
                        categories.forEach { category ->
                            FilterChip(
                                selected = categoryFilter == category,
                                onClick = {
                                    categoryFilter = if (categoryFilter == category) null else category
                                },
                                label = { Text(category) },
                            )
                        }
                    }
                }
                status?.let {
                    Text(
                        text = it,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.primary,
                    )
                }
                errorText?.let {
                    Text(
                        text = it,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.error,
                    )
                }
                Text(
                    text = stringResource(R.string.diag_privacy_notice),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = { textLauncher.launch("dockbox-diagnostics-${diagnosticStamp()}.txt") },
                    ) {
                        Text(stringResource(R.string.diag_export_text))
                    }
                    OutlinedButton(
                        onClick = { zipLauncher.launch("dockbox-diagnostics-${diagnosticStamp()}.zip") },
                    ) {
                        Text(stringResource(R.string.diag_export_zip))
                    }
                    Button(
                        onClick = { confirmClear = true },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.error,
                            contentColor = colors.onError,
                        ),
                    ) {
                        Text(stringResource(R.string.diag_clear))
                    }
                }
                HorizontalDivider()
                if (filtered.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        EmptyState(
                            icon = Icons.Default.Warning,
                            title = stringResource(R.string.diag_empty),
                            description = "完成操作后可回到这里刷新查看",
                        )
                    }
                } else {
                    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
                    Box(Modifier.fillMaxSize()) {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            items(filtered, key = { "${it.reportId}-${it.timestampMs}" }) { entry ->
                                DiagnosticEntryCard(entry)
                            }
                        }
                        DockScrollbar(
                            state = listState,
                            modifier = Modifier.align(Alignment.CenterEnd),
                        )
                    }
                }
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(stringResource(R.string.diag_clear_title)) },
            text = { Text(stringResource(R.string.diag_clear_confirm)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        Diagnostics.clear()
                        confirmClear = false
                        status = context.getString(R.string.diag_cleared)
                        errorText = null
                        refreshTick++
                    },
                ) {
                    Text(
                        text = stringResource(R.string.diag_clear_confirm_action),
                        color = colors.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }
}

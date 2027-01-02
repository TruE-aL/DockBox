package com.sasa.box.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerSnapDistance
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sasa.box.diagnostics.Diagnostics
import com.sasa.box.kernel.plugin.PluginKind
import com.sasa.box.kernel.plugin.PluginManifest
import com.sasa.box.plugin.PluginBootstrap
import com.sasa.box.ui.theme.UiSettings
import kotlinx.coroutines.launch
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * DockBox 主界面。
 *
 * 导航结构：
 * - 顶层 HorizontalPager：任意内容区横向跟手拖动切换 Dock 页（阅读器等全屏场景在独立 Dialog 中）
 * - 左侧抽屉：直达与排序
 * - 每个 HOST：默认发现/搜索/源/设置四 Tab + 底栏；实现 HostDockProvider 的插件可整页替换
 * - 顶栏始终由宿主统一持有
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SasaBoxApp(viewModel: AppViewModel = viewModel()) {
    val state by PluginBootstrap.state.collectAsStateWithLifecycle()
    val ready = state as? PluginBootstrap.State.Ready
    val manifests = remember(ready?.revision) {
        ready?.kernel?.installed().orEmpty()
    }
    // 停用的 HOST 不出现在主导航；控制台仍展示其开关以便重新启用
    val visibleManifests = remember(ready?.revision, manifests) {
        manifests.filter { manifest ->
            manifest.kind != PluginKind.HOST || ready?.kernel?.isEnabled(manifest.id) == true
        }
    }
    val ui by viewModel.uiState.collectAsStateWithLifecycle()
    val pendingCrash by Diagnostics.pendingCrash.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(DrawerValue.Closed)

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) viewModel.requestImport(uri)
    }

    val destinations = remember(visibleManifests, ui.orderIds) {
        buildDestinations(visibleManifests, ui.orderIds)
    }
    val pagerState = rememberPagerState(pageCount = { destinations.size })
    val currentDestination = remember(pagerState, destinations) {
        derivedStateOf {
            destinations.getOrNull(pagerState.currentPage) ?: destinations.first()
        }
    }

    // 侧边栏顺序变化 / 插件增减时，把当前页收敛到合法范围
    LaunchedEffect(destinations.size) {
        if (pagerState.currentPage > destinations.lastIndex) {
            pagerState.scrollToPage(destinations.lastIndex.coerceAtLeast(0))
        }
    }

    // 从侧边栏选择目的地 → 平滑滚到对应页
    LaunchedEffect(ui.selectedId, destinations) {
        val index = destinations.indexOfFirst { it.id == ui.selectedId }
        if (index >= 0 && index != pagerState.settledPage && !pagerState.isScrollInProgress) {
            pagerState.animateScrollToPage(index)
        }
    }

    // 翻页结束后同步侧边栏选中项
    LaunchedEffect(pagerState, destinations) {
        snapshotFlow { pagerState.settledPage }.collect { settledPage ->
            destinations.getOrNull(settledPage)?.let {
                viewModel.onSettledPage(it.id)
                android.util.Log.i("DockBox/Nav", "页面切换：${it.title}")
            }
        }
    }

    // 观察连续页坐标的增量，让拖动中的顶栏标题预览方向正确
    var scrollDirection by remember(pagerState) { mutableStateOf(0) }
    LaunchedEffect(pagerState) {
        var previous = pagerState.currentPage + pagerState.currentPageOffsetFraction
        snapshotFlow { pagerState.currentPage + pagerState.currentPageOffsetFraction }
            .collect { rawPage ->
                val delta = rawPage - previous
                if (delta > 0.0001f) {
                    scrollDirection = 1
                } else if (delta < -0.0001f) {
                    scrollDirection = -1
                }
                previous = rawPage
            }
    }
    val targetIndex by remember(pagerState, destinations.size) {
        derivedStateOf {
            val rawPage = pagerState.currentPage + pagerState.currentPageOffsetFraction
            val index = when {
                scrollDirection > 0 -> ceil(rawPage).toInt()
                scrollDirection < 0 -> floor(rawPage).toInt()
                else -> rawPage.roundToInt()
            }
            index.coerceIn(0, (destinations.size - 1).coerceAtLeast(0))
        }
    }
    val previewDestination = destinations.getOrNull(targetIndex) ?: currentDestination.value

    val busyImporting = ui.importing || ui.preparingImport
    val openImport = {
        if (ready != null && !busyImporting) importLauncher.launch(arrayOf("*/*"))
    }

    LaunchedEffect(ui.notice) {
        ui.notice?.let { message ->
            snackbarHostState.showSnackbar(message)
            viewModel.consumeNotice()
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        // 第一页（无上一页）从边缘右滑打开抽屉；其余页面把横向手势留给顶层翻页
        gesturesEnabled = pagerState.currentPage == 0,
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = MaterialTheme.colorScheme.background,
                drawerContentColor = MaterialTheme.colorScheme.onSurface,
            ) {
                SidebarContent(
                    destinations = destinations,
                    currentId = currentDestination.value.id,
                    editing = ui.editingOrder,
                    kernelVersion = ready?.kernel?.kernelVersion,
                    onSelect = { dest ->
                        viewModel.selectDestination(dest.id)
                        scope.launch { drawerState.close() }
                    },
                    onToggleEditing = { viewModel.setEditingOrder(!ui.editingOrder) },
                    onMove = { from, to ->
                        val ids = destinations.map { it.id }.toMutableList()
                        if (from in ids.indices && to in ids.indices) {
                            val item = ids.removeAt(from)
                            ids.add(to, item)
                            viewModel.updateOrder(ids)
                        }
                    },
                )
            }
        },
    ) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            contentColor = MaterialTheme.colorScheme.onSurface,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                val accent = parseAccentColor(previewDestination.accentColor)
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = { scope.launch { drawerState.open() } }) {
                            Icon(
                                imageVector = Icons.Default.Menu,
                                contentDescription = "打开侧边栏",
                            )
                        }
                    },
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "DOCK",
                                color = MaterialTheme.colorScheme.primary,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Black,
                            )
                            Text(
                                text = "BOX",
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Light,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Spacer(Modifier.width(12.dp))
                            Surface(
                                shape = CircleShape,
                                color = if (accent != null) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant
                                },
                            ) {
                                Text(
                                    text = previewDestination.title,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (accent != null) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                            }
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = openImport,
                            enabled = ready != null && !busyImporting,
                        ) {
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = "导入插件包",
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    },
                )
            },
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
        ) { padding ->
            CompositionLocalProvider(LocalOverscrollFactory provides null) {
                BoxWithConstraints(
                    Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .testTag("dock_pager_state_${pagerState.settledPage}_${ui.selectedId}"),
                ) {
                    val edgeOnly = UiSettings.edgeOnlyPageSwipe
                    HorizontalPager(
                        state = pagerState,
                        modifier = Modifier.fillMaxSize().testTag("dock_pager"),
                        userScrollEnabled = !edgeOnly,
                        // 让相邻页参与组合，拖动时两侧页面跟手滑入
                        beyondViewportPageCount = 1,
                        pageSize = PageSize.Fixed(maxWidth),
                        pageSpacing = TRANSITION_PAGE_WIDTH,
                        key = { page -> destinations.getOrNull(page)?.id ?: "__page_$page" },
                        flingBehavior = PagerDefaults.flingBehavior(
                            state = pagerState,
                            pagerSnapDistance = PagerSnapDistance.atMost(1),
                            snapPositionalThreshold = PAGER_SNAP_POSITIONAL_THRESHOLD,
                            snapAnimationSpec = spring(
                                stiffness = Spring.StiffnessMedium,
                                dampingRatio = Spring.DampingRatioNoBouncy,
                            ),
                        ),
                    ) { page ->
                        val destination = destinations.getOrNull(page) ?: return@HorizontalPager
                        val pageModifier = if (destination.kind == DestinationKind.HOST) {
                            Modifier.fillMaxSize()
                        } else {
                            Modifier.fillMaxSize().navigationBarsPadding()
                        }
                        Column(pageModifier) {
                            Box(Modifier.weight(1f)) {
                                when {
                                    ready == null -> BootStatus(state)
                                    destination.kind == DestinationKind.HOST -> HostModule(
                                        kernel = ready.kernel,
                                        destination = destination,
                                        subTab = ui.hostSubTabs[destination.id] ?: 0,
                                        revision = ready.revision,
                                        warnings = ready.warnings,
                                        onUninstall = viewModel::requestUninstall,
                                        onSelectSubTab = { viewModel.selectSubTab(destination.id, it) },
                                    )
                                    destination.kind == DestinationKind.GENERAL -> GeneralPanel(
                                        manifests = manifests,
                                        kernelVersion = ready.kernel.kernelVersion,
                                    )
                                    destination.kind == DestinationKind.MARKET -> MarketPanel(
                                        ready = ready,
                                        manifests = manifests,
                                    )
                                    destination.kind == DestinationKind.AGGREGATE ->
                                        AggregatePanel(kernel = ready.kernel, revision = ready.revision)
                                    else -> PluginDashboard(
                                        ready = ready,
                                        manifests = manifests,
                                        importing = busyImporting,
                                        onImport = openImport,
                                        onUninstall = viewModel::requestUninstall,
                                        onSetEnabled = viewModel::setPluginEnabled,
                                        onOpenSources = viewModel::openSourceManager,
                                    )
                                }
                            }
                        }
                    }

                    if (UiSettings.edgeOnlyPageSwipe) {
                        EdgePageSwipeOverlay(
                            currentPage = pagerState.currentPage,
                            pageCount = destinations.size,
                            onRequestPage = { target ->
                                scope.launch { pagerState.animateScrollToPage(target) }
                            },
                        )
                    }
                }
            }
        }
    }

    ui.pendingImport?.let { prepared ->
        ImportConfirmDialog(
            prepared = prepared,
            importing = ui.importing,
            onDismiss = viewModel::dismissImportDialog,
            onConfirm = { expectedSha256, allowKeyChange ->
                viewModel.confirmImport(expectedSha256, allowKeyChange)
            },
        )
    }

    ui.pendingUninstall?.let { manifest: PluginManifest ->
        UninstallConfirmDialog(
            manifest = manifest,
            uninstalling = ui.uninstalling,
            onDismiss = viewModel::dismissUninstallDialog,
            onConfirm = viewModel::confirmUninstall,
        )
    }

    ui.sourceManagerHost?.let { manifest ->
        ready?.let { state ->
            HostSourceManagerDialog(
                kernel = state.kernel,
                manifest = manifest,
                revision = state.revision,
                onDismiss = viewModel::closeSourceManager,
            )
        }
    }

    ui.lastError?.let { report ->
        ErrorDetailDialog(
            report = report,
            onDismiss = viewModel::dismissError,
        )
    }

    pendingCrash?.let { entry ->
        CrashNoticeDialog(entry = entry, onDismiss = {})
    }
}

private val TRANSITION_PAGE_WIDTH = 56.dp
private const val PAGER_SNAP_POSITIONAL_THRESHOLD = 0.12f

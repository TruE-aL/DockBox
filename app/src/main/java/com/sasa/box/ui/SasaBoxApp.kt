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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerSnapDistance
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sasa.box.R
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
 * DockBox 主界面（Venera-Next 交互范式）：
 * - 手机（<600dp）：顶部下拉抽屉 + 底部上拉抽屉/常驻手柄 + 整页 HorizontalPager 跟手翻页
 * - 中屏（600–1300dp）：收起 NavigationRail（仅图标）+ 顶栏搜索
 * - 宽屏（≥1300dp）：扩展 PermanentDrawerSheet + 顶栏搜索
 * - 顶栏 LargeTopAppBar 随页面滚动折叠；HOST 内子 Tab 在顶部
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SasaBoxApp(viewModel: AppViewModel = viewModel()) {
    val state by PluginBootstrap.state.collectAsStateWithLifecycle()
    val ready = state as? PluginBootstrap.State.Ready
    val manifests = remember(ready?.revision) {
        ready?.kernel?.installed().orEmpty()
    }
    val visibleManifests = remember(ready?.revision, manifests) {
        manifests.filter { manifest ->
            manifest.kind != PluginKind.HOST || ready?.kernel?.isEnabled(manifest.id) == true
        }
    }
    val ui by viewModel.uiState.collectAsStateWithLifecycle()
    val pendingCrash by Diagnostics.pendingCrash.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val drawerState = remember { PullDrawerState() }
    val bottomDrawerState = remember { PullDrawerState() }
    // 两个抽屉互斥：打开任一个前先关闭另一个（scrim 点击各自只关自己）。
    SideEffect {
        drawerState.beforeOpen = { bottomDrawerState.close(scope) }
        bottomDrawerState.beforeOpen = { drawerState.close(scope) }
    }
    val topBarState = rememberTopAppBarState()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(topBarState)
    val noticeSink = remember(viewModel) { { message: String -> viewModel.notify(message) } }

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
        derivedStateOf { destinations.getOrNull(pagerState.currentPage) ?: destinations.first() }
    }
    val drawerBlocking by remember(drawerState, bottomDrawerState) {
        derivedStateOf {
            drawerState.isOpen || drawerState.progress > 0.01f ||
                bottomDrawerState.isOpen || bottomDrawerState.progress > 0.01f
        }
    }

    LaunchedEffect(destinations.size) {
        if (pagerState.currentPage > destinations.lastIndex) {
            pagerState.scrollToPage(destinations.lastIndex.coerceAtLeast(0))
        }
    }

    LaunchedEffect(pagerState, destinations) {
        snapshotFlow { pagerState.settledPage }.collect { settledPage ->
            destinations.getOrNull(settledPage)?.let {
                viewModel.onSettledPage(it.id)
                android.util.Log.i("DockBox/Nav", "页面切换：${it.title}")
            }
        }
    }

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
    val openGlobalSearch = {
        val current = currentDestination.value
        if (current.kind == DestinationKind.HOST) {
            current.hostId?.let { viewModel.selectSubTab(it, 1) }
        } else {
            viewModel.selectDestination(AGGREGATE_ID)
        }
        viewModel.requestSearchFocus()
    }
    val moveDestination = { from: Int, to: Int ->
        val ids = destinations.map { it.id }.toMutableList()
        if (from in ids.indices && to in ids.indices) {
            val item = ids.removeAt(from)
            ids.add(to, item)
            viewModel.updateOrder(ids)
        }
    }

    LaunchedEffect(ui.notice) {
        ui.notice?.let { message ->
            snackbarHostState.showSnackbar(message)
            viewModel.consumeNotice()
        }
    }

    CompositionLocalProvider(LocalUiNotice provides noticeSink) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val widthDp = maxWidth.value
            val navForm = navFormForWidth(widthDp)
            val isPhone = navForm == NavForm.PHONE
            // 从抽屉或宽屏侧栏选择目的地：手机平滑滚页，宽屏直接切换（不翻页）
            LaunchedEffect(ui.selectedId, destinations, isPhone) {
                val index = destinations.indexOfFirst { it.id == ui.selectedId }
                if (index >= 0 && index != pagerState.settledPage && !pagerState.isScrollInProgress) {
                    if (isPhone) pagerState.animateScrollToPage(index) else pagerState.scrollToPage(index)
                }
            }
            val drawerHeight = (maxHeight * 0.6f).coerceIn(320.dp, 560.dp)
            val density = LocalDensity.current
            val drawerHeightPx = with(density) { drawerHeight.toPx() }
            val openThresholdPx = with(density) { 48.dp.toPx() }
            val topBar: @Composable () -> Unit = {
                DockTopAppBar(
                    title = previewDestination.title,
                    isPhone = isPhone,
                    drawerState = drawerState,
                    drawerHeightPx = drawerHeightPx,
                    openThresholdPx = openThresholdPx,
                    ready = ready != null,
                    busyImporting = busyImporting,
                    scrollBehavior = scrollBehavior,
                    onOpenDrawer = { drawerState.open(scope) },
                    onOpenSearch = openGlobalSearch,
                    onImport = openImport,
                )
            }
            val pagerContent: @Composable () -> Unit = {
                DockPagerContent(
                    ready = ready,
                    state = state,
                    manifests = manifests,
                    ui = ui,
                    destinations = destinations,
                    pagerState = pagerState,
                    isPhone = isPhone,
                    drawerBlocking = drawerBlocking,
                    scrollConnection = scrollBehavior.nestedScrollConnection,
                    busyImporting = busyImporting,
                    openImport = openImport,
                    viewModel = viewModel,
                    scope = scope,
                    modifier = Modifier.fillMaxSize().testTag(
                        "dock_pager_state_${pagerState.settledPage}_${ui.selectedId}",
                    ),
                )
            }

            Box(Modifier.fillMaxSize()) {
                when (navForm) {
                    NavForm.PHONE -> Scaffold(
                        modifier = Modifier.fillMaxSize(),
                        containerColor = MaterialTheme.colorScheme.background,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        snackbarHost = { SnackbarHost(snackbarHostState) },
                        topBar = topBar,
                        bottomBar = {
                            BottomNavHandle(
                                currentTitle = currentDestination.value.title,
                                onOpen = { bottomDrawerState.open(scope) },
                                state = bottomDrawerState,
                                scope = scope,
                                drawerHeightPx = drawerHeightPx,
                                openThresholdPx = openThresholdPx,
                            )
                        },
                        contentWindowInsets = WindowInsets(0, 0, 0, 0),
                    ) { padding ->
                        Box(Modifier.fillMaxSize().padding(padding)) { pagerContent() }
                    }
                    NavForm.MEDIUM -> Row(Modifier.fillMaxSize()) {
                        DockNavigationRail(
                            destinations = destinations,
                            currentId = currentDestination.value.id,
                            onSelect = { viewModel.selectDestination(it.id) },
                        )
                        Scaffold(
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            containerColor = MaterialTheme.colorScheme.background,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            snackbarHost = { SnackbarHost(snackbarHostState) },
                            topBar = topBar,
                            contentWindowInsets = WindowInsets(0, 0, 0, 0),
                        ) { padding ->
                            Box(Modifier.fillMaxSize().padding(padding)) { pagerContent() }
                        }
                    }
                    NavForm.EXPANDED -> Row(Modifier.fillMaxSize()) {
                        DockExpandedSidebar(
                            destinations = destinations,
                            currentId = currentDestination.value.id,
                            onSelect = { viewModel.selectDestination(it.id) },
                        )
                        Scaffold(
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            containerColor = MaterialTheme.colorScheme.background,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            snackbarHost = { SnackbarHost(snackbarHostState) },
                            topBar = topBar,
                            contentWindowInsets = WindowInsets(0, 0, 0, 0),
                        ) { padding ->
                            Box(Modifier.fillMaxSize().padding(padding)) { pagerContent() }
                        }
                    }
                }

                TopPullDrawer(
                    state = drawerState,
                    destinations = destinations,
                    currentId = currentDestination.value.id,
                    editing = ui.editingOrder,
                    drawerHeight = drawerHeight,
                    onSelect = { dest ->
                        viewModel.selectDestination(dest.id)
                        drawerState.close(scope)
                    },
                    onToggleEditing = { viewModel.setEditingOrder(!ui.editingOrder) },
                    onMove = moveDestination,
                )
                BottomPullDrawer(
                    state = bottomDrawerState,
                    destinations = destinations,
                    currentId = currentDestination.value.id,
                    editing = ui.editingOrder,
                    drawerHeight = drawerHeight,
                    onSelect = { dest ->
                        viewModel.selectDestination(dest.id)
                        bottomDrawerState.close(scope)
                    },
                    onToggleEditing = { viewModel.setEditingOrder(!ui.editingOrder) },
                    onMove = moveDestination,
                )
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

package com.sasa.box.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerSnapDistance
import androidx.compose.foundation.pager.PagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sasa.box.R
import com.sasa.box.kernel.plugin.PluginManifest
import com.sasa.box.plugin.PluginBootstrap
import com.sasa.box.ui.theme.UiSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DockTopAppBar(
    title: String,
    isPhone: Boolean,
    drawerState: PullDrawerState,
    drawerHeightPx: Float,
    openThresholdPx: Float,
    ready: Boolean,
    busyImporting: Boolean,
    scrollBehavior: TopAppBarScrollBehavior,
    onOpenDrawer: () -> Unit,
    onOpenSearch: () -> Unit,
    onImport: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    LargeTopAppBar(
        modifier = Modifier
            .testTag("dock_top_bar")
            .pullDrawerGesture(
                state = drawerState,
                scope = scope,
                edge = DrawerEdge.TOP,
                drawerHeightPx = drawerHeightPx,
                openThresholdPx = openThresholdPx,
                topBarState = scrollBehavior.state,
                enabled = isPhone,
            ),
        title = { Text(text = title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        navigationIcon = {
            if (isPhone) {
                IconButton(
                    onClick = onOpenDrawer,
                    modifier = Modifier.testTag("drawer_menu_button"),
                ) {
                    Icon(Icons.Default.Menu, contentDescription = "打开侧边栏")
                }
            }
        },
        actions = {
            IconButton(onClick = onOpenSearch) {
                Icon(
                    imageVector = Icons.Default.Search,
                    contentDescription = stringResource(R.string.ui_search_placeholder),
                )
            }
            IconButton(onClick = onImport, enabled = ready && !busyImporting) {
                Icon(Icons.Default.Add, contentDescription = "导入插件包")
            }
        },
        scrollBehavior = scrollBehavior,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DockPagerContent(
    ready: PluginBootstrap.State.Ready?,
    state: PluginBootstrap.State,
    manifests: List<PluginManifest>,
    ui: AppUiState,
    destinations: List<Destination>,
    pagerState: PagerState,
    isPhone: Boolean,
    drawerBlocking: Boolean,
    scrollConnection: NestedScrollConnection,
    busyImporting: Boolean,
    openImport: () -> Unit,
    viewModel: AppViewModel,
    scope: CoroutineScope,
    modifier: Modifier,
) {
    val edgeOnly = UiSettings.edgeOnlyPageSwipe
    val containerModifier = if (isPhone) modifier else modifier.navigationBarsPadding()
    CompositionLocalProvider(LocalOverscrollFactory provides null) {
        BoxWithConstraints(containerModifier.nestedScroll(scrollConnection)) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize().testTag("dock_pager"),
                userScrollEnabled = isPhone && !edgeOnly && !drawerBlocking,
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
                Column(Modifier.fillMaxSize()) {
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
                                searchFocusTick = ui.searchTick,
                            )
                            destination.kind == DestinationKind.GENERAL -> GeneralPanel(
                                manifests = manifests,
                                kernelVersion = ready.kernel.kernelVersion,
                            )
                            destination.kind == DestinationKind.MARKET -> MarketPanel(
                                ready = ready,
                                manifests = manifests,
                            )
                            destination.kind == DestinationKind.AGGREGATE -> AggregatePanel(
                                kernel = ready.kernel,
                                revision = ready.revision,
                                focusSearchTick = ui.searchTick,
                            )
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
            if (isPhone && edgeOnly) {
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

private val TRANSITION_PAGE_WIDTH = 56.dp
private const val PAGER_SNAP_POSITIONAL_THRESHOLD = 0.12f

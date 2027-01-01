package com.sasa.box.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerSnapDistance
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sasa.box.BuildConfig
import com.sasa.box.kernel.SasaKernel
import com.sasa.box.kernel.model.ContentType
import com.sasa.box.kernel.plugin.HostCustomScreen
import com.sasa.box.kernel.plugin.HostUiProvider
import com.sasa.box.kernel.plugin.PluginContext
import com.sasa.box.kernel.plugin.PluginKind
import com.sasa.box.kernel.plugin.PluginManifest
import com.sasa.box.plugin.PluginBootstrap
import com.sasa.box.runtime.python.PythonRuntimeProbe
import com.sasa.box.runtime.python.PythonRuntimeService
import com.sasa.box.ui.content.HostDiscoverTab
import com.sasa.box.ui.content.HostSearchTab
import com.sasa.box.ui.content.HostSourcesTab
import com.sasa.box.ui.theme.UiSettings
import kotlinx.coroutines.launch
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * DockBox 主界面。
 *
 * 导航结构：
 * - 左侧抽屉（右滑打开，点遮罩/左滑关闭）：通用 / 插件 / 聚合 / 各 HOST 插件
 * - 底栏只属于当前 HOST 插件：发现 / 搜索 / 内容源 / 设置
 * - 通用、插件、聚合页没有底栏
 *
 * 抽屉顺序可以编辑并持久化，插件卸载后对应条目自动消失，重新安装后回到末尾。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SasaBoxApp() {
    val state by PluginBootstrap.state.collectAsStateWithLifecycle()
    val ready = state as? PluginBootstrap.State.Ready
    val manifests = remember(ready?.revision) {
        ready?.kernel?.installed().orEmpty()
    }
    val context = androidx.compose.ui.platform.LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(DrawerValue.Closed)

    var selectedId by rememberSaveable { mutableStateOf(GENERAL_ID) }
    var editingOrder by rememberSaveable { mutableStateOf(false) }
    var orderIds by remember { mutableStateOf(loadSidebarOrder(context)) }
    // 每个 HOST 插件独立记住自己的底栏位置，切页回来不会跳回「发现」
    val hostSubTabs = remember { mutableStateMapOf<String, Int>() }

    var pendingImport by remember { mutableStateOf<Uri?>(null) }
    var importing by remember { mutableStateOf(false) }
    var pendingUninstall by remember { mutableStateOf<PluginManifest?>(null) }
    var uninstalling by remember { mutableStateOf(false) }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) pendingImport = uri
    }

    val destinations = remember(manifests, orderIds) {
        buildDestinations(manifests, orderIds)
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
    LaunchedEffect(selectedId, destinations) {
        val index = destinations.indexOfFirst { it.id == selectedId }
        if (index >= 0 && index != pagerState.currentPage) {
            pagerState.animateScrollToPage(index)
        }
    }

    // 上下翻页结束后，把侧边栏选中项同步过去。
    // 用 snapshotFlow 读取 settledPage，避免根组合作用域订阅 Pager 状态。
    LaunchedEffect(pagerState, destinations) {
        snapshotFlow { pagerState.settledPage }.collect { settledPage ->
            destinations.getOrNull(settledPage)?.let {
                selectedId = it.id
                android.util.Log.i("DockBox/Nav", "页面切换：${it.title}")
            }
        }
    }

    val openImport = {
        if (ready != null && !importing) importLauncher.launch(arrayOf("*/*"))
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = true,
        drawerContent = {
            ModalDrawerSheet {
                SidebarContent(
                    destinations = destinations,
                    currentId = currentDestination.value.id,
                    editing = editingOrder,
                    kernelVersion = ready?.kernel?.kernelVersion,
                    onSelect = { dest ->
                        selectedId = dest.id
                        editingOrder = false
                        scope.launch { drawerState.close() }
                    },
                    onToggleEditing = { editingOrder = !editingOrder },
                    onMove = { from, to ->
                        val ids = destinations.map { it.id }.toMutableList()
                        if (from in ids.indices && to in ids.indices) {
                            val item = ids.removeAt(from)
                            ids.add(to, item)
                            orderIds = ids
                            saveSidebarOrder(context, ids)
                        }
                    },
                )
            }
        },
    ) {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    modifier = Modifier.pagerBarDrag(
                        direction = DragDirection.Down,
                        onTrigger = {
                            navigateToPage(
                                destinations = destinations,
                                currentPage = pagerState.currentPage,
                                delta = -1,
                                onNavigate = { target ->
                                    scope.launch { pagerState.animateScrollToPage(target) }
                                },
                            )
                        },
                    ),
                    navigationIcon = {
                        IconButton(onClick = { scope.launch { drawerState.open() } }) {
                            Icon(Icons.Default.Menu, contentDescription = "打开侧边栏")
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
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(
                                text = currentDestination.value.title,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                    actions = {
                        IconButton(onClick = openImport, enabled = ready != null && !importing) {
                            if (importing) {
                                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Default.Add, contentDescription = "导入插件包")
                            }
                        }
                    },
                )
            },
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
        ) { padding ->
            // 内容区只负责页内滚动，不直接翻页；HOST 切换只由顶栏/底栏拖拽触发。
            // 页间距本身是一条很短的过渡页，切换时与页面一起移动，不做额外缩放。
            CompositionLocalProvider(LocalOverscrollFactory provides null) {
                BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
                    val density = LocalDensity.current
                    val viewportHeightPx = with(density) { maxHeight.toPx() }
                    val transitionHeightPx = with(density) { TRANSITION_PAGE_HEIGHT.toPx() }
                    // 观察连续页坐标的增量，让过渡页文案和箭头方向在动画反向时立即更新。
                    var scrollDirection by remember(pagerState) { mutableStateOf(0) }
                    LaunchedEffect(pagerState) {
                        var previous = pagerState.currentPage +
                            pagerState.currentPageOffsetFraction
                        snapshotFlow {
                            pagerState.currentPage + pagerState.currentPageOffsetFraction
                        }.collect { rawPage ->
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
                            val rawPage = pagerState.currentPage +
                                pagerState.currentPageOffsetFraction
                            val index = when {
                                scrollDirection > 0 -> ceil(rawPage).toInt()
                                scrollDirection < 0 -> floor(rawPage).toInt()
                                else -> rawPage.roundToInt()
                            }
                            index.coerceIn(0, (destinations.size - 1).coerceAtLeast(0))
                        }
                    }
                    val target = destinations.getOrNull(targetIndex)
                    VerticalPager(
                        state = pagerState,
                        modifier = Modifier.fillMaxSize(),
                        userScrollEnabled = false,
                        // 只组合当前可见页；前后页在真正进入视野时再创建。
                        beyondViewportPageCount = 0,
                        pageSize = PageSize.Fixed(maxHeight),
                        pageSpacing = TRANSITION_PAGE_HEIGHT,
                        key = { page -> destinations.getOrNull(page)?.id ?: "__page_$page" },
                        // 页面切换由顶栏/底栏手势调用 animateScrollToPage，内容区不再接收
                        // 用户拖拽；保留吸附参数，避免程序化滚动在边界附近来回弹动。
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
                        val destination = destinations.getOrNull(page) ?: return@VerticalPager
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
                                        subTab = hostSubTabs[destination.id] ?: 0,
                                        revision = ready.revision,
                                        warnings = ready.warnings,
                                        onUninstall = { pendingUninstall = it },
                                        onSelectSubTab = { hostSubTabs[destination.id] = it },
                                    )
                                    destination.kind == DestinationKind.GENERAL -> GeneralPanel(
                                        manifests = manifests,
                                        kernelVersion = ready.kernel.kernelVersion,
                                    )
                                    destination.kind == DestinationKind.AGGREGATE ->
                                        AggregatePanel(manifests)
                                    else -> PluginDashboard(
                                        ready = ready,
                                        manifests = manifests,
                                        importing = importing,
                                        onImport = openImport,
                                        onUninstall = { pendingUninstall = it },
                                    )
                                }
                            }
                            if (destination.kind == DestinationKind.HOST && ready != null) {
                                HostBottomBar(
                                    kernel = ready.kernel,
                                    hostId = destination.hostId,
                                    revision = ready.revision,
                                    contentType = destination.contentType,
                                    selected = hostSubTabs[destination.id] ?: 0,
                                    onSelect = { hostSubTabs[destination.id] = it },
                                    onSwipeUp = {
                                        navigateToPage(
                                            destinations = destinations,
                                            currentPage = pagerState.currentPage,
                                            delta = 1,
                                            onNavigate = { target ->
                                                scope.launch { pagerState.animateScrollToPage(target) }
                                            },
                                        )
                                    },
                                )
                            }
                        }
                    }

                    if (target != null) {
                        TransitionPage(
                            title = target.title,
                            movingForward = scrollDirection >= 0,
                            modifier = Modifier.offset {
                                val rawPage = pagerState.currentPage +
                                    pagerState.currentPageOffsetFraction
                                val progress = rawPage - floor(rawPage)
                                val y = viewportHeightPx -
                                    progress * (viewportHeightPx + transitionHeightPx)
                                IntOffset(0, y.roundToInt())
                            },
                        )
                    }
                }
            }
        }
    }

    pendingImport?.let { uri ->
        AlertDialog(
            onDismissRequest = { if (!importing) pendingImport = null },
            icon = { Icon(Icons.Default.Warning, contentDescription = null) },
            title = { Text("导入外部插件？") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("插件包中的 DEX 代码会在 DockBox 进程内执行，拥有与宿主相同的应用权限。只导入你信任的来源。")
                    Text(
                        text = uri.lastPathSegment ?: "所选文件",
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text("导入不会覆盖同 id 的现有插件。")
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !importing,
                    onClick = {
                        pendingImport = null
                        importing = true
                        scope.launch {
                            val outcome = runCatching {
                                PluginBootstrap.importPackage(context.applicationContext, uri)
                            }.getOrElse {
                                PluginBootstrap.ImportOutcome(
                                    false,
                                    it.message ?: it.javaClass.simpleName,
                                )
                            }
                            importing = false
                            snackbarHostState.showSnackbar(outcome.message)
                        }
                    },
                ) { Text(if (importing) "导入中…" else "继续导入") }
            },
            dismissButton = {
                TextButton(onClick = { pendingImport = null }, enabled = !importing) {
                    Text("取消")
                }
            },
        )
    }

    pendingUninstall?.let { manifest ->
        AlertDialog(
            onDismissRequest = { if (!uninstalling) pendingUninstall = null },
            title = { Text("卸载 ${manifest.name}？") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("会级联卸载挂在它下面的子插件，并删除插件目录。之后可以重新导入。")
                    Text(
                        text = manifest.id,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !uninstalling,
                    onClick = {
                        pendingUninstall = null
                        uninstalling = true
                        scope.launch {
                            val outcome = runCatching {
                                PluginBootstrap.uninstallPlugin(context.applicationContext, manifest.id)
                            }.getOrElse {
                                PluginBootstrap.ImportOutcome(
                                    false,
                                    it.message ?: it.javaClass.simpleName,
                                )
                            }
                            uninstalling = false
                            snackbarHostState.showSnackbar(outcome.message)
                        }
                    },
                ) { Text(if (uninstalling) "卸载中…" else "卸载") }
            },
            dismissButton = {
                TextButton(onClick = { pendingUninstall = null }, enabled = !uninstalling) {
                    Text("取消")
                }
            },
        )
    }
}

// ────────────────────────────────────────────────
// 侧边栏
// ────────────────────────────────────────────────

@Composable
private fun SidebarContent(
    destinations: List<Destination>,
    currentId: String,
    editing: Boolean,
    kernelVersion: String?,
    onSelect: (Destination) -> Unit,
    onToggleEditing: () -> Unit,
    onMove: (from: Int, to: Int) -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp, top = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = "DOCKBOX",
                    style = MaterialTheme.typography.titleLarge,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = if (editing) "调整顺序：↑ ↓" else "插件宿主",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = onToggleEditing) {
                Icon(
                    imageVector = if (editing) Icons.Default.Done else Icons.Default.Edit,
                    contentDescription = if (editing) "完成排序" else "调整侧边栏顺序",
                )
            }
        }

        Spacer(Modifier.height(12.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Spacer(Modifier.height(8.dp))

        LazyColumn(Modifier.weight(1f)) {
            items(count = destinations.size, key = { destinations[it].id }) { index ->
                val dest = destinations[index]
                SidebarRow(
                    destination = dest,
                    selected = dest.id == currentId,
                    editing = editing,
                    canMoveUp = index > 0,
                    canMoveDown = index < destinations.lastIndex,
                    onSelect = { onSelect(dest) },
                    onMoveUp = { onMove(index, index - 1) },
                    onMoveDown = { onMove(index, index + 1) },
                )
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Text(
            text = "v${BuildConfig.VERSION_NAME} · 内核 ${kernelVersion ?: "-"} · " +
                "${destinations.count { it.kind == DestinationKind.HOST }} 个主插件",
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 14.dp),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SidebarRow(
    destination: Destination,
    selected: Boolean,
    editing: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onSelect: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
) {
    if (editing) {
        Surface(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
            shape = RoundedCornerShape(28.dp),
            color = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
        ) {
            Row(
                modifier = Modifier.padding(start = 16.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(destination.icon, contentDescription = null)
                Spacer(Modifier.width(16.dp))
                Text(
                    text = destination.title,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.labelLarge,
                )
                IconButton(onClick = onMoveUp, enabled = canMoveUp) {
                    Icon(Icons.Default.KeyboardArrowUp, contentDescription = "上移")
                }
                IconButton(onClick = onMoveDown, enabled = canMoveDown) {
                    Icon(Icons.Default.KeyboardArrowDown, contentDescription = "下移")
                }
            }
        }
    } else {
        NavigationDrawerItem(
            label = { Text(destination.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            selected = selected,
            onClick = onSelect,
            icon = { Icon(destination.icon, contentDescription = null) },
            modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding),
        )
    }
}

// ────────────────────────────────────────────────
// 通用
// ────────────────────────────────────────────────

@Composable
private fun GeneralPanel(manifests: List<PluginManifest>, kernelVersion: String) {
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            HeroCard(
                title = "通用",
                body = "DockBox 的总配置。外观、存储与内核信息都集中在这里，不跟具体插件绑定。",
                count = manifests.size,
            )
        }
        item { SectionTitle("外观") }
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                ),
            ) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    SettingSwitch(
                        title = "动态取色",
                        subtitle = "跟随壁纸生成 Material You 配色（Android 12+）",
                        checked = UiSettings.dynamicColor,
                        onCheckedChange = UiSettings::updateDynamicColor,
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    SettingSwitch(
                        title = "纯黑模式",
                        subtitle = "深色模式下用纯黑背景，OLED 省电",
                        checked = UiSettings.pureBlack,
                        onCheckedChange = UiSettings::updatePureBlack,
                    )
                }
            }
        }
        item { SectionTitle("关于") }
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                ),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    MetaRow("DockBox", "v${BuildConfig.VERSION_NAME}")
                    MetaRow("内核", kernelVersion)
                    MetaRow("已装插件", "${manifests.size} 个")
                    MetaRow("包名", BuildConfig.APPLICATION_ID)
                }
            }
        }
        item { HintCard("侧边栏顺序可在抽屉右上角的铅笔按钮里调整，长按不生效。") }
    }
}

@Composable
private fun SettingSwitch(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

// ────────────────────────────────────────────────
// 聚合（占位）
// ────────────────────────────────────────────────

@Composable
private fun AggregatePanel(manifests: List<PluginManifest>) {
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            HeroCard(
                title = "聚合",
                body = "把各主插件的内容聚合成一个入口。它本身也是一个插件，等 HOST 插件提供统一检索能力后接入。",
                count = manifests.count { it.kind == PluginKind.HOST },
                countLabel = "个可聚合主插件",
            )
        }
        item { HintCard("聚合功能尚未实现：先完成 HOST 插件的发现/搜索接口，再在这里做跨插件聚合。") }
    }
}

// ────────────────────────────────────────────────
// 插件控制台
// ────────────────────────────────────────────────

@Composable
private fun PluginDashboard(
    ready: PluginBootstrap.State.Ready,
    manifests: List<PluginManifest>,
    importing: Boolean,
    onImport: () -> Unit,
    onUninstall: (PluginManifest) -> Unit,
) {
    val tree = remember(manifests) { buildTreeRows(manifests) }
    val runtimes = remember(ready.revision) { ready.kernel.runtimes() }
    val context = LocalContext.current
    var runtimeProbeTick by remember { mutableStateOf(0) }
    val pythonRuntimeStatus = remember(ready.revision, runtimeProbeTick) {
        PythonRuntimeProbe.inspect(context)
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            HeroCard(
                title = "把内容装进 Dock",
                body = "DockBox 只提供内核、插件树和扩展点。漫画、影视、小说、音乐都由 HOST 插件接入，能力由 ADDON 叠加。",
                count = manifests.size,
            )
        }
        item {
            Button(
                onClick = onImport,
                enabled = !importing,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (importing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(Modifier.size(10.dp))
                    Text("正在导入…")
                } else {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Spacer(Modifier.size(10.dp))
                    Text("导入 .sasap / .zip 插件包")
                }
            }
        }
        if (ready.warnings.isNotEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                    ),
                    shape = RoundedCornerShape(18.dp),
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Warning, contentDescription = null)
                            Spacer(Modifier.size(8.dp))
                            Text("启动警告", fontWeight = FontWeight.SemiBold)
                        }
                        ready.warnings.forEach { warning ->
                            Text(warning, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
        item { SectionTitle("内置运行时服务") }
        if (runtimes.isEmpty()) {
            item { HintCard("没有注册内置运行时服务") }
        } else {
            item {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        runtimes.forEach { runtime ->
                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = runtime.name,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Text(
                                        text = if (runtime.builtin) "内置 · 不可卸载" else "可更新",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontFamily = FontFamily.Monospace,
                                    )
                                }
                                Text(
                                    text = "${runtime.id} · ${runtime.version}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                runtime.description?.takeIf { it.isNotBlank() }?.let { desc ->
                                    Text(
                                        text = desc,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (runtime.id == PythonRuntimeService.RUNTIME_ID) {
                                    Text(
                                        text = if (pythonRuntimeStatus.compatible) {
                                            "外部组件：已安装 ${pythonRuntimeStatus.versionName ?: ""} (${pythonRuntimeStatus.versionCode})"
                                        } else {
                                            "外部组件：${pythonRuntimeStatus.message}"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (pythonRuntimeStatus.compatible) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.error
                                        },
                                    )
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        TextButton(onClick = { runtimeProbeTick += 1 }) {
                                            Text("重新检测")
                                        }
                                        if (!pythonRuntimeStatus.compatible) {
                                            TextButton(
                                                onClick = {
                                                    runCatching {
                                                        context.startActivity(
                                                            Intent(
                                                                Intent.ACTION_VIEW,
                                                                Uri.parse(DOCKBOX_RELEASE_URL),
                                                            ),
                                                        )
                                                    }
                                                },
                                            ) { Text("打开下载页") }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        item { SectionTitle("插件依赖树") }
        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                ),
            ) {
                if (tree.isEmpty()) {
                    Box(
                        Modifier.fillMaxWidth().padding(24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "还没有安装插件",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    Column(Modifier.padding(vertical = 12.dp, horizontal = 12.dp)) {
                        tree.forEach { row -> TreeRowView(row) }
                    }
                }
            }
        }
        item { SectionTitle("已安装插件") }
        if (manifests.isEmpty()) {
            item { HintCard("还没有安装任何插件") }
        } else {
            items(manifests, key = { it.id }) { manifest ->
                PluginCard(
                    manifest = manifest,
                    warnings = ready.warnings.filter { it.contains(manifest.id) },
                    onUninstall = if (manifest.engine == "dex") {
                        { onUninstall(manifest) }
                    } else {
                        null
                    },
                )
            }
        }
    }
}

private data class TreeRow(
    val manifest: PluginManifest,
    val depth: Int,
    val prefix: String,
)

private fun buildTreeRows(manifests: List<PluginManifest>): List<TreeRow> {
    if (manifests.isEmpty()) return emptyList()
    val ids = manifests.map { it.id }.toSet()
    val byParent = manifests.groupBy { it.parentId }
    val roots = manifests
        .filter { it.parentId == null || it.parentId !in ids }
        .sortedBy { it.id }

    val rows = mutableListOf<TreeRow>()

    fun walk(parent: PluginManifest, ancestorLast: List<Boolean>) {
        val children = byParent[parent.id].orEmpty().sortedBy { it.id }
        children.forEachIndexed { index, child ->
            val last = index == children.lastIndex
            val prefix = buildString {
                ancestorLast.forEach { wasLast -> append(if (wasLast) "   " else "│  ") }
                append(if (last) "└─ " else "├─ ")
            }
            rows += TreeRow(child, ancestorLast.size + 1, prefix)
            walk(child, ancestorLast + last)
        }
    }

    roots.forEachIndexed { index, root ->
        rows += TreeRow(root, 0, "")
        walk(root, listOf(index == roots.lastIndex))
    }
    return rows
}

@Composable
private fun TreeRowView(row: TreeRow) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = row.prefix,
            fontFamily = FontFamily.Monospace,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Column(Modifier.weight(1f)) {
            Text(
                text = row.manifest.name,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = row.manifest.id +
                    (row.manifest.extensionPointId?.let { " · $it" } ?: ""),
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        PluginKindBadge(row.manifest.kind)
    }
}

// ────────────────────────────────────────────────
// HOST 插件
// ────────────────────────────────────────────────

private const val BASE_HOST_TABS = 4

private data class HostSubTabDef(val title: String, val icon: ImageVector)

private fun hostSubTabs(
    type: ContentType,
    customScreens: List<HostCustomScreen> = emptyList(),
): List<HostSubTabDef> {
    val sourceLabel = when (type) {
        ContentType.VIDEO, ContentType.LIVE -> "影视源"
        ContentType.COMIC -> "漫画源"
        ContentType.NOVEL -> "书源"
        ContentType.MUSIC -> "音源"
    }
    return listOf(
        HostSubTabDef("发现", Icons.Default.Explore),
        HostSubTabDef("搜索", Icons.Default.Search),
        HostSubTabDef(sourceLabel, Icons.Default.MenuBook),
        HostSubTabDef("设置", Icons.Default.Settings),
    ) + customScreens.map { screen ->
        HostSubTabDef(screen.title, Icons.Default.Extension)
    }
}

@Composable
private fun HostBottomBar(
    kernel: SasaKernel,
    hostId: String?,
    revision: Long,
    contentType: ContentType?,
    selected: Int,
    onSelect: (Int) -> Unit,
    onSwipeUp: () -> Unit,
) {
    val customScreens = remember(kernel, hostId, revision) {
        hostId?.let { id -> (kernel.plugin(id) as? HostUiProvider)?.customScreens().orEmpty() }
            .orEmpty()
    }
    val tabs = remember(contentType, customScreens) {
        hostSubTabs(contentType ?: ContentType.COMIC, customScreens)
    }
    val safeSelected = selected.coerceIn(0, (tabs.size - 1).coerceAtLeast(0))
    NavigationBar(
        modifier = Modifier.pagerBarDrag(
            direction = DragDirection.Up,
            onTrigger = onSwipeUp,
        ),
    ) {
        tabs.forEachIndexed { index, tab ->
            NavigationBarItem(
                selected = index == safeSelected,
                onClick = { onSelect(index) },
                icon = { Icon(tab.icon, contentDescription = tab.title) },
                label = { Text(tab.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            )
        }
    }
}

@Composable
private fun HostModule(
    kernel: SasaKernel,
    destination: Destination,
    subTab: Int,
    revision: Long,
    warnings: List<String>,
    onUninstall: (PluginManifest) -> Unit,
    onSelectSubTab: (Int) -> Unit,
) {
    val contentType = destination.contentType ?: return
    val hostId = destination.hostId ?: return
    val host = remember(kernel, hostId, revision) {
        kernel.manifest(hostId)
    }
    val customScreens = remember(kernel, hostId, revision) {
        (kernel.plugin(hostId) as? HostUiProvider)?.customScreens().orEmpty()
    }
    val customIndex = subTab - BASE_HOST_TABS
    if (customIndex in customScreens.indices) {
        HostCustomScreenView(customScreens[customIndex], kernel.pluginContext)
        return
    }
    val effectiveSubTab = if (subTab >= BASE_HOST_TABS) 0 else subTab

    when (effectiveSubTab) {
        0 -> HostDiscoverTab(
            kernel = kernel,
            hostId = hostId,
            hostName = host?.name ?: destination.title,
            hostDescription = host?.description,
            contentType = contentType,
            revision = revision,
            onOpenSources = { onSelectSubTab(2) },
        )
        1 -> HostSearchTab(
            kernel = kernel,
            hostId = hostId,
            hostName = host?.name ?: destination.title,
            hostDescription = host?.description,
            contentType = contentType,
            revision = revision,
            onOpenSources = { onSelectSubTab(2) },
        )
        2 -> HostSourcesTab(
            kernel = kernel,
            hostId = hostId,
            contentType = contentType,
            revision = revision,
            onOpenDiscover = { onSelectSubTab(0) },
        )
        else -> HostSettingsTab(
            kernel = kernel,
            host = host,
            destination = destination,
            revision = revision,
            warnings = warnings.filter { it.contains(hostId) },
            onUninstall = onUninstall,
        )
    }
}

@Composable
private fun HostCustomScreenView(
    screen: HostCustomScreen,
    pluginContext: PluginContext,
) {
    AndroidView(
        factory = { context ->
            runCatching { screen.createView(context, pluginContext) }
                .getOrElse { error ->
                    android.widget.TextView(context).apply {
                        text = "自定义界面创建失败：${error.message ?: error.javaClass.simpleName}"
                        setPadding(48, 48, 48, 48)
                    }
                }
        },
        modifier = Modifier.fillMaxSize(),
    )
}

@Composable
private fun HostSettingsTab(
    kernel: SasaKernel,
    host: PluginManifest?,
    destination: Destination,
    revision: Long,
    warnings: List<String>,
    onUninstall: (PluginManifest) -> Unit,
) {
    val children = remember(kernel, destination.hostId, revision) {
        destination.hostId?.let { kernel.childrenOf(it) }.orEmpty()
    }
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { SectionTitle("插件信息") }
        item {
            if (host == null) {
                HintCard("找不到插件清单")
            } else {
                PluginCard(
                    manifest = host,
                    warnings = warnings,
                    onUninstall = if (host.engine == "dex") {
                        { onUninstall(host) }
                    } else {
                        null
                    },
                )
            }
        }
        item { SectionTitle("挂载的子插件") }
        if (children.isEmpty()) {
            item { HintCard("没有子插件挂在这个主插件上") }
        } else {
            items(children, key = { it }) { id ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                ) {
                    Text(
                        text = id,
                        modifier = Modifier.padding(16.dp),
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
    }
}

// ────────────────────────────────────────────────
// 通用组件
// ────────────────────────────────────────────────

@Composable
private fun BootStatus(state: PluginBootstrap.State) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        when (state) {
            PluginBootstrap.State.Initializing -> Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                CircularProgressIndicator()
                Text("正在装载 DockBox 内核…")
            }
            is PluginBootstrap.State.Failed -> Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(Icons.Default.Warning, contentDescription = null, modifier = Modifier.size(36.dp))
                Text("内核启动失败", style = MaterialTheme.typography.titleLarge)
                Text(
                    state.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            is PluginBootstrap.State.Ready -> Unit
        }
    }
}

@Composable
private fun TransitionPage(
    title: String,
    movingForward: Boolean,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth().height(TRANSITION_PAGE_HEIGHT),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 1.dp,
    ) {
        Row(
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = if (movingForward) {
                    Icons.Default.KeyboardArrowDown
                } else {
                    Icons.Default.KeyboardArrowUp
                },
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = "进入 $title",
                style = MaterialTheme.typography.labelLarge,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text = text, style = MaterialTheme.typography.titleLarge)
}

@Composable
private fun PluginCard(
    manifest: PluginManifest,
    warnings: List<String>,
    onUninstall: (() -> Unit)? = null,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = manifest.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                PluginKindBadge(manifest.kind)
            }
            Text(
                text = manifest.id,
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            MetaRow("版本", "v${manifest.version} · api ${manifest.apiVersion}")
            MetaRow("关系", manifest.parentId?.let { "$it / ${manifest.extensionPointId ?: "?"}" } ?: "root")
            MetaRow("引擎", manifest.engine)
            if (manifest.extensionPoints.isNotEmpty()) {
                MetaRow("扩展点", manifest.extensionPoints.joinToString { it.id })
            }
            manifest.description?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium)
            }
            warnings.forEach { warning ->
                Text(
                    text = warning,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            if (onUninstall != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(onClick = onUninstall) {
                        Text("卸载", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
}

@Composable
private fun PluginKindBadge(kind: PluginKind) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (kind == PluginKind.HOST) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.secondaryContainer
        },
    ) {
        Text(
            text = kind.name,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            style = MaterialTheme.typography.labelMedium,
            fontFamily = FontFamily.Monospace,
        )
    }
}

@Composable
private fun MetaRow(label: String, value: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
        )
    }
}

@Composable
private fun HeroCard(
    title: String,
    body: String,
    count: Int,
    countLabel: String = "个插件",
) {
    Card(
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
        ),
    ) {
        Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            Text(body, style = MaterialTheme.typography.bodyMedium)
            Text(
                text = "$count $countLabel",
                style = MaterialTheme.typography.labelMedium,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun HintCard(text: String) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

// ────────────────────────────────────────────────
// 目的地模型
// ────────────────────────────────────────────────

private enum class DestinationKind { GENERAL, PLUGINS, AGGREGATE, HOST }

private data class Destination(
    val id: String,
    val title: String,
    val icon: ImageVector,
    val kind: DestinationKind,
    val hostId: String? = null,
    val contentType: ContentType? = null,
)

private fun buildDestinations(
    manifests: List<PluginManifest>,
    orderIds: List<String>,
): List<Destination> {
    val fixed = listOf(
        Destination(GENERAL_ID, "通用", Icons.Default.Settings, DestinationKind.GENERAL),
        Destination(PLUGINS_ID, "插件", Icons.Default.Add, DestinationKind.PLUGINS),
        Destination(AGGREGATE_ID, "聚合", Icons.Default.Explore, DestinationKind.AGGREGATE),
    )
    val hosts = manifests
        .filter { it.kind == PluginKind.HOST && it.contentType != null }
        .sortedBy { it.id }
        .map { manifest ->
            Destination(
                id = manifest.id,
                title = manifest.name,
                icon = iconFor(manifest.contentType ?: ContentType.COMIC),
                kind = DestinationKind.HOST,
                hostId = manifest.id,
                contentType = manifest.contentType,
            )
        }

    val all = fixed + hosts
    val byId = all.associateBy { it.id }
    val ordered = orderIds.mapNotNull { byId[it] }
    return ordered + all.filter { it.id !in orderIds }
}

private fun sourceLabel(type: ContentType?): String = when (type) {
    ContentType.VIDEO, ContentType.LIVE -> "影视源"
    ContentType.COMIC -> "漫画源"
    ContentType.NOVEL -> "书源"
    ContentType.MUSIC -> "音源"
    null -> "内容源"
}

private fun iconFor(type: ContentType): ImageVector = when (type) {
    ContentType.VIDEO, ContentType.LIVE -> Icons.Default.Movie
    ContentType.COMIC, ContentType.NOVEL -> Icons.Default.MenuBook
    ContentType.MUSIC -> Icons.Default.MusicNote
}

private fun loadSidebarOrder(context: Context): List<String> =
    context.getSharedPreferences(UI_PREFS, Context.MODE_PRIVATE)
        .getString(KEY_SIDEBAR_ORDER, null)
        ?.split(',')
        ?.filter { it.isNotBlank() }
        .orEmpty()

private fun saveSidebarOrder(context: Context, ids: List<String>) {
    context.getSharedPreferences(UI_PREFS, Context.MODE_PRIVATE)
        .edit()
        .putString(KEY_SIDEBAR_ORDER, ids.joinToString(","))
        .apply()
}

private enum class DragDirection { Up, Down }

@Composable
private fun Modifier.pagerBarDrag(
    direction: DragDirection,
    enabled: Boolean = true,
    onTrigger: () -> Unit,
): Modifier {
    val thresholdPx = with(LocalDensity.current) { BAR_DRAG_THRESHOLD.toPx() }
    val latestOnTrigger by rememberUpdatedState(onTrigger)
    return pointerInput(enabled, direction, thresholdPx) {
        if (!enabled) return@pointerInput
        var accumulated = 0f
        var triggered = false

        detectVerticalDragGestures(
            onDragStart = {
                accumulated = 0f
                triggered = false
            },
            onDragEnd = {
                accumulated = 0f
                triggered = false
            },
            onDragCancel = {
                accumulated = 0f
                triggered = false
            },
        ) { change, dragAmount ->
            accumulated += dragAmount
            val reachedThreshold = when (direction) {
                DragDirection.Up -> accumulated <= -thresholdPx
                DragDirection.Down -> accumulated >= thresholdPx
            }
            if (reachedThreshold && !triggered) {
                triggered = true
                change.consume()
                latestOnTrigger()
            } else if (triggered) {
                // Keep the rest of this drag away from the bar's clickable children.
                change.consume()
            }
        }
    }
}

private fun navigateToPage(
    destinations: List<Destination>,
    currentPage: Int,
    delta: Int,
    onNavigate: (Int) -> Unit,
) {
    if (delta == 0 || destinations.getOrNull(currentPage) == null) return
    val hosts = destinations.indices.filter {
        destinations[it].kind == DestinationKind.HOST
    }
    val target = if (delta < 0) {
        hosts.lastOrNull { it < currentPage }
    } else {
        hosts.firstOrNull { it > currentPage }
    } ?: return
    onNavigate(target)
}

private val TRANSITION_PAGE_HEIGHT = 56.dp
private const val PAGER_SNAP_POSITIONAL_THRESHOLD = 0.12f
private val BAR_DRAG_THRESHOLD = 48.dp

private const val DOCKBOX_RELEASE_URL = "https://github.com/TruE-aL/DockBox/releases/tag/nightly"
private const val UI_PREFS = "dockbox_ui"
private const val KEY_SIDEBAR_ORDER = "sidebar_order"
private const val GENERAL_ID = "__general"
private const val PLUGINS_ID = "__plugins"
private const val AGGREGATE_ID = "__aggregate"

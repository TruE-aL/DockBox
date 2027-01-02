package com.sasa.box.ui.screenshot

import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sasa.box.kernel.SasaKernel
import com.sasa.box.kernel.model.ContentType
import com.sasa.box.kernel.model.MediaItem
import com.sasa.box.kernel.plugin.PluginManifest
import com.sasa.box.library.LibraryStore
import com.sasa.box.market.MarketEntry
import com.sasa.box.market.MarketPlugin
import com.sasa.box.network.CleartextAllowlist
import com.sasa.box.plugin.PluginBootstrap
import com.sasa.box.ui.AggregatePanel
import com.sasa.box.ui.GeneralPanel
import com.sasa.box.ui.HostModule
import com.sasa.box.ui.MarketEntryCard
import com.sasa.box.ui.PluginDashboard
import com.sasa.box.ui.buildDestinations
import com.sasa.box.ui.content.SourceRepository
import com.sasa.box.ui.theme.DockBoxTheme
import com.sasa.box.ui.theme.UiSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "zh-rCN-w411dp-h891dp-mdpi")
open class AppScreenshotTest {

    protected open val form: String = "phone"

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var kernel: SasaKernel
    private lateinit var hostManifest: PluginManifest
    private lateinit var source: TestContentSource

    private enum class Mode(val key: String, val dark: Boolean, val amoled: Boolean) {
        Light("light", dark = false, amoled = false),
        Dark("dark", dark = true, amoled = false),
        Amoled("amoled", dark = true, amoled = true),
    }

    private val screens = listOf(
        "aggregate" to "书架样本作品",
        "general" to "DockBox 的总配置",
        "plugins" to "演示插件",
        "market" to "漫画聚合演示",
        "host_discover" to "发现样例作品",
        "host_search" to "搜索 演示插件",
        "host_sources" to "演示源",
        "host_settings" to "插件信息",
    )

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        UiSettings.attach(context)
        LibraryStore.attach(context)
        CleartextAllowlist.init(context)
        UiSettings.updateThemeSource("custom")
        UiSettings.updateCustomAccent("#2B8CEE")
        UiSettings.updateLibraryLayout("comfortable")
        hostManifest = testHostManifest()
        kernel = SasaKernel(TestPluginContext(context), context.classLoader)
        kernel.installAll(listOf(TestHostPlugin(hostManifest)))
        source = TestContentSource(
            id = "demo.source",
            name = "演示源",
            homeItems = listOf(
                MediaItem(id = "home-1", title = "发现样例作品", subtitle = "演示源", sourceId = "demo.source"),
                MediaItem(id = "home-2", title = "第二部样例作品", subtitle = "演示源", sourceId = "demo.source"),
            ),
        )
        kernel.registerSource(source, hostManifest.id)
        SourceRepository.bind(context, kernel)
        runBlocking(Dispatchers.IO) {
            LibraryStore.clearAll(context)
            LibraryStore.setOnShelf(
                context = context,
                item = MediaItem(
                    id = "shelf-1",
                    title = "书架样本作品",
                    subtitle = "演示源",
                    sourceId = source.id,
                ),
                sourceId = source.id,
                contentType = source.contentType,
                sourceName = source.name,
                onShelf = true,
            )
        }
    }

    @Test
    fun captureAllScreens() {
        val modeState = mutableStateOf(Mode.Light)
        var screenState by mutableStateOf("aggregate")
        val ready = PluginBootstrap.State.Ready(kernel = kernel, revision = 1L, warnings = emptyList())
        val destination = buildDestinations(listOf(hostManifest), emptyList()).first { it.hostId == hostManifest.id }
        val marketEntries = listOf(
            MarketEntry(
                plugin = MarketPlugin(
                    id = "host.comic",
                    name = "漫画聚合演示",
                    kind = "HOST",
                    contentType = "COMIC",
                    version = "1.4.0",
                    engine = "dex",
                    url = "https://example.com/host-comic.sasap",
                    size = 1_234_567,
                    sha256 = "0".repeat(64),
                    signature = "abc",
                    author = "DockBox",
                    description = "聚合多个漫画源，支持书架与离线缓存。",
                ),
            ),
            MarketEntry(
                plugin = MarketPlugin(
                    id = "addon.demo",
                    name = "示例子插件",
                    kind = "ADDON",
                    version = "0.3.2",
                    engine = "dex",
                    url = "https://example.com/addon-demo.sasap",
                    size = 345_678,
                    sha256 = "1".repeat(64),
                    parentId = "host.comic",
                    extensionPointId = "translate",
                    author = "社区",
                    description = "示例扩展点实现，未签名提示展示。",
                ),
                hasUpdate = true,
                installedVersion = "0.3.0",
            ),
        )

        composeRule.setContent {
            val mode = modeState.value
            DockBoxTheme(
                darkTheme = mode.dark,
                pureBlack = mode.amoled,
                themeSource = "custom",
                customAccent = "#2B8CEE",
            ) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    when (screenState) {
                    "aggregate" -> AggregatePanel(
                        kernel = kernel,
                        revision = 1L,
                        ioDispatcher = Dispatchers.Unconfined,
                    )
                    "general" -> GeneralPanel(
                        manifests = listOf(hostManifest, fakeAddonManifest()),
                        kernelVersion = "0.2.2",
                    )
                    "plugins" -> PluginDashboard(
                        ready = ready,
                        manifests = listOf(hostManifest),
                        importing = false,
                        onImport = {},
                        onUninstall = {},
                        onSetEnabled = { _, _ -> },
                        onOpenSources = {},
                    )
                    "market" -> LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        item {
                            androidx.compose.foundation.layout.Row(
                                Modifier.fillMaxSize(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("推荐插件", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                                Text("2", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        items(marketEntries) { entry ->
                            MarketEntryCard(
                                entry = entry,
                                busy = false,
                                showUpdateAction = entry.hasUpdate,
                                onInstall = {},
                                onOpenDetail = {},
                            )
                        }
                    }
                    "host_discover" -> HostModule(
                        kernel = kernel,
                        destination = destination,
                        subTab = 0,
                        revision = 1L,
                        warnings = emptyList(),
                        onUninstall = {},
                        onSelectSubTab = {},
                        ioDispatcher = Dispatchers.Unconfined,
                    )
                    "host_search" -> HostModule(
                        kernel = kernel,
                        destination = destination,
                        subTab = 1,
                        revision = 1L,
                        warnings = emptyList(),
                        onUninstall = {},
                        onSelectSubTab = {},
                        ioDispatcher = Dispatchers.Unconfined,
                    )
                    "host_sources" -> HostModule(
                        kernel = kernel,
                        destination = destination,
                        subTab = 2,
                        revision = 1L,
                        warnings = emptyList(),
                        onUninstall = {},
                        onSelectSubTab = {},
                        ioDispatcher = Dispatchers.Unconfined,
                    )
                    "host_settings" -> HostModule(
                        kernel = kernel,
                        destination = destination,
                        subTab = 3,
                        revision = 1L,
                        warnings = emptyList(),
                        onUninstall = {},
                        onSelectSubTab = {},
                        ioDispatcher = Dispatchers.Unconfined,
                    )
                    }
                }
            }
        }
        composeRule.waitForIdle()

        for (mode in Mode.entries) {
            composeRule.runOnUiThread { modeState.value = mode }
            composeRule.waitForIdle()
            for ((screen, marker) in screens) {
                composeRule.runOnUiThread { screenState = screen }
                awaitText(marker)
                ScreenshotVerifier.verify("$screen-${mode.key}-$form", composeRule)
            }
        }
    }

    /** 推进 Robolectric 主 Looper/Choreographer，等待异步加载后的真实内容出现。 */
    private fun awaitText(text: String, timeoutMs: Long = 10_000) {
        val deadline = System.currentTimeMillis() + timeoutMs
        val shadowLooper = Shadows.shadowOf(Looper.getMainLooper())
        while (System.currentTimeMillis() < deadline) {
            shadowLooper.idleFor(java.time.Duration.ofMillis(50))
            composeRule.waitForIdle()
            if (composeRule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()) {
                return
            }
            Thread.sleep(25)
        }
        fail("等待界面文本超时：$text")
    }

    private fun fakeAddonManifest() = PluginManifest(
        id = "addon.demo",
        name = "示例子插件",
        version = "0.3.2",
        kind = com.sasa.box.kernel.plugin.PluginKind.ADDON,
        parentId = hostManifest.id,
        extensionPointId = "translate",
        engine = "dex",
        entryClass = "com.example.Addon",
        author = "社区",
    )
}

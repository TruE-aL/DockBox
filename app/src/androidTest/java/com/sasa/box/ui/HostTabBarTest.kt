package com.sasa.box.ui

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sasa.box.kernel.SasaKernel
import com.sasa.box.kernel.model.ContentType
import com.sasa.box.kernel.model.MediaItem
import com.sasa.box.library.LibraryStore
import com.sasa.box.ui.content.SourceRepository
import com.sasa.box.ui.theme.DockBoxTheme
import com.sasa.box.ui.theme.UiSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** B2：HOST 子 Tab 从底栏改为顶部 ScrollableTabRow，切换保留 subTab 状态。 */
@RunWith(AndroidJUnit4::class)
class HostTabBarTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var context: Context
    private lateinit var kernel: SasaKernel
    private lateinit var destination: Destination

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        UiSettings.attach(context)
        LibraryStore.attach(context)
        runBlocking(Dispatchers.IO) { LibraryStore.clearAll(context) }
        val manifest = fakeHostManifest(id = "host.tabs", name = "测试插件")
        kernel = SasaKernel(FakePluginContext(context), context.classLoader)
        kernel.installAll(listOf(FakeHostPlugin(manifest)))
        kernel.registerSource(
            FakeContentSource(
                id = "src.tabs",
                name = "测试源",
                homeItems = listOf(
                    MediaItem(id = "tab-1", title = "发现示例", subtitle = "测试源", sourceId = "src.tabs"),
                ),
            ),
            manifest.id,
        )
        SourceRepository.bind(context, kernel)
        destination = Destination(
            id = manifest.id,
            title = manifest.name,
            icon = Icons.Default.MenuBook,
            kind = DestinationKind.HOST,
            hostId = manifest.id,
            contentType = ContentType.NOVEL,
        )
    }

    @Test
    fun hostSubTabs_renderOnTopAndSwitchContentWithState() {
        val selectedTab = mutableIntStateOf(0)
        composeRule.setContent {
            DockBoxTheme(themeSource = "wallpaper", darkTheme = false) {
                HostModule(
                    kernel = kernel,
                    destination = destination,
                    subTab = selectedTab.intValue,
                    revision = 1L,
                    warnings = emptyList(),
                    onUninstall = {},
                    onSelectSubTab = { selectedTab.intValue = it },
                    ioDispatcher = Dispatchers.Unconfined,
                )
            }
        }
        composeRule.onNodeWithTag("host_tab_row").assertExists()
        composeRule.onNodeWithText("发现").assertExists()
        composeRule.onNodeWithText("搜索").assertExists()

        composeRule.onNodeWithTag("host_tab_1").performClick()
        composeRule.waitForIdle()
        assertEquals(1, selectedTab.intValue)
        val expectedPlaceholder = context.getString(com.sasa.box.R.string.ui_search_host, "测试插件")
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText(expectedPlaceholder).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("host_tab_row").assertExists()
    }
}

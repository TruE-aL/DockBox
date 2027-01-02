package com.sasa.box.ui

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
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

/** B4：DockBoxCover 两种显示模式（detailed 显示标题作者 / gallery 仅封面）。 */
@RunWith(AndroidJUnit4::class)
class CoverModeTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var context: Context
    private lateinit var kernel: SasaKernel

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        UiSettings.attach(context)
        LibraryStore.attach(context)
        runBlocking(Dispatchers.IO) { LibraryStore.clearAll(context) }
        UiSettings.updateLibraryLayout("comfortable")
        UiSettings.updateThemeSource("wallpaper")
        val manifest = fakeHostManifest(id = "host.cover")
        kernel = SasaKernel(FakePluginContext(context), context.classLoader)
        kernel.installAll(listOf(FakeHostPlugin(manifest)))
        kernel.registerSource(FakeContentSource(id = "demo.source", name = "演示源"), manifest.id)
        SourceRepository.bind(context, kernel)
        runBlocking(Dispatchers.IO) {
            LibraryStore.setOnShelf(
                context = context,
                item = MediaItem(
                    id = "shelf-1",
                    title = "双模式封面作品",
                    subtitle = "演示作者",
                    sourceId = "demo.source",
                ),
                sourceId = "demo.source",
                contentType = ContentType.NOVEL,
                sourceName = "演示源",
                onShelf = true,
            )
        }
    }

    @Test
    fun libraryLayout_switchesDetailedToGallery() {
        composeRule.setContent {
            DockBoxTheme(themeSource = "wallpaper", darkTheme = false) {
                AggregatePanel(kernel = kernel, revision = 1L, ioDispatcher = Dispatchers.Unconfined)
            }
        }
        composeRule.waitUntil(10_000) {
            composeRule.onAllNodesWithTag("shelf_grid_demo.source_shelf-1").fetchSemanticsNodes().isNotEmpty() &&
                composeRule.onAllNodesWithText("双模式封面作品").fetchSemanticsNodes().isNotEmpty()
        }

        val galleryLabel = context.getString(com.sasa.box.R.string.library_layout_gallery)
        composeRule.onNodeWithTag("aggregate_list").performScrollToNode(hasText(galleryLabel))
        composeRule.onNodeWithText(galleryLabel).performClick()
        composeRule.waitUntil(5_000) { UiSettings.libraryLayout == "gallery" }
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText("双模式封面作品").fetchSemanticsNodes().isEmpty() &&
                composeRule.onAllNodesWithTag("shelf_grid_demo.source_shelf-1").fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals("gallery", UiSettings.libraryLayout)
    }
}

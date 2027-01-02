package com.sasa.box.ui

import android.content.Context
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeLeft
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sasa.box.kernel.model.ContentType
import com.sasa.box.kernel.model.MediaItem
import com.sasa.box.library.LibraryStore
import com.sasa.box.plugin.PluginBootstrap
import com.sasa.box.ui.theme.UiSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DockBoxNavigationTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Before
    fun setUp() {
        val context = composeRule.activity.applicationContext
        PluginBootstrap.init(context)
        UiSettings.attach(context)
        LibraryStore.attach(context)
        composeRule.waitUntil(15_000) {
            PluginBootstrap.state.value is PluginBootstrap.State.Ready
        }
        composeRule.waitUntil(10_000) {
            composeRule.onAllNodesWithContentDescription("打开侧边栏").fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun openAggregate() {
        composeRule.onNodeWithContentDescription("打开侧边栏").performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithTag("sidebar_row___aggregate").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("sidebar_row___aggregate").performClick()
        composeRule.waitUntil(10_000) {
            composeRule.onAllNodesWithTag("dock_pager_state_3___aggregate").fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun sidebarClickAndSwipe_syncPagerSettledPageWithViewModel() {
        val viewModel = ViewModelProvider(composeRule.activity)[AppViewModel::class.java]

        composeRule.onNodeWithTag("nav_handle").performTouchInput {
            swipe(start = center, end = center + Offset(0f, -320f), durationMillis = 200)
        }
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithTag("sidebar_row___market").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("sidebar_row___market").performClick()
        composeRule.waitUntil(10_000) {
            composeRule.onAllNodesWithTag("dock_pager_state_2___market").fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals("__market", viewModel.uiState.value.selectedId)
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithTag("bottom_pull_drawer").fetchSemanticsNodes().isEmpty()
        }

        composeRule.onNodeWithTag("dock_pager").performTouchInput { swipeLeft() }
        composeRule.waitUntil(10_000) {
            composeRule.onAllNodesWithTag("dock_pager_state_3___aggregate").fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals("__aggregate", viewModel.uiState.value.selectedId)
    }

    @Test
    fun libraryLayout_persistsAcrossActivityRecreation_andListShowsRows() {
        val context: Context = composeRule.activity.applicationContext
        UiSettings.updateLibraryLayout("comfortable")
        runBlocking(Dispatchers.IO) {
            LibraryStore.clearAll(context)
            LibraryStore.setOnShelf(
                context = context,
                item = MediaItem(
                    id = "shelf-1",
                    title = "书架构图测试",
                    subtitle = "副标题",
                    sourceId = "demo.source",
                ),
                sourceId = "demo.source",
                contentType = ContentType.NOVEL,
                sourceName = "测试源",
                onShelf = true,
            )
        }

        openAggregate()
        composeRule.waitUntil(10_000) {
            composeRule.onAllNodesWithTag("aggregate_list").fetchSemanticsNodes().isNotEmpty()
        }
        val listLabel = context.getString(com.sasa.box.R.string.library_layout_list)
        composeRule.onNodeWithTag("aggregate_list").performScrollToNode(hasText(listLabel))
        composeRule.onNodeWithText(listLabel).performClick()
        assertEquals("list", UiSettings.libraryLayout)

        composeRule.onNodeWithTag("aggregate_list").performScrollToNode(hasText("书架构图测试"))
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithTag("shelf_list_demo.source_shelf-1").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("shelf_list_demo.source_shelf-1").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodesWithTag("shelf_grid_demo.source_shelf-1").fetchSemanticsNodes().size)

        composeRule.activityRule.scenario.recreate()
        composeRule.waitUntil(10_000) {
            composeRule.onAllNodesWithContentDescription("打开侧边栏").fetchSemanticsNodes().isNotEmpty()
        }
        openAggregate()
        composeRule.waitUntil(10_000) {
            composeRule.onAllNodesWithTag("aggregate_list").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("aggregate_list").performScrollToNode(hasText("书架构图测试"))
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithTag("shelf_list_demo.source_shelf-1").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("shelf_list_demo.source_shelf-1").assertIsDisplayed()
        assertEquals("list", UiSettings.libraryLayout)
        assertEquals(0, composeRule.onAllNodesWithTag("shelf_grid_demo.source_shelf-1").fetchSemanticsNodes().size)
    }
}

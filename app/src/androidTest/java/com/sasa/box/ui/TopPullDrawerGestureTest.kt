package com.sasa.box.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeLeft
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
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

/** B0 顶部下拉抽屉与 Pager 的手势仲裁（5 项）。 */
@RunWith(AndroidJUnit4::class)
class TopPullDrawerGestureTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Before
    fun setUp() {
        val context = composeRule.activity.applicationContext
        PluginBootstrap.init(context)
        UiSettings.attach(context)
        LibraryStore.attach(context)
        runBlocking(Dispatchers.IO) { LibraryStore.clearAll(context) }
        composeRule.waitUntil(15_000) {
            PluginBootstrap.state.value is PluginBootstrap.State.Ready
        }
        composeRule.waitUntil(10_000) {
            composeRule.onAllNodesWithContentDescription("打开侧边栏").fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun openDrawerViaTopBar() {
        composeRule.onNodeWithTag("dock_top_bar").performTouchInput {
            swipe(start = center, end = center + Offset(0f, 320f), durationMillis = 200)
        }
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithTag("sidebar_row___market").fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun openAggregateViaMenu() {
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
    fun topBarPullDown_opensDrawer() {
        openDrawerViaTopBar()
        composeRule.onNodeWithTag("top_pull_drawer").assertExists()
    }

    @Test
    fun contentPullDown_doesNotOpenDrawer() {
        openAggregateViaMenu()
        composeRule.waitUntil(10_000) {
            composeRule.onAllNodesWithTag("aggregate_list").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("aggregate_list").performTouchInput {
            swipe(start = center, end = center + Offset(0f, 320f), durationMillis = 200)
        }
        composeRule.waitForIdle()
        Thread.sleep(350)
        assertEquals(0, composeRule.onAllNodesWithTag("top_pull_drawer").fetchSemanticsNodes().size)
    }

    @Test
    fun horizontalSwipeOnPager_pagesWithoutOpeningDrawer() {
        composeRule.onNodeWithTag("dock_pager").performTouchInput { swipeLeft() }
        composeRule.waitUntil(10_000) {
            composeRule.onAllNodesWithTag("dock_pager_state_1___plugins").fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(0, composeRule.onAllNodesWithTag("top_pull_drawer").fetchSemanticsNodes().size)
    }

    @Test
    fun diagonalSwipeOnTopBar_doesNotOpenDrawer() {
        composeRule.onNodeWithTag("dock_top_bar").performTouchInput {
            swipe(start = center, end = center + Offset(300f, 250f), durationMillis = 200)
        }
        composeRule.waitForIdle()
        Thread.sleep(350)
        assertEquals(0, composeRule.onAllNodesWithTag("sidebar_row___market").fetchSemanticsNodes().size)
    }

    @Test
    fun drawerOpen_blocksPagerAndChipSelectClosesAndSettles() {
        val viewModel = ViewModelProvider(composeRule.activity)[AppViewModel::class.java]
        openDrawerViaTopBar()
        composeRule.onNodeWithTag("top_pull_drawer").performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        Thread.sleep(300)
        assertEquals("__general", viewModel.uiState.value.selectedId)
        assertEquals(0, composeRule.onAllNodesWithTag("dock_pager_state_1___plugins").fetchSemanticsNodes().size)

        composeRule.onNodeWithTag("sidebar_row___market").performClick()
        composeRule.waitUntil(10_000) {
            composeRule.onAllNodesWithTag("dock_pager_state_2___market").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithTag("top_pull_drawer").fetchSemanticsNodes().isEmpty()
        }
        assertEquals("__market", viewModel.uiState.value.selectedId)
    }
}

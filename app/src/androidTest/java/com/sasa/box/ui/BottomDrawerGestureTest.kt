package com.sasa.box.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeLeft
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sasa.box.library.LibraryStore
import com.sasa.box.plugin.PluginBootstrap
import com.sasa.box.ui.theme.UiSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** 底部手柄/底部上拉抽屉与 Pager 的手势仲裁（7 项）。 */
@RunWith(AndroidJUnit4::class)
class BottomDrawerGestureTest {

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

    private fun openBottomDrawerViaHandle() {
        composeRule.onNodeWithTag("nav_handle").performTouchInput {
            swipe(start = center, end = center + Offset(0f, -320f), durationMillis = 200)
        }
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithTag("bottom_pull_drawer").fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun handlePullUp_opensBottomDrawer() {
        openBottomDrawerViaHandle()
        composeRule.onNodeWithTag("bottom_pull_drawer").assertExists()
        composeRule.onNodeWithTag("bottom_drawer_scrim").assertExists()
        assertEquals(0, composeRule.onAllNodesWithTag("top_pull_drawer").fetchSemanticsNodes().size)
    }

    @Test
    fun contentPullUp_doesNotOpenBottomDrawer() {
        composeRule.onNodeWithTag("dock_pager").performTouchInput {
            swipe(start = center, end = center + Offset(0f, -320f), durationMillis = 200)
        }
        composeRule.waitForIdle()
        Thread.sleep(350)
        assertEquals(0, composeRule.onAllNodesWithTag("bottom_pull_drawer").fetchSemanticsNodes().size)
    }

    @Test
    fun horizontalSwipeOnHandle_doesNotOpenDrawerOrPage() {
        composeRule.onNodeWithTag("nav_handle").performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        Thread.sleep(350)
        assertEquals(0, composeRule.onAllNodesWithTag("bottom_pull_drawer").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("dock_pager_state_0___general").assertExists()
    }

    @Test
    fun diagonalSwipeOnHandle_doesNotOpenBottomDrawer() {
        composeRule.onNodeWithTag("nav_handle").performTouchInput {
            swipe(start = center, end = center + Offset(180f, -150f), durationMillis = 200)
        }
        composeRule.waitForIdle()
        Thread.sleep(350)
        assertEquals(0, composeRule.onAllNodesWithTag("bottom_pull_drawer").fetchSemanticsNodes().size)
    }

    @Test
    fun bottomDrawerOpen_blocksPagerAndChipSelectClosesAndSettles() {
        val viewModel = ViewModelProvider(composeRule.activity)[AppViewModel::class.java]
        openBottomDrawerViaHandle()
        composeRule.onNodeWithTag("bottom_pull_drawer").performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        Thread.sleep(300)
        assertEquals("__general", viewModel.uiState.value.selectedId)
        assertEquals(0, composeRule.onAllNodesWithTag("dock_pager_state_1___plugins").fetchSemanticsNodes().size)

        composeRule.onNodeWithTag("sidebar_row___market").performClick()
        composeRule.waitUntil(10_000) {
            composeRule.onAllNodesWithTag("dock_pager_state_2___market").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithTag("bottom_pull_drawer").fetchSemanticsNodes().isEmpty()
        }
        assertEquals("__market", viewModel.uiState.value.selectedId)
    }

    @Test
    fun systemGestureArea_start_doesNotOpenAndHandleStaysOut() {
        val rootNode = composeRule.onRoot().fetchSemanticsNode()
        val rootHeight = rootNode.boundsInRoot.height
        val inset = ViewCompat.getRootWindowInsets(composeRule.activity.window.decorView)
            ?.getInsets(WindowInsetsCompat.Type.navigationBars())?.bottom ?: 0
        // 手柄节点（含 navigationBarsPadding 外沿）必须不进入系统手势条之上以外区域：
        // 手势区位于系统条之上，因此手柄底边 = root 高 - 系统条高度。
        val handleBottom = composeRule.onNodeWithTag("nav_handle").fetchSemanticsNode().boundsInRoot.bottom
        assertTrue(handleBottom <= rootHeight - inset + 1.5f)
        if (inset > 0) {
            // 在系统手势条区域内起手上拉：不触发底部抽屉。
            composeRule.onRoot().performTouchInput {
                swipe(
                    start = Offset(centerX, height - 2f),
                    end = Offset(centerX, height - 2f - 200f),
                    durationMillis = 200,
                )
            }
            composeRule.waitForIdle()
            Thread.sleep(350)
            assertEquals(0, composeRule.onAllNodesWithTag("bottom_pull_drawer").fetchSemanticsNodes().size)
        }
    }
}

package com.sasa.box.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Explore
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sasa.box.R
import com.sasa.box.ui.theme.DockBoxTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 底部手柄 + 通用抽屉状态的基础行为（Robolectric + Compose UI）。 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class BottomNavHandleTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun setHandle(
        onOpen: ((PullDrawerState) -> Unit)? = null,
        state: PullDrawerState = PullDrawerState(),
    ) {
        composeRule.setContent {
            DockBoxTheme(themeSource = "custom", customAccent = "#2B8CEE", darkTheme = false) {
                Box(Modifier.fillMaxSize()) {
                    val scope = rememberCoroutineScope()
                    BottomNavHandle(
                        currentTitle = "通用",
                        onOpen = { if (onOpen != null) onOpen(state) else state.open(scope) },
                        state = state,
                        scope = scope,
                        drawerHeightPx = 600f,
                        openThresholdPx = 48f,
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                }
            }
        }
    }

    @Test
    fun handle_showsTitleAndAccessibleDescription() {
        setHandle()
        composeRule.onNodeWithTag("nav_handle").assertExists()
        composeRule.onNodeWithText("通用").assertExists()
        val desc = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
            .getString(R.string.nav_handle_desc, "通用")
        composeRule.onNodeWithContentDescription(desc).assertExists()
    }

    @Test
    fun handle_click_invokesOpenCallback() {
        var opened = false
        setHandle(onOpen = { opened = true })
        composeRule.onNodeWithTag("nav_handle").performClick()
        assertTrue(opened)
    }

    @Test
    fun clickOnHandle_opensDrawerThroughRealCallback() {
        val state = PullDrawerState()
        setHandle(state = state)
        composeRule.onNodeWithTag("nav_handle").performClick()
        composeRule.waitForIdle()
        assertTrue(state.isOpen)
    }

    @Test
    fun dragUpOnHandle_opensDrawer() {
        val state = PullDrawerState()
        setHandle(state = state)
        composeRule.onNodeWithTag("nav_handle").performTouchInput {
            swipe(start = center, end = center + Offset(0f, -200f), durationMillis = 200)
        }
        composeRule.waitForIdle()
        assertTrue(state.isOpen)
    }

    @Test
    fun horizontalDragOnHandle_doesNotOpenDrawer() {
        // 真实接线：onOpen 会真的 open()；横滑整条手柄不应因 clickable 误判成点击而打开抽屉。
        val state = PullDrawerState()
        setHandle(state = state)
        composeRule.onNodeWithTag("nav_handle").performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        assertFalse(state.isOpen)
        assertEquals(0f, state.progress, 0.0001f)
    }

    @Test
    fun diagonalDragOnHandle_doesNotOpenDrawer() {
        val state = PullDrawerState()
        setHandle(state = state)
        composeRule.onNodeWithTag("nav_handle").performTouchInput {
            swipe(start = center, end = center + Offset(180f, -150f), durationMillis = 200)
        }
        composeRule.waitForIdle()
        assertFalse(state.isOpen)
        assertEquals(0f, state.progress, 0.0001f)
    }

    @Test
    fun dragTo_clampsProgressAndResetsOpenFlag() {
        val state = PullDrawerState()
        state.dragTo(0.5f)
        assertEquals(0.5f, state.progress, 0.0001f)
        state.dragTo(2f)
        assertEquals(1f, state.progress, 0.0001f)
        state.dragTo(-1f)
        assertEquals(0f, state.progress, 0.0001f)
    }

    @Test
    fun bottomDrawerPanel_usesBottomTagsAndRendersChips() {
        val destinations = listOf(
            Destination("a", "通用", Icons.Default.Explore, DestinationKind.GENERAL),
            Destination("b", "插件", Icons.Default.Explore, DestinationKind.PLUGINS),
        )
        var picked: String? = null
        composeRule.setContent {
            DockBoxTheme(themeSource = "custom", customAccent = "#2B8CEE", darkTheme = false) {
                Box(Modifier.fillMaxSize()) {
                    val state = remember { PullDrawerState() }
                    LaunchedEffect(Unit) { state.dragTo(1f) }
                    BottomPullDrawer(
                        state = state,
                        destinations = destinations,
                        currentId = "a",
                        editing = false,
                        drawerHeight = 400.dp,
                        onSelect = { picked = it.id },
                        onToggleEditing = {},
                        onMove = { _, _ -> },
                    )
                }
            }
        }
        composeRule.onNodeWithTag("bottom_pull_drawer_root").assertExists()
        composeRule.onNodeWithTag("bottom_drawer_scrim").assertExists()
        composeRule.onNodeWithTag("bottom_pull_drawer").assertExists()
        composeRule.onNodeWithTag("sidebar_row_b").performClick()
        assertEquals("b", picked)
    }
}

package com.sasa.box.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Explore
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sasa.box.ui.theme.DockBoxTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class AdaptiveNavigationTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val destinations = listOf(
        Destination("a", "通用", Icons.Default.Explore, DestinationKind.GENERAL),
        Destination("b", "插件", Icons.Default.Explore, DestinationKind.PLUGINS),
    )

    @Test
    fun navFormForWidth_uses600And1300Breakpoints() {
        assertEquals(NavForm.PHONE, navFormForWidth(411f))
        assertEquals(NavForm.PHONE, navFormForWidth(599f))
        assertEquals(NavForm.MEDIUM, navFormForWidth(600f))
        assertEquals(NavForm.MEDIUM, navFormForWidth(1299f))
        assertEquals(NavForm.EXPANDED, navFormForWidth(1300f))
        assertEquals(NavForm.EXPANDED, navFormForWidth(1600f))
    }

    private fun renderForWidth(widthDp: Float) {
        composeRule.setContent {
            DockBoxTheme(themeSource = "custom", customAccent = "#2B8CEE", darkTheme = false) {
                Box(Modifier.requiredSize(widthDp.dp, 600.dp)) {
                    when (navFormForWidth(widthDp)) {
                        NavForm.PHONE -> {
                            val scope = rememberCoroutineScope()
                            val state = remember { PullDrawerState() }
                            BottomNavHandle(
                                currentTitle = "通用",
                                onOpen = { state.open(scope) },
                                state = state,
                                scope = scope,
                                drawerHeightPx = 600f,
                                openThresholdPx = 48f,
                            )
                        }
                        NavForm.MEDIUM -> DockNavigationRail(destinations, "a", {})
                        NavForm.EXPANDED -> Row { DockExpandedSidebar(destinations, "a", {}) }
                    }
                }
            }
        }
    }

    @Test
    fun phoneWidth_411dp_rendersBottomHandleWithoutNavigationBar() {
        renderForWidth(411f)
        composeRule.onNodeWithTag("nav_handle").assertExists()
        composeRule.onNodeWithTag("nav_bar_phone").assertDoesNotExist()
        composeRule.onNodeWithTag("nav_rail_medium").assertDoesNotExist()
        composeRule.onNodeWithTag("nav_drawer_expanded").assertDoesNotExist()
    }

    @Test
    fun mediumWidth_900dp_rendersCollapsedNavigationRail() {
        renderForWidth(900f)
        composeRule.onNodeWithTag("nav_rail_medium").assertExists()
        composeRule.onNodeWithTag("nav_bar_phone").assertDoesNotExist()
        composeRule.onNodeWithTag("nav_handle").assertDoesNotExist()
        composeRule.onNodeWithTag("nav_drawer_expanded").assertDoesNotExist()
    }

    @Test
    fun expandedWidth_1400dp_rendersPermanentDrawerSheet() {
        renderForWidth(1400f)
        composeRule.onNodeWithTag("nav_drawer_expanded").assertExists()
        composeRule.onNodeWithTag("sidebar_row_a").assertExists()
        composeRule.onNodeWithTag("nav_bar_phone").assertDoesNotExist()
        composeRule.onNodeWithTag("nav_handle").assertDoesNotExist()
        composeRule.onNodeWithTag("nav_rail_medium").assertDoesNotExist()
    }
}

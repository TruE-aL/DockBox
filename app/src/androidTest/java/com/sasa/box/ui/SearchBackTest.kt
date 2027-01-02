package com.sasa.box.ui

import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertExists
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sasa.box.ui.theme.DockBoxTheme
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** B3：点击搜索栏展开全屏搜索态，返回键先收起搜索态而不是退出页面。 */
@RunWith(AndroidJUnit4::class)
class SearchBackTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun searchOverlay_backKeyCollapsesSearchBeforeLeavingPage() {
        composeRule.setContent {
            DockBoxTheme(themeSource = "wallpaper", darkTheme = false) {
                var active by remember { mutableStateOf(false) }
                if (active) {
                    DockSearchOverlay(
                        query = "",
                        onQueryChange = {},
                        placeholder = "搜索示例",
                        searching = false,
                        inputEnabled = true,
                        onSearch = {},
                        onDismiss = { active = false },
                    ) {
                        Text("搜索结果区域")
                    }
                } else {
                    DockSearchPill(
                        placeholder = "搜索示例",
                        onClick = { active = true },
                    )
                }
            }
        }
        composeRule.onNodeWithTag("dock_search_bar").assertExists()
        composeRule.onNodeWithTag("dock_search_bar").performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithTag("dock_search_overlay").fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.activityRule.scenario.onActivity { activity ->
            activity.onBackPressedDispatcher.onBackPressed()
        }
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithTag("dock_search_overlay").fetchSemanticsNodes().isEmpty()
        }
        composeRule.onNodeWithTag("dock_search_bar").assertExists()
        assertFalse(composeRule.activity.isFinishing)
    }
}

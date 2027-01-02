package com.sasa.box.ui.screenshot

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sasa.box.ui.BottomNavHandle
import com.sasa.box.ui.BottomPullDrawer
import com.sasa.box.ui.GENERAL_ID
import com.sasa.box.ui.PullDrawerState
import com.sasa.box.ui.buildDestinations
import com.sasa.box.ui.theme.DockBoxTheme
import com.sasa.box.ui.theme.UiSettings
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 手机形态底部上拉抽屉打开状态截图（浅/深 2 张）。 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "zh-rCN-w411dp-h891dp-mdpi")
class BottomDrawerScreenshotTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val darkState = mutableStateOf(false)

    @Before
    fun setUp() {
        UiSettings.attach(ApplicationProvider.getApplicationContext())
    }

    @Test
    fun captureBottomDrawerOpen() {
        val manifest = testHostManifest()
        composeRule.setContent {
            val destinations = remember(manifest) { buildDestinations(listOf(manifest), emptyList()) }
            DockBoxTheme(
                darkTheme = darkState.value,
                pureBlack = false,
                themeSource = "custom",
                customAccent = "#2B8CEE",
            ) {
                val scope = rememberCoroutineScope()
                val state = remember { PullDrawerState() }
                LaunchedEffect(Unit) { state.dragTo(1f) }
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                    Column(Modifier.align(Alignment.Center)) {
                        Text(
                            text = "内容区域",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        Text(
                            text = "底部上拉抽屉打开预览",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Box(Modifier.align(Alignment.BottomCenter)) {
                        BottomNavHandle(
                            currentTitle = "通用",
                            onOpen = {},
                            state = state,
                            scope = scope,
                            drawerHeightPx = 520f,
                            openThresholdPx = 48f,
                        )
                    }
                    BottomPullDrawer(
                        state = state,
                        destinations = destinations,
                        currentId = GENERAL_ID,
                        editing = false,
                        drawerHeight = 520.dp,
                        onSelect = {},
                        onToggleEditing = {},
                        onMove = { _, _ -> },
                    )
                }
            }
        }
        composeRule.waitForIdle()
        ScreenshotVerifier.verify("bottom_drawer-light-phone", composeRule)
        darkState.value = true
        composeRule.waitForIdle()
        ScreenshotVerifier.verify("bottom_drawer-dark-phone", composeRule)
    }
}

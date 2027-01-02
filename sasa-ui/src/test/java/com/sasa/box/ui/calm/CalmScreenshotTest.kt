package com.sasa.box.ui.calm

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-mdpi")
class CalmScreenshotTest {

    @get:Rule
    val composeRule = createComposeRule()

    private enum class Mode(val key: String, val dark: Boolean, val amoled: Boolean) {
        Light("light", dark = false, amoled = false),
        Dark("dark", dark = true, amoled = false),
        Amoled("amoled", dark = true, amoled = true),
    }

    private fun capture(component: String, mode: Mode, content: @Composable () -> Unit) {
        composeRule.setContent {
            CalmTheme(
                darkTheme = mode.dark,
                amoled = mode.amoled,
                seed = CalmSeed.Sky,
                density = CalmDensity.Comfortable,
            ) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Calm.colors.bg)
                        .padding(16.dp),
                ) {
                    content()
                }
            }
        }
        composeRule.waitForIdle()
        ScreenshotVerifier.verify("$component-${mode.key}", composeRule)
    }

    @Composable
    private fun Buttons() {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            CalmButton(text = "Primary action", onClick = {}, variant = CalmButtonVariant.Primary)
            CalmButton(text = "Tonal action", onClick = {}, variant = CalmButtonVariant.Tonal)
            CalmButton(text = "Secondary action", onClick = {}, variant = CalmButtonVariant.Secondary)
            CalmButton(text = "Ghost action", onClick = {}, variant = CalmButtonVariant.Ghost)
            CalmButton(text = "Danger action", onClick = {}, variant = CalmButtonVariant.Danger)
            CalmButton(text = "Disabled", onClick = {}, enabled = false)
        }
    }

    @Composable
    private fun Chips() {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            CalmChip(text = "Selected", selected = true, onClick = {})
            CalmChip(text = "Normal", selected = false, onClick = {})
        }
    }

    @Composable
    private fun Badges() {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CalmBadge(text = "Accent", tone = CalmTone.Accent)
            CalmBadge(text = "Success", tone = CalmTone.Success)
            CalmBadge(text = "Warning", tone = CalmTone.Warning)
            CalmBadge(text = "Danger", tone = CalmTone.Danger)
            CalmBadge(text = "Neutral", tone = CalmTone.Neutral)
        }
    }

    @Composable
    private fun Covers() {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            CalmCover(
                modifier = Modifier.size(width = 112.dp, height = 152.dp),
                url = null,
                contentDescription = "Placeholder cover",
                badgeStart = { CalmBadge(text = "3", tone = CalmTone.Success) },
                badgeEnd = { CalmBadge(text = "zh", tone = CalmTone.Neutral) },
            )
            CalmCover(
                modifier = Modifier.size(width = 112.dp, height = 152.dp),
                url = null,
                contentDescription = "Progress cover",
                progress = 0.45f,
            )
        }
    }

    @Composable
    private fun Empty() {
        CalmEmptyState(
            icon = Icons.Default.Inbox,
            title = "Nothing here yet",
            description = "Try another keyword or add a source.",
            actionLabel = "Refresh",
            onAction = {},
        )
    }

    @Composable
    private fun Error() {
        CalmErrorState(
            message = "Network unavailable",
            onRetry = {},
            title = "Load failed",
            retryLabel = "Retry",
            detailLabel = "Details",
            onDetail = {},
        )
    }

    private fun component(name: String, mode: Mode, content: @Composable () -> Unit) =
        capture(name, mode, content)

    @Test fun buttonLight() = component("button", Mode.Light) { Buttons() }

    @Test fun buttonDark() = component("button", Mode.Dark) { Buttons() }

    @Test fun buttonAmoled() = component("button", Mode.Amoled) { Buttons() }

    @Test fun chipLight() = component("chip", Mode.Light) { Chips() }

    @Test fun chipDark() = component("chip", Mode.Dark) { Chips() }

    @Test fun chipAmoled() = component("chip", Mode.Amoled) { Chips() }

    @Test fun badgeLight() = component("badge", Mode.Light) { Badges() }

    @Test fun badgeDark() = component("badge", Mode.Dark) { Badges() }

    @Test fun badgeAmoled() = component("badge", Mode.Amoled) { Badges() }

    @Test fun coverLight() = component("cover", Mode.Light) { Covers() }

    @Test fun coverDark() = component("cover", Mode.Dark) { Covers() }

    @Test fun coverAmoled() = component("cover", Mode.Amoled) { Covers() }

    @Test fun emptyLight() = component("empty", Mode.Light) { Empty() }

    @Test fun emptyDark() = component("empty", Mode.Dark) { Empty() }

    @Test fun emptyAmoled() = component("empty", Mode.Amoled) { Empty() }

    @Test fun errorLight() = component("error", Mode.Light) { Error() }

    @Test fun errorDark() = component("error", Mode.Dark) { Error() }

    @Test fun errorAmoled() = component("error", Mode.Amoled) { Error() }
}

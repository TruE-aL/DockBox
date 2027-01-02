package com.sasa.box.ui

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sasa.box.kernel.SasaKernel
import com.sasa.box.kernel.model.MediaItem
import com.sasa.box.library.LibraryStore
import com.sasa.box.network.DockBoxImageHttp
import com.sasa.box.ui.common.DockBoxCover
import com.sasa.box.ui.content.SourceRepository
import com.sasa.box.ui.theme.DockBoxTheme
import com.sasa.box.ui.theme.UiSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(AndroidJUnit4::class)
class DockBoxAggregateUiTest {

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
        kernel = SasaKernel(FakePluginContext(context), context.classLoader)
        kernel.installAll(listOf(FakeHostPlugin(fakeHostManifest())))
    }

    private fun bindSources(vararg sources: FakeContentSource) {
        sources.forEach { kernel.registerSource(it, "host.test") }
        SourceRepository.bind(context, kernel)
    }

    private fun setAggregateContent() {
        composeRule.setContent {
            DockBoxTheme(darkTheme = false, themeSource = "wallpaper") {
                AggregatePanel(kernel = kernel, revision = 1L, ioDispatcher = Dispatchers.Unconfined)
            }
        }
    }

    private fun seedHistory(source: FakeContentSource, withProgress: Boolean) {
        runBlocking(Dispatchers.IO) {
            val item = MediaItem(
                id = "item-c1",
                title = "继续阅读样例",
                subtitle = "样例子标题",
                sourceId = source.id,
            )
            LibraryStore.recordHistory(
                context = context,
                item = item,
                sourceId = source.id,
                contentType = source.contentType,
                sourceName = source.name,
                chapterId = "c1",
                chapterTitle = "第一章",
            )
            if (withProgress) {
                LibraryStore.saveProgress(
                    context = context,
                    sourceId = source.id,
                    itemId = "item-c1",
                    chapterId = "c1",
                    page = 3,
                    total = 10,
                )
            }
        }
    }

    @Test
    fun continueReadingWithProgress_opensContentDetailAtInitialChapter() {
        val source = FakeContentSource(id = "src.read", name = "连载源")
        bindSources(source)
        seedHistory(source, withProgress = true)
        setAggregateContent()

        composeRule.waitUntil(10_000) {
            composeRule.onAllNodesWithTag("continue_big_card").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("第 4/10 页").assertExists()
        composeRule.onNodeWithTag("continue_big_card").performClick()
        composeRule.waitUntil(10_000) {
            composeRule.onAllNodesWithText("第一章正文").fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals("c1", source.lastContentChapterId)
    }

    @Test
    fun continueReadingWithoutTotal_hidesProgressBar() {
        val source = FakeContentSource(id = "src.read2", name = "连载源")
        bindSources(source)
        seedHistory(source, withProgress = false)
        setAggregateContent()

        composeRule.waitUntil(10_000) {
            composeRule.onAllNodesWithTag("continue_big_card").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo))
            .assertCountEquals(0)
        assertTrue(composeRule.onAllNodesWithText("第一章").fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun aggregateSearch_showsSourceErrorBannerAndKeepsOtherResults() {
        val good = FakeContentSource(
            id = "src.good",
            name = "好源",
            searchItems = listOf(MediaItem(id = "g1", title = "可显示的搜索结果", subtitle = "好源")),
        )
        val bad = FakeContentSource(
            id = "src.bad",
            name = "故障源",
            searchFailure = IOException("模拟搜索失败"),
        )
        bindSources(good, bad)
        setAggregateContent()

        composeRule.onNodeWithTag("dock_search_bar").performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithTag("dock_search_input").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("dock_search_input").performTextInput("关键词")
        composeRule.onNodeWithText(context.getString(com.sasa.box.R.string.ui_search_placeholder)).performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithTag("aggregate_search_results").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("aggregate_search_results").performScrollToNode(hasText("可显示的搜索结果"))
        composeRule.onNodeWithText("可显示的搜索结果").assertIsDisplayed()

        composeRule.onNodeWithTag("aggregate_search_results").performScrollToNode(hasText("故障源", substring = true))
        composeRule.onNodeWithText("故障源", substring = true).assertExists()
    }

    @Test
    fun cover404_showsPlaceholderWithoutCrash() {
        val server = ServerSocket(0)
        val served = AtomicBoolean(false)
        val thread = Thread {
            runCatching {
                server.accept().use { socket ->
                    val reader = socket.getInputStream().bufferedReader()
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (line.isEmpty()) break
                    }
                    socket.getOutputStream().apply {
                        write(
                            "HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                                .toByteArray(),
                        )
                        flush()
                    }
                    served.set(true)
                }
            }
        }.apply {
            isDaemon = true
            start()
        }
        try {
            DockBoxImageHttp.init(context)
            val url = "http://127.0.0.1:${server.localPort}/missing.png"
            composeRule.setContent {
                DockBoxTheme(darkTheme = false, themeSource = "wallpaper") {
                    DockBoxCover(
                        modifier = Modifier.size(120.dp),
                        url = url,
                        contentDescription = "失败封面",
                    )
                }
            }
            composeRule.waitUntil(10_000) {
                composeRule.onAllNodesWithContentDescription("失败封面").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithContentDescription("失败封面").assertWidthIsEqualTo(24.dp)
            assertTrue("请求应到达本地 404 服务", served.get())
        } finally {
            runCatching { server.close() }
            thread.interrupt()
        }
    }

    @Test
    fun largeFontScale_keepsActionButtonTextVisibleWithLongTitle() {
        val longTitle = "用于验证较大字体缩放下不挤掉操作按钮文字的超长插件名称".repeat(4)
        composeRule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 1.3f)) {
                DockBoxTheme(darkTheme = false, themeSource = "wallpaper") {
                    Box(Modifier.fillMaxSize().padding(16.dp)) {
                        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                longTitle,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = {}) { Text("管理插件") }
                        }
                    }
                }
            }
        }
        composeRule.onNodeWithText("管理插件").assertIsDisplayed()
        val bounds = composeRule.onNodeWithText("管理插件").fetchSemanticsNode().boundsInRoot
        assertTrue(bounds.width > 0f && bounds.height > 0f)
    }
}

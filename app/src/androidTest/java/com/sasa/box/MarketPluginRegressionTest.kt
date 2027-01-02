package com.sasa.box

import android.app.Activity
import android.content.Intent
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.compose.ui.platform.ComposeView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sasa.box.kernel.SasaKernel
import com.sasa.box.kernel.model.Capability
import com.sasa.box.kernel.model.Chapter
import com.sasa.box.kernel.model.ContentPayload
import com.sasa.box.kernel.model.ContentType
import com.sasa.box.kernel.model.MediaItem
import com.sasa.box.kernel.plugin.HostContentViewCallbacks
import com.sasa.box.kernel.plugin.HostContentViewProvider
import com.sasa.box.kernel.plugin.HostContentViewRequest
import com.sasa.box.kernel.plugin.HostDockProvider
import com.sasa.box.kernel.plugin.HostPlugin
import com.sasa.box.kernel.security.PluginSignature
import com.sasa.box.kernel.source.ContentSource
import com.sasa.box.kernel.source.SourceMeta
import com.sasa.box.market.MarketRepository
import com.sasa.box.plugin.PluginBootstrap
import com.sasa.box.ui.MainActivity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Release + 真实市场插件回归测试。
 *
 * 仅对 Release 变体生效（debug 冒烟中自动跳过）；由 CI 在免费 emulator 上
 * 使用实际 Release APK 与市场里已签名的独立插件包逐一执行，并在批次安装后
 * 杀进程重启再验证磁盘扫描加载与停用/卸载行为。
 */
@RunWith(AndroidJUnit4::class)
class MarketPluginRegressionTest {

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private data class PinnedPlugin(
        val id: String,
        val version: String,
        val sha256: String,
    )

    private val comic = PinnedPlugin(
        id = "host.comic",
        version = "1.6.0",
        sha256 = "6a5299151a75ddea40c117481aad726dadc2afff3b96e6a07534c64e39711114",
    )

    private val novel = PinnedPlugin(
        id = "host.novel",
        version = "2.0.0",
        sha256 = "5b4128c4967c6065fb128347491c402ffe8e1db1f2b8cfe420e557f39812e32d",
    )

    @Before
    fun requireReleaseVariant() {
        assumeTrue("Release ABI 回归只在 release 变体运行", BuildConfig.BUILD_TYPE == "release")
    }

    @Test
    fun comicAloneInstallsOnRelease() {
        val kernel = PluginBootstrap.init(context)
        val prepared = runBlocking { prepareFromMarket(comic) }
        val outcome = runBlocking {
            PluginBootstrap.importPreparedPackage(
                context = context,
                prepared = prepared,
                expectedSha256 = prepared.expectedSha256,
                requireSha256 = true,
            )
        }
        assertTrue("漫画安装失败：${outcome.message}；报告 ${outcome.reportId}", outcome.success)
        assertHostReady(kernel, comic.id, ContentType.COMIC)
    }

    @Test
    fun novelAloneInstallsOnRelease() {
        val kernel = PluginBootstrap.init(context)
        val prepared = runBlocking { prepareFromMarket(novel) }
        val outcome = runBlocking {
            PluginBootstrap.importPreparedPackage(
                context = context,
                prepared = prepared,
                expectedSha256 = prepared.expectedSha256,
                requireSha256 = true,
            )
        }
        assertTrue("小说安装失败：${outcome.message}；报告 ${outcome.reportId}", outcome.success)
        assertHostReady(kernel, novel.id, ContentType.NOVEL)
    }

    @Test
    fun batchInstallBothOnRelease() {
        val kernel = PluginBootstrap.init(context)
        val packages = runBlocking {
            listOf(prepareFromMarket(comic), prepareFromMarket(novel))
        }
        val outcome = runBlocking {
            PluginBootstrap.importPreparedPackages(context, packages, allowKeyChange = false)
        }
        assertTrue(
            "批量安装失败：${outcome.message}；失败项=${outcome.failedPluginId}；" +
                "未执行=${outcome.remainingPluginIds}；报告 ${outcome.reportId}",
            outcome.success,
        )
        assertEquals(2, outcome.results.size)
        assertTrue(outcome.results.all { it.success })
        assertHostReady(kernel, comic.id, ContentType.COMIC)
        assertHostReady(kernel, novel.id, ContentType.NOVEL)
    }

    /**
     * 由 CI 在强杀主进程后单独启动执行：验证磁盘扫描重新加载两个 HOST，
     * 并回归停用/启用/卸载基础行为。
     */
    @Test
    fun restartReloadsInstalledHostsAndLifecycleWorks() {
        val kernel = PluginBootstrap.init(context)
        assertHostReady(kernel, comic.id, ContentType.COMIC)
        assertHostReady(kernel, novel.id, ContentType.NOVEL)

        assertHostUiAndReaderViewsCreate(kernel)

        val disabled = runBlocking {
            PluginBootstrap.setPluginEnabled(context, comic.id, false)
        }
        assertTrue("停用失败：${disabled.message}", disabled.success)
        assertFalse(kernel.isEnabled(comic.id))
        assertTrue(
            "停用后 HOST 不应可见",
            kernel.hostsOf(ContentType.COMIC).none { it.manifest.id == comic.id },
        )

        val enabled = runBlocking {
            PluginBootstrap.setPluginEnabled(context, comic.id, true)
        }
        assertTrue("启用失败：${enabled.message}", enabled.success)
        assertTrue(kernel.isEnabled(comic.id))
        assertHostReady(kernel, comic.id, ContentType.COMIC)

        val uninstalled = runBlocking {
            PluginBootstrap.uninstallPlugin(context, novel.id)
        }
        assertTrue("卸载失败：${uninstalled.message}", uninstalled.success)
        assertNull("卸载后内核仍保留 ${novel.id}", kernel.manifest(novel.id))
        assertFalse(
            "卸载后插件目录仍存在",
            File(PluginBootstrap.pluginRoot(context), novel.id).exists(),
        )
        assertTrue(kernel.hostsOf(ContentType.NOVEL).none { it.manifest.id == novel.id })
    }

    private suspend fun prepareFromMarket(pin: PinnedPlugin): PluginBootstrap.PreparedPackage {
        // 模拟器刚启动时 DNS 偶发不可用：对真实市场索引/下载做有限重试，不放宽校验
        var load = MarketRepository.load(context, forceRefresh = true)
        var attempt = 0
        while ((load.plugins.isEmpty() || load.sourceErrors.isNotEmpty()) && attempt < 5) {
            Thread.sleep(2_000L * (attempt + 1))
            load = MarketRepository.load(context, forceRefresh = true)
            attempt++
        }
        assertEquals(
            "市场索引加载失败：${load.sourceErrors}",
            0,
            load.sourceErrors.size,
        )
        val plugin = load.plugins.firstOrNull { it.id == pin.id }
        assertNotNull("market.json 缺少 ${pin.id}", plugin)
        plugin!!
        assertEquals("固定版本校验失败 ${pin.id}", pin.version, plugin.version)
        assertEquals("市场索引 sha256 不一致 ${pin.id}", pin.sha256, plugin.sha256.lowercase())

        var fileResult = MarketRepository.downloadPackage(context, plugin)
        attempt = 0
        while (fileResult.isFailure && attempt < 4) {
            Thread.sleep(2_000L * (attempt + 1))
            fileResult = MarketRepository.downloadPackage(context, plugin)
            attempt++
        }
        val file = fileResult.getOrElse { throw AssertionError("下载 ${pin.id} 失败：${it.message}", it) }
        val prepared = PluginBootstrap.prepareDownloadedPackage(
            context = context,
            packageFile = file,
            displayName = "${pin.id}-${pin.version}.sasap",
            expectedSha256 = plugin.sha256,
        ).getOrElse { throw AssertionError("准备 ${pin.id} 失败：${it.message}", it) }
        assertEquals(pin.id, prepared.manifest.id)
        assertEquals(pin.version, prepared.manifest.version)
        assertTrue(
            "插件签名未通过验证：${prepared.signature}",
            prepared.signature is PluginSignature.VerifyResult.Verified,
        )
        return prepared
    }

    private fun assertHostReady(kernel: SasaKernel, pluginId: String, type: ContentType) {
        val manifest = kernel.manifest(pluginId)
        assertNotNull("内核缺少插件 $pluginId", manifest)
        assertTrue("插件 $pluginId 未出现在已装列表", kernel.installed().any { it.id == pluginId })
        assertTrue("插件 $pluginId 未启用", kernel.isEnabled(pluginId))
        val hosts = kernel.hostsOf(type)
        assertTrue(
            "HOST $pluginId 对类型 $type 不可见：${hosts.map { it.manifest.id }}",
            hosts.any { it.manifest.id == pluginId },
        )
        val plugin = kernel.plugin(pluginId)
        assertTrue("$pluginId 不是 HostPlugin", plugin is HostPlugin)
        assertTrue(
            "HOST $pluginId 的 sourceFactories 为空",
            (plugin as HostPlugin).sourceFactories.isNotEmpty(),
        )
    }

    /**
     * 在 Release + 真实市场插件下验证界面创建链路：
     * MainActivity Dock 视图、插件自定义内容页/阅读器 View、Compose 阅读器附着渲染、
     * 小说阅读器正文加载与「返回」按钮交互。
     */
    private fun assertHostUiAndReaderViewsCreate(kernel: SasaKernel) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val comicPlugin = kernel.plugin(comic.id)
        val novelPlugin = kernel.plugin(novel.id)
        assertTrue("comic 插件应实现 HostContentViewProvider", comicPlugin is HostContentViewProvider)
        assertTrue("novel 插件应实现 HostContentViewProvider", novelPlugin is HostContentViewProvider)
        // 当前插件未实现 HostDockProvider，宿主应走默认 Dock 骨架；若未来实现则需可创建
        assertTrue(
            "HostDockProvider.createDockView 应可创建或回退默认骨架",
            comicPlugin !is HostDockProvider || runOnMain {
                runCatching {
                    (comicPlugin as HostDockProvider).createDockView(context, kernel.pluginContext)
                }.isSuccess
            },
        )

        val comicCallbacks = RecordingCallbacks()
        val novelCallbacks = RecordingCallbacks()
        val comicSource = FakeContentSource(ContentType.COMIC, ContentPayload.Images(emptyList()))
        val novelSource = FakeContentSource(
            ContentType.NOVEL,
            ContentPayload.Text("DOCKBOX_READER_TEST_CONTENT", isHtml = false),
        )
        val comicRequest = HostContentViewRequest(
            source = comicSource,
            item = MediaItem(id = "comic-ui-test", title = "界面测试漫画"),
            chapters = listOf(Chapter(id = "c1", title = "第一话")),
            initialIndex = 0,
        )
        val novelRequest = HostContentViewRequest(
            source = novelSource,
            item = MediaItem(id = "novel-ui-test", title = "界面测试小说"),
            chapters = listOf(Chapter(id = "n1", title = "第一章"), Chapter(id = "n2", title = "第二章")),
            initialIndex = 0,
        )

        val launchIntent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val activity = instrumentation.startActivitySync(launchIntent)
        try {
            instrumentation.waitForIdleSync()
            val contentRoot = activity.findViewById<ViewGroup>(android.R.id.content)
            assertTrue("MainActivity Dock 内容视图未创建", contentRoot.childCount > 0)
            Log.i(TAG, "Dock 视图创建成功：MainActivity content childCount=${contentRoot.childCount}")

            var comicView: View? = null
            var novelView: View? = null
            instrumentation.runOnMainSync {
                val createdComic = (comicPlugin as HostContentViewProvider).createContentView(
                    activity,
                    comicRequest,
                    comicCallbacks,
                )
                val createdNovel = (novelPlugin as HostContentViewProvider).createContentView(
                    activity,
                    novelRequest,
                    novelCallbacks,
                )
                assertNotNull("漫画 createContentView 应返回 View", createdComic)
                assertNotNull("小说 createContentView 应返回 View", createdNovel)
                assertTrue("漫画阅读器应使用 ComposeView", createdComic is ComposeView)
                assertTrue("小说阅读器应返回原生 View", createdNovel !is ComposeView)
                comicView = createdComic
                novelView = createdNovel
                contentRoot.addView(
                    createdComic!!,
                    ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    ),
                )
            }
            instrumentation.waitForIdleSync()
            Thread.sleep(600)
            instrumentation.waitForIdleSync()
            instrumentation.runOnMainSync {
                val cv = comicView!!
                assertTrue("漫画 ComposeView 应附着到窗口", cv.isAttachedToWindow)
                assertTrue("漫画 ComposeView 应完成组合并产生子视图", (cv as ViewGroup).childCount > 0)
                Log.i(TAG, "漫画阅读器 ComposeView 创建并附着成功，childCount=${cv.childCount}")
                contentRoot.removeView(cv)
                contentRoot.addView(
                    novelView!!,
                    ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    ),
                )
            }
            instrumentation.waitForIdleSync()

            var foundContent = false
            val deadline = System.currentTimeMillis() + 5_000
            while (System.currentTimeMillis() < deadline && !foundContent) {
                instrumentation.waitForIdleSync()
                Thread.sleep(100)
                instrumentation.runOnMainSync {
                    foundContent = collectTextViews(novelView!!)
                        .any { it.text?.toString()?.contains("DOCKBOX_READER_TEST_CONTENT") == true }
                }
            }
            assertTrue("小说阅读器应渲染测试正文", foundContent)
            Log.i(TAG, "小说阅读器创建并渲染正文成功")

            var clickedBack = false
            instrumentation.runOnMainSync {
                val back = collectTextViews(novelView!!).firstOrNull { it.text?.toString() == "返回" }
                assertNotNull("小说阅读器应包含返回按钮", back)
                back!!.performClick()
                clickedBack = true
            }
            instrumentation.waitForIdleSync()
            assertTrue("返回按钮点击应执行", clickedBack)
            assertTrue("小说阅读器返回按钮应触发 onDismiss", novelCallbacks.dismissed)
            Log.i(TAG, "小说阅读器交互成功：返回按钮触发 onDismiss")
        } finally {
            instrumentation.runOnMainSync {
                activity.findViewById<ViewGroup>(android.R.id.content)?.removeAllViews()
                activity.finish()
            }
        }
    }

    private fun <T> runOnMain(block: () -> T): T {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        var result: Result<T>? = null
        instrumentation.runOnMainSync { result = runCatching(block) }
        return requireNotNull(result).getOrThrow()
    }

    private fun collectTextViews(view: View): List<TextView> {
        val result = mutableListOf<TextView>()
        fun walk(node: View) {
            if (node is TextView) result += node
            if (node is ViewGroup) {
                for (index in 0 until node.childCount) walk(node.getChildAt(index))
            }
        }
        walk(view)
        return result
    }

    private class RecordingCallbacks : HostContentViewCallbacks {
        @Volatile
        var dismissed = false

        override fun onDismiss() {
            dismissed = true
        }
    }

    private class FakeContentSource(
        override val contentType: ContentType,
        private val payload: ContentPayload,
    ) : ContentSource {
        override val id: String = "test:${contentType.name.lowercase()}"
        override val name: String = "Release UI Test ${contentType.name}"
        override val capabilities: Set<Capability> = setOf(Capability.CONTENT)
        override val meta: SourceMeta = SourceMeta(engine = "test")

        override suspend fun content(itemId: String, chapterId: String): ContentPayload = payload
    }

    private companion object {
        const val TAG = "DockBox/Test"
    }
}

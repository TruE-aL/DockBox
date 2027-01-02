package com.sasa.box

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sasa.box.kernel.model.ContentType
import com.sasa.box.kernel.model.MediaItem
import com.sasa.box.library.LibraryStore
import com.sasa.box.network.CleartextAllowlist
import com.sasa.box.network.CleartextPlatformBridge
import com.sasa.box.plugin.PluginBootstrap
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.TimeUnit

/**
 * 真机 / 模拟器冒烟：
 * - 内核初始化 + 内置 HOST 安装
 * - 消费闭环存储（书架 / 历史 / 进度）落盘可读
 *
 * 运行：`./gradlew :app:connectedDebugAndroidTest`（需连接设备或托管设备）。
 */
@RunWith(AndroidJUnit4::class)
class DockBoxSmokeTest {

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun kernelBootstrapsWithBuiltinHost() {
        val kernel = PluginBootstrap.init(context)
        assertNotNull(kernel)
        assertTrue(kernel.installed().any { it.id == "host.video" })
        assertTrue(kernel.kernelVersion.isNotBlank())
    }

    @Test
    fun libraryStorePersistsShelfHistoryAndProgress() {
        val suffix = System.nanoTime().toString()
        val sourceId = "smoke:source:$suffix"
        val item = MediaItem(id = "smoke-$suffix", title = "冒烟条目", sourceId = sourceId)

        LibraryStore.setOnShelf(context, item, sourceId, ContentType.COMIC, "冒烟源", true)
        assertTrue(LibraryStore.isOnShelf(context, sourceId, item.id))
        assertTrue(LibraryStore.shelf(context).any { it.item.itemId == item.id })

        LibraryStore.recordHistory(context, item, sourceId, ContentType.COMIC, "冒烟源", "ch-1", "第一话")
        LibraryStore.saveProgress(context, sourceId, item.id, "ch-1", 2, 10)
        val history = LibraryStore.history(context, 200).firstOrNull { it.item.itemId == item.id }
        assertNotNull(history)
        assertTrue(history!!.page == 2 && history.total == 10)

        LibraryStore.setOnShelf(context, item, sourceId, ContentType.COMIC, "冒烟源", false)
    }

    @Test
    fun cleartextAllowlistBridgeBlocksAndAllowsByHost() {
        CleartextAllowlist.init(context)
        assertTrue("明文白名单桥接必须安装成功", CleartextPlatformBridge.install())
        val host = "10.0.2.2"
        val client = OkHttpClient.Builder()
            .connectTimeout(300, TimeUnit.MILLISECONDS)
            .readTimeout(300, TimeUnit.MILLISECONDS)
            .callTimeout(900, TimeUnit.MILLISECONDS)
            .build()

        CleartextAllowlist.revoke(host)
        try {
            val blocked = runCatching {
                client.newCall(Request.Builder().url("http://$host:9/").build()).execute().use { it.close() }
            }.exceptionOrNull()
            assertNotNull("非白名单 http 请求应失败", blocked)
            assertTrue(
                "非白名单 http 应被明文策略拒绝，实际：$blocked",
                blocked.toString().contains("CLEARTEXT", ignoreCase = true),
            )

            CleartextAllowlist.approve(host)
            val allowed = runCatching {
                client.newCall(Request.Builder().url("http://$host:9/").build()).execute().use { it.close() }
            }.exceptionOrNull()
            assertNotNull("白名单 http 无服务端时应连接失败", allowed)
            assertFalse(
                "白名单 http 不应被明文策略拒绝，实际：$allowed",
                allowed.toString().contains("CLEARTEXT", ignoreCase = true),
            )
        } finally {
            CleartextAllowlist.revoke(host)
        }
    }
}

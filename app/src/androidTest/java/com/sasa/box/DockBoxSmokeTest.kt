package com.sasa.box

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sasa.box.kernel.model.ContentType
import com.sasa.box.kernel.model.MediaItem
import com.sasa.box.library.LibraryStore
import com.sasa.box.plugin.PluginBootstrap
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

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
}

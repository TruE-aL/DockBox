package com.sasa.box.backup

import android.app.Application
import com.sasa.box.market.MarketSettings
import com.sasa.box.network.CleartextAllowlist
import com.sasa.box.ui.theme.UiSettings
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/**
 * 备份导入在 SQLite 阶段失败时，目录/prefs/设置/白名单/市场索引/信任库必须整体回滚到调用前快照。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class BackupRollbackTest {

    @Test
    fun `failed library import rolls back ui settings market indexes and cleartext hosts`() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        UiSettings.attach(context)
        CleartextAllowlist.init(context)

        // 调用前快照
        UiSettings.updateDynamicColor(true)
        UiSettings.updatePureBlack(true)
        UiSettings.updateEdgeOnlyPageSwipe(true)
        UiSettings.updateThemeSource("iris")
        UiSettings.updateCustomAccent("#123456")
        UiSettings.updateDensity("comfortable")
        UiSettings.updateLibraryLayout("list")
        MarketSettings.setIndexUrls(context, listOf("https://old.example/market.json"))
        CleartextAllowlist.replaceAllowedHosts(listOf("old.example.com"))

        // 备份内容与当前值全部不同，并在 LibraryStore.importBackup 阶段因 schema 不兼容抛异常
        val parsed = BackupArchive.ParsedBackup(
            bundle = BackupBundle(
                library = BackupLibrary(schemaVersion = 99),
                sourceConfigs = BackupSourceConfigs(files = listOf("source-configs/new.cfg")),
                plugins = BackupPlugins(disabledIds = listOf("host.novel")),
                settings = BackupSettings(
                    marketIndexUrls = listOf("https://new.example/market.json"),
                    dynamicColor = false,
                    pureBlack = false,
                    edgeOnlyPageSwipe = false,
                    cleartextAllowedHosts = listOf("new.example.com"),
                    themeSource = "mint",
                    customAccent = "#ABCDEF",
                    density = "compact",
                    libraryLayout = "compact",
                ),
                trust = mapOf("new-key" to "new-key-value"),
            ),
            files = mapOf("source-configs/new.cfg" to byteArrayOf(1, 2, 3)),
        )

        val outcome = BackupManager.apply(context, parsed, BackupImportMode.OVERWRITE)
        assertTrue("导入应因书架数据版本不兼容而失败", outcome.isFailure)

        // UiSettings 七个字段恢复为快照
        assertEquals(true, UiSettings.dynamicColor)
        assertEquals(true, UiSettings.pureBlack)
        assertEquals(true, UiSettings.edgeOnlyPageSwipe)
        assertEquals("iris", UiSettings.themeSource)
        assertEquals("#123456", UiSettings.customAccent)
        assertEquals("comfortable", UiSettings.density)
        assertEquals("list", UiSettings.libraryLayout)

        // 市场索引与明文白名单恢复为快照
        assertEquals(listOf("https://old.example/market.json"), MarketSettings.indexUrls(context))
        assertEquals(setOf("old.example.com"), CleartextAllowlist.allowedHosts())

        // 源配置目录未残留导入文件
        assertFalse(File(context.filesDir, "source-configs/new.cfg").exists())
    }
}

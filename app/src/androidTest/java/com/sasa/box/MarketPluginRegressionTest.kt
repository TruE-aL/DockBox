package com.sasa.box

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sasa.box.kernel.SasaKernel
import com.sasa.box.kernel.model.ContentType
import com.sasa.box.kernel.plugin.HostPlugin
import com.sasa.box.kernel.security.PluginSignature
import com.sasa.box.market.MarketRepository
import com.sasa.box.plugin.PluginBootstrap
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
        val load = MarketRepository.load(context, forceRefresh = true)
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

        val file = MarketRepository.downloadPackage(context, plugin)
            .getOrElse { throw AssertionError("下载 ${pin.id} 失败：${it.message}", it) }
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
}

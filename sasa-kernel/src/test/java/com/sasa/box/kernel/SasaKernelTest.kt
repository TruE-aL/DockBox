package com.sasa.box.kernel

import com.google.gson.JsonParseException
import com.sasa.box.kernel.model.Capability
import com.sasa.box.kernel.model.ContentPayload
import com.sasa.box.kernel.model.ContentType
import com.sasa.box.kernel.model.PagedResult
import com.sasa.box.kernel.plugin.AddonPlugin
import com.sasa.box.kernel.plugin.ExtensionPointDecl
import com.sasa.box.kernel.plugin.HostPlugin
import com.sasa.box.kernel.plugin.PluginContext
import com.sasa.box.kernel.plugin.PluginHttp
import com.sasa.box.kernel.plugin.PluginKind
import com.sasa.box.kernel.plugin.PluginManifest
import com.sasa.box.kernel.runtime.RuntimeService
import com.sasa.box.kernel.source.ContentSource
import com.sasa.box.kernel.source.SourceConfig
import com.sasa.box.kernel.source.SourceFactory
import com.sasa.box.kernel.source.SourceMeta
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 内核安装流程单测：清单反序列化、父子拓扑、扩展点契约与失败回滚。
 *
 * 这些用例不碰 Android API，直接用 JUnit 跑：
 * `./gradlew :sasa-kernel:testDebugUnitTest`
 */
class SasaKernelTest {

    // ── 契约接口：必须能在宿主 classloader 里解析到，所以定义在测试类内部 ──

    interface Translator {
        fun translate(text: String): String
    }

    interface Backend {
        val name: String
    }

    // ────────────────────────────────────────────
    // 清单反序列化
    // ────────────────────────────────────────────

    @Test
    fun `gson fills collection defaults instead of null`() {
        val manifest = PluginManifest.gson().fromJson(
            """
            {
              "id": "host.comic",
              "name": "漫画",
              "version": "1.0.0",
              "kind": "HOST",
              "contentType": "COMIC",
              "entryClass": "com.example.ComicHost",
              "engine": "builtin"
            }
            """.trimIndent(),
            PluginManifest::class.java,
        )

        assertEquals(1, manifest.apiVersion)
        assertEquals(emptyList<String>(), manifest.dependsOn)
        assertEquals(emptyList<ExtensionPointDecl>(), manifest.extensionPoints)
        assertEquals("1.0.0", manifest.minKernel)
        assertNull(manifest.parentId)
        assertNull(manifest.extensionPointId)
        assertTrue(manifest.isRoot)
        assertTrue("清单应通过校验：${manifest.validate()}", manifest.validate().isEmpty())
    }

    @Test
    fun `gson applies dex as the default engine`() {
        val manifest = PluginManifest.gson().fromJson(
            """
            {
              "id": "host.comic",
              "name": "漫画",
              "version": "1.0.0",
              "kind": "HOST",
              "contentType": "COMIC"
            }
            """.trimIndent(),
            PluginManifest::class.java,
        )

        assertEquals("dex", manifest.engine)
        assertTrue(manifest.validate().any { it.contains("entryClass") })
    }

    @Test
    fun `gson rejects wrong array types`() {
        assertThrows(JsonParseException::class.java) {
            PluginManifest.gson().fromJson(
                """{"id":"x","name":"x","version":"1","kind":"HOST","extensionPoints":"nope"}""",
                PluginManifest::class.java,
            )
        }
        assertThrows(JsonParseException::class.java) {
            PluginManifest.gson().fromJson(
                """{"id":"x","name":"x","version":"1","kind":"HOST","dependsOn":{"a":"b"}}""",
                PluginManifest::class.java,
            )
        }
    }

    @Test
    fun `gson rejects unknown contentType and unsupported apiVersion`() {
        assertThrows(JsonParseException::class.java) {
            PluginManifest.gson().fromJson(
                """{"id":"x","name":"x","version":"1","kind":"HOST","contentType":"PODCAST"}""",
                PluginManifest::class.java,
            )
        }

        val future = PluginManifest.gson().fromJson(
            """
            {
              "id": "host.comic", "name": "漫画", "version": "1.0.0",
              "apiVersion": 99, "kind": "HOST", "contentType": "COMIC",
              "engine": "builtin"
            }
            """.trimIndent(),
            PluginManifest::class.java,
        )
        assertEquals(99, future.apiVersion)
        assertTrue(future.validate().any { it.contains("apiVersion=99") })
    }

    // ────────────────────────────────────────────
    // 父子关系
    // ────────────────────────────────────────────

    @Test
    fun `child without installed parent is rejected while sibling still installs`() {
        val kernel = kernel()
        val report = kernel.installAll(
            listOf(
                addon("addon.comic.translate", parentId = "host.comic", pointId = "translate", impl = TranslatorImpl()),
                host("host.other"),
            ),
        )

        assertEquals(listOf("host.other"), report.installed)
        assertTrue(report.failures.any { it.pluginId == "addon.comic.translate" && it.reason.contains("缺少依赖") })
        assertNotNull(kernel.plugin("host.other"))
        assertNull(kernel.plugin("addon.comic.translate"))
    }

    @Test
    fun `child installs once the parent is already installed`() {
        val kernel = kernel()
        kernel.installAll(listOf(host("host.comic", points = listOf(point("translate", Translator::class.java)))))

        val report = kernel.installAll(
            listOf(addon("addon.comic.translate", "host.comic", "translate", impl = TranslatorImpl())),
        )

        assertEquals(listOf("addon.comic.translate"), report.installed)
        assertEquals(listOf("addon.comic.translate"), kernel.childrenOf("host.comic"))
    }

    @Test
    fun `nested extension points keep the whole tree queryable`() {
        val kernel = kernel()
        val parent = host("host.comic", points = listOf(point("translate", Translator::class.java)))
        val middle = addon(
            id = "addon.comic.translate",
            parentId = "host.comic",
            pointId = "translate",
            impl = TranslatorImpl(),
            points = listOf(point("backend", Backend::class.java)),
        )
        val leaf = addon(
            id = "addon.translate.baidu",
            parentId = "addon.comic.translate",
            pointId = "backend",
            impl = BackendImpl("百度"),
        )

        val report = kernel.installAll(listOf(parent, middle, leaf))

        assertEquals(listOf("host.comic", "addon.comic.translate", "addon.translate.baidu"), report.installed)
        assertEquals(listOf("addon.comic.translate"), kernel.childrenOf("host.comic"))
        assertEquals(listOf("addon.translate.baidu"), kernel.childrenOf("addon.comic.translate"))
        assertEquals("addon.comic.translate", kernel.parentManifestOf("addon.translate.baidu")?.id)
        assertEquals("addon.comic.translate", kernel.manifestOf("addon.comic.translate")?.id)
        assertEquals(1, kernel.extensionsOf("host.comic", "translate", Translator::class.java).size)
        assertEquals("百度", kernel.extensionsOf("addon.comic.translate", "backend", Backend::class.java).single().name)
        assertEquals(
            listOf("host.comic", "addon.comic.translate", "addon.translate.baidu"),
            kernel.subtreeOf("host.comic"),
        )

        assertTrue(kernel.uninstall("host.comic"))
        assertTrue(kernel.installed().isEmpty())
        assertTrue(kernel.childrenOf("host.comic").isEmpty())
    }

    @Test
    fun `provide returning the wrong type is rejected`() {
        val kernel = kernel()
        val report = kernel.installAll(
            listOf(
                host("host.comic", points = listOf(point("translate", Translator::class.java))),
                addon("addon.comic.translate", "host.comic", "translate", impl = "我不是 Translator"),
            ),
        )

        assertTrue(report.failures.any { it.reason.contains("未实现契约") })
        assertTrue(kernel.childrenOf("host.comic").isEmpty())
    }

    @Test
    fun `extension point contract must exist and be an interface`() {
        // 每个场景单独一个内核：预检失败的插件不会污染下一个场景。
        val unserializable = kernel()
        val missing = unserializable.installAll(
            listOf(
                host(
                    "host.comic",
                    points = listOf(
                        point("translate", Translator::class.java, name = "com.example.MissingContract"),
                    ),
                ),
                addon("addon.comic.translate", "host.comic", "translate", impl = TranslatorImpl()),
            ),
        )
        assertTrue(missing.failures.any { it.reason.contains("无法从宿主 classloader 解析") })

        val notAnInterface = kernel()
        val notInterface = notAnInterface.installAll(
            listOf(
                host(
                    "host.comic",
                    points = listOf(
                        point("translate", Translator::class.java, name = String::class.java.name),
                    ),
                ),
                addon("addon.comic.translate", "host.comic", "translate", impl = TranslatorImpl()),
            ),
        )
        assertTrue(notInterface.failures.any { it.reason.contains("不是接口") })
    }

    @Test
    fun `unknown extension point is rejected`() {
        val kernel = kernel()
        val report = kernel.installAll(
            listOf(
                host("host.comic"),
                addon("addon.comic.translate", "host.comic", "translate", impl = TranslatorImpl()),
            ),
        )

        assertTrue(report.failures.any { it.reason.contains("未声明扩展点 translate") })
    }

    @Test
    fun `maxBindings caps how many addons can attach`() {
        val kernel = kernel()
        val report = kernel.installAll(
            listOf(
                host("host.comic", points = listOf(point("translate", Translator::class.java, maxBindings = 1))),
                addon("addon.translate.a", "host.comic", "translate", impl = TranslatorImpl()),
                addon("addon.translate.b", "host.comic", "translate", impl = TranslatorImpl()),
            ),
        )

        assertTrue(report.failures.any { it.reason.contains("已达上限 1") })
        assertEquals(2, report.installed.size)
        assertEquals(1, kernel.extensionsOf("host.comic", "translate", Translator::class.java).size)
    }

    // ────────────────────────────────────────────
    // 失败隔离
    // ────────────────────────────────────────────

    @Test
    fun `onInstall failure rolls back tree edge and binding`() {
        val kernel = kernel()
        val report = kernel.installAll(
            listOf(
                host("host.comic", points = listOf(point("translate", Translator::class.java))),
                addon(
                    id = "addon.comic.translate",
                    parentId = "host.comic",
                    pointId = "translate",
                    impl = TranslatorImpl(),
                    failOnInstall = true,
                ),
            ),
        )

        assertTrue(report.failures.any { it.reason.contains("安装失败") })
        assertNull(kernel.plugin("addon.comic.translate"))
        assertTrue(kernel.childrenOf("host.comic").isEmpty())
        // 插件虽然在中间被登记过，但 extensionsOf 不能再看到它
        assertTrue(kernel.extensionsOf("host.comic", "translate", Translator::class.java).isEmpty())
    }

    @Test
    fun `duplicate ids in one batch are all rejected`() {
        val kernel = kernel()
        val report = kernel.installAll(listOf(host("host.comic"), host("host.comic")))

        assertTrue(report.installed.isEmpty())
        assertTrue(report.failures.any { it.reason.contains("重复插件 id") })
    }

    @Test
    fun `reinstalling an installed id is rejected`() {
        val kernel = kernel()
        kernel.installAll(listOf(host("host.comic")))
        val report = kernel.installAll(listOf(host("host.comic")))

        assertTrue(report.failures.any { it.reason.contains("已安装") })
    }

    @Test
    fun `missing dependency and dependency cycle both fail visibly`() {
        val kernel = kernel()
        kernel.installAll(listOf(host("host.comic", points = listOf(point("translate", Translator::class.java)))))

        val missing = kernel.installAll(
            listOf(
                addon(
                    "addon.a",
                    "host.comic",
                    "translate",
                    impl = TranslatorImpl(),
                    dependsOn = listOf("addon.ghost"),
                ),
            ),
        )
        assertTrue(missing.failures.any { it.reason.contains("缺少依赖") })

        val cyclic = kernel.installAll(
            listOf(
                addon("addon.a", "host.comic", "translate", impl = TranslatorImpl(), dependsOn = listOf("addon.b")),
                addon("addon.b", "host.comic", "translate", impl = TranslatorImpl(), dependsOn = listOf("addon.a")),
            ),
        )
        assertTrue(cyclic.installed.isEmpty())
        assertEquals(2, cyclic.failures.size)
        assertTrue(cyclic.failures.all { it.reason.contains("环") })
    }

    @Test
    fun `plugin requiring a newer kernel is rejected`() {
        val kernel = kernel()
        val report = kernel.installAll(
            listOf(host("host.comic", minKernel = "9.0.0")),
        )

        assertTrue(report.failures.any { it.reason.contains("需要内核 >= 9.0.0") })
    }

    @Test
    fun `compareVersion orders numeric segments`() {
        assertTrue(SasaKernel.compareVersion("1.2.10", "1.2.9") > 0)
        assertEquals(0, SasaKernel.compareVersion("1.0.0", "1.0.0"))
        assertTrue(SasaKernel.compareVersion("1.0.0", "1.0.1") < 0)
    }

    @Test
    fun `host install calls onEnable and uninstall cleans owned sources and factories`() {
        val context = FakePluginContext()
        val kernel = SasaKernel(context)
        context.registerFactory = { factory -> kernel.registerSourceFactory(factory) }
        val source = CloseTrackingSource("owned.source")
        val factory = object : SourceFactory {
            override val engine: String = "fake-engine"
            override suspend fun create(config: SourceConfig): ContentSource? = source
            override suspend fun createAll(raw: String): List<ContentSource> = listOf(source)
        }
        val host = ResourceHost(
            manifest("host.owned", kind = PluginKind.HOST, contentType = ContentType.COMIC),
            factory,
        )

        val report = kernel.installAll(listOf(host))
        assertTrue(report.isSuccess)
        assertTrue(host.enabled)
        assertNotNull(kernel.sourceFactory("fake-engine"))

        // 模拟 SourceRepository 以 HOST 名义注册源
        kernel.registerSource(source, "host.owned")
        assertNotNull(kernel.source("owned.source"))

        assertTrue(kernel.uninstall("host.owned"))
        assertNull(kernel.sourceFactory("fake-engine"))
        assertNull(kernel.source("owned.source"))
        assertTrue(source.closed)
        assertTrue(host.uninstalled)
    }

    @Test
    fun `host onInstall failure rolls back registered factory and sources`() {
        val context = FakePluginContext()
        val kernel = SasaKernel(context)
        context.registerFactory = { factory -> kernel.registerSourceFactory(factory) }
        val source = CloseTrackingSource("rollback.source")
        val factory = object : SourceFactory {
            override val engine: String = "rollback-engine"
            override suspend fun create(config: SourceConfig): ContentSource? = source
            override suspend fun createAll(raw: String): List<ContentSource> = listOf(source)
        }
        val host = object : HostPlugin {
            override val manifest = manifest(
                "host.failing",
                kind = PluginKind.HOST,
                contentType = ContentType.COMIC,
            )
            override val sourceFactories: List<SourceFactory> = listOf(factory)
            override fun onInstall(context: PluginContext) {
                context.registerSourceFactory(factory)
                error("模拟 HOST onInstall 失败")
            }
        }

        val report = kernel.installAll(listOf(host))
        assertTrue(report.failures.any { it.pluginId == "host.failing" })
        assertNull(kernel.sourceFactory("rollback-engine"))
    }

    @Test
    fun `runtime services are registered separately from plugins`() {
        val kernel = kernel()
        val runtime = object : RuntimeService {
            override val id: String = "python"
            override val name: String = "Python 运行时"
            override val version: String = "Chaquopy / CPython 3.11"
        }

        kernel.registerRuntime(runtime)

        assertEquals(runtime, kernel.runtime("python"))
        assertEquals(listOf(runtime), kernel.runtimes())
        assertNull(kernel.runtime("missing"))
        assertTrue(kernel.installed().isEmpty())
    }

    // ────────────────────────────────────────────
    // 并发与锁外生命周期
    // ────────────────────────────────────────────

    @Test
    fun `onInstall callbacks run outside the kernel lock`() {
        val kernel = kernel()
        val queried = CountDownLatch(1)
        val querySucceeded = AtomicBoolean(false)
        val plugin = object : HostPlugin {
            override val manifest = manifest(
                "host.lockfree",
                kind = PluginKind.HOST,
                contentType = ContentType.COMIC,
            )
            override val sourceFactories: List<SourceFactory> = emptyList()
            override fun onInstall(context: PluginContext) {
                Thread({
                    kernel.installed()
                    kernel.manifestOf(manifest.id)
                    querySucceeded.set(true)
                    queried.countDown()
                }, "kernel-query-during-install").start()
                // 旧实现持锁调用 onInstall，这里查询线程会被阻塞并超时
                if (!queried.await(3, TimeUnit.SECONDS)) {
                    error("安装回调期间内核查询被锁阻塞")
                }
            }
        }

        val report = kernel.installAll(listOf(plugin))

        assertTrue(report.isSuccess)
        assertTrue("安装回调期间应能查询内核", querySucceeded.get())
        assertNotNull(kernel.plugin("host.lockfree"))
    }

    @Test
    fun `concurrent install and uninstall of the same id are rejected`() {
        val kernel = kernel()
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val slow = object : HostPlugin {
            override val manifest = manifest(
                "host.slow",
                kind = PluginKind.HOST,
                contentType = ContentType.COMIC,
            )
            override val sourceFactories: List<SourceFactory> = emptyList()
            override fun onInstall(context: PluginContext) {
                entered.countDown()
                if (!release.await(5, TimeUnit.SECONDS)) error("等待释放超时")
            }
        }

        var report: SasaKernel.InstallReport? = null
        val installer = Thread {
            report = kernel.installAll(listOf(slow))
        }.apply { start() }

        assertTrue(entered.await(3, TimeUnit.SECONDS))
        // 安装进行中：查询不应长时间阻塞（超时放这里不合适，直接调用即可）
        assertNull(kernel.plugin("host.slow"))

        val second = kernel.installAll(
            listOf(
                object : HostPlugin {
                    override val manifest = manifest(
                        "host.slow",
                        kind = PluginKind.HOST,
                        contentType = ContentType.COMIC,
                    )
                    override val sourceFactories: List<SourceFactory> = emptyList()
                    override fun onInstall(context: PluginContext) = Unit
                },
            ),
        )
        assertTrue(second.failures.any { it.reason.contains("正在安装或卸载中") })
        assertTrue("安装中的插件不能被并发卸载", !kernel.uninstall("host.slow"))

        release.countDown()
        installer.join(5000)
        assertTrue("首次安装应成功", report?.isSuccess == true)
        assertNotNull(kernel.plugin("host.slow"))
    }

    // ────────────────────────────────────────────
    // 启停
    // ────────────────────────────────────────────

    @Test
    fun `disabling plugin hides sources bindings and host entry until re-enabled`() {
        val context = FakePluginContext()
        val kernel = SasaKernel(context)
        context.registerFactory = { factory -> kernel.registerSourceFactory(factory) }
        val source = CloseTrackingSource("owned.toggle")
        val factory = object : SourceFactory {
            override val engine: String = "toggle-engine"
            override suspend fun create(config: SourceConfig): ContentSource? = source
            override suspend fun createAll(raw: String): List<ContentSource> = listOf(source)
        }
        val host = ResourceHost(
            manifest(
                "host.toggled",
                kind = PluginKind.HOST,
                contentType = ContentType.COMIC,
                extensionPoints = listOf(point("translate", Translator::class.java)),
            ),
            factory,
        )
        val addon = addon(
            "addon.toggled",
            parentId = "host.toggled",
            pointId = "translate",
            impl = TranslatorImpl(),
        )
        assertTrue(kernel.installAll(listOf(host, addon)).isSuccess)
        kernel.registerSource(source, "host.toggled")

        assertTrue(kernel.isEnabled("host.toggled"))
        assertEquals(1, kernel.extensionsOf("host.toggled", "translate", Translator::class.java).size)
        assertEquals(listOf("addon.toggled"), kernel.childrenOf("host.toggled"))
        assertNotNull(kernel.source("owned.toggle"))
        assertEquals(1, kernel.sourcesOf(ContentType.COMIC).size)
        assertEquals(1, kernel.hostsOf(ContentType.COMIC).size)

        // 停用父 HOST：源、HOST 入口、子插件绑定全部隐藏；实例仍可查询清单
        assertTrue(kernel.setEnabled("host.toggled", false))
        assertFalse(kernel.isEnabled("host.toggled"))
        assertNotNull(kernel.manifest("host.toggled"))
        assertNull(kernel.source("owned.toggle"))
        assertTrue(kernel.sourcesOf(ContentType.COMIC).isEmpty())
        assertTrue(kernel.hostsOf(ContentType.COMIC).isEmpty())
        assertTrue(kernel.roots().isEmpty())
        assertTrue(kernel.childrenOf("host.toggled").isEmpty())
        assertTrue(kernel.extensionsOf("host.toggled", "translate", Translator::class.java).isEmpty())

        // 重新启用：全部恢复
        assertTrue(kernel.setEnabled("host.toggled", true))
        assertTrue(kernel.isEnabled("host.toggled"))
        assertNotNull(kernel.source("owned.toggle"))
        assertEquals(1, kernel.sourcesOf(ContentType.COMIC).size)
        assertEquals(1, kernel.hostsOf(ContentType.COMIC).size)
        assertEquals(listOf("addon.toggled"), kernel.childrenOf("host.toggled"))
        assertEquals(1, kernel.extensionsOf("host.toggled", "translate", Translator::class.java).size)

        // 单独停用子插件：仅它的扩展点绑定暂停
        assertTrue(kernel.setEnabled("addon.toggled", false))
        assertTrue(kernel.extensionsOf("host.toggled", "translate", Translator::class.java).isEmpty())
        assertTrue(kernel.childrenOf("host.toggled").isEmpty())
        assertEquals(1, kernel.sourcesOf(ContentType.COMIC).size)
        assertTrue(kernel.setEnabled("addon.toggled", true))
        assertEquals(1, kernel.extensionsOf("host.toggled", "translate", Translator::class.java).size)

        // 停用中的插件卸载后不残留状态，重新安装默认启用
        assertTrue(kernel.setEnabled("host.toggled", false))
        assertTrue(kernel.uninstall("host.toggled"))
        assertFalse(kernel.isEnabled("host.toggled"))
        assertFalse(kernel.setEnabled("host.toggled", true))
        val reinstalled = ResourceHost(host.manifest, factory)
        assertTrue(kernel.installAll(listOf(reinstalled)).isSuccess)
        assertTrue(kernel.isEnabled("host.toggled"))
    }

    // ────────────────────────────────────────────
    // permissions 软隔离
    // ────────────────────────────────────────────

    @Test
    fun `http requires network permission`() {
        val deniedKernel = kernel()
        val denied = object : HostPlugin {
            override val manifest = manifest(
                "host.no-network",
                kind = PluginKind.HOST,
                contentType = ContentType.COMIC,
            )
            override val sourceFactories: List<SourceFactory> = emptyList()
            override fun onInstall(context: PluginContext) {
                context.http()
            }
        }
        val deniedReport = deniedKernel.installAll(listOf(denied))
        assertTrue(deniedReport.failures.any { it.reason.contains("network") })
        assertNull(deniedKernel.plugin("host.no-network"))

        val allowedKernel = kernel()
        val allowed = object : HostPlugin {
            override val manifest = manifest(
                "host.network",
                kind = PluginKind.HOST,
                contentType = ContentType.COMIC,
            ).copy(permissions = listOf("network"))
            override val sourceFactories: List<SourceFactory> = emptyList()
            override fun onInstall(context: PluginContext) {
                context.http()
            }
        }
        assertTrue(allowedKernel.installAll(listOf(allowed)).isSuccess)
        assertNotNull(allowedKernel.plugin("host.network"))
    }

    @Test
    fun `python runtime requires runtime_python permission`() {
        val deniedKernel = kernel()
        val denied = object : HostPlugin {
            override val manifest = manifest(
                "host.no-python",
                kind = PluginKind.HOST,
                contentType = ContentType.VIDEO,
            )
            override val sourceFactories: List<SourceFactory> = emptyList()
            override fun onInstall(context: PluginContext) {
                context.runtime("python")
            }
        }
        val report = deniedKernel.installAll(listOf(denied))
        assertTrue(report.failures.any { it.reason.contains("runtime.python") })
        assertNull(deniedKernel.plugin("host.no-python"))

        val allowedKernel = kernel()
        val allowed = object : HostPlugin {
            override val manifest = manifest(
                "host.python",
                kind = PluginKind.HOST,
                contentType = ContentType.VIDEO,
            ).copy(permissions = listOf("runtime.python"))
            override val sourceFactories: List<SourceFactory> = emptyList()
            override fun onInstall(context: PluginContext) {
                context.runtime("python")
            }
        }
        assertTrue(allowedKernel.installAll(listOf(allowed)).isSuccess)
        assertNotNull(allowedKernel.plugin("host.python"))
    }

    // ────────────────────────────────────────────
    // 测试脚手架
    // ────────────────────────────────────────────

    private class TranslatorImpl : Translator {
        override fun translate(text: String): String = "[译]$text"
    }

    private class BackendImpl(override val name: String) : Backend

    private class FakeHost(
        override val manifest: PluginManifest,
    ) : HostPlugin {
        override val sourceFactories: List<SourceFactory> = emptyList()

        override fun onInstall(context: PluginContext) = Unit
    }

    private class ResourceHost(
        override val manifest: PluginManifest,
        private val factory: SourceFactory,
    ) : HostPlugin {
        var enabled = false
        var uninstalled = false
        override val sourceFactories: List<SourceFactory> get() = listOf(factory)

        override fun onInstall(context: PluginContext) {
            context.registerSourceFactory(factory)
        }

        override fun onEnable() {
            enabled = true
        }

        override fun onUninstall() {
            uninstalled = true
        }
    }

    private class CloseTrackingSource(
        override val id: String,
    ) : ContentSource {
        var closed = false
        override val name: String = id
        override val contentType: ContentType = ContentType.COMIC
        override val capabilities: Set<Capability> = setOf(Capability.HOME)
        override val meta: SourceMeta = SourceMeta()
        override suspend fun home() = emptyList<com.sasa.box.kernel.model.MediaItem>()
        override suspend fun content(itemId: String, chapterId: String): ContentPayload =
            ContentPayload.Empty
        override suspend fun search(query: String, page: Int): PagedResult<com.sasa.box.kernel.model.MediaItem> =
            PagedResult(emptyList(), page, false)

        override fun close() {
            closed = true
        }
    }

    private class FakeAddon(
        override val manifest: PluginManifest,
        private val impl: Any,
        private val failOnInstall: Boolean = false,
    ) : AddonPlugin {
        override fun provide(): Any = impl

        override fun onInstall(context: PluginContext) {
            if (failOnInstall) error("模拟 onInstall 失败")
        }
    }

    private class FakePluginContext(
        var registerFactory: (SourceFactory) -> Unit = {},
    ) : PluginContext {
        val logs = mutableListOf<Pair<String, String>>()
        private val config = mutableMapOf<String, String>()

        override fun pluginDataDir(pluginId: String): String = "/tmp/$pluginId"
        override fun cacheDir(): String = "/tmp"
        override fun log(pluginId: String, message: String) {
            logs += pluginId to message
        }

        override fun http(): PluginHttp = NoopHttp
        override fun config(key: String): String? = config[key]
        override fun putConfig(key: String, value: String?) {
            if (value == null) config.remove(key) else config[key] = value
        }

        override fun registerSourceFactory(factory: SourceFactory) {
            registerFactory(factory)
        }

        override fun <T : Any> extensionsOf(pluginId: String, pointId: String, cls: Class<T>): List<T> =
            emptyList()

        override fun childrenOf(pluginId: String): List<String> = emptyList()
        override fun parentManifestOf(pluginId: String): PluginManifest? = null
        override fun manifestOf(pluginId: String): PluginManifest? = null
    }

    private object NoopHttp : PluginHttp {
        override suspend fun get(url: String, headers: Map<String, String>): String? = null
        override suspend fun post(
            url: String,
            body: String,
            headers: Map<String, String>,
            contentType: String,
        ): String? = null

        override suspend fun getBytes(url: String, headers: Map<String, String>): ByteArray? = null
    }

    private fun kernel() = SasaKernel(FakePluginContext())

    private fun point(
        id: String,
        contract: Class<*>,
        name: String = contract.name,
        maxBindings: Int = Int.MAX_VALUE,
    ) = ExtensionPointDecl(
        id = id,
        name = id,
        contract = name,
        maxBindings = maxBindings,
    )

    private fun host(
        id: String,
        points: List<ExtensionPointDecl> = emptyList(),
        minKernel: String = "1.0.0",
    ) = FakeHost(
        manifest(
            id = id,
            kind = PluginKind.HOST,
            contentType = ContentType.COMIC,
            extensionPoints = points,
            minKernel = minKernel,
        ),
    )

    private fun addon(
        id: String,
        parentId: String? = null,
        pointId: String? = null,
        impl: Any,
        points: List<ExtensionPointDecl> = emptyList(),
        dependsOn: List<String> = emptyList(),
        failOnInstall: Boolean = false,
    ) = FakeAddon(
        manifest(
            id = id,
            kind = PluginKind.ADDON,
            contentType = null,
            extensionPoints = points,
            parentId = parentId,
            extensionPointId = pointId,
        ).copy(dependsOn = dependsOn),
        impl = impl,
        failOnInstall = failOnInstall,
    )

    private fun manifest(
        id: String,
        kind: PluginKind,
        contentType: ContentType?,
        extensionPoints: List<ExtensionPointDecl> = emptyList(),
        parentId: String? = null,
        extensionPointId: String? = null,
        minKernel: String = "1.0.0",
    ) = PluginManifest(
        id = id,
        name = id,
        version = "1.0.0",
        kind = kind,
        contentType = contentType,
        extensionPoints = extensionPoints,
        parentId = parentId,
        extensionPointId = extensionPointId,
        minKernel = minKernel,
        // 单测里不走 DEX，用 builtin 避开 entryClass 必填校验
        engine = "builtin",
    )
}

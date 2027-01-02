package com.sasa.box.market

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarketCatalogTest {

    private val indexUrl = "https://example.com/repo/market.json"
    private val mockJson: String by lazy {
        javaClass.getResourceAsStream("/mock-market.json")
            ?.bufferedReader(Charsets.UTF_8)
            ?.readText()
            ?: error("缺少 mock-market.json")
    }

    @Test
    fun `parser loads valid entries and reports malformed entry as warning`() {
        val result = MarketIndexParser.parse(mockJson, indexUrl)
        assertEquals(2, result.index.schemaVersion)
        assertEquals("2027-01-01T00:00:00Z", result.index.updatedAt)
        assertEquals("1.0.0", result.index.kernelVersion)
        assertEquals(listOf("host.comic", "addon.comic.filter", "addon.comic.translate", "host.future"), result.index.plugins.map { it.id })
        // host.bad 缺少 sha256，被跳过并给出局部错误
        assertTrue(result.warnings.any { it.contains("host.bad") })

        val comic = result.index.plugins.first { it.id == "host.comic" }
        assertEquals(listOf("network", "webview"), comic.permissions)
        assertEquals(listOf("arm64-v8a", "x86_64"), comic.abis)
        assertEquals("618343aac77a05df", comic.pubkeyId)
        assertTrue(comic.url.startsWith("https://example.com/plugins/"))
    }

    @Test
    fun `parser supports optional english overrides and falls back to defaults`() {
        val result = MarketIndexParser.parse(mockJson, indexUrl)
        val comic = result.index.plugins.first { it.id == "host.comic" }
        assertEquals("看漫画", comic.displayTitle("zh"))
        assertEquals("Read Comics", comic.displayTitle("en"))
        assertTrue(comic.localizedBenefit("en")!!.contains("Mihon"))
        // 没有 en 覆盖时回退默认中文字段
        val filter = result.index.plugins.first { it.id == "addon.comic.filter" }
        assertEquals("去广告", filter.displayTitle("en"))
    }

    @Test
    fun `parser resolves relative download urls against index directory`() {
        val json = """
            {
              "schemaVersion": 2,
              "plugins": [
                {
                  "id": "host.comic", "name": "漫画", "kind": "HOST",
                  "version": "1.0.0", "url": "files/comic.sasap",
                  "sha256": "${"a".repeat(64)}"
                }
              ]
            }
        """.trimIndent()
        val result = MarketIndexParser.parse(json, "https://example.com/market/index.json")
        assertEquals(
            "https://example.com/market/files/comic.sasap",
            result.index.plugins.single().url,
        )
    }

    @Test
    fun `parser rejects invalid schema and missing plugins`() {
        assertTrue(
            runCatching {
                MarketIndexParser.parse("""{"schemaVersion":99,"plugins":[]}""", indexUrl)
            }.isFailure,
        )
        assertTrue(
            runCatching {
                MarketIndexParser.parse("""{"schemaVersion":2}""", indexUrl)
            }.isFailure,
        )
    }

    @Test
    fun `filters by kernel version and device abi`() {
        val plugins = MarketIndexParser.parse(mockJson, indexUrl).index.plugins
        val entries = MarketCatalog.entries(
            plugins = plugins,
            kernelVersion = "1.0.0",
            deviceAbis = listOf("arm64-v8a"),
            installedVersions = mapOf("host.comic" to "1.0.0"),
        )
        val comic = entries.first { it.plugin.id == "host.comic" }
        assertTrue(comic.compatible)
        assertTrue(comic.hasUpdate)
        assertEquals("1.0.0", comic.installedVersion)

        val future = entries.first { it.plugin.id == "host.future" }
        assertFalse(future.compatible)
        assertTrue(future.incompatibleReason!!.contains("内核"))

        val x86Only = MarketCatalog.entries(
            plugins = listOf(plugins.first { it.id == "host.comic" }),
            kernelVersion = "1.0.0",
            deviceAbis = listOf("armeabi-v7a"),
            installedVersions = emptyMap(),
        ).single()
        assertFalse(x86Only.compatible)
        assertTrue(x86Only.incompatibleReason!!.contains("ABI"))
    }

    @Test
    fun `dependency closure includes parent and dependsOn in topological order`() {
        val plugins = MarketIndexParser.parse(mockJson, indexUrl).index.plugins
        val resolution = MarketCatalog.resolve(
            selectedId = "addon.comic.translate",
            plugins = plugins,
            installedVersions = emptyMap(),
            kernelVersion = "1.5.0",
            deviceAbis = listOf("arm64-v8a"),
        )
        assertTrue(resolution.errors.toString(), resolution.errors.isEmpty())
        assertEquals(
            listOf("host.comic", "addon.comic.filter", "addon.comic.translate"),
            resolution.items.map { it.id },
        )
    }

    @Test
    fun `dependency closure skips already up-to-date plugins but updates outdated ones`() {
        val plugins = MarketIndexParser.parse(mockJson, indexUrl).index.plugins
        val resolution = MarketCatalog.resolve(
            selectedId = "addon.comic.translate",
            plugins = plugins,
            installedVersions = mapOf(
                "host.comic" to "2.0.0",
                "addon.comic.filter" to "1.0.0",
            ),
            kernelVersion = "1.5.0",
            deviceAbis = listOf("arm64-v8a"),
        )
        assertTrue(resolution.errors.isEmpty())
        assertEquals(listOf("addon.comic.translate"), resolution.items.map { it.id })
        assertTrue("host.comic" in resolution.skipped)
        assertTrue("addon.comic.filter" in resolution.skipped)

        val updateHost = MarketCatalog.resolve(
            selectedId = "host.comic",
            plugins = plugins,
            installedVersions = mapOf("host.comic" to "1.0.0"),
            kernelVersion = "1.5.0",
            deviceAbis = listOf("arm64-v8a"),
        )
        assertEquals(listOf("host.comic"), updateHost.items.map { it.id })

        val latest = MarketCatalog.resolve(
            selectedId = "host.comic",
            plugins = plugins,
            installedVersions = mapOf("host.comic" to "2.0.0"),
            kernelVersion = "1.5.0",
            deviceAbis = listOf("arm64-v8a"),
        )
        assertTrue(latest.errors.isEmpty())
        assertTrue(latest.items.isEmpty())
    }

    @Test
    fun `dependency closure reports missing dependency cycle and incompatibility`() {
        val missing = MarketPlugin(
            id = "addon.x", name = "X", kind = "ADDON", version = "1.0.0",
            url = "https://example.com/x.sasap", sha256 = "a".repeat(64),
            dependsOn = listOf("addon.ghost"),
        )
        val missingResult = MarketCatalog.resolve(
            "addon.x", listOf(missing), emptyMap(), "1.0.0", listOf("arm64-v8a"),
        )
        assertTrue(missingResult.errors.any { it.contains("addon.ghost") })

        val a = MarketPlugin(
            id = "addon.a", name = "A", kind = "ADDON", version = "1.0.0",
            url = "https://example.com/a.sasap", sha256 = "a".repeat(64),
            dependsOn = listOf("addon.b"),
        )
        val b = MarketPlugin(
            id = "addon.b", name = "B", kind = "ADDON", version = "1.0.0",
            url = "https://example.com/b.sasap", sha256 = "b".repeat(64),
            dependsOn = listOf("addon.a"),
        )
        val cycle = MarketCatalog.resolve(
            "addon.a", listOf(a, b), emptyMap(), "1.0.0", listOf("arm64-v8a"),
        )
        assertTrue(cycle.errors.any { it.contains("环") })
        assertTrue(cycle.items.isEmpty())

        val future = MarketPlugin(
            id = "host.future", name = "未来", kind = "HOST", version = "1.0.0",
            url = "https://example.com/f.sasap", sha256 = "c".repeat(64),
            minKernel = "9.0.0",
        )
        val incompatible = MarketCatalog.resolve(
            "host.future", listOf(future), emptyMap(), "1.0.0", listOf("arm64-v8a"),
        )
        assertTrue(incompatible.errors.any { it.contains("不兼容") })
        assertTrue(incompatible.items.isEmpty())
    }

    @Test
    fun `update detection uses numeric version comparison`() {
        val plugins = listOf(
            MarketPlugin(
                id = "addon.x", name = "X", kind = "ADDON", version = "1.2.10",
                url = "https://example.com/x.sasap", sha256 = "a".repeat(64),
            ),
        )
        assertTrue(
            MarketCatalog.updates(plugins, mapOf("addon.x" to "1.2.9")).single().hasUpdate,
        )
        assertTrue(MarketCatalog.updates(plugins, mapOf("addon.x" to "1.2.10")).isEmpty())
    }
}

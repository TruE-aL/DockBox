package com.sasa.box.plugin.comic

import com.sasa.box.kernel.extension.StandardExtensions
import com.sasa.box.kernel.model.ContentPayload
import com.sasa.box.kernel.plugin.PluginContext
import com.sasa.box.kernel.plugin.PluginHttp
import com.sasa.box.kernel.plugin.PluginManifest
import com.sasa.box.kernel.source.SourceFactory
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MihonSourceAdapterFilterTest {

    @Test
    fun contentAppliesBoundImageFilters() = runBlocking {
        val filter = object : StandardExtensions.ContentFilter {
            override val displayName: String = "测试过滤"

            override suspend fun filterImages(urls: List<String>): List<String> =
                urls.filterNot { it.contains("banner") }
        }
        val context = FakePluginContext(listOf(filter))
        val source = FakeSource(
            pages = listOf(
                Page(index = 0, url = "https://cdn.example/banner.jpg"),
                Page(index = 1, url = "https://cdn.example/page-1.jpg"),
            ),
        )

        val payload = MihonSourceAdapter(source, pluginContext = context)
            .content("manga-url", "chapter-url") as ContentPayload.Images

        assertEquals(listOf("https://cdn.example/page-1.jpg"), payload.urls)
        assertTrue(
            context.logs.any { (_, message) ->
                message.contains("内容过滤完成：2 -> 1 张图片")
            },
        )
    }

    @Test
    fun failingFilterKeepsImagesAndLogsFailure() = runBlocking {
        val filter = object : StandardExtensions.ContentFilter {
            override val displayName: String = "故障过滤"

            override suspend fun filterImages(urls: List<String>): List<String> =
                error("模拟过滤失败")
        }
        val context = FakePluginContext(listOf(filter))
        val source = FakeSource(
            pages = listOf(
                Page(index = 0, url = "https://cdn.example/page-1.jpg"),
                Page(index = 1, url = "https://cdn.example/page-2.jpg"),
            ),
        )

        val payload = MihonSourceAdapter(source, pluginContext = context)
            .content("manga-url", "chapter-url") as ContentPayload.Images

        assertEquals(
            listOf(
                "https://cdn.example/page-1.jpg",
                "https://cdn.example/page-2.jpg",
            ),
            payload.urls,
        )
        assertTrue(
            context.logs.any { (_, message) ->
                message.contains("内容过滤 故障过滤 失败：模拟过滤失败")
            },
        )
    }

    private class FakeSource(
        private val pages: List<Page>,
    ) : Source {
        override val id: Long = 1L
        override val name: String = "测试源"
        override val lang: String = "zh"
        override val iconUrl: String = ""

        override suspend fun getLatestUpdates(page: Int): MangasPage =
            MangasPage(emptyList(), false)

        override suspend fun getSearchManga(
            page: Int,
            query: String,
            filters: FilterList,
        ): MangasPage = MangasPage(emptyList(), false)

        override suspend fun getPopularManga(page: Int): MangasPage =
            MangasPage(emptyList(), false)

        override suspend fun getMangaDetails(manga: SManga): SManga = manga

        override suspend fun getChapterList(manga: SManga): List<SChapter> =
            emptyList()

        override suspend fun getPageList(chapter: SChapter): List<Page> = pages
    }

    private class FakePluginContext(
        private val filters: List<StandardExtensions.ContentFilter>,
    ) : PluginContext {
        val logs = mutableListOf<Pair<String, String>>()

        override fun pluginDataDir(pluginId: String): String = "/tmp/plugins/$pluginId"

        override fun cacheDir(): String = "/tmp/cache"

        override fun log(pluginId: String, message: String) {
            logs += pluginId to message
        }

        override fun http(): PluginHttp = object : PluginHttp {
            override suspend fun get(url: String, headers: Map<String, String>): String? = null

            override suspend fun post(
                url: String,
                body: String,
                headers: Map<String, String>,
                contentType: String,
            ): String? = null

            override suspend fun getBytes(
                url: String,
                headers: Map<String, String>,
            ): ByteArray? = null
        }

        override fun config(key: String): String? = null

        override fun putConfig(key: String, value: String?) = Unit

        override fun registerSourceFactory(factory: SourceFactory) = Unit

        override fun <T : Any> extensionsOf(
            pluginId: String,
            pointId: String,
            cls: Class<T>,
        ): List<T> {
            if (pluginId == "host.comic" && pointId == StandardExtensions.CONTENT_FILTER.id) {
                return filters.mapNotNull { filter ->
                    if (cls.isInstance(filter)) cls.cast(filter) else null
                }
            }
            return emptyList()
        }

        override fun childrenOf(pluginId: String): List<String> = emptyList()

        override fun parentManifestOf(pluginId: String): PluginManifest? = null

        override fun manifestOf(pluginId: String): PluginManifest? = null
    }
}

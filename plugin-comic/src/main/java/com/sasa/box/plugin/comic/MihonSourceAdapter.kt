package com.sasa.box.plugin.comic

import android.annotation.SuppressLint
import androidx.preference.EditTextPreference
import androidx.preference.ListPreference
import androidx.preference.Preference
import androidx.preference.PreferenceDataStore
import androidx.preference.PreferenceGroup
import androidx.preference.PreferenceManager
import androidx.preference.PreferenceScreen
import androidx.preference.TwoStatePreference
import com.sasa.box.kernel.extension.StandardExtensions
import com.sasa.box.kernel.model.Capability
import com.sasa.box.kernel.model.Chapter
import com.sasa.box.kernel.model.ContentPayload
import com.sasa.box.kernel.model.ContentType
import com.sasa.box.kernel.model.ImagePage
import com.sasa.box.kernel.model.MediaDetail
import com.sasa.box.kernel.model.MediaItem
import com.sasa.box.kernel.model.PagedResult
import com.sasa.box.kernel.plugin.PluginContext
import com.sasa.box.kernel.source.ContentSource
import com.sasa.box.kernel.source.SourceAccountState
import com.sasa.box.kernel.source.SourceField
import com.sasa.box.kernel.source.SourceFieldOption
import com.sasa.box.kernel.source.SourceFieldType
import com.sasa.box.kernel.source.SourceLoginMethod
import com.sasa.box.kernel.source.SourceMeta
import com.sasa.box.plugin.comic.network.MihonCookieStore
import android.content.SharedPreferences
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.persistedSourcePreferences
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import java.util.Locale

/**
 * 把 Mihon 的 [Source] 适配成内核的 [ContentSource]。
 *
 * 这是「零格式转换」的核心实现：
 * Mihon 源 APK 原封不动被 DexClassLoader 加载，
 * 我们只是在外面包一层，把 SManga / SChapter / Page
 * 翻译成内核的 MediaItem / Chapter / ContentPayload。
 *
 * 注意两者语义差异：
 * - Mihon 的 SManga.url 是**相对路径**，需要拼 baseUrl
 * - Mihon 的章节 url 同理
 * - Mihon 的 Page 只给 url，请求头要从 getImageRequest 拿
 */
class MihonSourceAdapter(
    private val source: Source,
    /** 该源所属的漫画模块 id，用于扩展点查询 */
    private val hostId: String = "host.comic",
    /** 用于查询 host.comic/content.filter 上的子插件；为 null 时跳过过滤 */
    private val pluginContext: PluginContext? = null,
) : ContentSource {

    override val id: String = "mihon:${source.id}"
    override val name: String = source.name
    override val contentType: ContentType = ContentType.COMIC

    override val capabilities: Set<Capability> = buildSet {
        add(Capability.HOME)
        add(Capability.SEARCH)
        add(Capability.DETAIL)
        add(Capability.CHAPTERS)
        add(Capability.CONTENT)
        if (source.supportsLatest) add(Capability.CATEGORY)
    }

    override val meta: SourceMeta = SourceMeta(
        author = null,
        version = "1.0",
        iconUrl = source.iconUrl.takeIf { it.isNotBlank() },
        lang = source.lang,
        group = source.lang,
        engine = "mihon",
        extra = mapOf(
            "mihonId" to source.id.toString(),
            "supportsLatest" to source.supportsLatest.toString(),
        ),
    )

    // ────────────────────────────────────────────────
    // 内核接口
    // ────────────────────────────────────────────────

    override suspend fun home(): List<MediaItem> = sourceCall("发现") {
        val page = source.getPopularManga(1)
        page.mangas.map { it.toMediaItem() }
    }

    override suspend fun category(
        categoryId: String,
        page: Int,
        filter: Map<String, String>,
    ): PagedResult<MediaItem> = sourceCall("分类") {
        // categoryId 用 "popular" / "latest" 区分
        val result = when (categoryId) {
            "latest" -> source.getLatestUpdates(page)
            else -> source.getPopularManga(page)
        }
        PagedResult(
            items = result.mangas.map { it.toMediaItem() },
            page = page,
            hasMore = result.hasNextPage,
        )
    }

    override suspend fun search(query: String, page: Int): PagedResult<MediaItem> =
        sourceCall("搜索") {
            val filters = catchingNonCancellation(FilterList()) { source.getFilterList() }
            val result = source.getSearchManga(page, query, filters)
            PagedResult(
                items = result.mangas.map { it.toMediaItem() },
                page = page,
                hasMore = result.hasNextPage,
            )
        }

    override suspend fun detail(itemId: String): MediaDetail? = sourceCall("详情") {
        val stub = SManga.create().apply {
            url = itemId
            title = itemId
        }
        // 一次请求同时拿到详情与章节，避免详情页加载两次
        val update = source.getMangaUpdate(stub, emptyList(), true, true)
        val manga = update.manga()
        val chapters = update.chapters().mapIndexed { index, ch -> ch.toChapter(index) }

        MediaDetail(
            item = manga.toMediaItem(),
            chapters = chapters,
            chaptersReversed = false,
            metadata = buildMap {
                manga.author?.takeIf { it.isNotBlank() }?.let { put("作者", it) }
                manga.artist?.takeIf { it.isNotBlank() }?.let { put("画师", it) }
                val genreText = manga.genre ?: manga.genres.joinToString(", ")
                genreText.takeIf { it.isNotBlank() }?.let { put("类型", it) }
                manga.status.takeIf { it != SManga.UNKNOWN }?.let {
                    put("状态", statusText(it))
                }
            },
        )
    }

    override suspend fun chapters(itemId: String): List<Chapter> = sourceCall("章节") {
        val stub = SManga.create().apply {
            url = itemId
            title = itemId
        }
        source.getMangaUpdate(stub, emptyList(), false, true).chapters()
            .mapIndexed { index, ch -> ch.toChapter(index) }
    }

    private fun SChapter.toChapter(index: Int): Chapter = Chapter(
        // 章节 id 直接用 Mihon 的 url，content() 时还原
        id = url,
        title = name,
        order = index,
        group = scanlator,
        extra = buildMap {
            put("chapterNumber", chapter_number.toString())
            put("dateUpload", date_upload.toString())
            scanlator?.let { put("scanlator", it) }
        },
    )

    override suspend fun content(itemId: String, chapterId: String): ContentPayload =
        sourceCall("章节图片") {
            val stub = SChapter.create().apply {
                url = chapterId
                name = chapterId
            }
            val pages = source.getPageList(stub)
            if (pages.isEmpty()) return@sourceCall ContentPayload.Images(emptyList<String>())

            val imageUrls = pages.map { page ->
                val raw = page.imageUrl?.takeIf { it.isNotBlank() }
                    ?: catchingNonCancellationOrNull { (source as? HttpSource)?.getImageUrl(page) }
                        ?.takeIf { it.isNotBlank() }
                    ?: page.url
                if (raw.startsWith("//")) "https:$raw" else raw
            }

            // 请求头：旧接口 getImageRequest(chapter) 优先（老扩展常在这里放防盗链头），
            // 新扩展走 HttpSource.imageRequest(page)（按页提供防盗链 / 登录 Cookie）
            val chapterRequest = catchingNonCancellationOrNull { source.getImageRequest(stub) }
            val pageHeaders = pages.mapIndexed { index, page ->
                val base = catchingNonCancellation(emptyMap<String, String>()) {
                    // 旧扩展用 getImageRequest(chapter)，新扩展按页覆写 imageRequest(page)
                    val request = chapterRequest ?: resolveImageRequest(page)
                    request?.headers?.names()?.associateWith { request.header(it) ?: "" }.orEmpty()
                }
                val headers = LinkedHashMap(base)
                if (headers.keys.none { it.equals("Cookie", ignoreCase = true) }) {
                    cookieHeaderFor(imageUrls.getOrNull(index))?.let { headers["Cookie"] = it }
                }
                headers
            }
            val headers = pageHeaders.firstOrNull { it.isNotEmpty() } ?: emptyMap()

            // 内容过滤可能剔除图片，保留 url 与原始页面的一一对应
            val filteredUrls = filterImages(imageUrls)
            val queues = HashMap<String, java.util.ArrayDeque<Int>>()
            imageUrls.forEachIndexed { index, url ->
                queues.getOrPut(url) { java.util.ArrayDeque() }.addLast(index)
            }
            val filteredPageIndices = filteredUrls.map { url ->
                val queue = queues[url]
                if (queue != null && queue.isNotEmpty()) queue.removeFirst() else -1
            }
            val filteredHeaders = filteredPageIndices.map { pageIndex ->
                if (pageIndex >= 0) pageHeaders.getOrElse(pageIndex) { headers } else headers
            }

            val httpSource = source as? HttpSource
            if (httpSource == null) {
                return@sourceCall ContentPayload.Images(
                    urls = filteredUrls,
                    headers = headers,
                    needProxy = headers.isNotEmpty(),
                    imageHeaders = filteredHeaders,
                )
            }

            // 走扩展自己的 HttpSource.getImage(page)：扩展的 OkHttpClient 里通常挂了
            // 图片拦截器（如禁漫的图片切片还原、防盗链、登录态），
            // 绕开它直接用阅读器的 client 下载 url 只能拿到未处理的原始图片。
            val resolve: suspend (Int) -> ImagePage? = { index ->
                val url = filteredUrls.getOrNull(index).orEmpty()
                val pageIndex = filteredPageIndices.getOrNull(index) ?: -1
                val page = pages.getOrNull(pageIndex)
                val loader: (suspend () -> ByteArray?)? = page?.let { target ->
                    {
                        if (target.imageUrl.isNullOrBlank()) target.imageUrl = url
                        httpSource.getImage(target).use { response -> response.body.bytes() }
                    }
                }
                ImagePage(
                    url = url,
                    headers = filteredHeaders.getOrNull(index) ?: headers,
                    loader = loader,
                )
            }
            ContentPayload.Images(
                urls = filteredUrls,
                headers = headers,
                needProxy = headers.isNotEmpty(),
                imageHeaders = filteredHeaders,
                resolveImage = resolve,
            )
        }

    private fun cookieHeaderFor(url: String?): String? {
        val trimmed = url?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val httpUrl = trimmed.toHttpUrlOrNull() ?: return null
        val jar = (source as? HttpSource)?.client?.cookieJar ?: MihonCookieStore.jar
        val cookies = catchingNonCancellationOrNull { jar.loadForRequest(httpUrl) }.orEmpty()
        if (cookies.isEmpty()) return null
        return cookies.joinToString("; ") { "${it.name}=${it.value}" }
    }

    // ────────────────────────────────────────────────
    // 源设置与网页登录（Mihon ConfigurableSource + Cookie 同步）
    // ────────────────────────────────────────────────

    private val preferenceLock = Any()
    private var preferenceScreen: PreferenceScreen? = null

    @SuppressLint("RestrictedApi")
    private fun ensurePreferenceScreen(): PreferenceScreen? {
        synchronized(preferenceLock) {
            preferenceScreen?.let { return it }
            val configurable = source as? ConfigurableSource ?: return null
            val context = pluginContext?.androidContext() ?: return null
            return runCatching {
                val manager = PreferenceManager(context)
                val sharedPrefs = runCatching { configurable.getSourcePreferences() }.getOrNull()
                if (sharedPrefs != null) {
                    manager.preferenceDataStore = SharedPreferencesDataStore(sharedPrefs)
                }
                val screen = manager.createPreferenceScreen(context)
                configurable.setupPreferenceScreen(screen)
                manager.setPreferences(screen)
                screen.onAttached()
                preferenceScreen = screen
                screen
            }.onFailure {
                pluginContext?.log(hostId, "读取 Mihon 源设置失败：${it.message}")
            }.getOrNull()
        }
    }

    @SuppressLint("RestrictedApi")
    private fun flattenPreferences(
        group: PreferenceGroup,
        groupTitle: String?,
        out: MutableList<Pair<Preference, String?>>,
    ) {
        for (index in 0 until group.preferenceCount) {
            val preference = group.getPreference(index) ?: continue
            if (!preference.isVisible) continue
            if (preference is PreferenceGroup) {
                val title = preference.title?.toString()?.takeIf { it.isNotBlank() } ?: groupTitle
                flattenPreferences(preference, title, out)
            } else {
                out.add(preference to groupTitle)
            }
        }
    }

    private fun findPreference(group: PreferenceGroup, key: String): Preference? {
        for (index in 0 until group.preferenceCount) {
            val preference = group.getPreference(index) ?: continue
            if (preference is PreferenceGroup) {
                findPreference(preference, key)?.let { return it }
            } else if (preference.key == key) {
                return preference
            }
        }
        return null
    }

    override suspend fun configFields(): List<SourceField> = withContext(Dispatchers.IO) {
        val screen = ensurePreferenceScreen() ?: return@withContext emptyList()
        synchronized(preferenceLock) {
            val preferences = ArrayList<Pair<Preference, String?>>()
            flattenPreferences(screen, null, preferences)
            preferences.mapNotNull { (preference, group) ->
                val key = preference.key?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val title = preference.title?.toString()?.takeIf { it.isNotBlank() } ?: key
                val summary = when (preference) {
                    is TwoStatePreference -> {
                        val on = preference.isChecked
                        val specific = if (on) preference.summaryOn else preference.summaryOff
                        specific?.toString()?.takeIf { it.isNotBlank() }
                            ?: preference.summary?.toString()?.takeIf { it.isNotBlank() }
                    }
                    else -> preference.summary?.toString()?.takeIf { it.isNotBlank() }
                }
                when (preference) {
                    is EditTextPreference -> {
                        val lowerKey = key.lowercase(Locale.ROOT)
                        val lowerTitle = title.lowercase(Locale.ROOT)
                        val secret = lowerKey.contains("pass") || lowerKey.contains("pwd") ||
                            lowerKey.contains("secret") || lowerKey.contains("token") ||
                            lowerTitle.contains("密码") || lowerTitle.contains("密碼") ||
                            lowerTitle.contains("password")
                        SourceField(
                            key = key,
                            title = title,
                            value = preference.text ?: "",
                            summary = summary,
                            type = if (secret) SourceFieldType.PASSWORD else SourceFieldType.TEXT,
                            group = group,
                            enabled = preference.isEnabled,
                        )
                    }
                    is TwoStatePreference -> SourceField(
                        key = key,
                        title = title,
                        value = preference.isChecked.toString(),
                        summary = summary,
                        type = SourceFieldType.SWITCH,
                        group = group,
                        enabled = preference.isEnabled,
                    )
                    is ListPreference -> {
                        val entries = preference.entries
                        val values = preference.entryValues
                        val options = if (entries != null && values != null) {
                            values.indices.mapNotNull { index ->
                                val value = values.getOrNull(index)?.toString() ?: return@mapNotNull null
                                SourceFieldOption(
                                    value = value,
                                    label = entries.getOrNull(index)?.toString() ?: value,
                                )
                            }
                        } else {
                            emptyList()
                        }
                        SourceField(
                            key = key,
                            title = title,
                            value = preference.value ?: "",
                            summary = summary,
                            type = SourceFieldType.SELECT,
                            options = options,
                            group = group,
                            enabled = preference.isEnabled,
                        )
                    }
                    else -> null
                }
            }
        }
    }

    override suspend fun saveConfigField(key: String, value: String): Boolean =
        withContext(Dispatchers.IO) {
            val screen = ensurePreferenceScreen() ?: return@withContext false
            synchronized(preferenceLock) {
                val preference = findPreference(screen, key) ?: return@withContext false
                runCatching {
                    when (preference) {
                        is EditTextPreference -> {
                            if (preference.callChangeListener(value)) {
                                preference.text = value
                                true
                            } else {
                                false
                            }
                        }
                        is TwoStatePreference -> {
                            val target = value == "true" || value == "1"
                            if (target == preference.isChecked) {
                                true
                            } else if (preference.callChangeListener(target)) {
                                preference.isChecked = target
                                true
                            } else {
                                false
                            }
                        }
                        is ListPreference -> {
                            if (preference.callChangeListener(value)) {
                                preference.value = value
                                true
                            } else {
                                false
                            }
                        }
                        else -> false
                    }
                }.getOrDefault(false)
            }
        }

    override suspend fun accountState(): SourceAccountState? = withContext(Dispatchers.IO) {
        val baseUrl = (source as? HttpSource)?.baseUrl
            ?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
            ?: return@withContext null
        val loggedIn = runCatching {
            persistedSourcePreferences(source.id).getBoolean(LOGIN_FLAG, false)
        }.getOrDefault(false)
        SourceAccountState(
            // Mihon 扩展的登录态由扩展自己管理，这里只反映网页登录是否同步过 Cookie
            loggedIn = if (loggedIn) true else null,
            methods = listOf(SourceLoginMethod.WEBVIEW),
            webLoginUrl = baseUrl,
        )
    }

    override suspend fun logout(): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val baseUrl = (source as? HttpSource)?.baseUrl
            if (!baseUrl.isNullOrBlank()) {
                MihonCookieStore.jar.deleteForUrl(baseUrl)
            }
            persistedSourcePreferences(source.id).edit().remove(LOGIN_FLAG).apply()
        }.fold({ Result.success(Unit) }, { Result.failure(it) })
    }

    override suspend fun completeWebLogin(
        url: String,
        cookies: List<Pair<String, String>>,
        localStorage: Map<String, String>,
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            MihonCookieStore.jar.addPairs(url, cookies)
            persistedSourcePreferences(source.id).edit()
                .putBoolean(LOGIN_FLAG, true)
                .apply()
            "已同步登录 Cookie"
        }.fold({ Result.success(it) }, { Result.failure(it) })
    }

    private fun resolveImageRequest(page: Page): Request? = runCatching {
        val method = HttpSource::class.java.getDeclaredMethod("imageRequest", Page::class.java)
        method.isAccessible = true
        method.invoke(source, page) as? Request
    }.getOrNull()

    /**
     * 依次执行 host.comic/content.filter 上已绑定的子插件。
     * 单个插件失败只记录日志并保留当前结果，不影响取图主链路。
     */
    private suspend fun filterImages(urls: List<String>): List<String> {
        val context = pluginContext ?: return urls
        val filters = context.extensionsOf(
            hostId,
            StandardExtensions.CONTENT_FILTER.id,
            StandardExtensions.ContentFilter::class.java,
        )
        if (filters.isEmpty()) return urls

        var result = urls
        filters.forEach { filter ->
            result = try {
                filter.filterImages(result)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                context.log(hostId, "内容过滤 ${filter.displayName} 失败：${t.message}")
                result
            }
        }
        context.log(hostId, "内容过滤完成：${urls.size} -> ${result.size} 张图片")
        return result
    }

    /** 执行源调用：失败时记录日志并把真实错误抛给 UI；取消异常原样向上传播。 */
    private inline fun <T> sourceCall(what: String, block: () -> T): T =
        try {
            block()
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            runCatching { pluginContext?.log(hostId, "Mihon ${source.name} $what 失败：${t.message}") }
            throw t
        }

    private inline fun <T> catchingNonCancellation(default: T, block: () -> T): T =
        try {
            block()
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            default
        }

    private inline fun <T> catchingNonCancellationOrNull(block: () -> T): T? =
        try {
            block()
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            null
        }

    override fun close() {
        // Mihon Source 没有 close 方法，网络资源由共享 client 管理
    }

    // ────────────────────────────────────────────────
    // 模型转换
    // ────────────────────────────────────────────────

    private fun SManga.toMediaItem(): MediaItem = MediaItem(
        id = url,
        title = title,
        cover = thumbnail_url?.takeIf { it.isNotBlank() },
        subtitle = author?.takeIf { it.isNotBlank() },
        description = description?.takeIf { it.isNotBlank() },
        tags = genres.ifEmpty {
            genre?.split(',', '，', '/')
                ?.map { it.trim() }
                ?.filter { it.isNotBlank() }
                ?: emptyList()
        },
        extra = mapOf("status" to status.toString()),
        sourceId = id,
    )

    private fun statusText(status: Int): String = when (status) {
        SManga.ONGOING -> "连载中"
        SManga.COMPLETED -> "已完结"
        SManga.LICENSED -> "已授权"
        SManga.PUBLISHING_FINISHED -> "出版完结"
        SManga.CANCELLED -> "已取消"
        SManga.ON_HIATUS -> "休刊中"
        SManga.DROPPED -> "已弃坑"
        SManga.UPCOMING -> "即将连载"
        else -> "未知"
    }

    companion object {
        private const val LOGIN_FLAG = "_dockbox_logged_in"
    }
}

/**
 * 把 androidx.preference 的读写转发到扩展自己使用的 SharedPreferences。
 * 与 Mihon 的 SharedPreferencesDataStore 行为一致。
 */
private class SharedPreferencesDataStore(
    private val preferences: SharedPreferences,
) : PreferenceDataStore() {

    override fun putString(key: String, value: String?) {
        preferences.edit().putString(key, value).apply()
    }

    override fun putStringSet(key: String, values: MutableSet<String>?) {
        preferences.edit().putStringSet(key, values).apply()
    }

    override fun putInt(key: String, value: Int) {
        preferences.edit().putInt(key, value).apply()
    }

    override fun putLong(key: String, value: Long) {
        preferences.edit().putLong(key, value).apply()
    }

    override fun putFloat(key: String, value: Float) {
        preferences.edit().putFloat(key, value).apply()
    }

    override fun putBoolean(key: String, value: Boolean) {
        preferences.edit().putBoolean(key, value).apply()
    }

    override fun getString(key: String, defValue: String?): String? =
        preferences.getString(key, defValue)

    override fun getStringSet(key: String, defValues: MutableSet<String>?): MutableSet<String>? =
        preferences.getStringSet(key, defValues)

    override fun getInt(key: String, defValue: Int): Int = preferences.getInt(key, defValue)

    override fun getLong(key: String, defValue: Long): Long = preferences.getLong(key, defValue)

    override fun getFloat(key: String, defValue: Float): Float = preferences.getFloat(key, defValue)

    override fun getBoolean(key: String, defValue: Boolean): Boolean =
        preferences.getBoolean(key, defValue)
}
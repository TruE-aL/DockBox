package com.sasa.box.plugin.comic.venera

import com.sasa.box.kernel.plugin.PluginContext
import com.sasa.box.kernel.source.ContentSource
import com.sasa.box.kernel.source.SourceConfig
import com.sasa.box.kernel.source.SourceFactory
import com.sasa.box.kernel.source.SourceRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Venera 源工厂（engine = "venera"）。
 *
 * 接受 Venera ComicSource 的 `.js` 脚本（或脚本下载地址），在 QuickJS 中解析并实例化。
 * 同时内置 Venera 官方源仓库入口。
 */
class VeneraSourceFactory(
    private val context: PluginContext,
) : SourceFactory {

    override val engine: String = "venera"

    override val defaultRepository: SourceRepository = SourceRepository(
        id = "venera-official",
        name = "Venera 官方源仓库",
        indexUrl = "https://raw.githubusercontent.com/venera-app/venera-configs/main/index.json",
        mirrorUrl = "https://cdn.jsdelivr.net/gh/venera-app/venera-configs@main/index.json",
        description = "Venera 官方 ComicSource 仓库（内置），包含拷贝漫画、禁漫、ehentai 等 JS 源",
    )

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    private val adapters = LinkedHashMap<String, VeneraSourceAdapter>()

    private fun baseDir(): File? {
        val androidContext = context.androidContext()
        val root = androidContext?.filesDir ?: context.cacheDir().let { File(it) }
        return File(root, "venera").apply { mkdirs() }
    }

    override suspend fun create(config: SourceConfig): ContentSource? =
        withContext(Dispatchers.IO) {
            createAll(config.raw).firstOrNull()
        }

    override suspend fun createAll(raw: String): List<ContentSource> = withContext(Dispatchers.IO) {
        val script = loadScript(raw)
        if (script.isBlank()) return@withContext emptyList()
        val className = findClassName(script)
            ?: return@withContext emptyList<ContentSource>().also {
                context.log("host.comic", "Venera 源格式无效：找不到 extends ComicSource 的类")
            }

        val extractedKey = findKey(script)
        val key: String = if (extractedKey != null) {
            extractedKey
        } else {
            // 极端情况下 key 由计算得出：先用临时引擎实例化读取 key，再重建
            val tempDir = File(context.cacheDir(), "venera-probe").apply { mkdirs() }
            val tempEngine = VeneraJsEngine("probe_${System.currentTimeMillis()}", tempDir, context)
            val probed = runCatching { tempEngine.loadSource(script, className).key }
                .onFailure { context.log("host.comic", "Venera 源解析失败：${it.message}") }
                .getOrNull()
            tempEngine.close()
            if (probed.isNullOrBlank()) return@withContext emptyList()
            probed
        }
        if (!KEY_VALUE_PATTERN.matches(key)) {
            context.log("host.comic", "Venera 源 key 非法：$key")
            return@withContext emptyList()
        }

        var sourceKey = key
        var engine = VeneraJsEngine(sourceKey, baseDir(), context)
        var meta = try {
            engine.loadSource(script, className)
        } catch (e: Throwable) {
            engine.close()
            context.log("host.comic", "Venera 源加载失败（$sourceKey）：${e.message}")
            return@withContext emptyList()
        }
        // 以引擎实际读取到的 key 为准（正则可能误命中脚本里的同名局部变量）
        if (meta.key.isNotBlank() && meta.key != sourceKey && KEY_VALUE_PATTERN.matches(meta.key)) {
            engine.close()
            sourceKey = meta.key
            engine = VeneraJsEngine(sourceKey, baseDir(), context)
            meta = try {
                engine.loadSource(script, className)
            } catch (e: Throwable) {
                engine.close()
                context.log("host.comic", "Venera 源加载失败（$sourceKey）：${e.message}")
                return@withContext emptyList()
            }
        }
        val adapter = VeneraSourceAdapter(
            engine = engine,
            sourceMeta = meta,
            hostId = "host.comic",
            pluginContext = context,
        )
        synchronized(adapters) {
            adapters.remove(meta.key)?.let { old -> runCatching { old.close() } }
            adapters[meta.key] = adapter
        }
        context.log("host.comic", "已加载 Venera 源：${meta.name} v${meta.version}（${meta.key}）")
        listOf<ContentSource>(adapter)
    }

    fun closeAll() {
        val snapshot = synchronized(adapters) {
            val list = adapters.values.toList()
            adapters.clear()
            list
        }
        snapshot.forEach { runCatching { it.close() } }
    }

    private fun loadScript(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            val request = Request.Builder()
                .url(trimmed)
                .header("User-Agent", UA)
                .build()
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) error("HTTP ${response.code}")
                return response.body.string()
            }
        }
        if (!trimmed.contains("extends ComicSource")) {
            val file = File(trimmed)
            if (file.isFile) {
                return file.readText()
            }
        }
        return raw
    }

    private fun findClassName(script: String): String? =
        CLASS_PATTERN.find(script.replace("\r\n", "\n"))?.groupValues?.getOrNull(1)

    private fun findKey(script: String): String? =
        KEY_PATTERN.find(script.replace("\r\n", "\n"))?.groupValues?.getOrNull(1)

    companion object {
        private const val UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/119.0.0.0 Safari/537.36"

        private val CLASS_PATTERN =
            Regex("""class\s+([A-Za-z_$][A-Za-z0-9_$]*)\s+extends\s+ComicSource""")

        /** 从源脚本里提取 `key = "xxx"` 这一行 */
        private val KEY_PATTERN =
            Regex("""^\s*key\s*=\s*["'`]([A-Za-z0-9_]+)["'`]""", RegexOption.MULTILINE)

        /** 校验提取出来的 key 值（与 Venera 的 `^[a-zA-Z0-9_]+$` 规则一致） */
        private val KEY_VALUE_PATTERN = Regex("""^[A-Za-z0-9_]+$""")
    }
}

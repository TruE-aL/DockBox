package com.sasa.box.plugin.comic

import com.sasa.box.kernel.extension.StandardExtensions
import com.sasa.box.kernel.model.ContentType
import com.sasa.box.kernel.plugin.HostContentViewCallbacks
import com.sasa.box.kernel.plugin.HostContentViewProvider
import com.sasa.box.kernel.plugin.HostContentViewRequest
import com.sasa.box.kernel.plugin.HostPlugin
import com.sasa.box.kernel.plugin.PluginContext
import com.sasa.box.kernel.plugin.PluginKind
import com.sasa.box.kernel.plugin.PluginManifest
import com.sasa.box.kernel.source.ContentSource
import com.sasa.box.kernel.source.SourceConfig
import com.sasa.box.kernel.source.SourceFactory
import com.sasa.box.kernel.source.SourceRepository
import com.sasa.box.plugin.comic.ui.ComicReaderSettings
import com.sasa.box.plugin.comic.ui.createComicReaderView
import com.sasa.box.plugin.comic.venera.VeneraSourceFactory
import dalvik.system.DexClassLoader
import eu.kanade.tachiyomi.source.Source
import eu.kanade.tachiyomi.source.SourceFactory as MihonSourceFactoryApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import uy.kohesive.injekt.MihonInjektHolder
import android.content.Context
import android.view.View
import java.io.File
import java.lang.reflect.Modifier

/**
 * 漫画主插件。
 *
 * 提供源接入通道：
 * 1. **Mihon 源 APK**（engine = "mihon"）：零转换，直接 DexClassLoader 加载
 * 2. **Venera JS 源**（engine = "venera"）：QuickJS 运行 Venera ComicSource
 * 3. **Legado 漫画源 JSON**（engine = "legado"）：规则引擎解析
 *
 * 它声明了全部标准扩展点，所以翻译、图片增强、去广告等子插件都能挂上来。
 */
class ComicHostPlugin : HostPlugin, HostContentViewProvider {

    override val manifest = PluginManifest(
        id = "host.comic",
        name = "漫画",
        version = "1.6.0",
        kind = PluginKind.HOST,
        contentType = ContentType.COMIC,
        description = "漫画阅读。支持 Mihon 源 APK、Venera JS 源与 Legado 源，内置 Mihon / Venera 官方源仓库、源登录与漫画阅读器。",
        author = "DockBox",
        engine = "dex",
        entryClass = "com.sasa.box.plugin.comic.ComicHostPlugin",
        minKernel = "1.0.0",
        permissions = listOf("network", "webview"),
        extensionPoints = StandardExtensions.ALL,
    )

    private var kernelContext: PluginContext? = null
    private var mihonLoader: MihonSourceLoader? = null
    private var veneraFactory: VeneraSourceFactory? = null
    private var factories: List<SourceFactory> = emptyList()

    override val sourceFactories: List<SourceFactory> get() = factories

    override fun onInstall(context: PluginContext) {
        kernelContext = context
        // Mihon 扩展可能通过 Injekt.get<Application>() / get<Json>() 取宿主对象
        MihonInjektHolder.install(context.androidContext())
        // 仅作为源 APK 的 dexopt 缓存目录，放在 cacheDir，不混入插件安装目录
        val sourceRoot = File(context.cacheDir(), "mihon-sources")
            .apply { mkdirs() }
            .absolutePath
        val loader = MihonSourceLoader(sourceRoot, context)
        mihonLoader = loader
        val venera = VeneraSourceFactory(context)
        veneraFactory = venera
        factories = listOf(MihonSourceFactory(loader), venera)
        factories.forEach { context.registerSourceFactory(it) }
        ComicReaderSettings.attach(context)
        context.log(manifest.id, "漫画主插件已安装")
    }

    override fun onUninstall() {
        mihonLoader?.closeAll()
        mihonLoader = null
        veneraFactory?.closeAll()
        veneraFactory = null
        factories = emptyList()
        kernelContext?.log(manifest.id, "漫画插件卸载")
    }

    /** 暴露给 UI：列出已加载的 Mihon 源 */
    fun loadedMihonSources(): List<ContentSource> =
        mihonLoader?.loadedSources().orEmpty()

    /** 宿主打开漫画章节时，使用插件内置阅读器而不是宿主通用图片列表 */
    override fun createContentView(
        context: Context,
        request: HostContentViewRequest,
        callbacks: HostContentViewCallbacks,
    ): View? {
        if (request.source.contentType != ContentType.COMIC) return null
        return createComicReaderView(context, request, callbacks)
    }
}

/**
 * Mihon 源 APK 加载器。
 *
 * 工作方式：
 * ```
 * 源 APK 里的类 → DexClassLoader(父加载器 = 宿主)
 *   → 找 com.github.xxx.SourceFactory / 或直接找 Source 实现类
 *   → 实例化 → 转成内核 ContentSource
 * ```
 *
 * 关键：父加载器必须是宿主，这样源 APK 里 `: HttpSource()` 时
 * 才能通过父加载器找到我们提供的 `eu.kanade.tachiyomi.source.HttpSource`。
 * 这也是整个「零格式转换」成立的物理基础。
 */
class MihonSourceLoader(
    private val sourceRoot: String,
    private val context: PluginContext,
) {

    private val loaded = LinkedHashMap<String, Pair<DexClassLoader, Source>>()

    /**
     * 从一个 Mihon 源 APK 里加载全部源。
     *
     * Mihon 源 APK 的约定（v1.4+ 的 SourceFactory 机制）：
     * - 有一个 `META-INF/...` 里的 factories 列表
     * - 或者直接扫 dex 里所有 `Source` 的实现类
     *
     * 这里用后者：扫所有类，找到 Source 子类就尝试实例化。
     * 简单粗暴但兼容性最好，不依赖特定 factory 元数据格式。
     */
    fun loadFromApk(apkFile: File, hostClassLoader: ClassLoader): List<ContentSource> {
        if (!apkFile.isFile) {
            context.log("mihon", "APK 不存在：${apkFile.absolutePath}")
            return emptyList()
        }
        runCatching { apkFile.setReadOnly() }

        val optDir = File(sourceRoot, "dexopt/${apkFile.nameWithoutExtension}").apply { mkdirs() }

        val cl = runCatching {
            DexClassLoader(
                apkFile.absolutePath,
                optDir.absolutePath,
                null,
                // ★ 父加载器必须是宿主，否则找不到兼容层的父类
                hostClassLoader,
            )
        }.getOrElse {
            context.log("mihon", "创建 classloader 失败：${it.message}")
            return emptyList()
        }

        // 从 APK 的 dex 里枚举类名
        val classNames = runCatching { dexClassNames(apkFile) }.getOrDefault(emptyList())
        if (classNames.isEmpty()) {
            context.log("mihon", "APK 里没有找到类：${apkFile.name}")
            return emptyList()
        }

        val classes = classNames.mapNotNull { name -> runCatching { cl.loadClass(name) }.getOrNull() }
        val out = mutableListOf<ContentSource>()
        val seenIds = mutableSetOf<Long>()

        fun addSource(instance: Source) {
            if (!seenIds.add(instance.id)) return
            val key = "${apkFile.name}:${instance.id}"
            loaded[key] = cl to instance
            out += MihonSourceAdapter(instance, pluginContext = context)
            context.log("mihon", "已加载源：${instance.name}（${instance.lang}）")
        }

        // 新式扩展（Keiyoushi extensionLib 1.6+）：通过 SourceFactory.createSources() 暴露源
        classes.filter { cls ->
            !cls.isInterface &&
                !Modifier.isAbstract(cls.modifiers) &&
                MihonSourceFactoryApi::class.java.isAssignableFrom(cls)
        }.forEach { cls ->
            val sources = runCatching {
                val factory = cls.getDeclaredConstructor().newInstance() as MihonSourceFactoryApi
                factory.createSources()
            }.onFailure {
                context.log("mihon", "SourceFactory 创建失败：${cls.name}（${it.message}）")
            }.getOrDefault(emptyList())
            sources.forEach { source -> runCatching { addSource(source) } }
        }

        // 旧式扩展：直接枚举具体 Source 实现类
        if (out.isEmpty()) {
            classes.forEach { cls ->
                if (cls.isInterface || Modifier.isAbstract(cls.modifiers)) return@forEach
                if (!Source::class.java.isAssignableFrom(cls)) return@forEach
                val instance = runCatching {
                    cls.getDeclaredConstructor().newInstance() as Source
                }.getOrNull() ?: return@forEach
                runCatching { addSource(instance) }
            }
        }

        return out
    }

    fun loadedSources(): List<ContentSource> =
        loaded.values.map { MihonSourceAdapter(it.second, pluginContext = context) }

    fun closeAll() {
        loaded.clear()
    }

    /**
     * 从 APK 里枚举所有类名。
     *
     * 直接解析 dex 的 string table 太重，这里用 zip 条目 + 简单扫描：
     * APK 里 classes*.dex 是 zip 条目，逐个读进来找类型描述符。
     *
     * 更稳的做法是引入 dexlib2，但为了不增加 3MB 依赖，
     * 这里用「读 dex 文件头的 string_ids」的轻量实现。
     */
    private fun dexClassNames(apk: File): List<String> {
        val names = mutableListOf<String>()
        java.util.zip.ZipFile(apk).use { zf ->
            zf.entries().asSequence()
                .filter { it.name.matches(Regex("classes\\d*\\.dex")) }
                .forEach { entry ->
                    zf.getInputStream(entry).use { input ->
                        names += DexStrings.classDescriptors(input.readBytes())
                    }
                }
        }
        return names.distinct()
    }
}

/**
 * 极简 dex 解析：只取 string_ids 里的类型描述符，转成类名。
 *
 * dex 格式：
 * ```
 * header:  magic(8) checksum(4) signature(20) file_size(4) header_size(4)
 *          endian_tag(4) link_size(4) link_off(4) map_off(4)
 *          string_ids_size(4) string_ids_off(4) ...
 * ```
 * string_ids_off 处是 uint32 数组，每个指向一个 string_data_item。
 */
internal object DexStrings {

    fun classDescriptors(dex: ByteArray): List<String> {
        if (dex.size < 0x70) return emptyList()
        // 校验 magic
        if (dex[0] != 'd'.code.toByte() || dex[1] != 'e'.code.toByte() ||
            dex[2] != 'x'.code.toByte() || dex[3] != '\n'.code.toByte()
        ) {
            return emptyList()
        }

        val stringIdsSize = readU32(dex, 0x38)
        val stringIdsOff = readU32(dex, 0x3C)
        if (stringIdsSize <= 0 || stringIdsOff <= 0) return emptyList()
        if (stringIdsOff + stringIdsSize * 4 > dex.size) return emptyList()

        val out = ArrayList<String>(minOf(stringIdsSize, 4096))
        for (i in 0 until stringIdsSize) {
            val dataOff = readU32(dex, stringIdsOff + i * 4)
            if (dataOff <= 0 || dataOff >= dex.size) continue
            val s = readString(dex, dataOff) ?: continue
            // 类型描述符形如 Lcom/foo/Bar;
            if (s.length > 2 && s[0] == 'L' && s.endsWith(';')) {
                out += s.substring(1, s.length - 1).replace('/', '.')
            }
        }
        return out
    }

    /** uleb128 长度 + MUTF-8 字符串 + \0 */
    private fun readString(dex: ByteArray, offset: Int): String? {
        var pos = offset
        // 跳过 uleb128
        var shift = 0
        while (pos < dex.size) {
            val b = dex[pos].toInt() and 0xFF
            pos++
            if (b and 0x80 == 0) break
            shift += 7
            if (shift > 28) return null
        }
        val start = pos
        while (pos < dex.size && dex[pos] != 0.toByte()) pos++
        if (pos >= dex.size) return null
        return runCatching { String(dex, start, pos - start, Charsets.UTF_8) }.getOrNull()
    }

    private fun readU32(b: ByteArray, off: Int): Int {
        if (off + 4 > b.size) return -1
        return (b[off].toInt() and 0xFF) or
            ((b[off + 1].toInt() and 0xFF) shl 8) or
            ((b[off + 2].toInt() and 0xFF) shl 16) or
            ((b[off + 3].toInt() and 0xFF) shl 24)
    }
}

/**
 * Mihon 源的工厂。
 *
 * 配置方式：
 * - `raw` = APK 的本地路径，或已下载的 APK 的 URL
 * - `extra["apkPath"]` = 明确指定 APK 路径
 */
class MihonSourceFactory(
    private val loader: MihonSourceLoader,
) : SourceFactory {

    override val engine: String = "mihon"

    /** 内置 Mihon 扩展仓库（Keiyoushi），面板里无需手动填地址即可浏览安装 */
    override val defaultRepository: SourceRepository = SourceRepository(
        id = "keiyoushi",
        name = "Mihon 扩展仓库（Keiyoushi）",
        indexUrl = "https://raw.githubusercontent.com/keiyoushi/extensions/repo/index.json",
        mirrorUrl = "https://cdn.jsdelivr.net/gh/keiyoushi/extensions@repo/index.json",
        description = "Mihon / Tachiyomi 扩展仓库，内置中文与多语言漫画源",
    )

    override suspend fun create(config: SourceConfig): ContentSource? = withContext(Dispatchers.IO) {
        val apkPath = config.extra["apkPath"] ?: config.raw
        val apk = File(apkPath)
        if (!apk.isFile) return@withContext null
        loader.loadFromApk(apk, MihonSourceFactory::class.java.classLoader).firstOrNull()
    }

    override suspend fun createAll(raw: String): List<ContentSource> = withContext(Dispatchers.IO) {
        val apk = File(raw)
        if (!apk.isFile) return@withContext emptyList()
        loader.loadFromApk(apk, MihonSourceFactory::class.java.classLoader)
    }
}
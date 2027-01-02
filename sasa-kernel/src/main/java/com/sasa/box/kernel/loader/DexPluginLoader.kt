package com.sasa.box.kernel.loader

import com.google.gson.Gson
import com.sasa.box.kernel.SasaKernel
import com.sasa.box.kernel.plugin.PluginManifest
import com.sasa.box.kernel.plugin.SasaPlugin
import dalvik.system.DexClassLoader
import java.io.File
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.UndeclaredThrowableException
import java.security.MessageDigest

/**
 * DEX 插件加载器。
 *
 * 关键设计：
 *
 * 1. **父 classloader 必须是宿主的 classloader**
 *    `DexClassLoader(dexPath, optDir, libDir, hostClassLoader)`
 *    这样插件才能 `import com.sasa.box.kernel.*` 并让宿主看懂它。
 *    若父加载器传 null 或新建一个，插件里的 `SasaPlugin` 会是
 *    「另一个类」，`is SasaPlugin` 判断直接失败。
 *
 * 2. **每个插件独立 classloader**
 *    插件之间不能互相引用。硬要共享会踩到「同包名不同加载器」的
 *    `ClassCastException`。需要协作就走内核的扩展点。
 *
 * 3. **dex 必须可读且不可写**
 *    Android 的安全策略要求 dex 文件不属于「可写且可执行」位置。
 *    加载前统一 setReadOnly()。
 *
 * 4. **优化目录按插件隔离**
 *    否则两个插件里同名类会争抢 oat 缓存。
 *
 * 5. **清单先校验再装载**
 *    `PluginManifest.validate()` + `minKernel` 双重拦截，
 *    避免不兼容插件把内核搞崩。
 */
class DexPluginLoader(
    /** 插件根目录，如 filesDir/plugins */
    private val pluginRoot: File,
    /** dex 优化缓存目录，如 codeCacheDir/dexopt */
    private val optRoot: File,
    /** 宿主的 classloader，必须传，用于插件访问内核接口 */
    private val hostClassLoader: ClassLoader,
    /** 内核版本，用于 minKernel 校验 */
    private val kernelVersion: String,
    /** 日志回调 */
    private val logger: (String) -> Unit = {},
) : PluginLoader {

    private val gson: Gson = PluginManifest.gson()

    /** pluginId -> 已装载结果 */
    private val loaded = LinkedHashMap<String, LoadedPlugin>()

    /** pluginId -> classloader，卸载时清引用 */
    private val classLoaders = LinkedHashMap<String, DexClassLoader>()

    // ────────────────────────────────────────────────
    // scan
    // ────────────────────────────────────────────────

    override fun scan(): List<InstalledPlugin> {
        if (!pluginRoot.exists() || !pluginRoot.isDirectory) {
            logger("插件根目录不存在：${pluginRoot.absolutePath}")
            return emptyList()
        }

        return pluginRoot.listFiles()
            // 跳过隐藏目录（.staging-* / .backup-*），避免把临时/备份目录当成插件
            ?.filter { it.isDirectory && !it.name.startsWith(".") }
            ?.mapNotNull { dir -> readPlugin(dir) }
            ?.sortedBy { it.manifest.id }
            ?: emptyList()
    }

    private fun readPlugin(dir: File): InstalledPlugin? {
        val manifestFile = File(dir, MANIFEST_NAME)
        if (!manifestFile.isFile) {
            logger("跳过无清单目录：${dir.name}")
            return null
        }

        val manifest = runCatching {
            manifestFile.readText(Charsets.UTF_8)
                .let { gson.fromJson(it, PluginManifest::class.java) }
        }.getOrNull()

        if (manifest == null) {
            logger("清单解析失败：${dir.name}")
            return null
        }

        val dex = File(dir, DEX_NAME)
        // 优先用 classes.dex；否则找 plugin.apk / 任意 apk（Mihon 风格）
        val codeFile = when {
            dex.isFile -> dex
            else -> dir.listFiles()
                ?.firstOrNull { it.extension.equals("apk", true) || it.extension.equals("jar", true) }
        }

        return InstalledPlugin(
            manifest = manifest,
            dir = dir.absolutePath,
            dexPath = codeFile?.absolutePath,
        )
    }

    // ────────────────────────────────────────────────
    // load
    // ────────────────────────────────────────────────

    override fun load(plugin: InstalledPlugin): LoadedPlugin {
        val m = plugin.manifest

        // 已经在内存里且清单版本一致，直接复用
        loaded[m.id]?.let { existing ->
            if (existing.manifest.version == m.version) return existing
            // 版本变了，先卸再装
            unload(m.id)
        }

        // 1. 清单自检
        val errors = m.validate()
        if (errors.isNotEmpty()) throw PluginLoadError.ManifestRejected(m.id, errors)

        // 2. 内核版本
        if (SasaKernel.compareVersion(m.minKernel, kernelVersion) > 0) {
            throw PluginLoadError.KernelTooOld(m.id, m.minKernel, kernelVersion)
        }

        // 3. 引擎分流：目前只支持 dex
        if (m.engine != "dex") {
            throw PluginLoadError.UnsupportedEngine(m.id, m.engine)
        }

        val dexPath = plugin.dexPath
            ?: throw PluginLoadError.DexMissing(m.id)

        val dexFile = File(dexPath)
        if (!dexFile.isFile) throw PluginLoadError.DexMissing(m.id)
        // Android 要求 dex 不可写才能加载
        runCatching { dexFile.setReadOnly() }

        // 4. 每插件独立的优化目录，避免 oat 争抢
        val optDir = File(optRoot, sanitize(m.id)).apply { mkdirs() }

        // 5. 建 classloader
        val cl = try {
            DexClassLoader(
                dexFile.absolutePath,
                optDir.absolutePath,
                /* librarySearchPath = */ optDir.absolutePath,
                /* parent = */ hostClassLoader,
            )
        } catch (e: Throwable) {
            throw PluginLoadError.InstantiationFailed(m.id, "创建 DexClassLoader 失败：${describe(e)}", e)
        }

        // 6. 加载入口类
        val entryName = m.entryClass
            ?: throw PluginLoadError.EntryClassMissing(m.id, "(未声明 entryClass)")

        val clazz = try {
            cl.loadClass(entryName)
        } catch (e: Throwable) {
            throw PluginLoadError.EntryClassMissing(m.id, entryName, e)
        }

        // 7. 必须实现 SasaPlugin。这里能用 is 判断，正是父加载器传对了证据
        val instance = try {
            clazz.getDeclaredConstructor().newInstance()
        } catch (e: Throwable) {
            // 反射实例化异常必须保留原始 cause；用户摘要展示底层根因，日志保留完整堆栈
            throw PluginLoadError.InstantiationFailed(m.id, describe(e), e)
        }

        if (instance !is SasaPlugin) {
            throw PluginLoadError.EntryClassNotPlugin(m.id, entryName)
        }

        val result = LoadedPlugin(
            manifest = m,
            instance = instance,
            classLoader = cl,
            dexPath = dexPath,
        )

        classLoaders[m.id] = cl
        loaded[m.id] = result
        logger("插件已装载：${m.id} v${m.version} (${m.kind}) engine=${m.engine}")
        return result
    }

    /**
     * 批量装载。单个插件失败不影响其他插件——这是插件系统的基本要求：
     * 一个坏插件不应该让整个 App 起不来。
     */
    fun loadAll(
        plugins: List<InstalledPlugin>,
        onError: (InstalledPlugin, Throwable) -> Unit = { _, _ -> },
    ): Pair<List<LoadedPlugin>, List<Pair<String, String>>> {
        val ok = mutableListOf<LoadedPlugin>()
        val fail = mutableListOf<Pair<String, String>>()

        plugins.forEach { p ->
            runCatching { load(p) }
                .onSuccess { ok += it }
                .onFailure { e ->
                    val msg = e.message ?: e.javaClass.simpleName
                    fail += p.manifest.id to msg
                    logger("插件装载失败：${p.manifest.id} → $msg")
                    onError(p, e)
                }
        }
        return ok to fail
    }

    // ────────────────────────────────────────────────
    // unload
    // ────────────────────────────────────────────────

    override fun unload(pluginId: String) {
        val existed = loaded.remove(pluginId)
        classLoaders.remove(pluginId)
        // 清掉优化缓存，下次装载重新生成
        runCatching { File(optRoot, sanitize(pluginId)).deleteRecursively() }
        if (existed != null) logger("插件已卸载：$pluginId")
    }

    /** 已装载的插件 */
    fun loadedPlugins(): List<LoadedPlugin> = loaded.values.toList()

    // ────────────────────────────────────────────────
    // 工具
    // ────────────────────────────────────────────────

    private fun sanitize(id: String): String =
        id.replace(Regex("[^A-Za-z0-9._-]"), "_")

    /** 展开反射/初始化包装，生成有意义的用户摘要；原始 Throwable 必须通过 cause 保留。 */
    private fun describe(throwable: Throwable): String {
        var current = throwable
        val seen = HashSet<Throwable>()
        var depth = 0
        while (depth++ < 16 && seen.add(current)) {
            val next: Throwable? = when (current) {
                is InvocationTargetException -> current.targetException
                is ExceptionInInitializerError -> current.exception
                is UndeclaredThrowableException -> current.undeclaredThrowable
                else -> current.cause
            }
            if (next == null || next === current) break
            current = next
        }
        val className = current.javaClass.name
        val message = current.message?.takeIf { it.isNotBlank() }
        return if (message != null) "$className: $message" else className
    }

    companion object {
        const val MANIFEST_NAME = "plugin.json"
        const val DEX_NAME = "classes.dex"

        /** 计算文件 sha256，用于安装时校验下载完整性 */
        fun sha256(file: File): String {
            val md = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buf = ByteArray(8192)
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    md.update(buf, 0, n)
                }
            }
            return md.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
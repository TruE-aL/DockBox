package com.sasa.box.plugin

import android.content.Context
import android.util.Log
import com.sasa.box.kernel.SasaKernel
import com.sasa.box.kernel.loader.DexPluginLoader
import com.sasa.box.kernel.plugin.PluginContext
import com.sasa.box.kernel.plugin.PluginHttp
import com.sasa.box.kernel.plugin.SasaPlugin
import com.sasa.box.kernel.source.SourceFactory
import com.sasa.box.plugin.comic.ComicHostPlugin
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * 内核上下文的 Android 实现。
 *
 * 把内核需要的运行时能力（目录、日志、HTTP、配置）接到 Android 设施上。
 * 插件拿到的是这个接口，拿不到 Context，因此无法越权。
 */
class AndroidPluginContext(
    private val appContext: Context,
) : PluginContext {

    /**
     * 内核引用延迟注入：内核构造需要 context，context 回调又需要内核，
     * 用晚绑定打破循环。
     */
    @Volatile
    private var kernelRef: SasaKernel? = null

    fun attach(kernel: SasaKernel) {
        kernelRef = kernel
    }

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    private val http by lazy { OkHttpPluginHttp(httpClient) }

    private val prefs by lazy {
        appContext.getSharedPreferences("sasa_plugin_config", Context.MODE_PRIVATE)
    }

    override fun pluginDataDir(pluginId: String): String {
        val dir = File(appContext.filesDir, "plugins/${sanitize(pluginId)}")
        if (!dir.exists()) dir.mkdirs()
        return dir.absolutePath
    }

    override fun cacheDir(): String {
        val dir = appContext.cacheDir
        if (!dir.exists()) dir.mkdirs()
        return dir.absolutePath
    }

    override fun log(pluginId: String, message: String) {
        Log.i("SasaBox/Plugin", "[$pluginId] $message")
    }

    override fun http(): PluginHttp = http

    override fun config(key: String): String? = prefs.getString(key, null)

    override fun putConfig(key: String, value: String?) {
        prefs.edit().apply {
            if (value == null) remove(key) else putString(key, value)
        }.apply()
    }

    override fun registerSourceFactory(factory: SourceFactory) {
        kernelRef?.registerSourceFactory(factory)
    }

    override fun <T : Any> extensionsOf(pluginId: String, pointId: String, cls: Class<T>): List<T> =
        kernelRef?.extensionsOf(pluginId, pointId, cls) ?: emptyList()

    private fun sanitize(id: String): String =
        id.replace(Regex("[^A-Za-z0-9._-]"), "_")
}

/**
 * OkHttp 实现的最小 HTTP。带 UA，避免大量源因 UA 被拒。
 */
private class OkHttpPluginHttp(
    private val client: OkHttpClient,
) : PluginHttp {

    override suspend fun get(url: String, headers: Map<String, String>): String? =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val req = Request.Builder()
                    .url(url)
                    .apply { headers.forEach { (k, v) -> header(k, v) } }
                    .header("User-Agent", DEFAULT_UA)
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    resp.body.string()
                }
            }.getOrNull()
        }

    override suspend fun post(
        url: String,
        body: String,
        headers: Map<String, String>,
        contentType: String,
    ): String? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url(url)
                .apply { headers.forEach { (k, v) -> header(k, v) } }
                .header("User-Agent", DEFAULT_UA)
                .post(body.toRequestBody(contentType.toMediaType()))
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                resp.body.string()
            }
        }.getOrNull()
    }

    override suspend fun getBytes(url: String, headers: Map<String, String>): ByteArray? =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val req = Request.Builder()
                    .url(url)
                    .apply { headers.forEach { (k, v) -> header(k, v) } }
                    .header("User-Agent", DEFAULT_UA)
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    resp.body.bytes()
                }
            }.getOrNull()
        }

    companion object {
        private const val DEFAULT_UA =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/120.0.0.0 Mobile Safari/537.36"
    }
}

/**
 * 把 APK 内置的插件从 assets 释放到可写目录。
 *
 * DexClassLoader 需要真实文件路径，且要求 dex 不可写。
 */
internal object BuiltinPluginExtractor {

    fun extract(context: Context, pluginRoot: File): Int {
        val assetNames = runCatching {
            context.assets.list("plugins") ?: emptyArray()
        }.getOrElse {
            Log.w("SasaBox/Builtin", "读取 assets/plugins 失败：${it.message}")
            return 0
        }

        if (assetNames.isEmpty()) return 0
        pluginRoot.mkdirs()

        var count = 0
        assetNames.forEach { id ->
            val target = File(pluginRoot, id)
            runCatching {
                if (target.exists()) {
                    target.walkTopDown().forEach { runCatching { it.setWritable(true) } }
                    target.deleteRecursively()
                }
                target.mkdirs()

                listOf("plugin.json", "plugin.apk", "classes.dex").forEach { name ->
                    copyAsset(context, "plugins/$id/$name", File(target, name))
                }
                target.listFiles()?.forEach { runCatching { it.setReadOnly() } }
                count++
                Log.i("SasaBox/Builtin", "已释放内置插件：$id")
            }.onFailure {
                Log.w("SasaBox/Builtin", "释放内置插件 $id 失败：${it.message}")
            }
        }
        return count
    }

    private fun copyAsset(context: Context, assetPath: String, dest: File) {
        val input = runCatching { context.assets.open(assetPath) }.getOrNull() ?: return
        input.use { ins ->
            dest.outputStream().use { out -> ins.copyTo(out) }
        }
    }
}

/**
 * 插件系统启动器。在 Application.onCreate 里调用一次。
 */
object PluginBootstrap {

    @Volatile
    private var kernel: SasaKernel? = null

    @Volatile
    var installedLoader: DexPluginLoader? = null
        private set

    fun kernel(): SasaKernel? = kernel

    fun pluginRoot(context: Context): File = File(context.filesDir, "plugins")

    fun init(appContext: Context): SasaKernel {
        kernel?.let { return it }

        synchronized(this) {
            kernel?.let { return it }

            val ctx = AndroidPluginContext(appContext)
            val realKernel = SasaKernel(ctx)
            ctx.attach(realKernel)

            // 编译进 APK 的主插件
            val builtin = listOf(
                ComicHostPlugin(
                    kernelContext = ctx,
                    sourceRoot = File(appContext.filesDir, "mihon-sources").absolutePath,
                ),
            )

            runCatching { realKernel.installAll(builtin) }
                .onFailure { Log.e("SasaBox/Plugin", "内置插件安装失败", it) }

            // 装载外部 DEX 插件
            runCatching {
                val root = pluginRoot(appContext)
                val extracted = BuiltinPluginExtractor.extract(appContext, root)
                Log.i("SasaBox/DexLoader", "已释放内置插件 $extracted 个")

                val dexLoader = DexPluginLoader(
                    pluginRoot = root,
                    optRoot = File(appContext.codeCacheDir, "dexopt"),
                    hostClassLoader = appContext.classLoader,
                    kernelVersion = realKernel.kernelVersion,
                    logger = { Log.i("SasaBox/DexLoader", it) },
                )
                installedLoader = dexLoader

                val scanned = dexLoader.scan()
                Log.i("SasaBox/DexLoader", "扫描到 ${scanned.size} 个外部插件")

                val (ok, fail) = dexLoader.loadAll(scanned)
                fail.forEach { (id, msg) -> Log.w("SasaBox/DexLoader", "装载失败 $id：$msg") }

                val plugins = ok.mapNotNull { it.instance as? SasaPlugin }
                if (plugins.isNotEmpty()) {
                    realKernel.installAll(plugins)
                    Log.i("SasaBox/DexLoader", "外部插件已安装：${plugins.map { it.manifest.id }}")
                }
            }.onFailure {
                Log.e("SasaBox/DexLoader", "外部插件装载流程异常", it)
            }

            kernel = realKernel
            Log.i("SasaBox/Plugin", "内核已启动，插件=${realKernel.installed().map { it.id }}")
            return realKernel
        }
    }
}
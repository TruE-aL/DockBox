package com.sasa.box.plugin

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import com.sasa.box.kernel.SasaKernel
import com.sasa.box.kernel.loader.DexPluginLoader
import com.sasa.box.kernel.loader.PluginInstaller
import com.sasa.box.kernel.plugin.PluginContext
import com.sasa.box.kernel.plugin.PluginHttp
import com.sasa.box.kernel.plugin.PluginManifest
import com.sasa.box.kernel.plugin.SasaPlugin
import com.sasa.box.kernel.runtime.RuntimeService
import com.sasa.box.kernel.source.SourceFactory
import com.sasa.box.plugin.novel.NovelHostPlugin
import com.sasa.box.plugin.zero.VideoHostPlugin
import com.sasa.box.runtime.python.RemotePythonRuntime
import com.sasa.box.ui.content.SourceRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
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
        Log.i("DockBox/Plugin", "[$pluginId] $message")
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

    override fun childrenOf(pluginId: String): List<String> =
        kernelRef?.childrenOf(pluginId) ?: emptyList()

    override fun parentManifestOf(pluginId: String): PluginManifest? =
        kernelRef?.parentManifestOf(pluginId)

    override fun manifestOf(pluginId: String): PluginManifest? =
        kernelRef?.manifestOf(pluginId)

    override fun runtime(id: String): RuntimeService? = kernelRef?.runtime(id)

    override fun androidContext(): Context = appContext.applicationContext ?: appContext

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

    fun extract(
        context: Context,
        pluginRoot: File,
        removedIds: Set<String> = emptySet(),
    ): Int {
        val assetNames = runCatching {
            context.assets.list("plugins") ?: emptyArray()
        }.getOrElse {
            Log.w("DockBox/Builtin", "读取 assets/plugins 失败：${it.message}")
            return 0
        }

        if (assetNames.isEmpty()) return 0
        pluginRoot.mkdirs()

        var count = 0
        assetNames.forEach { id ->
            // 用户已主动卸载的预置插件：重启后不再释放
            if (id in removedIds) {
                Log.i("DockBox/Builtin", "跳过已卸载的预置插件：$id")
                return@forEach
            }

            val target = File(pluginRoot, id)
            // 已存在完整安装（可能是用户重新导入的版本）：不要覆盖
            if (target.isDirectory && File(target, "plugin.json").isFile) {
                Log.i("DockBox/Builtin", "内置插件已存在，保留现有目录：$id")
                return@forEach
            }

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
                Log.i("DockBox/Builtin", "已释放内置插件：$id")
            }.onFailure {
                Log.w("DockBox/Builtin", "释放内置插件 $id 失败：${it.message}")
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
 *
 * 初始化、外部导入和插件装载共用同一把锁，避免后台启动线程与 UI 同时改内核。
 */
object PluginBootstrap {

    sealed interface State {
        data object Initializing : State
        data class Ready(
            val kernel: SasaKernel,
            val revision: Long,
            val warnings: List<String>,
        ) : State
        data class Failed(val message: String) : State
    }

    data class ImportOutcome(
        val success: Boolean,
        val message: String,
        val pluginId: String? = null,
    )

    private val operationLock = Any()
    private val mutableState = MutableStateFlow<State>(State.Initializing)
    val state: StateFlow<State> = mutableState.asStateFlow()

    @Volatile
    private var kernel: SasaKernel? = null

    @Volatile
    var installedLoader: DexPluginLoader? = null
        private set

    @Volatile
    private var revision = 0L

    @Volatile
    private var startupWarnings: List<String> = emptyList()

    private const val PREFS_PLUGIN_STATE = "dockbox_plugins_state"
    private const val KEY_REMOVED_BUILTINS = "removed_builtin_ids"

    fun kernel(): SasaKernel? = kernel

    fun pluginRoot(context: Context): File = File(context.filesDir, "plugins")

    /** 已被用户卸载的预置插件 id，重启时不再从 assets 释放 */
    private fun removedBuiltinIds(context: Context): Set<String> =
        context.getSharedPreferences(PREFS_PLUGIN_STATE, Context.MODE_PRIVATE)
            .getStringSet(KEY_REMOVED_BUILTINS, emptySet())
            ?.toSet()
            .orEmpty()

    private fun setBuiltinRemoved(context: Context, pluginId: String, removed: Boolean) {
        val ids = removedBuiltinIds(context).toMutableSet()
        if (removed) ids += pluginId else ids -= pluginId
        context.getSharedPreferences(PREFS_PLUGIN_STATE, Context.MODE_PRIVATE)
            .edit()
            .putStringSet(KEY_REMOVED_BUILTINS, ids)
            .apply()
    }

    private fun isBundledPlugin(context: Context, pluginId: String): Boolean =
        runCatching { context.assets.list("plugins")?.contains(pluginId) == true }
            .getOrDefault(false)

    fun init(appContext: Context): SasaKernel = synchronized(operationLock) {
        kernel?.let { return@synchronized it }

        try {
            val ctx = AndroidPluginContext(appContext)
            val realKernel = SasaKernel(ctx, appContext.classLoader)
            ctx.attach(realKernel)
            val warnings = mutableListOf<String>()

            // 外部运行时服务客户端：连接独立侧载的 Python 运行时 APK。
            // 注册本身不绑定服务，首次真正需要 Python 源时才 bindService。
            val pythonRuntime = RemotePythonRuntime(appContext)
            realKernel.registerRuntime(pythonRuntime)

            // 编译进 APK 的主插件（入口类保持无参构造，后续可改为外部 DEX 插件）
            val builtin = listOf(
                NovelHostPlugin(),
                VideoHostPlugin(),
            )
            realKernel.installAll(builtin).failures.forEach {
                warnings += "内置插件 ${it.pluginId}：${it.reason}"
                Log.e("DockBox/Plugin", "内置插件 ${it.pluginId} 安装失败：${it.reason}")
            }

            // 装载外部 DEX 插件
            runCatching {
                val root = pluginRoot(appContext)
                val extracted = BuiltinPluginExtractor.extract(
                    appContext,
                    root,
                    removedBuiltinIds(appContext),
                )
                Log.i("DockBox/DexLoader", "已释放内置插件 $extracted 个")

                val dexLoader = DexPluginLoader(
                    pluginRoot = root,
                    optRoot = File(appContext.codeCacheDir, "dexopt"),
                    hostClassLoader = appContext.classLoader,
                    kernelVersion = realKernel.kernelVersion,
                    logger = { Log.i("DockBox/DexLoader", it) },
                )
                installedLoader = dexLoader

                val scanned = dexLoader.scan()
                Log.i("DockBox/DexLoader", "扫描到 ${scanned.size} 个外部插件")

                val (ok, fail) = dexLoader.loadAll(scanned)
                fail.forEach { (id, msg) ->
                    warnings += "插件 $id 装载失败：$msg"
                    Log.w("DockBox/DexLoader", "装载失败 $id：$msg")
                }

                val plugins = ok.mapNotNull { it.instance as? SasaPlugin }
                if (plugins.isNotEmpty()) {
                    val report = realKernel.installAll(plugins)
                    report.failures.forEach {
                        warnings += "插件 ${it.pluginId} 安装失败：${it.reason}"
                    }
                    Log.i("DockBox/DexLoader", "外部插件已安装：${report.installed}")
                }
            }.onFailure {
                warnings += "外部插件装载流程异常：${it.message ?: it.javaClass.simpleName}"
                Log.e("DockBox/DexLoader", "外部插件装载流程异常", it)
            }

            kernel = realKernel
            startupWarnings = warnings.toList()
            revision += 1
            mutableState.value = State.Ready(realKernel, revision, startupWarnings)
            // 内核就绪后在后台恢复上次导入的内容源。
            SourceRepository.bind(appContext, realKernel)
            Log.i("DockBox/Plugin", "内核已启动，插件=${realKernel.installed().map { it.id }}")
            realKernel
        } catch (e: Throwable) {
            val message = e.message ?: e.javaClass.simpleName
            mutableState.value = State.Failed(message)
            throw e
        }
    }

    /**
     * 从 SAF 导入一个插件包。支持 `.sasap` / `.zip`，包根目录必须有 plugin.json。
     * 导入与装载都在 IO 线程执行，并与初始化/其他导入串行化。
     */
    suspend fun importPackage(context: Context, uri: Uri): ImportOutcome =
        withContext(Dispatchers.IO) {
            var restoreHostId: String? = null
            val outcome = synchronized(operationLock) {
                val ready = mutableState.value as? State.Ready
                    ?: return@synchronized ImportOutcome(
                        false,
                        "内核尚未就绪，请稍后再试",
                    )
                val dexLoader = installedLoader
                    ?: return@synchronized ImportOutcome(false, "DEX 加载器尚未就绪")

                val displayName = queryDisplayName(context, uri) ?: uri.lastPathSegment
                if (displayName.isNullOrBlank()) {
                    return@synchronized ImportOutcome(false, "无法确定所选文件名")
                }
                val extension = displayName.substringAfterLast('.', "").lowercase()
                if (extension !in setOf("sasap", "zip")) {
                    return@synchronized ImportOutcome(
                        false,
                        "只支持 .sasap 或 .zip 插件包（包内需包含 plugin.json）",
                    )
                }

                val importDir = File(context.cacheDir, "plugin-imports").apply { mkdirs() }
                val safeName = displayName.replace(Regex("[^A-Za-z0-9._-]"), "_")
                val packageFile = File(importDir, "${System.currentTimeMillis()}-$safeName")

                var installed: PluginInstaller.Result? = null
                var loadedPlugin: SasaPlugin? = null
                var committed = false
                try {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        packageFile.outputStream().use { output -> input.copyTo(output) }
                    } ?: return@synchronized ImportOutcome(false, "无法读取所选文件")

                    val installer = installerFor(context)
                    val installedResult = installer.install(packageFile, allowOverwrite = false)
                    installed = installedResult
                    val scanResult = dexLoader.scan()
                        .firstOrNull {
                            File(it.dir).canonicalPath == File(installedResult.dir).canonicalPath
                        }
                        ?: throw IllegalStateException("安装后无法扫描到插件目录")

                    loadedPlugin = dexLoader.load(scanResult).instance as? SasaPlugin
                        ?: throw IllegalStateException("入口类未实现 SasaPlugin")
                    val plugin = loadedPlugin
                    val report = ready.kernel.installAll(listOf(plugin))
                    if (!report.isSuccess || installedResult.pluginId !in report.installed) {
                        throw IllegalStateException(
                            report.failures.firstOrNull()?.reason ?: "内核拒绝安装",
                        )
                    }

                    committed = true
                    // 手动重新导入后清除“已卸载预置插件”标记，避免下次启动又被跳过
                    setBuiltinRemoved(context, installedResult.pluginId, false)
                    // 新插件可能补齐此前缺失的父插件/依赖，补装挂起的子插件并刷新告警
                    startupWarnings = retryPendingPlugins(ready.kernel, dexLoader, startupWarnings)
                    // 记录待恢复的 HOST；suspend 调用放到临界区外执行
                    restoreHostId = installedResult.pluginId
                    revision += 1
                    mutableState.value = State.Ready(ready.kernel, revision, startupWarnings)
                    Log.i(
                        "DockBox/Import",
                        "已导入 ${installedResult.pluginId} v${installedResult.version}",
                    )
                    ImportOutcome(
                        true,
                        "已导入 ${loadedPlugin.manifest.name} v${loadedPlugin.manifest.version}",
                        installedResult.pluginId,
                    )
                } catch (e: Throwable) {
                    ImportOutcome(false, e.message ?: e.javaClass.simpleName)
                } finally {
                    if (!committed) {
                        val pluginId = installed?.pluginId ?: loadedPlugin?.manifest?.id
                        if (pluginId != null) {
                            ready.kernel.uninstall(pluginId)
                            dexLoader.unload(pluginId)
                            runCatching { installerFor(context).uninstall(pluginId) }
                        }
                    }
                    packageFile.delete()
                }
            }
            // 在锁外恢复该 HOST 之前保存的源配置（热安装场景）
            restoreHostId?.let { hostId ->
                runCatching { SourceRepository.onHostInstalled(hostId) }
            }
            outcome
        }

    /**
     * 卸载一个外部 DEX 插件。
     *
     * 只允许卸载 `engine == "dex"` 的插件：内置插件随 APK 分发，
     * 删掉目录也会在下次启动时被重新释放，反而制造「卸载了但还在」的错觉。
     * 内核的 uninstall 会级联卸载整棵子树。
     */
    suspend fun uninstallPlugin(context: Context, pluginId: String): ImportOutcome =
        withContext(Dispatchers.IO) {
            synchronized(operationLock) {
                val ready = mutableState.value as? State.Ready
                    ?: return@synchronized ImportOutcome(false, "内核尚未就绪，请稍后再试")
                val manifest = ready.kernel.manifest(pluginId)
                    ?: return@synchronized ImportOutcome(false, "插件 $pluginId 未安装")
                if (manifest.engine != "dex") {
                    return@synchronized ImportOutcome(false, "内置插件不能从控制台卸载")
                }

                val removed = ready.kernel.uninstall(pluginId)
                installedLoader?.unload(pluginId)
                runCatching { installerFor(context).uninstall(pluginId) }

                if (!removed) {
                    return@synchronized ImportOutcome(false, "内核拒绝卸载 $pluginId")
                }
                // 预置插件卸载后记录墓碑，避免重启时 BuiltinPluginExtractor 又把它释放回来
                if (isBundledPlugin(context, pluginId)) {
                    setBuiltinRemoved(context, pluginId, true)
                }
                revision += 1
                mutableState.value = State.Ready(ready.kernel, revision, startupWarnings)
                Log.i("DockBox/Import", "已卸载 $pluginId")
                ImportOutcome(true, "已卸载 ${manifest.name} v${manifest.version}", pluginId)
            }
        }

    /**
     * 重试安装已加载但此前因缺少父插件/依赖而失败的插件。
     *
     * 典型场景：预置子插件（如 addon.video.testfilter）先于外部 HOST（host.comic）
     * 启动时被扫描，安装因缺少 host.comic 失败；用户在运行中导入 host.comic 后，
     * 这里把已经装载好的子插件补装上，并清掉过期的告警。
     */
    private fun retryPendingPlugins(
        kernel: SasaKernel,
        dexLoader: DexPluginLoader,
        currentWarnings: List<String>,
    ): List<String> {
        val installedIds = kernel.installed().map { it.id }.toSet()
        val pending = dexLoader.loadedPlugins()
            .filter { it.manifest.id !in installedIds }
            .mapNotNull { it.instance as? SasaPlugin }
        if (pending.isEmpty()) return currentWarnings

        val report = kernel.installAll(pending)
        if (report.installed.isNotEmpty()) {
            Log.i("DockBox/Import", "补装依赖已满足的插件：${report.installed}")
        }

        val warnings = currentWarnings.toMutableList()
        report.installed.forEach { id ->
            val idx = warnings.indexOfFirst {
                it.startsWith("插件 $id ") || it.startsWith("内置插件 $id ")
            }
            if (idx >= 0) warnings.removeAt(idx)
        }
        report.failures.forEach { failure ->
            val updated = "插件 ${failure.pluginId} 安装失败：${failure.reason}"
            val idx = warnings.indexOfFirst { it.startsWith("插件 ${failure.pluginId} ") }
            if (idx >= 0) warnings[idx] = updated else warnings += updated
        }
        return warnings
    }

    private fun installerFor(context: Context): PluginInstaller = PluginInstaller(
        pluginRoot = pluginRoot(context),
        logger = { Log.i("DockBox/Import", it) },
    )

    private fun queryDisplayName(context: Context, uri: Uri): String? = runCatching {
        val fromProvider = context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index >= 0) cursor.getString(index) else null
            } else {
                null
            }
        }
        val fromUri = uri.lastPathSegment
        listOf(fromProvider, fromUri).firstOrNull { !it.isNullOrBlank() }
    }.getOrNull()
}

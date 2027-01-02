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
import com.sasa.box.kernel.security.PluginSignature
import com.sasa.box.kernel.source.SourceFactory
import com.sasa.box.diagnostics.DiagnosticLevel
import com.sasa.box.diagnostics.Diagnostics
import com.sasa.box.diagnostics.ExceptionFormatter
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
        val safe = sanitize(pluginId)
        // 插件数据与插件安装目录分离：升级/覆盖安装替换代码目录时数据仍然保留
        val dir = File(appContext.filesDir, "plugin-data/$safe")
        if (!dir.exists()) {
            dir.mkdirs()
            // 兼容旧布局：数据曾经直接放在 files/plugins/<id> 内，迁移非代码文件
            val legacy = File(appContext.filesDir, "plugins/$safe")
            if (legacy.isDirectory) {
                legacy.listFiles()?.forEach { child ->
                    val isCode = child.name in setOf(
                        "plugin.json", "plugin.apk", "classes.dex", "res", "lib",
                    )
                    if (!isCode) {
                        runCatching {
                            child.copyRecursively(File(dir, child.name), overwrite = true)
                        }
                    }
                }
            }
        }
        return dir.absolutePath
    }

    override fun cacheDir(): String {
        val dir = appContext.cacheDir
        if (!dir.exists()) dir.mkdirs()
        return dir.absolutePath
    }

    override fun log(pluginId: String, message: String) {
        Log.i("DockBox/Plugin", "[$pluginId] $message")
        val failed = message.contains("失败") || message.contains("异常") ||
            message.contains("error", ignoreCase = true)
        Diagnostics.log(
            if (failed) DiagnosticLevel.WARN else DiagnosticLevel.INFO,
            "plugin",
            "lifecycle",
            message,
            pluginId = pluginId,
            pluginVersion = kernelRef?.manifest(pluginId)?.version,
        )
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
 * 插件安装/准备失败时携带报告 id 与技术详情，UI 无需从字符串反推错误。
 */
class PluginOperationException(
    override val message: String,
    val reportId: String,
    val technicalDetail: String,
    cause: Throwable? = null,
) : Exception(message, cause)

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
        val technicalDetail: String? = null,
        val reportId: String? = null,
    )

    /** 已解析清单、等待用户确认的插件包（缓存中的临时文件）。 */
    data class PreparedPackage(
        val packageFile: File,
        val displayName: String,
        val manifest: PluginManifest,
        val sha256: String,
        val sizeBytes: Long,
        val installedVersion: String? = null,
        val signature: PluginSignature.VerifyResult = PluginSignature.VerifyResult.Unsigned,
        val trustDecision: PluginTrustDecision = PluginTrustDecision.Unsigned,
        /** 市场/仓库渠道的期望 SHA-256；非空时安装阶段强制再校验。 */
        val expectedSha256: String? = null,
    ) {
        val isUpgrade: Boolean get() = installedVersion != null
        fun cleanup() {
            runCatching { packageFile.delete() }
        }
    }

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
    private const val KEY_DISABLED_PLUGINS = "disabled_plugin_ids"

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

    /** 被用户停用的插件 id（跨重启持久化） */
    private fun disabledPluginIds(context: Context): Set<String> =
        context.getSharedPreferences(PREFS_PLUGIN_STATE, Context.MODE_PRIVATE)
            .getStringSet(KEY_DISABLED_PLUGINS, emptySet())
            ?.toSet()
            .orEmpty()

    private fun setPluginDisabledFlag(context: Context, pluginId: String, disabled: Boolean) {
        val ids = disabledPluginIds(context).toMutableSet()
        if (disabled) ids += pluginId else ids -= pluginId
        context.getSharedPreferences(PREFS_PLUGIN_STATE, Context.MODE_PRIVATE)
            .edit()
            .putStringSet(KEY_DISABLED_PLUGINS, ids)
            .apply()
    }

    /** 按持久化记录把已安装插件置为停用（启动恢复/升级后调用）。 */
    private fun applyPersistedDisabled(context: Context, kernel: SasaKernel) {
        val disabled = disabledPluginIds(context)
        if (disabled.isEmpty()) return
        disabled.forEach { id ->
            if (kernel.manifest(id) != null) {
                kernel.setEnabled(id, false)
            }
        }
    }

    fun init(appContext: Context): SasaKernel = synchronized(operationLock) {
        kernel?.let { return@synchronized it }

        try {
            val ctx = AndroidPluginContext(appContext)
            val realKernel = SasaKernel(ctx, appContext.classLoader)
            ctx.attach(realKernel)
            Diagnostics.updateKernelVersion(realKernel.kernelVersion)
            Diagnostics.log(
                DiagnosticLevel.INFO,
                "kernel",
                "bootstrap",
                "内核启动，版本 ${realKernel.kernelVersion}",
            )
            val warnings = mutableListOf<String>()

            // 外部运行时服务客户端：连接独立侧载的 Python 运行时 APK。
            // 注册本身不绑定服务，首次真正需要 Python 源时才 bindService。
            val pythonRuntime = RemotePythonRuntime(appContext)
            realKernel.registerRuntime(pythonRuntime)

            // 仍编译进 APK 的主插件。小说与漫画主插件已改为外部 .sasap 插件。
            val builtin = listOf(
                VideoHostPlugin(),
            )
            realKernel.installAll(builtin).failures.forEach {
                warnings += "内置插件 ${it.pluginId}：${it.reason}"
                Log.e("DockBox/Plugin", "内置插件 ${it.pluginId} 安装失败：${it.reason}")
                Diagnostics.error(
                    "plugin",
                    "install-builtin",
                    "内置插件 ${it.pluginId} 安装失败：${it.reason}",
                    pluginId = it.pluginId,
                )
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

                val (ok, fail) = dexLoader.loadAll(scanned) { plugin, error ->
                    Diagnostics.error(
                        "plugin",
                        "load",
                        "插件 ${plugin.manifest.id} 装载失败：${ExceptionFormatter.summary(error)}",
                        error,
                        pluginId = plugin.manifest.id,
                        pluginVersion = plugin.manifest.version,
                    )
                    Log.e("DockBox/DexLoader", "装载失败 ${plugin.manifest.id}", error)
                }
                fail.forEach { (id, msg) ->
                    warnings += "插件 $id 装载失败：$msg"
                    Log.w("DockBox/DexLoader", "装载失败 $id：$msg")
                }

                val plugins = ok.mapNotNull { it.instance as? SasaPlugin }
                if (plugins.isNotEmpty()) {
                    val report = realKernel.installAll(plugins)
                    report.failures.forEach {
                        warnings += "插件 ${it.pluginId} 安装失败：${it.reason}"
                        Diagnostics.error(
                            "plugin",
                            "install",
                            "外部插件 ${it.pluginId} 安装失败：${it.reason}",
                            pluginId = it.pluginId,
                        )
                    }
                    Log.i("DockBox/DexLoader", "外部插件已安装：${report.installed}")
                }
            }.onFailure { error ->
                warnings += "外部插件装载流程异常：${ExceptionFormatter.summary(error)}"
                Log.e("DockBox/DexLoader", "外部插件装载流程异常", error)
                Diagnostics.error(
                    "plugin",
                    "scan-load",
                    "外部插件装载流程异常：${ExceptionFormatter.summary(error)}",
                    error,
                )
            }

            // 恢复上次保存的插件启停状态（停用插件仍需安装以保留数据/升级路径）
            applyPersistedDisabled(appContext, realKernel)
            kernel = realKernel
            startupWarnings = warnings.toList()
            revision += 1
            mutableState.value = State.Ready(realKernel, revision, startupWarnings)
            // 内核就绪后在后台恢复上次导入的内容源。
            SourceRepository.bind(appContext, realKernel)
            Log.i("DockBox/Plugin", "内核已启动，插件=${realKernel.installed().map { it.id }}")
            realKernel
        } catch (e: Throwable) {
            val message = ExceptionFormatter.summary(e)
            Diagnostics.error("kernel", "bootstrap", "内核初始化失败：$message", e)
            Log.e("DockBox/Plugin", "内核初始化失败", e)
            mutableState.value = State.Failed(message)
            throw e
        }
    }

    /**
     * 安全 L0：把所选插件包复制到缓存目录并解析清单，供安装确认页展示。
     * 取消确认时调用 [PreparedPackage.cleanup] 清理临时文件，不修改插件目录。
     */
    suspend fun preparePackage(context: Context, uri: Uri): Result<PreparedPackage> =
        withContext(Dispatchers.IO) {
            val result = runCatching {
                val ready = mutableState.value as? State.Ready
                    ?: error("内核尚未就绪，请稍后再试")
                val displayName = queryDisplayName(context, uri) ?: uri.lastPathSegment
                if (displayName.isNullOrBlank()) error("无法确定所选文件名")
                val extension = displayName.substringAfterLast('.', "").lowercase()
                if (extension !in setOf("sasap", "zip")) {
                    error("只支持 .sasap 或 .zip 插件包（包内需包含 plugin.json）")
                }
                val importDir = File(context.cacheDir, "plugin-imports").apply { mkdirs() }
                val cutoff = System.currentTimeMillis() - 24 * 3600 * 1000L
                importDir.listFiles()?.forEach { stale ->
                    if (stale.lastModified() < cutoff) runCatching { stale.delete() }
                }
                val safeName = displayName.replace(Regex("[^A-Za-z0-9._-]"), "_")
                val packageFile = File(importDir, "${System.currentTimeMillis()}-$safeName")
                var copied = 0L
                try {
                    var opened = false
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        opened = true
                        packageFile.outputStream().use { output ->
                            val buffer = ByteArray(8192)
                            while (true) {
                                val n = input.read(buffer)
                                if (n <= 0) break
                                copied += n
                                if (copied > PluginInstaller.MAX_PACKAGE_BYTES) {
                                    error("安装包超过大小上限（${PluginInstaller.MAX_PACKAGE_BYTES / 1024 / 1024}MB）")
                                }
                                output.write(buffer, 0, n)
                            }
                        }
                    }
                    if (!opened) error("无法读取所选文件")

                    buildPrepared(context, packageFile, displayName, expectedSha256 = null)
                } catch (e: Throwable) {
                    runCatching { packageFile.delete() }
                    throw e
                }
            }
            result.fold(
                onSuccess = { Result.success(it) },
                onFailure = { Result.failure<PreparedPackage>(wrapOperationFailure("plugin.prepare", it)) },
            )
        }

    private fun buildPrepared(
        context: Context,
        packageFile: File,
        displayName: String,
        expectedSha256: String?,
    ): PreparedPackage {
        val ready = mutableState.value as? State.Ready
            ?: error("内核尚未就绪，请稍后再试")
        val installer = installerFor(context)
        val inspection = installer.inspectDetailed(packageFile)
        val manifest = inspection.manifest
        val existing = ready.kernel.manifest(manifest.id)
        if (existing != null) {
            if (existing.engine != "dex") error("内置插件不能通过导入升级")
            if (SasaKernel.compareVersion(manifest.version, existing.version) < 0) {
                error("不允许降级：已安装 ${existing.version}，所选包为 ${manifest.version}")
            }
        }
        return PreparedPackage(
            packageFile = packageFile,
            displayName = displayName,
            manifest = manifest,
            sha256 = DexPluginLoader.sha256(packageFile),
            sizeBytes = packageFile.length(),
            installedVersion = existing?.version,
            signature = inspection.signature,
            trustDecision = PluginTrustStore.check(context, inspection.signature),
            expectedSha256 = expectedSha256,
        )
    }

    /**
     * 市场下载完成后构造 [PreparedPackage]：重新计算并校验 SHA-256，
     * 校验通过后进入与 SAF 导入相同的确认页/批量安装流程。
     */
    suspend fun prepareDownloadedPackage(
        context: Context,
        packageFile: File,
        displayName: String,
        expectedSha256: String,
    ): Result<PreparedPackage> = withContext(Dispatchers.IO) {
        val result = runCatching {
            if (!packageFile.isFile) error("安装包不存在")
            if (packageFile.length() > PluginInstaller.MAX_PACKAGE_BYTES) {
                error("安装包超过大小上限（${PluginInstaller.MAX_PACKAGE_BYTES / 1024 / 1024}MB）")
            }
            val normalized = expectedSha256.trim()
                .removePrefix("sha256:")
                .removePrefix("SHA256:")
                .lowercase()
            val actual = DexPluginLoader.sha256(packageFile)
            if (!actual.equals(normalized, ignoreCase = true)) {
                error("安装包校验失败：SHA-256 不匹配（实际 $actual）")
            }
            buildPrepared(context, packageFile, displayName, normalized)
        }
        result.onFailure { error ->
            runCatching { packageFile.delete() }
            Log.w("DockBox/Market", "准备市场安装包失败：${ExceptionFormatter.summary(error)}")
        }
        result.fold(
            onSuccess = { Result.success(it) },
            onFailure = { Result.failure<PreparedPackage>(wrapOperationFailure("plugin.market.prepare", it)) },
        )
    }

    data class BatchImportOutcome(
        val success: Boolean,
        val message: String,
        val results: List<ImportOutcome> = emptyList(),
        val failedPluginId: String? = null,
        val remainingPluginIds: List<String> = emptyList(),
        val reportId: String? = null,
        val technicalDetail: String? = null,
    )

    /**
     * 批量安装/升级：按传入顺序（已由市场依赖闭包按拓扑排序）逐个走原地升级流程。
     * 任一项失败即停止并清理剩余临时包，已成功的保留并在结果里列出。
     */
    suspend fun importPreparedPackages(
        context: Context,
        packages: List<PreparedPackage>,
        allowKeyChange: Boolean = false,
    ): BatchImportOutcome = withContext(Dispatchers.IO) {
        if (packages.isEmpty()) {
            val rejected = reject("plugin.batch-import", "没有待安装插件")
            return@withContext BatchImportOutcome(
                success = false,
                message = rejected.message,
                reportId = rejected.reportId,
                technicalDetail = rejected.technicalDetail,
            )
        }
        val results = mutableListOf<ImportOutcome>()
        packages.forEachIndexed { index, pkg ->
            val outcome = importPreparedPackage(
                context = context,
                prepared = pkg,
                expectedSha256 = pkg.expectedSha256,
                requireSha256 = pkg.expectedSha256 != null,
                allowKeyChange = allowKeyChange,
            )
            results += outcome
            if (!outcome.success) {
                packages.drop(index + 1).forEach { runCatching { it.cleanup() } }
                val remaining = packages.drop(index + 1).map { it.manifest.id }
                val successCount = results.count { it.success }
                val summary = "批量安装中断：${pkg.manifest.name} 失败（${outcome.message}）；" +
                    "已成功 $successCount 项，未执行 ${remaining.size} 项"
                val reportId = outcome.reportId ?: Diagnostics.newReportId("batch")
                Diagnostics.error(
                    "plugin",
                    "batch-import",
                    summary,
                    pluginId = pkg.manifest.id,
                    pluginVersion = pkg.manifest.version,
                    reportId = reportId,
                )
                return@withContext BatchImportOutcome(
                    success = false,
                    message = summary,
                    results = results,
                    failedPluginId = pkg.manifest.id,
                    remainingPluginIds = remaining,
                    reportId = reportId,
                    technicalDetail = outcome.technicalDetail,
                )
            }
        }
        BatchImportOutcome(
            success = true,
            message = "已安装/升级 ${packages.size} 个插件",
            results = results,
        )
    }

    /**
     * 安全 L1：检查预期 sha256；为 null 时跳过（本地导入可选校验）。
     * 市场/仓库渠道调用方应传 requireSha256 = true。
     */
    private fun verifySha256(
        prepared: PreparedPackage,
        expectedSha256: String?,
        requireSha256: Boolean,
    ): String? {
        if (requireSha256 && expectedSha256.isNullOrBlank()) {
            return "该渠道要求提供 SHA-256 校验值"
        }
        if (!expectedSha256.isNullOrBlank()) {
            val normalized = expectedSha256.trim()
                .removePrefix("sha256:")
                .removePrefix("SHA256:")
                .lowercase()
            if (!normalized.equals(prepared.sha256, ignoreCase = true)) {
                return "安装包校验失败：SHA-256 不匹配（实际 ${prepared.sha256}）"
            }
        }
        return null
    }

    /**
     * 导入已通过确认页的插件包。支持同 id 原地升级：
     * 版本比较防降级 → 备份旧目录 → 级联卸载旧实例（保留 plugin-data 与源配置）
     * → 装载新 DEX → 恢复源；中途失败回滚到旧目录并重新装载旧版。
     */
    suspend fun importPreparedPackage(
        context: Context,
        prepared: PreparedPackage,
        expectedSha256: String? = null,
        requireSha256: Boolean = false,
        allowKeyChange: Boolean = false,
    ): ImportOutcome = withContext(Dispatchers.IO) {
        var restoreHostId: String? = null
        var rollbackHostId: String? = null
        val outcome = synchronized(operationLock) {
            val ready = mutableState.value as? State.Ready
                ?: return@synchronized reject("plugin.import", "内核尚未就绪，请稍后再试")
            val dexLoader = installedLoader
                ?: return@synchronized reject("plugin.import", "DEX 加载器尚未就绪")
            val packageFile = prepared.packageFile
            if (!packageFile.isFile) {
                return@synchronized reject(
                    "plugin.import",
                    "临时安装包已失效，请重新选择文件",
                    pluginId = prepared.manifest.id,
                    pluginVersion = prepared.manifest.version,
                )
            }
            verifySha256(
                prepared = prepared,
                expectedSha256 = expectedSha256 ?: prepared.expectedSha256,
                requireSha256 = requireSha256 || prepared.expectedSha256 != null,
            )?.let { error ->
                runCatching { prepared.cleanup() }
                return@synchronized reject(
                    "plugin.import",
                    error,
                    pluginId = prepared.manifest.id,
                    pluginVersion = prepared.manifest.version,
                )
            }
            // TOFU：同 pubkeyId 换公钥必须显式二次确认
            if (prepared.signature is PluginSignature.VerifyResult.Verified) {
                val trust = PluginTrustStore.check(context, prepared.signature)
                if (trust is PluginTrustDecision.KeyChanged && !allowKeyChange) {
                    return@synchronized reject(
                        "plugin.import",
                        "签名公钥已更换（${trust.pubkeyId}），需要二次确认后才能安装",
                        pluginId = prepared.manifest.id,
                        pluginVersion = prepared.manifest.version,
                    )
                }
            }

            val installer = installerFor(context)
            val newManifest = prepared.manifest
            val pluginId = newManifest.id
            val existing = ready.kernel.manifest(pluginId)
            if (existing != null) {
                if (existing.engine != "dex") {
                    runCatching { prepared.cleanup() }
                    return@synchronized reject(
                        "plugin.import",
                        "内置插件不能通过导入升级",
                        pluginId = pluginId,
                        pluginVersion = newManifest.version,
                    )
                }
                if (SasaKernel.compareVersion(newManifest.version, existing.version) < 0) {
                    runCatching { prepared.cleanup() }
                    return@synchronized reject(
                        "plugin.import",
                        "不允许降级：已安装 ${existing.version}，所选包为 ${newManifest.version}",
                        pluginId = pluginId,
                        pluginVersion = newManifest.version,
                    )
                }
                if (existing.kind != newManifest.kind) {
                    runCatching { prepared.cleanup() }
                    return@synchronized reject(
                        "plugin.import",
                        "插件类型变化（${existing.kind} → ${newManifest.kind}），请先卸载旧版本",
                        pluginId = pluginId,
                        pluginVersion = newManifest.version,
                    )
                }
            }

            var backup: File? = null
            var backupKept = false
            var oldUninstalled = false
            var committed = false
            try {
                if (existing != null) {
                    backup = installer.backup(pluginId)
                        ?: throw IllegalStateException("无法备份旧插件目录")
                    // 级联卸载旧实例；插件数据目录（files/plugin-data/<id>）与源配置保留
                    oldUninstalled = true
                    ready.kernel.uninstall(pluginId)
                    dexLoader.unload(pluginId)
                }

                val installedResult = installer.install(
                    packageFile = packageFile,
                    allowOverwrite = existing != null,
                )
                val scanResult = dexLoader.scan()
                    .firstOrNull {
                        File(it.dir).canonicalPath == File(installedResult.dir).canonicalPath
                    }
                    ?: throw IllegalStateException("安装后无法扫描到插件目录")

                val loaded = dexLoader.load(scanResult).instance as? SasaPlugin
                    ?: throw IllegalStateException("入口类未实现 SasaPlugin")
                val report = ready.kernel.installAll(listOf(loaded))
                if (!report.isSuccess || installedResult.pluginId !in report.installed) {
                    throw IllegalStateException(
                        report.failures.firstOrNull()?.reason ?: "内核拒绝安装",
                    )
                }

                committed = true
                installer.deleteBackup(backup)
                backup = null
                PluginTrustStore.remember(context, prepared.signature)
                setBuiltinRemoved(context, installedResult.pluginId, false)
                startupWarnings = retryPendingPlugins(ready.kernel, dexLoader, startupWarnings)
                // 升级/导入后保持原本的停用状态
                applyPersistedDisabled(context, ready.kernel)
                restoreHostId = installedResult.pluginId
                revision += 1
                mutableState.value = State.Ready(ready.kernel, revision, startupWarnings)
                val message = if (existing != null) {
                    "已升级 ${loaded.manifest.name} v${existing.version} → v${loaded.manifest.version}"
                } else {
                    "已导入 ${loaded.manifest.name} v${loaded.manifest.version}"
                }
                Log.i("DockBox/Import", message)
                ImportOutcome(true, message, installedResult.pluginId)
            } catch (e: Throwable) {
                var message = ExceptionFormatter.summary(e)
                val rollbackErrors = mutableListOf<Throwable>()
                if (oldUninstalled || existing == null) {
                    // 清理可能半装的新版本
                    listOf<() -> Unit>(
                        { ready.kernel.uninstall(pluginId) },
                        { dexLoader.unload(pluginId) },
                        { installer.uninstall(pluginId) },
                    ).forEach { cleanup ->
                        runCatching { cleanup() }.onFailure { cleanupError ->
                            rollbackErrors += cleanupError
                            runCatching { e.addSuppressed(cleanupError) }
                        }
                    }
                }
                if (existing != null && oldUninstalled && backup != null) {
                    val restored = runCatching { installer.restoreBackup(pluginId, backup) }
                        .getOrElse { restoreError ->
                            rollbackErrors += restoreError
                            runCatching { e.addSuppressed(restoreError) }
                            false
                        }
                    if (restored) {
                        backupKept = false
                        runCatching {
                            val scan = dexLoader.scan().firstOrNull { it.manifest.id == pluginId }
                                ?: error("恢复后无法扫描旧插件")
                            val oldPlugin = dexLoader.load(scan).instance as? SasaPlugin
                                ?: error("旧插件入口类无效")
                            val report = ready.kernel.installAll(listOf(oldPlugin))
                            if (!report.isSuccess) {
                                error(report.failures.firstOrNull()?.reason ?: "旧版重新安装失败")
                            }
                        }.onFailure { restoreError ->
                            rollbackErrors += restoreError
                            runCatching { e.addSuppressed(restoreError) }
                            message += "；旧版恢复失败：${ExceptionFormatter.summary(restoreError)}"
                        }
                        startupWarnings = runCatching {
                            retryPendingPlugins(ready.kernel, dexLoader, startupWarnings)
                        }.getOrDefault(startupWarnings)
                        rollbackHostId = pluginId
                        revision += 1
                        mutableState.value = State.Ready(ready.kernel, revision, startupWarnings)
                        message += "；已回滚到 v${existing.version}"
                    } else {
                        backupKept = true
                        message += "；旧版备份保留在 ${backup.name}"
                    }
                }
                val reportId = Diagnostics.newReportId("import")
                val detail = buildTechnicalDetail(
                    summary = message,
                    operation = "plugin.import",
                    pluginId = pluginId,
                    pluginVersion = newManifest.version,
                    throwable = e,
                    reportId = reportId,
                ) + rollbackErrors.joinToString("") { rollback ->
                    "\n回滚/清理异常 ${rollback.javaClass.name}: ${rollback.message}\n" +
                        (ExceptionFormatter.formatThrowable(rollback) ?: "")
                }
                Diagnostics.error(
                    "plugin",
                    "import",
                    "导入/升级 $pluginId 失败：$message",
                    e,
                    pluginId = pluginId,
                    pluginVersion = newManifest.version,
                    reportId = reportId,
                )
                rollbackErrors.forEach { rollback ->
                    Diagnostics.error(
                        "plugin",
                        "import-rollback",
                        "导入/升级 $pluginId 的回滚/清理失败：${ExceptionFormatter.summary(rollback)}",
                        rollback,
                        pluginId = pluginId,
                        pluginVersion = newManifest.version,
                    )
                }
                Log.e("DockBox/Import", "导入/升级 $pluginId 失败：$message", e)
                ImportOutcome(
                    success = false,
                    message = message,
                    pluginId = pluginId,
                    technicalDetail = detail,
                    reportId = reportId,
                )
            } finally {
                runCatching { prepared.cleanup() }
                if (backupKept) {
                    // 保留备份供人工恢复
                } else {
                    runCatching { installer.deleteBackup(backup) }
                }
            }
        }
        restoreHostId?.let { hostId ->
            runCatching { SourceRepository.onHostInstalled(hostId) }
                .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
        }
        if (restoreHostId == null) {
            rollbackHostId?.let { hostId ->
                runCatching { SourceRepository.onHostInstalled(hostId) }
                    .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
            }
        }
        outcome
    }

    /** 兼容旧调用：准备 + 直接导入（无确认页场景）。 */
    suspend fun importPackage(
        context: Context,
        uri: Uri,
        expectedSha256: String? = null,
        requireSha256: Boolean = false,
    ): ImportOutcome {
        val prepared = preparePackage(context, uri).getOrElse { error ->
            val op = error as? PluginOperationException
            return if (op != null) {
                ImportOutcome(
                    success = false,
                    message = op.message,
                    technicalDetail = op.technicalDetail,
                    reportId = op.reportId,
                )
            } else {
                reject(
                    "plugin.import",
                    ExceptionFormatter.summary(error),
                    throwable = error,
                )
            }
        }
        return importPreparedPackage(context, prepared, expectedSha256, requireSha256)
    }

    // ────────────────────────────────────────────────
    // 统一错误报告辅助
    // ────────────────────────────────────────────────

    private fun buildTechnicalDetail(
        summary: String,
        operation: String,
        pluginId: String?,
        pluginVersion: String?,
        throwable: Throwable?,
        reportId: String,
    ): String {
        val env = Diagnostics.environmentSnapshot()
        return buildString {
            appendLine("操作: $operation")
            appendLine("摘要: $summary")
            appendLine("报告 ID: $reportId")
            if (!pluginId.isNullOrBlank()) {
                appendLine("插件: $pluginId${pluginVersion?.let { " v$it" }.orEmpty()}")
            }
            appendLine(
                "环境: app ${env.appVersion} (${env.appVersionCode}), " +
                    "Android API ${env.androidApi}, ABI ${env.abis}, kernel ${env.kernelVersion}",
            )
            if (throwable != null) {
                appendLine("异常链: ${ExceptionFormatter.chain(throwable)}")
                appendLine("堆栈:")
                appendLine(ExceptionFormatter.formatThrowable(throwable) ?: "")
            }
        }.trimEnd()
    }

    private fun reject(
        operation: String,
        summary: String,
        pluginId: String? = null,
        pluginVersion: String? = null,
        throwable: Throwable? = null,
        category: String = "plugin",
    ): ImportOutcome {
        val reportId = Diagnostics.newReportId("err")
        val detail = buildTechnicalDetail(summary, operation, pluginId, pluginVersion, throwable, reportId)
        if (throwable != null) {
            Diagnostics.error(category, operation, summary, throwable, pluginId, pluginVersion, reportId)
        } else {
            Diagnostics.log(
                DiagnosticLevel.ERROR, category, operation, summary,
                pluginId = pluginId, pluginVersion = pluginVersion, reportId = reportId,
            )
        }
        return ImportOutcome(
            success = false,
            message = summary,
            pluginId = pluginId,
            technicalDetail = detail,
            reportId = reportId,
        )
    }

    private fun wrapOperationFailure(
        operation: String,
        error: Throwable,
        pluginId: String? = null,
        pluginVersion: String? = null,
    ): PluginOperationException {
        if (error is PluginOperationException) return error
        val summary = ExceptionFormatter.summary(error)
        val reportId = Diagnostics.newReportId("err")
        val detail = buildTechnicalDetail(summary, operation, pluginId, pluginVersion, error, reportId)
        Diagnostics.error("plugin", operation, summary, error, pluginId, pluginVersion, reportId)
        return PluginOperationException(summary, reportId, detail, error)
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
                    ?: return@synchronized reject("plugin.uninstall", "内核尚未就绪，请稍后再试")
                val manifest = ready.kernel.manifest(pluginId)
                    ?: return@synchronized reject("plugin.uninstall", "插件 $pluginId 未安装")
                if (manifest.engine != "dex") {
                    return@synchronized reject(
                        "plugin.uninstall",
                        "内置插件不能从控制台卸载",
                        pluginId = pluginId,
                        pluginVersion = manifest.version,
                    )
                }

                val subtree = ready.kernel.subtreeOf(pluginId)
                val removed = ready.kernel.uninstall(pluginId)
                if (!removed) {
                    return@synchronized reject(
                        "plugin.uninstall",
                        "内核拒绝卸载 $pluginId",
                        pluginId = pluginId,
                        pluginVersion = manifest.version,
                    )
                }
                subtree.forEach { id ->
                    installedLoader?.unload(id)
                    runCatching { installerFor(context).uninstall(id) }
                    runCatching { pluginDataDirFor(context, id).deleteRecursively() }
                    setPluginDisabledFlag(context, id, false)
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

    /** 备份导入恢复启停状态后，重新把持久化记录同步到已安装插件并刷新 UI。 */
    fun applyImportedDisabledState(context: Context) {
        synchronized(operationLock) {
            val ready = mutableState.value as? State.Ready ?: return
            val disabled = disabledPluginIds(context)
            ready.kernel.installed().forEach { manifest ->
                val shouldEnable = manifest.id !in disabled
                if (ready.kernel.isEnabled(manifest.id) != shouldEnable) {
                    ready.kernel.setEnabled(manifest.id, shouldEnable)
                }
            }
            revision += 1
            mutableState.value = State.Ready(ready.kernel, revision, startupWarnings)
        }
    }

    /**
     * 启用/停用插件并持久化。停用后内核立即隐藏其源、扩展点绑定与 HOST 入口，
     * 重启后仍保持停用；启用后恢复。与导入/卸载共用 operationLock 串行化。
     */
    suspend fun setPluginEnabled(
        context: Context,
        pluginId: String,
        enabled: Boolean,
    ): ImportOutcome = withContext(Dispatchers.IO) {
        synchronized(operationLock) {
            val ready = mutableState.value as? State.Ready
                ?: return@synchronized reject("plugin.set-enabled", "内核尚未就绪，请稍后再试")
            val manifest = ready.kernel.manifest(pluginId)
                ?: return@synchronized reject("plugin.set-enabled", "插件 $pluginId 未安装")
            if (!ready.kernel.setEnabled(pluginId, enabled)) {
                return@synchronized reject(
                    "plugin.set-enabled",
                    "无法切换 ${manifest.name} 的启用状态",
                    pluginId = pluginId,
                    pluginVersion = manifest.version,
                )
            }
            setPluginDisabledFlag(context, pluginId, !enabled)
            revision += 1
            mutableState.value = State.Ready(ready.kernel, revision, startupWarnings)
            val verb = if (enabled) "已启用" else "已停用"
            Log.i("DockBox/Plugin", "$verb $pluginId")
            ImportOutcome(true, "$verb ${manifest.name} v${manifest.version}", pluginId)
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
            Diagnostics.error(
                "plugin",
                "retry-install",
                updated,
                pluginId = failure.pluginId,
            )
        }
        return warnings
    }

    private fun installerFor(context: Context): PluginInstaller = PluginInstaller(
        pluginRoot = pluginRoot(context),
        logger = { Log.i("DockBox/Import", it) },
    )

    private fun pluginDataDirFor(context: Context, pluginId: String): File =
        File(context.filesDir, "plugin-data/${sanitizeId(pluginId)}")

    private fun sanitizeId(id: String): String =
        id.replace(Regex("[^A-Za-z0-9._-]"), "_")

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

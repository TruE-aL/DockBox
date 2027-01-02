package com.sasa.box.diagnostics

import android.content.Context
import android.net.Uri
import android.os.Build
import android.util.Log
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.sasa.box.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * 诊断日志门面。
 *
 * 普通日志后台串行写入应用私有目录 `files/diagnostics/`，同时镜像 logcat；
 * 崩溃日志使用独立的同步写入路径，确保进程被杀前落盘。
 * 日志系统自身的任何失败都不会向外抛出。
 */
object Diagnostics {

    private const val TAG = "DockBox/Diag"
    private const val PREFS = "dockbox_diagnostics"
    private const val KEY_ACK_CRASH_TS = "ack_crash_ts"
    private const val CRASH_FILE = "crashes.log"

    private val gson: Gson = GsonBuilder().disableHtmlEscaping().create()

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var store: DiagnosticLogStore? = null

    @Volatile
    private var environment: DiagnosticEnvironment = DiagnosticEnvironment()

    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "dockbox-diagnostics").apply { isDaemon = true }
    }
    private val reportSeq = AtomicLong(0L)
    private val crashWriting = AtomicBoolean(false)
    private val crashFileLock = Any()

    private val _pendingCrash = MutableStateFlow<DiagnosticEntry?>(null)
    val pendingCrash: StateFlow<DiagnosticEntry?> = _pendingCrash.asStateFlow()

    fun init(context: Context) {
        synchronized(this) {
            if (store != null) return
            val app = context.applicationContext ?: context
            appContext = app
            val dir = File(app.filesDir, "diagnostics").apply { mkdirs() }
            val created = DiagnosticLogStore(dir)
            created.cleanupExpired()
            store = created
            refreshEnvironment()
            refreshPendingCrash(app)
        }
    }

    fun updateKernelVersion(version: String) {
        if (version.isNotBlank()) {
            environment = environment.copy(kernelVersion = version)
        }
    }

    fun environmentSnapshot(): DiagnosticEnvironment = environment

    fun newReportId(prefix: String = "r"): String {
        val seq = reportSeq.incrementAndGet().toString().padStart(4, '0')
        val suffix = Integer.toHexString((Math.random() * 0xFFFF).toInt()).padStart(4, '0')
        return "$prefix-${System.currentTimeMillis()}-$seq$suffix"
    }

    fun log(
        level: DiagnosticLevel,
        category: String,
        operation: String,
        message: String,
        throwable: Throwable? = null,
        pluginId: String? = null,
        pluginVersion: String? = null,
        reportId: String? = null,
    ): String {
        val id = reportId ?: newReportId()
        val entry = buildEntry(level, category, operation, message, throwable, pluginId, pluginVersion, id)
        val line = runCatching { gson.toJson(entry) }.getOrNull()
        val currentStore = store
        if (line != null && currentStore != null) {
            runCatching { executor.execute { currentStore.append(line) } }
        }
        mirrorToLogcat(entry)
        return id
    }

    fun error(
        category: String,
        operation: String,
        message: String,
        throwable: Throwable? = null,
        pluginId: String? = null,
        pluginVersion: String? = null,
        reportId: String? = null,
    ): String = log(
        DiagnosticLevel.ERROR, category, operation, message, throwable, pluginId, pluginVersion, reportId,
    )

    fun warn(
        category: String,
        operation: String,
        message: String,
        throwable: Throwable? = null,
        pluginId: String? = null,
        pluginVersion: String? = null,
        reportId: String? = null,
    ): String = log(
        DiagnosticLevel.WARN, category, operation, message, throwable, pluginId, pluginVersion, reportId,
    )

    /**
     * 崩溃路径：同步写入 `crashes.log`。
     * 不使用 executor/协程，避免进程退出前任务丢失；自身异常全部包裹。
     */
    fun crashSync(thread: Thread, throwable: Throwable) {
        if (!crashWriting.compareAndSet(false, true)) return
        try {
            val context = appContext ?: return
            val dir = store?.dir ?: File(context.filesDir, "diagnostics").apply { mkdirs() }
            val id = "crash-${System.currentTimeMillis()}-${thread.id}"
            val entry = buildEntry(
                level = DiagnosticLevel.ERROR,
                category = "crash",
                operation = "uncaught-exception",
                message = "未捕获异常（线程 ${thread.name}）：${ExceptionFormatter.summary(throwable)}",
                throwable = throwable,
                pluginId = null,
                pluginVersion = null,
                reportId = id,
                threadName = thread.name,
                now = System.currentTimeMillis(),
            )
            val line = gson.toJson(entry)
            synchronized(crashFileLock) {
                File(dir, CRASH_FILE).appendText(line + "\n", Charsets.UTF_8)
            }
            _pendingCrash.value = entry
            mirrorToLogcat(entry)
        } catch (_: Throwable) {
            // 崩溃日志自身失败绝不能形成崩溃循环
        } finally {
            crashWriting.set(false)
        }
    }

    /** 最近日志（含崩溃记录），时间倒序。 */
    fun entries(limit: Int = 400): List<DiagnosticEntry> {
        val currentStore = store ?: return emptyList()
        val result = ArrayList<DiagnosticEntry>()
        currentStore.readLines().forEach { line ->
            runCatching { gson.fromJson(line, DiagnosticEntry::class.java) }.getOrNull()?.let { result += it }
        }
        val context = appContext
        if (context != null) {
            val crashFile = File(currentStore.dir, CRASH_FILE)
            if (crashFile.isFile) {
                runCatching {
                    crashFile.forEachLine(Charsets.UTF_8) { line ->
                        if (line.isNotBlank()) {
                            runCatching { gson.fromJson(line, DiagnosticEntry::class.java) }
                                .getOrNull()?.let { result += it }
                        }
                    }
                }
            }
        }
        return result.sortedByDescending { it.timestampMs }.take(limit.coerceAtLeast(0))
    }

    fun acknowledgeCrash() {
        val context = appContext ?: return
        val entry = _pendingCrash.value
        if (entry != null) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putLong(KEY_ACK_CRASH_TS, maxOf(entry.timestampMs, lastAck(context)))
                .apply()
        }
        _pendingCrash.value = null
    }

    fun clear() {
        synchronized(this) {
            runCatching { store?.clear() }
            val context = appContext
            if (context != null && store != null) {
                runCatching { File(store!!.dir, CRASH_FILE).delete() }
                context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit()
                    .remove(KEY_ACK_CRASH_TS)
                    .apply()
            }
            _pendingCrash.value = null
        }
    }

    fun exportText(): String = DiagnosticExporter.buildText(
        entries = entries(limit = MAX_EXPORT_ENTRIES),
        environment = environment,
        plugins = installedPluginSummaries(),
    )

    fun exportZipBytes(): ByteArray = DiagnosticExporter.buildZipBytes(
        entries = entries(limit = MAX_EXPORT_ENTRIES),
        environment = environment,
        plugins = installedPluginSummaries(),
    )

    suspend fun exportToUri(context: Context, uri: Uri, asZip: Boolean): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val bytes = if (asZip) exportZipBytes() else exportText().toByteArray(Charsets.UTF_8)
                context.contentResolver.openOutputStream(uri)?.use { output ->
                    output.write(bytes)
                } ?: error("无法打开导出文件")
            }.onFailure { error ->
                log(
                    DiagnosticLevel.ERROR,
                    "diagnostics",
                    "export",
                    "导出诊断日志失败",
                    error,
                )
            }
        }

    private fun buildEntry(
        level: DiagnosticLevel,
        category: String,
        operation: String,
        message: String,
        throwable: Throwable?,
        pluginId: String?,
        pluginVersion: String?,
        reportId: String,
        threadName: String = Thread.currentThread().name,
        now: Long = System.currentTimeMillis(),
    ): DiagnosticEntry {
        val env = environment
        return DiagnosticEntry(
            timestampMs = now,
            timestampUtc = ExceptionFormatter.utcTimestamp(now),
            level = level,
            category = category,
            operation = operation,
            thread = threadName,
            message = ExceptionFormatter.safeMessage(message),
            throwable = ExceptionFormatter.formatThrowable(throwable),
            reportId = reportId,
            appVersion = env.appVersion,
            appVersionCode = env.appVersionCode,
            androidApi = env.androidApi,
            abis = env.abis,
            kernelVersion = env.kernelVersion,
            pluginId = pluginId,
            pluginVersion = pluginVersion,
        )
    }

    private fun mirrorToLogcat(entry: DiagnosticEntry) {
        runCatching {
            val priority = when (entry.level) {
                DiagnosticLevel.DEBUG -> Log.DEBUG
                DiagnosticLevel.INFO -> Log.INFO
                DiagnosticLevel.WARN -> Log.WARN
                DiagnosticLevel.ERROR -> Log.ERROR
            }
            val text = buildString {
                append("[${entry.reportId}] ${entry.category}/${entry.operation}: ${entry.message}")
                if (!entry.pluginId.isNullOrBlank()) append(" (plugin=${entry.pluginId} v${entry.pluginVersion ?: "?"})")
                entry.throwable?.takeIf { it.isNotBlank() }?.let {
                    append("\n")
                    append(it)
                }
            }
            Log.println(priority, TAG, text)
        }
    }

    private fun refreshEnvironment() {
        val abis = runCatching { Build.SUPPORTED_ABIS.joinToString(",") }.getOrDefault("")
        environment = DiagnosticEnvironment(
            appVersion = BuildConfig.VERSION_NAME,
            appVersionCode = BuildConfig.VERSION_CODE,
            androidApi = runCatching { Build.VERSION.SDK_INT }.getOrDefault(0),
            abis = abis,
            kernelVersion = environment.kernelVersion,
        )
    }

    private fun refreshPendingCrash(context: Context) {
        val currentStore = store ?: return
        val crashFile = File(currentStore.dir, CRASH_FILE)
        if (!crashFile.isFile) {
            _pendingCrash.value = null
            return
        }
        val ack = lastAck(context)
        var newest: DiagnosticEntry? = null
        runCatching {
            crashFile.forEachLine(Charsets.UTF_8) { line ->
                if (line.isNotBlank()) {
                    runCatching { gson.fromJson(line, DiagnosticEntry::class.java) }.getOrNull()?.let { entry ->
                        if (entry.category == "crash" && entry.timestampMs > ack) {
                            if (newest == null || entry.timestampMs > newest!!.timestampMs) newest = entry
                        }
                    }
                }
            }
        }
        _pendingCrash.value = newest
    }

    private fun lastAck(context: Context): Long =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(KEY_ACK_CRASH_TS, 0L)

    private fun installedPluginSummaries(): List<String> = runCatching {
        com.sasa.box.plugin.PluginBootstrap.kernel()?.installed()
            ?.map { "${it.id} v${it.version}" }
            .orEmpty()
    }.getOrDefault(emptyList())

    private const val MAX_EXPORT_ENTRIES = 2000
}

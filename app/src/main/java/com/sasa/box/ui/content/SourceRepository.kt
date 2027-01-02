package com.sasa.box.ui.content

import android.content.Context
import android.net.Uri
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.sasa.box.download.OfflineAwareContentSource
import com.sasa.box.diagnostics.Diagnostics
import com.sasa.box.diagnostics.ExceptionFormatter
import com.sasa.box.kernel.SasaKernel
import com.sasa.box.kernel.model.ContentType
import com.sasa.box.kernel.plugin.HostPlugin
import com.sasa.box.kernel.security.EncryptedTextFile
import com.sasa.box.kernel.security.SecretBox
import com.sasa.box.kernel.source.ContentSource
import com.sasa.box.kernel.source.SourceFactory
import com.sasa.box.network.CleartextAllowlist
import com.sasa.box.network.CleartextDomains
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * 内容源的导入、持久化与恢复。
 *
 * 源本身的解析仍交给各 HOST 插件注册的 [SourceFactory]：
 * - mihon  → 选源 APK，原样走 DexClassLoader
 * - legado → 选书源 JSON，走规则引擎
 * - hipy   → 填源地址，走 Chaquopy 运行时
 *
 * 这里只负责：
 * 1. 把导入的原始配置存到文件，重启后重新交给对应工厂创建
 * 2. 把创建出来的源注册进内核
 * 3. 记录用户移除过的源，避免重启后又被恢复
 * 4. 通过 [revision] 通知 UI 刷新
 */
object SourceRepository {

    data class Outcome(
        val ok: Boolean,
        val message: String,
        val count: Int = 0,
    )

    private data class StoredRecord(
        val hostId: String? = null,
        val engine: String? = null,
        val configFile: String? = null,
    )

    private const val PREFS = "dockbox_sources"
    private const val KEY_RECORDS = "records"
    private const val KEY_DISABLED = "disabled"
    private const val DOWNLOAD_UA =
        "Mozilla/5.0 (Linux; Android 15) DockBox/0.1 SourceImporter"

    private val gson = Gson()

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var kernel: SasaKernel? = null

    private val _revision = MutableStateFlow(0L)
    val revision: StateFlow<Long> = _revision.asStateFlow()

    /** 内核就绪后绑定一次，随后在后台恢复已保存的源。 */
    fun bind(context: Context, kernel: SasaKernel) {
        appContext = context.applicationContext
        this.kernel = kernel
        Thread({
            runBlocking(Dispatchers.IO) { restoreAll() }
        }, "dockbox-source-restore").start()
    }

    /** 某个 HOST 插件注册的源工厂，UI 按 engine 选择导入方式。 */
    fun factoriesOf(hostId: String): List<SourceFactory> =
        (kernel?.plugin(hostId) as? HostPlugin)?.sourceFactories.orEmpty()

    fun sourcesOf(type: ContentType): List<ContentSource> {
        val current = kernel ?: return emptyList()
        val ctx = appContext
        val raw = current.sourcesOf(type)
        return if (ctx == null) raw else raw.map { OfflineAwareContentSource(it, ctx, current) }
    }

    /** 所有已注册源（跨内容类型，聚合搜索用）。 */
    fun allSources(): List<ContentSource> {
        val current = kernel ?: return emptyList()
        val ctx = appContext
        val raw = ContentType.entries
            .flatMap { type -> current.sourcesOf(type) }
            .distinctBy { it.id }
        return if (ctx == null) raw else raw.map { OfflineAwareContentSource(it, ctx, current) }
    }

    /** 按 id 取已包装离线缓存的源（聚合页打开书架/历史条目时使用）。 */
    fun sourceById(sourceId: String): ContentSource? {
        val current = kernel ?: return null
        val ctx = appContext
        val raw = current.source(sourceId) ?: return null
        return if (ctx == null) raw else OfflineAwareContentSource(raw, ctx, current)
    }

    /**
     * 以原始配置导入源。raw 的格式由 engine 决定：
     * mihon 为 APK 路径，legado 为 JSON 文本，hipy 为源地址 / 内联代码。
     */
    suspend fun importRaw(hostId: String, engine: String, raw: String): Outcome =
        withContext(Dispatchers.IO) {
            val currentKernel = kernel ?: return@withContext Outcome(false, "内核尚未就绪")
            val context = appContext ?: return@withContext Outcome(false, "内核尚未就绪")
            val factory = factoriesOf(hostId).firstOrNull { it.engine == engine }
                ?: return@withContext Outcome(false, "该插件没有注册 $engine 源工厂")

            // 明文 HTTP 域名检测：必须先经用户在「通用 → HTTP 明文白名单」确认
            val httpDomains = if (engine == "mihon" && File(raw).isFile) {
                CleartextDomains.httpDomainsInFile(File(raw))
            } else {
                CleartextDomains.httpDomainsInText(raw)
            }
            if (httpDomains.isNotEmpty()) {
                val blocked = CleartextAllowlist.noteDomains(httpDomains)
                if (blocked.isNotEmpty()) {
                    return@withContext Outcome(
                        false,
                        "源使用明文 HTTP 域名（${blocked.joinToString()}），请先到「通用 → HTTP 明文白名单」确认允许后重试",
                    )
                }
            }

            if (engine == "mihon" && !File(raw).isFile) {
                val missing = "Mihon 扩展 APK 不存在：${File(raw).name}"
                Diagnostics.error(
                    "source",
                    "import",
                    "源工厂 $engine 解析失败（host=$hostId）：$missing",
                    pluginId = hostId,
                )
                return@withContext Outcome(false, "导入失败：$missing")
            }
            val created = runCatching { factory.createAll(raw) }.getOrElse { error ->
                if (error is CancellationException) throw error
                val summary = ExceptionFormatter.summary(error)
                Diagnostics.error(
                    "source",
                    "import",
                    "源工厂 $engine 解析失败（host=$hostId raw=${rawHint(engine, raw)}）：$summary",
                    error,
                    pluginId = hostId,
                )
                val detail = error.message?.takeIf { it.isNotBlank() } ?: summary
                return@withContext Outcome(
                    false,
                    "导入失败：$detail${if (detail != summary) "（$summary）" else ""}",
                )
            }
            if (created.isEmpty()) {
                val hint = rawHint(engine, raw)
                val message = "没有解析到有效的内容源（$engine：$hint）"
                Diagnostics.error(
                    "source",
                    "import",
                    "源工厂 $engine 未返回任何内容源（host=$hostId raw=$hint）",
                    pluginId = hostId,
                )
                return@withContext Outcome(false, message)
            }

            created.forEach { currentKernel.registerSource(it, hostId) }
            val ids = created.map { it.id }.toSet()
            val configDir = File(context.filesDir, "source-configs").apply { mkdirs() }
            val configFile = File(configDir, "${UUID.randomUUID()}.cfg")
            runCatching { EncryptedTextFile(configFile, SecretBox) { msg ->
                Log.w("DockBox/SourceRepo", msg)
            }.write(raw) }
            updatePrefs { records, disabled ->
                val newRecord = StoredRecord(
                    hostId = hostId,
                    engine = engine,
                    configFile = configFile.absolutePath,
                )
                (records + newRecord) to (disabled - ids)
            }
            _revision.value += 1
            Outcome(true, "已导入 ${created.size} 个源", created.size)
        }

    /** 从 SAF Uri 导入：mihon 复制 APK 到私有目录，其余按文本读取。 */
    suspend fun importFromUri(
        hostId: String,
        engine: String,
        uri: Uri,
        displayName: String,
    ): Outcome = withContext(Dispatchers.IO) {
        val context = appContext ?: return@withContext Outcome(false, "内核尚未就绪")
        if (engine == "mihon") {
            val dir = File(context.filesDir, "mihon-sources").apply { mkdirs() }
            val safeName = displayName.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val target = File(dir, "${System.currentTimeMillis()}-$safeName")
            val copied = runCatching {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    target.outputStream().use { output -> input.copyTo(output) }
                    true
                } ?: false
            }.getOrDefault(false)
            if (!copied) {
                runCatching { target.delete() }
                return@withContext Outcome(false, "读取所选 APK 失败")
            }
            importRaw(hostId, engine, target.absolutePath)
        } else {
            val text = runCatching {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    input.bufferedReader(Charsets.UTF_8).readText()
                }
            }.getOrNull()
            if (text.isNullOrBlank()) {
                return@withContext Outcome(false, "读取所选文件失败或文件为空")
            }
            importRaw(hostId, engine, text)
        }
    }

    /**
     * 从网络地址导入源。
     * - mihon：下载 APK 到私有目录，再按本地 APK 走 DexClassLoader
     * - 其他 engine：把 URL 作为原始配置交给对应工厂（legado 拉取订阅 JSON，hipy 作为源地址）
     */
    suspend fun importFromUrl(hostId: String, engine: String, url: String): Outcome =
        withContext(Dispatchers.IO) {
            val trimmed = url.trim()
            if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) {
                return@withContext Outcome(false, "请输入 http/https 开头的地址")
            }
            if (trimmed.startsWith("http://")) {
                val host = CleartextDomains.hostFromHttpUrl(trimmed)
                if (host != null) {
                    val blocked = CleartextAllowlist.noteDomains(listOf(host))
                    if (blocked.isNotEmpty()) {
                        return@withContext Outcome(
                            false,
                            "地址使用明文 HTTP（$host），请先到「通用 → HTTP 明文白名单」确认允许后重试",
                        )
                    }
                }
            }
            if (engine == "venera") {
                val text = runCatching { downloadText(trimmed) }.getOrElse { error ->
                    return@withContext Outcome(
                        false,
                        "下载失败：${error.message ?: error.javaClass.simpleName}",
                    )
                }
                return@withContext importRaw(hostId, "venera", text)
            }
            if (engine != "mihon") {
                return@withContext importRaw(hostId, engine, trimmed)
            }

            val context = appContext ?: return@withContext Outcome(false, "内核尚未就绪")
            val dir = File(context.filesDir, "mihon-sources").apply { mkdirs() }
            val target = File(dir, "${System.currentTimeMillis()}-${urlFileName(trimmed)}")

            val downloaded = runCatching {
                val request = Request.Builder()
                    .url(trimmed)
                    .header("User-Agent", DOWNLOAD_UA)
                    .build()
                httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) error("HTTP ${response.code}")
                    target.outputStream().use { output ->
                        response.body.byteStream().copyTo(output)
                    }
                }
                target.length() > 0L
            }.getOrElse { error ->
                runCatching { target.delete() }
                return@withContext Outcome(
                    false,
                    "下载失败：${error.message ?: error.javaClass.simpleName}",
                )
            }
            if (!downloaded) {
                runCatching { target.delete() }
                return@withContext Outcome(false, "下载失败：文件为空")
            }

            val outcome = importRaw(hostId, engine, target.absolutePath)
            if (!outcome.ok) runCatching { target.delete() }
            outcome
        }

    // ────────────────────────────────────────────────
    // 漫画源仓库（Mihon / Keiyoushi 扩展仓库）
    // ────────────────────────────────────────────────

    data class RemoteExtension(
        val name: String,
        val packageName: String,
        val lang: String,
        val version: String,
        val apkUrl: String,
        val sources: List<String> = emptyList(),
        val nsfw: Boolean = false,
        val engine: String = "mihon",
        val description: String = "",
    )

    data class RemoteExtensionRepo(
        val name: String,
        val entries: List<RemoteExtension>,
        val engine: String = "mihon",
    )

    /**
     * 拉取并解析 Mihon 扩展仓库索引。
     * 同时兼容新版 index.json（extensionList.extensions）与旧版 index.min.json 数组。
     */
    suspend fun fetchExtensionRepo(
        indexUrl: String,
        mirrorUrl: String? = null,
    ): Result<RemoteExtensionRepo> = withContext(Dispatchers.IO) {
        val candidates = listOfNotNull(indexUrl, mirrorUrl).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (candidates.isEmpty()) return@withContext Result.failure(IllegalArgumentException("仓库地址为空"))
        var lastError: Throwable? = null
        candidates.forEach { url ->
            val result = runCatching {
                val text = downloadText(url)
                parseExtensionRepo(text, url)
            }
            if (result.isSuccess) {
                val repo = result.getOrThrow()
                if (repo.entries.isNotEmpty()) return@withContext Result.success(repo)
                lastError = IllegalStateException("仓库里没有扩展（${repo.name}）")
            } else {
                lastError = result.exceptionOrNull()
            }
        }
        val error = lastError ?: IllegalStateException("仓库加载失败")
        Diagnostics.error(
            "source",
            "extension-repo",
            "加载扩展仓库失败：${ExceptionFormatter.summary(error)}",
            error,
        )
        Result.failure(error)
    }

    /** 从仓库条目下载源并导入对应工厂：Mihon 装 APK，Venera 装 JS 脚本。 */
    suspend fun importFromRepository(hostId: String, entry: RemoteExtension): Outcome =
        withContext(Dispatchers.IO) {
            if (entry.engine == "venera") {
                val script = runCatching { downloadText(entry.apkUrl) }.getOrElse { error ->
                    Diagnostics.error(
                        "source",
                        "repo-download",
                        "下载 ${entry.name} 失败：${ExceptionFormatter.summary(error)}",
                        error,
                        pluginId = hostId,
                    )
                    return@withContext Outcome(
                        false,
                        "下载失败：${ExceptionFormatter.summary(error)}",
                    )
                }
                val outcome = importRaw(hostId, "venera", script)
                return@withContext if (outcome.ok) {
                    Outcome(true, "已安装 ${entry.name}（${outcome.count} 个源）", outcome.count)
                } else {
                    outcome
                }
            }
            val context = appContext ?: return@withContext Outcome(false, "内核尚未就绪")
            val dir = File(context.filesDir, "mihon-sources").apply { mkdirs() }
            val target = File(dir, "${System.currentTimeMillis()}-${urlFileName(entry.apkUrl)}")
            val downloaded = runCatching {
                val request = Request.Builder()
                    .url(entry.apkUrl)
                    .header("User-Agent", DOWNLOAD_UA)
                    .build()
                httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) error("HTTP ${response.code}")
                    target.outputStream().use { output -> response.body.byteStream().copyTo(output) }
                }
                target.length() > 0L
            }.getOrElse { error ->
                runCatching { target.delete() }
                Diagnostics.error(
                    "source",
                    "repo-download",
                    "下载 ${entry.name} 失败：${ExceptionFormatter.summary(error)}",
                    error,
                    pluginId = hostId,
                )
                return@withContext Outcome(false, "下载失败：${ExceptionFormatter.summary(error)}")
            }
            if (!downloaded) {
                runCatching { target.delete() }
                return@withContext Outcome(false, "下载失败：文件为空")
            }
            val outcome = importRaw(hostId, "mihon", target.absolutePath)
            if (outcome.ok) {
                if (outcome.count > 0) {
                    Outcome(true, "已安装 ${entry.name}（${outcome.count} 个源）", outcome.count)
                } else {
                    Outcome(false, outcome.message)
                }
            } else {
                runCatching { target.delete() }
                outcome
            }
        }

    private fun downloadText(url: String): String {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", DOWNLOAD_UA)
            .build()
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("HTTP ${response.code}")
            return response.body.string()
        }
    }

    private fun parseExtensionRepo(text: String, indexUrl: String): RemoteExtensionRepo {
        val root = com.google.gson.JsonParser.parseString(text)
        if (root.isJsonObject) {
            val obj = root.asJsonObject
            val list = obj.getAsJsonObject("extensionList")?.getAsJsonArray("extensions")
                ?: error("无法识别的仓库格式")
            val entries = list.mapNotNull { element ->
                val item = element.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
                val resources = item.getAsJsonObject("resources")
                val apkUrl = resources?.get("apkUrl")?.takeIf { it.isJsonPrimitive }?.asString
                    ?: return@mapNotNull null
                val sourceList = item.getAsJsonArray("sources")?.mapNotNull { src ->
                    src.takeIf { it.isJsonObject }?.asJsonObject
                        ?.get("language")?.takeIf { it.isJsonPrimitive }?.asString
                }.orEmpty()
                val sourceNames = item.getAsJsonArray("sources")?.mapNotNull { src ->
                    src.takeIf { it.isJsonObject }?.asJsonObject
                        ?.get("name")?.takeIf { it.isJsonPrimitive }?.asString
                }.orEmpty()
                val warning = item.get("contentWarning")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()
                RemoteExtension(
                    name = item.get("name")?.takeIf { it.isJsonPrimitive }?.asString ?: "未命名扩展",
                    packageName = item.get("packageName")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty(),
                    lang = sourceList.filter { it.isNotBlank() }.distinct().joinToString(","),
                    version = item.get("versionName")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty(),
                    apkUrl = apkUrl,
                    sources = sourceNames.filter { it.isNotBlank() },
                    nsfw = warning.contains("NSFW", ignoreCase = true),
                )
            }
            return RemoteExtensionRepo(
                name = obj.get("name")?.takeIf { it.isJsonPrimitive }?.asString ?: "扩展仓库",
                entries = entries,
                engine = "mihon",
            )
        }
        if (root.isJsonArray) {
            val baseDir = indexUrl.substringBeforeLast('/', "") + "/"
            val array = root.asJsonArray
            val isVeneraRepo = array.any { element ->
                val item = element.takeIf { it.isJsonObject }?.asJsonObject ?: return@any false
                item.has("fileName") || (item.has("key") && !item.has("pkg") && !item.has("apk"))
            }
            if (isVeneraRepo) {
                val entries = array.mapNotNull { element ->
                    val item = element.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
                    val fileName = item.get("fileName")?.takeIf { it.isJsonPrimitive }?.asString
                        ?: return@mapNotNull null
                    val key = item.get("key")?.takeIf { it.isJsonPrimitive }?.asString
                        ?.takeIf { it.isNotBlank() }
                        ?: fileName.removeSuffix(".js")
                    val downloadUrl = if (fileName.startsWith("http://") || fileName.startsWith("https://")) {
                        fileName
                    } else {
                        baseDir + fileName
                    }
                    RemoteExtension(
                        name = item.get("name")?.takeIf { it.isJsonPrimitive }?.asString ?: key,
                        packageName = key,
                        lang = "Venera",
                        version = item.get("version")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty(),
                        apkUrl = downloadUrl,
                        sources = emptyList(),
                        nsfw = false,
                        engine = "venera",
                        description = item.get("description")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty(),
                    )
                }
                val host = runCatching { java.net.URI(indexUrl).host }.getOrNull() ?: "Venera 源仓库"
                val repoName = if (indexUrl.contains("venera-configs", ignoreCase = true)) {
                    "Venera 官方源仓库"
                } else {
                    host
                }
                return RemoteExtensionRepo(name = repoName, entries = entries, engine = "venera")
            }
            val entries = array.mapNotNull { element ->
                val item = element.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
                val apkField = item.get("apk")?.takeIf { it.isJsonPrimitive }?.asString ?: return@mapNotNull null
                val apkUrl = when {
                    apkField.startsWith("http://") || apkField.startsWith("https://") -> apkField
                    else -> baseDir + apkField
                }
                val sourceNames = item.getAsJsonArray("sources")?.mapNotNull { src ->
                    src.takeIf { it.isJsonObject }?.asJsonObject
                        ?.get("name")?.takeIf { it.isJsonPrimitive }?.asString
                }.orEmpty()
                RemoteExtension(
                    name = item.get("name")?.takeIf { it.isJsonPrimitive }?.asString
                        ?.removePrefix("Tachiyomi: ")
                        ?: "未命名扩展",
                    packageName = item.get("pkg")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty(),
                    lang = item.get("lang")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty(),
                    version = item.get("version")?.takeIf { it.isJsonPrimitive }?.asString.orEmpty(),
                    apkUrl = apkUrl,
                    sources = sourceNames.filter { it.isNotBlank() },
                    nsfw = runCatching {
                        item.get("nsfw")?.takeIf { it.isJsonPrimitive }?.asInt == 1
                    }.getOrDefault(false),
                )
            }
            val host = runCatching { java.net.URI(indexUrl).host }.getOrNull() ?: "扩展仓库"
            return RemoteExtensionRepo(name = host, entries = entries)
        }
        error("无法识别的仓库格式")
    }

    private fun rawHint(engine: String, raw: String): String =
        if (engine == "mihon") File(raw).name else raw.take(120)

    private fun urlFileName(url: String): String {
        val raw = runCatching { java.net.URI(url).path }.getOrNull()
            ?.substringAfterLast('/')
            ?.takeIf { it.isNotBlank() }
            ?: "source.apk"
        val safe = raw.replace(Regex("[^A-Za-z0-9._-]"), "_")
        return if (safe.endsWith(".apk", ignoreCase = true)) safe else "$safe.apk"
    }

    /** 备份恢复后重新读取源配置并注册到内核（不重启进程）。 */
    suspend fun reloadFromPrefs() = withContext(Dispatchers.IO) {
        if (kernel == null) return@withContext
        restoreAll()
        _revision.value += 1
    }

    /** 从内核移除并记录，重启后不再恢复。 */
    fun remove(sourceId: String) {
        kernel?.removeSource(sourceId)
        updatePrefs { records, disabled -> records to (disabled + sourceId) }
        _revision.value += 1
    }

    private suspend fun restoreAll() {
        if (kernel == null) return
        val (records, disabled) = loadPrefs()
        records.forEach { record -> restoreRecord(record, disabled) }
        _revision.value += 1
    }

    /**
     * 外部 HOST 插件安装/导入后，恢复该宿主之前保存的源配置。
     * 启动时 restoreAll 已覆盖全部宿主；这里用于运行中热安装 HOST 的场景。
     */
    suspend fun onHostInstalled(hostId: String) = withContext(Dispatchers.IO) {
        if (kernel == null) return@withContext
        val (records, disabled) = loadPrefs()
        records.filter { it.hostId == hostId }.forEach { record ->
            restoreRecord(record, disabled)
        }
        _revision.value += 1
    }

    private suspend fun restoreRecord(record: StoredRecord, disabled: Set<String>) {
        val currentKernel = kernel ?: return
        val hostId = record.hostId ?: return
        val engine = record.engine ?: return
        val configPath = record.configFile ?: return
        val factory = factoriesOf(hostId).firstOrNull { it.engine == engine } ?: return
        val configFile = File(configPath)
        if (!configFile.isFile) return
        val raw = runCatching {
            EncryptedTextFile(configFile, SecretBox) { msg ->
                Log.w("DockBox/SourceRepo", msg)
            }.read()
        }.onFailure { error ->
            Diagnostics.error(
                "source",
                "restore-read",
                "读取源配置失败：${ExceptionFormatter.summary(error)}",
                error,
                pluginId = hostId,
            )
        }.getOrNull() ?: return
        val created = runCatching { factory.createAll(raw) }.onFailure { error ->
            if (error is CancellationException) throw error
            Diagnostics.error(
                "source",
                "restore-create",
                "恢复源失败：${ExceptionFormatter.summary(error)}",
                error,
                pluginId = hostId,
            )
        }.getOrNull().orEmpty()
        created.forEach { source ->
            if (source.id !in disabled) currentKernel.registerSource(source, hostId)
        }
    }

    // ────────────────────────────────────────────────
    // 持久化
    // ────────────────────────────────────────────────

    private fun loadPrefs(): Pair<List<StoredRecord>, Set<String>> {
        val context = appContext ?: return emptyList<StoredRecord>() to emptySet()
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

        val rawRecords: List<StoredRecord> = runCatching {
            gson.fromJson<List<StoredRecord>>(
                prefs.getString(KEY_RECORDS, null),
                object : TypeToken<List<StoredRecord>>() {}.type,
            )
        }.getOrNull().orEmpty()

        val records = rawRecords.mapNotNull { record ->
            val hostId = record.hostId ?: return@mapNotNull null
            val engine = record.engine ?: return@mapNotNull null
            val configFile = record.configFile ?: return@mapNotNull null
            StoredRecord(hostId = hostId, engine = engine, configFile = configFile)
        }

        val disabled: Set<String> = runCatching {
            gson.fromJson<Set<String>>(
                prefs.getString(KEY_DISABLED, null),
                object : TypeToken<Set<String>>() {}.type,
            )
        }.getOrNull().orEmpty()

        return records to disabled
    }

    private fun updatePrefs(
        transform: (List<StoredRecord>, Set<String>) -> Pair<List<StoredRecord>, Set<String>>,
    ) {
        val context = appContext ?: return
        val (currentRecords, currentDisabled) = loadPrefs()
        val (records, disabled) = transform(currentRecords, currentDisabled)
        // 同步落盘：源配置导入后用户可能立刻退出/强杀进程，异步 apply 可能丢失记录导致重启后无法恢复
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_RECORDS, gson.toJson(records))
            .putString(KEY_DISABLED, gson.toJson(disabled))
            .commit()
    }
}

/**
 * 源调用失败分级：Venera 的请求级失败（网络超时/连接关闭，可重试）记 WARN 并提示重试；
 * 其余引擎/解析级失败记 ERROR。插件侧通过 VeneraRequestException 类型传递标记。
 */
object SourceErrors {

    fun isRetryableRequest(throwable: Throwable?): Boolean {
        var current = throwable
        var depth = 0
        while (current != null && depth++ < 8) {
            val name = current.javaClass.simpleName
            if (name == "VeneraRequestException") return true
            current = current.cause
        }
        return false
    }

    fun userMessage(throwable: Throwable?): String {
        val summary = ExceptionFormatter.summary(throwable)
        return if (isRetryableRequest(throwable)) "网络请求失败，请重试：$summary" else summary
    }

    fun logFailure(
        operation: String,
        message: String,
        throwable: Throwable,
        pluginId: String? = null,
        category: String = "source",
    ) {
        if (isRetryableRequest(throwable)) {
            Diagnostics.warn(category, operation, message, throwable, pluginId = pluginId)
        } else {
            Diagnostics.error(category, operation, message, throwable, pluginId = pluginId)
        }
    }
}

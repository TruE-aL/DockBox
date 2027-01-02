package com.sasa.box.backup

import android.content.Context
import android.net.Uri
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonParser
import com.sasa.box.BuildConfig
import com.sasa.box.R
import com.sasa.box.kernel.model.ContentType
import com.sasa.box.library.LibraryStore
import com.sasa.box.market.MarketSettings
import com.sasa.box.network.CleartextAllowlist
import com.sasa.box.plugin.PluginBootstrap
import com.sasa.box.ui.content.SourceRepository
import com.sasa.box.ui.theme.UiSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * `.dockbox-backup` 导出 / 导入（Android 侧装配）。
 *
 * 明确不导出：签名私钥、Cookie / 登录态明文、插件包本体。源配置以当前设备 Keystore
 * 加密后的密文原样导出，换机后通常不可解密，需要重新登录/导入源；插件仅恢复启停状态。
 */
object BackupManager {

    private val gson = Gson()
    private const val MAX_READ_BYTES = 128L * 1024 * 1024
    private const val PREFS_SOURCES = "dockbox_sources"
    private const val PREFS_PLUGIN_STATE = "dockbox_plugins_state"
    private const val KEY_DISABLED_PLUGINS = "disabled_plugin_ids"
    private const val PREFS_TRUST = "dockbox_plugin_trust"
    private const val KEY_TRUST_PREFIX = "key:"

    data class Summary(
        val createdAt: String,
        val shelfCount: Int,
        val historyCount: Int,
        val progressCount: Int,
        val sourceConfigCount: Int,
        val pluginCount: Int,
        val disabledPluginCount: Int,
        val indexCount: Int,
        val trustCount: Int,
    )

    private inline fun <T> runCatchingCancellable(block: () -> T): Result<T> =
        runCatching(block).onFailure { if (it is CancellationException) throw it }

    suspend fun exportToUri(context: Context, uri: Uri): Result<Summary> =
        withContext(Dispatchers.IO) {
            runCatchingCancellable {
                LibraryStore.attach(context)
                val library = LibraryStore.exportBackup(context)
                val files = exportSourceFiles(context)
                val sourcePrefs = context.getSharedPreferences(PREFS_SOURCES, Context.MODE_PRIVATE)
                val kernel = PluginBootstrap.kernel()
                val disabledIds = context.getSharedPreferences(PREFS_PLUGIN_STATE, Context.MODE_PRIVATE)
                    .getStringSet(KEY_DISABLED_PLUGINS, emptySet())
                    ?.sorted()
                    .orEmpty()
                val pluginInfos = kernel?.installed().orEmpty().map { manifest ->
                    BackupPluginInfo(
                        id = manifest.id,
                        name = manifest.name,
                        version = manifest.version,
                        kind = manifest.kind.name,
                        engine = manifest.engine,
                        parentId = manifest.parentId,
                        extensionPointId = manifest.extensionPointId,
                        enabled = kernel?.isEnabled(manifest.id) == true,
                    )
                }
                val uiPrefs = context.getSharedPreferences("dockbox_ui", Context.MODE_PRIVATE)
                val trustPrefs = context.getSharedPreferences(PREFS_TRUST, Context.MODE_PRIVATE)
                val trust = trustPrefs.all.entries
                    .filter { it.key.startsWith(KEY_TRUST_PREFIX) }
                    .mapNotNull { (k, v) -> (v as? String)?.let { k.removePrefix(KEY_TRUST_PREFIX) to it } }
                    .toMap()
                val createdAt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
                    .apply { timeZone = TimeZone.getTimeZone("UTC") }
                    .format(Date())
                val bundle = BackupBundle(
                    manifest = BackupManifest(
                        format = BACKUP_FORMAT,
                        schemaVersion = BACKUP_SCHEMA_VERSION,
                        createdAt = createdAt,
                        appVersion = BuildConfig.VERSION_NAME,
                        librarySchemaVersion = library.schemaVersion,
                        sections = listOf(
                            "library", "source_configs", "plugins", "settings", "trust",
                        ),
                        note = "不包含私钥与 Cookie/登录态明文；源配置为本机 Keystore 加密密文，换机后需重新登录/导入源；插件包不随备份导出。",
                    ),
                    library = library,
                    sourceConfigs = BackupSourceConfigs(
                        recordsJson = sourcePrefs.getString("records", null),
                        disabledJson = sourcePrefs.getString("disabled", null),
                        files = files.keys.sorted(),
                    ),
                    plugins = BackupPlugins(disabledIds = disabledIds, manifests = pluginInfos),
                    settings = BackupSettings(
                        marketIndexUrls = MarketSettings.indexUrls(context),
                        dynamicColor = UiSettings.dynamicColor,
                        pureBlack = UiSettings.pureBlack,
                        edgeOnlyPageSwipe = UiSettings.edgeOnlyPageSwipe,
                        sidebarOrder = uiPrefs.getString("sidebar_order", null),
                        cleartextAllowedHosts = CleartextAllowlist.allowedHosts().sorted(),
                        themeSource = UiSettings.themeSource,
                        customAccent = UiSettings.customAccent,
                        density = UiSettings.density,
                        libraryLayout = UiSettings.libraryLayout,
                    ),
                    trust = trust,
                )
                val bytes = BackupArchive.write(bundle, files)
                context.contentResolver.openOutputStream(uri)?.use { output ->
                    output.write(bytes)
                } ?: error("无法打开导出文件")
                Summary(
                    createdAt = createdAt,
                    shelfCount = library.shelf.size,
                    historyCount = library.history.size,
                    progressCount = library.progress.size,
                    sourceConfigCount = files.size,
                    pluginCount = pluginInfos.size,
                    disabledPluginCount = disabledIds.size,
                    indexCount = bundle.settings.marketIndexUrls.size,
                    trustCount = trust.size,
                )
            }
        }

    suspend fun readFromUri(context: Context, uri: Uri): Result<BackupArchive.ParsedBackup> =
        withContext(Dispatchers.IO) {
            runCatchingCancellable {
                val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
                    val out = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(16 * 1024)
                    var total = 0L
                    while (true) {
                        val n = input.read(buffer)
                        if (n <= 0) break
                        total += n
                        if (total > MAX_READ_BYTES) error("备份文件超过大小上限")
                        out.write(buffer, 0, n)
                    }
                    out.toByteArray()
                } ?: error("无法读取所选备份文件")
                BackupArchive.read(bytes)
            }
        }

    suspend fun apply(
        context: Context,
        parsed: BackupArchive.ParsedBackup,
        mode: BackupImportMode,
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatchingCancellable {
            val bundle = parsed.bundle
            parsed.files.keys.forEach { relPath ->
                if (relPath.startsWith("/") || relPath.split('/').any { it == ".." }) {
                    error("备份包含非法文件路径：$relPath")
                }
                if (!relPath.startsWith("source-configs/") && !relPath.startsWith("mihon-sources/")) {
                    error("备份包含非法文件路径：$relPath")
                }
            }
            LibraryStore.attach(context)
            val root = context.filesDir
            val stamp = System.currentTimeMillis()
            val stagingRoot = File(root, ".restore-staging-$stamp")
            val backupRoot = File(root, ".restore-backup-$stamp")
            val sourceDirs = listOf("source-configs", "mihon-sources")

            // 快照现有配置，任一后续步骤失败时恢复，避免覆盖模式删除后中途失败丢数据
            val sourcePrefs = context.getSharedPreferences(PREFS_SOURCES, Context.MODE_PRIVATE)
            val existingRecords = sourcePrefs.getString("records", null)
            val existingDisabled = sourcePrefs.getString("disabled", null)
            val pluginState = context.getSharedPreferences(PREFS_PLUGIN_STATE, Context.MODE_PRIVATE)
            val existingDisabledPlugins = pluginState.getStringSet(KEY_DISABLED_PLUGINS, emptySet())
                ?.toSet().orEmpty()
            val trustPrefs = context.getSharedPreferences(PREFS_TRUST, Context.MODE_PRIVATE)
            val existingTrust = trustPrefs.all.entries
                .filter { it.key.startsWith(KEY_TRUST_PREFIX) }
                .mapNotNull { (k, v) -> (v as? String)?.let { k.removePrefix(KEY_TRUST_PREFIX) to it } }
                .toMap()
            val existingMarketIndexes = MarketSettings.indexUrls(context)
            val existingDynamicColor = UiSettings.dynamicColor
            val existingPureBlack = UiSettings.pureBlack
            val existingEdgeSwipe = UiSettings.edgeOnlyPageSwipe
            val existingThemeSource = UiSettings.themeSource
            val existingCustomAccent = UiSettings.customAccent
            val existingDensity = UiSettings.density
            val existingLibraryLayout = UiSettings.libraryLayout
            val uiPrefs = context.getSharedPreferences("dockbox_ui", Context.MODE_PRIVATE)
            val existingSidebarOrder = uiPrefs.getString("sidebar_order", null)
            val existingCleartextHosts = CleartextAllowlist.allowedHosts()

            val backedUpDirs = mutableSetOf<String>()
            val appliedNewDirs = mutableSetOf<String>()
            try {
                // 1. 先在临时目录完整合并/写入，确认所有文件可写后再替换现有目录
                stagingRoot.mkdirs()
                sourceDirs.forEach { dirName ->
                    val existing = File(root, dirName)
                    val staged = File(stagingRoot, dirName)
                    if (mode == BackupImportMode.MERGE && existing.isDirectory) {
                        if (!existing.copyRecursively(staged, overwrite = true)) {
                            error("复制现有配置目录失败：$dirName")
                        }
                    } else {
                        staged.mkdirs()
                    }
                }
                parsed.files.forEach { (relPath, bytes) ->
                    val target = File(stagingRoot, relPath)
                    target.parentFile?.mkdirs()
                    target.writeBytes(bytes)
                }

                // 2. 事务性替换目录：旧目录先改名备份，新目录就位失败则回滚
                sourceDirs.forEach { dirName ->
                    val target = File(root, dirName)
                    if (target.exists()) {
                        val backup = File(backupRoot, dirName)
                        backup.parentFile?.mkdirs()
                        if (!target.renameTo(backup)) error("无法备份现有目录 $dirName")
                        backedUpDirs += dirName
                    }
                    val staged = File(stagingRoot, dirName)
                    if (staged.exists()) {
                        if (!staged.renameTo(target)) error("无法应用恢复目录 $dirName")
                        appliedNewDirs += dirName
                    }
                }

                // 3. 更新 prefs/settings/trust（全部为同步写入）
                val recordsJson = when (mode) {
                    BackupImportMode.OVERWRITE -> bundle.sourceConfigs.recordsJson
                    BackupImportMode.MERGE -> mergeJsonArrays(existingRecords, bundle.sourceConfigs.recordsJson)
                }
                val disabledJson = when (mode) {
                    BackupImportMode.OVERWRITE -> bundle.sourceConfigs.disabledJson
                    BackupImportMode.MERGE -> mergeJsonSets(existingDisabled, bundle.sourceConfigs.disabledJson)
                }
                sourcePrefs.edit()
                    .apply {
                        if (recordsJson != null) putString("records", recordsJson) else remove("records")
                        if (disabledJson != null) putString("disabled", disabledJson) else remove("disabled")
                    }
                    .commit()

                val disabledPlugins = when (mode) {
                    BackupImportMode.OVERWRITE -> bundle.plugins.disabledIds.toSet()
                    BackupImportMode.MERGE -> existingDisabledPlugins + bundle.plugins.disabledIds
                }
                pluginState.edit().putStringSet(KEY_DISABLED_PLUGINS, disabledPlugins.toSet()).commit()

                MarketSettings.setIndexUrls(context, bundle.settings.marketIndexUrls)
                UiSettings.applyBackup(
                    // 忽略旧备份里的 dynamicColor，主题只由 themeSource 决定
                    dynamicColor = existingDynamicColor,
                    pureBlack = bundle.settings.pureBlack,
                    edgeOnlyPageSwipe = bundle.settings.edgeOnlyPageSwipe,
                    // 旧备份缺字段时尊重当前安装的现有值；全新安装的现有值默认 wallpaper/sky 已由 UiSettings 决定
                    themeSource = bundle.settings.themeSource ?: existingThemeSource,
                    customAccent = bundle.settings.customAccent ?: existingCustomAccent,
                    density = bundle.settings.density ?: existingDensity,
                    libraryLayout = bundle.settings.libraryLayout ?: existingLibraryLayout,
                )
                val order = bundle.settings.sidebarOrder
                uiPrefs.edit().apply {
                    if (order.isNullOrBlank()) remove("sidebar_order") else putString("sidebar_order", order)
                }.commit()
                when (mode) {
                    BackupImportMode.OVERWRITE ->
                        CleartextAllowlist.replaceAllowedHosts(bundle.settings.cleartextAllowedHosts)
                    BackupImportMode.MERGE ->
                        CleartextAllowlist.addAllowedHosts(bundle.settings.cleartextAllowedHosts)
                }
                val trustEditor = trustPrefs.edit()
                if (mode == BackupImportMode.OVERWRITE) trustEditor.clear()
                bundle.trust.forEach { (id, key) ->
                    trustEditor.putString(KEY_TRUST_PREFIX + id, key)
                }
                trustEditor.commit()

                // 4. 最后执行 SQLite 事务导入（自身失败会回滚，不留下半份数据）
                LibraryStore.importBackup(context, bundle.library, mode)

                // 5. 同步运行时状态并清理备份
                runCatchingCancellable { SourceRepository.reloadFromPrefs() }
                runCatching { PluginBootstrap.applyImportedDisabledState(context) }
                backupRoot.deleteRecursively()
                stagingRoot.deleteRecursively()

                val modeText = context.getString(
                    if (mode == BackupImportMode.OVERWRITE) R.string.backup_mode_overwrite else R.string.backup_mode_merge,
                )
                context.getString(
                    R.string.backup_result_apply,
                    modeText,
                    bundle.library.shelf.size,
                    bundle.library.history.size,
                    bundle.library.progress.size,
                    bundle.sourceConfigs.files.size,
                    bundle.plugins.disabledIds.size,
                )
            } catch (e: Throwable) {
                // 回滚：目录、prefs、settings、trust 全部恢复为操作前快照
                sourceDirs.forEach { dirName ->
                    runCatching {
                        val target = File(root, dirName)
                        val backup = File(backupRoot, dirName)
                        if (dirName in backedUpDirs && backup.exists()) {
                            if (target.exists()) target.deleteRecursively()
                            if (!backup.renameTo(target)) {
                                error("回滚目录失败：$dirName")
                            }
                        } else if (dirName in appliedNewDirs && target.exists()) {
                            target.deleteRecursively()
                        }
                    }.onFailure { runCatching { e.addSuppressed(it) } }
                }
                runCatching {
                    sourcePrefs.edit().apply {
                        if (existingRecords != null) putString("records", existingRecords) else remove("records")
                        if (existingDisabled != null) putString("disabled", existingDisabled) else remove("disabled")
                    }.commit()
                    pluginState.edit().putStringSet(KEY_DISABLED_PLUGINS, existingDisabledPlugins).commit()
                    trustPrefs.edit().clear().apply {
                        existingTrust.forEach { (id, key) -> putString(KEY_TRUST_PREFIX + id, key) }
                    }.commit()
                    MarketSettings.setIndexUrls(context, existingMarketIndexes)
                    UiSettings.applyBackup(
                        existingDynamicColor,
                        existingPureBlack,
                        existingEdgeSwipe,
                        existingThemeSource,
                        existingCustomAccent,
                        existingDensity,
                        existingLibraryLayout,
                    )
                    uiPrefs.edit().apply {
                        if (existingSidebarOrder.isNullOrBlank()) remove("sidebar_order")
                        else putString("sidebar_order", existingSidebarOrder)
                    }.commit()
                    CleartextAllowlist.replaceAllowedHosts(existingCleartextHosts)
                    runCatchingCancellable { SourceRepository.reloadFromPrefs() }
                    runCatching { PluginBootstrap.applyImportedDisabledState(context) }
                }.onFailure { runCatching { e.addSuppressed(it) } }
                stagingRoot.deleteRecursively()
                backupRoot.deleteRecursively()
                throw e
            }
        }
    }

    fun previewLines(context: Context, bundle: BackupBundle): List<String> = listOf(
        context.getString(
            R.string.backup_preview_line_time,
            bundle.manifest.createdAt.ifBlank { "?" },
            bundle.manifest.schemaVersion,
        ),
        context.getString(
            R.string.backup_preview_line_version,
            bundle.manifest.appVersion.ifBlank { "?" },
        ),
        context.getString(
            R.string.backup_preview_line_library,
            bundle.library.shelf.size,
            bundle.library.history.size,
            bundle.library.progress.size,
        ),
        context.getString(R.string.backup_preview_line_sources, bundle.sourceConfigs.files.size),
        context.getString(R.string.backup_preview_line_plugins, bundle.plugins.manifests.size),
        context.getString(
            R.string.backup_preview_line_settings,
            bundle.settings.marketIndexUrls.size,
            bundle.trust.size,
        ),
        context.getString(R.string.backup_preview_line_note),
    )

    private fun exportSourceFiles(context: Context): Map<String, ByteArray> {
        val result = LinkedHashMap<String, ByteArray>()
        listOf("source-configs", "mihon-sources").forEach { dirName ->
            val dir = File(context.filesDir, dirName)
            if (!dir.isDirectory) return@forEach
            dir.listFiles()?.filter { it.isFile }?.forEach { file ->
                result["$dirName/${file.name}"] = file.readBytes()
            }
        }
        return result
    }

    private fun mergeJsonArrays(existingJson: String?, importedJson: String?): String? {
        if (importedJson == null) return existingJson
        val out = JsonArray()
        val seen = HashSet<String>()
        listOf(existingJson, importedJson).forEach { raw ->
            if (raw.isNullOrBlank()) return@forEach
            val parsed = runCatching { JsonParser.parseString(raw) }.getOrNull()
            if (parsed != null && parsed.isJsonArray) {
                parsed.asJsonArray.forEach { el ->
                    if (seen.add(el.toString())) out.add(el)
                }
            }
        }
        return gson.toJson(out)
    }

    private fun mergeJsonSets(existingJson: String?, importedJson: String?): String? {
        if (importedJson == null) return existingJson
        val out = JsonArray()
        val seen = HashSet<String>()
        listOf(existingJson, importedJson).forEach { raw ->
            if (raw.isNullOrBlank()) return@forEach
            val parsed = runCatching { JsonParser.parseString(raw) }.getOrNull()
            if (parsed != null && parsed.isJsonArray) {
                parsed.asJsonArray.forEach { el ->
                    if (seen.add(el.toString())) out.add(el)
                }
            }
        }
        return gson.toJson(out)
    }
}

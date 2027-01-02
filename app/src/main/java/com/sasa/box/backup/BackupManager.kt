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

    suspend fun exportToUri(context: Context, uri: Uri): Result<Summary> =
        withContext(Dispatchers.IO) {
            runCatching {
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
            runCatching {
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
        runCatching {
            val bundle = parsed.bundle
            LibraryStore.attach(context)
            LibraryStore.importBackup(context, bundle.library, mode)

            // 恢复源配置文件（密文原样）
            val root = context.filesDir
            if (mode == BackupImportMode.OVERWRITE) {
                listOf("source-configs", "mihon-sources").forEach { dir ->
                    val target = File(root, dir)
                    if (target.exists()) {
                        target.walkTopDown().forEach { runCatching { it.setWritable(true) } }
                        target.deleteRecursively()
                    }
                }
            }
            parsed.files.forEach { (relPath, bytes) ->
                if (!relPath.startsWith("source-configs/") && !relPath.startsWith("mihon-sources/")) {
                    error("备份包含非法文件路径：$relPath")
                }
                val target = File(root, relPath)
                target.parentFile?.mkdirs()
                target.writeBytes(bytes)
            }

            // 恢复源记录 / disabled 列表
            val sourcePrefs = context.getSharedPreferences(PREFS_SOURCES, Context.MODE_PRIVATE)
            val existingRecords = sourcePrefs.getString("records", null)
            val existingDisabled = sourcePrefs.getString("disabled", null)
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
                .apply()
            runCatching { SourceRepository.reloadFromPrefs() }

            // 插件启停状态（仅恢复启停，不导出/安装插件包）
            val pluginState = context.getSharedPreferences(PREFS_PLUGIN_STATE, Context.MODE_PRIVATE)
            val existingDisabledPlugins = pluginState.getStringSet(KEY_DISABLED_PLUGINS, emptySet()).orEmpty()
            val disabledPlugins = when (mode) {
                BackupImportMode.OVERWRITE -> bundle.plugins.disabledIds.toSet()
                BackupImportMode.MERGE -> existingDisabledPlugins + bundle.plugins.disabledIds
            }
            pluginState.edit().putStringSet(KEY_DISABLED_PLUGINS, disabledPlugins.toSet()).apply()
            runCatching { PluginBootstrap.applyImportedDisabledState(context) }

            // 市场索引源 / UI 设置 / 明文白名单
            MarketSettings.setIndexUrls(context, bundle.settings.marketIndexUrls)
            UiSettings.applyBackup(
                dynamicColor = bundle.settings.dynamicColor,
                pureBlack = bundle.settings.pureBlack,
                edgeOnlyPageSwipe = bundle.settings.edgeOnlyPageSwipe,
            )
            val uiPrefs = context.getSharedPreferences("dockbox_ui", Context.MODE_PRIVATE)
            val order = bundle.settings.sidebarOrder
            uiPrefs.edit().apply {
                if (order.isNullOrBlank()) remove("sidebar_order") else putString("sidebar_order", order)
            }.apply()
            when (mode) {
                BackupImportMode.OVERWRITE ->
                    CleartextAllowlist.replaceAllowedHosts(bundle.settings.cleartextAllowedHosts)
                BackupImportMode.MERGE ->
                    CleartextAllowlist.addAllowedHosts(bundle.settings.cleartextAllowedHosts)
            }

            // TOFU 信任库
            val trustPrefs = context.getSharedPreferences(PREFS_TRUST, Context.MODE_PRIVATE)
            val editor = trustPrefs.edit()
            if (mode == BackupImportMode.OVERWRITE) editor.clear()
            bundle.trust.forEach { (id, key) ->
                editor.putString(KEY_TRUST_PREFIX + id, key)
            }
            editor.apply()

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

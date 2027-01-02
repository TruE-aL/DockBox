package com.sasa.box.backup

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * `.dockbox-backup`（zip）读写与校验（纯 JVM，便于单测）。
 *
 * 明确不包含：签名私钥、Cookie / 登录态明文、插件包本体（仅含插件清单与启停状态）。
 * 源配置以当前设备 Keystore 加密后的密文原样导出，换机后通常无法解密，需要重新登录/导入源。
 */
object BackupArchive {

    private const val MANIFEST = "manifest.json"
    private const val LIBRARY = "library.json"
    private const val SOURCES = "source_configs.json"
    private const val PLUGINS = "plugins.json"
    private const val SETTINGS = "settings.json"
    private const val TRUST = "trust.json"

    private const val MAX_ARCHIVE_BYTES = 128L * 1024 * 1024
    private const val MAX_ENTRIES = 512
    private const val MAX_ENTRY_BYTES = 32L * 1024 * 1024

    private val gson: Gson = GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create()

    class BackupException(message: String, cause: Throwable? = null) : Exception(message, cause)

    data class ParsedBackup(
        val bundle: BackupBundle,
        /** 相对路径 -> 文件字节；仅允许 source-configs/ 与 mihon-sources/ 前缀。 */
        val files: Map<String, ByteArray>,
    )

    fun write(bundle: BackupBundle, files: Map<String, ByteArray>): ByteArray {
        validateFiles(files)
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zos ->
            fun putJson(name: String, value: Any) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(gson.toJson(value).toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
            putJson(MANIFEST, bundle.manifest)
            putJson(LIBRARY, bundle.library)
            putJson(SOURCES, bundle.sourceConfigs)
            putJson(PLUGINS, bundle.plugins)
            putJson(SETTINGS, bundle.settings)
            putJson(TRUST, bundle.trust)
            files.toSortedMap().forEach { (path, bytes) ->
                zos.putNextEntry(ZipEntry(path))
                zos.write(bytes)
                zos.closeEntry()
            }
        }
        return out.toByteArray()
    }

    fun writeTo(file: File, bundle: BackupBundle, files: Map<String, ByteArray>) {
        val bytes = write(bundle, files)
        if (bytes.size.toLong() > MAX_ARCHIVE_BYTES) {
            throw BackupException("备份包超过大小上限（${MAX_ARCHIVE_BYTES / 1024 / 1024}MB）")
        }
        file.parentFile?.mkdirs()
        file.writeBytes(bytes)
    }

    fun read(bytes: ByteArray): ParsedBackup =
        readWithLimits(bytes, MAX_ARCHIVE_BYTES, MAX_ENTRY_BYTES, MAX_ENTRIES)

    /**
     * 实际解压字节上限由调用方给出，便于单测小上限；
     * 累计值按实际读取字节计算，不信任 ZipEntry.size。
     */
    internal fun readWithLimits(
        bytes: ByteArray,
        maxTotalBytes: Long,
        maxEntryBytes: Long = MAX_ENTRY_BYTES,
        maxEntries: Int = MAX_ENTRIES,
    ): ParsedBackup {
        if (bytes.isEmpty()) throw BackupException("备份文件为空或已损坏")
        if (bytes.size.toLong() > MAX_ARCHIVE_BYTES) {
            throw BackupException("备份包超过大小上限（${MAX_ARCHIVE_BYTES / 1024 / 1024}MB）")
        }
        val entries = LinkedHashMap<String, ByteArray>()
        var entryCount = 0
        var totalBytes = 0L
        try {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    entryCount++
                    if (entryCount > maxEntries) throw BackupException("备份包条目数超过上限")
                    val name = entry.name.replace('\\', '/')
                    if (entry.isDirectory) continue
                    if (name.startsWith("/") || name.split('/').any { it == ".." }) {
                        throw BackupException("备份包包含非法路径：${entry.name}")
                    }
                    if (entries.containsKey(name)) {
                        throw BackupException("备份包包含重复条目：$name")
                    }
                    val data = readEntry(zis, entry.name, maxEntryBytes, totalBytes, maxTotalBytes)
                    totalBytes += data.size.toLong()
                    entries[name] = data
                }
            }
        } catch (e: BackupException) {
            throw e
        } catch (e: Throwable) {
            throw BackupException("备份文件损坏：${e.message ?: e.javaClass.simpleName}", e)
        }

        val manifestBytes = entries[MANIFEST] ?: throw BackupException("备份包缺少 manifest.json")
        val manifest = parse(manifestBytes, BackupManifest::class.java, "manifest.json")
        if (manifest.format != BACKUP_FORMAT) {
            throw BackupException("不是 DockBox 备份文件（format=${manifest.format}）")
        }
        if (manifest.schemaVersion < 1 || manifest.schemaVersion > BACKUP_SCHEMA_VERSION) {
            throw BackupException(
                "备份版本不兼容：备份 schemaVersion=${manifest.schemaVersion}，当前仅支持 $BACKUP_SCHEMA_VERSION",
            )
        }
        val library = entries[LIBRARY]?.let { parse(it, BackupLibrary::class.java, LIBRARY) } ?: BackupLibrary()
        if (library.schemaVersion < 1 || library.schemaVersion > LIBRARY_SCHEMA_VERSION_CURRENT) {
            throw BackupException(
                "书架/历史数据版本不兼容：备份 ${library.schemaVersion}，当前支持 $LIBRARY_SCHEMA_VERSION_CURRENT",
            )
        }
        val bundle = BackupBundle(
            manifest = manifest,
            library = migrateLibrary(library),
            sourceConfigs = entries[SOURCES]?.let { parse(it, BackupSourceConfigs::class.java, SOURCES) }
                ?: BackupSourceConfigs(),
            plugins = entries[PLUGINS]?.let { parse(it, BackupPlugins::class.java, PLUGINS) }
                ?: BackupPlugins(),
            settings = entries[SETTINGS]?.let { parse(it, BackupSettings::class.java, SETTINGS) }
                ?: BackupSettings(),
            trust = parseTrust(entries[TRUST]),
        )
        val files = LinkedHashMap<String, ByteArray>()
        entries.forEach { (name, data) ->
            if (name in setOf(MANIFEST, LIBRARY, SOURCES, PLUGINS, SETTINGS, TRUST)) return@forEach
            if (!name.startsWith("source-configs/") && !name.startsWith("mihon-sources/")) {
                throw BackupException("备份包包含未知条目：$name")
            }
            files[name] = data
        }
        return ParsedBackup(bundle, files)
    }

    /** 书架数据结构迁移钩子（当前 schema=1；未来升版本时在这里补齐）。 */
    private fun migrateLibrary(library: BackupLibrary): BackupLibrary {
        return when (library.schemaVersion) {
            LIBRARY_SCHEMA_VERSION_CURRENT -> library
            else -> library
        }
    }

    private fun readEntry(
        zis: ZipInputStream,
        name: String,
        maxEntryBytes: Long,
        alreadyTotalBytes: Long,
        maxTotalBytes: Long,
    ): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var entryTotal = 0L
        var cumulative = alreadyTotalBytes
        while (true) {
            val n = zis.read(buffer)
            if (n <= 0) break
            entryTotal += n
            cumulative += n
            if (entryTotal > maxEntryBytes) throw BackupException("备份条目过大：$name")
            if (cumulative > maxTotalBytes) {
                throw BackupException(
                    "备份累计解压大小超过上限（${maxTotalBytes / 1024 / 1024}MB）",
                )
            }
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
    }

    private fun validateFiles(files: Map<String, ByteArray>) {
        files.keys.forEach { name ->
            if (name.startsWith("/") || name.split('/').any { it == ".." }) {
                throw BackupException("备份文件路径非法：$name")
            }
            if (!name.startsWith("source-configs/") && !name.startsWith("mihon-sources/")) {
                throw BackupException("不支持导出的文件路径：$name")
            }
        }
    }

    private fun <T> parse(bytes: ByteArray, clazz: Class<T>, name: String): T =
        try {
            gson.fromJson(bytes.toString(Charsets.UTF_8), clazz)
                ?: throw BackupException("$name 解析为空")
        } catch (e: BackupException) {
            throw e
        } catch (e: Throwable) {
            throw BackupException("$name 格式损坏：${e.message ?: e.javaClass.simpleName}", e)
        }

    private fun parseTrust(bytes: ByteArray?): Map<String, String> {
        if (bytes == null) return emptyMap()
        val type = object : com.google.gson.reflect.TypeToken<Map<String, String>>() {}.type
        return try {
            gson.fromJson<Map<String, String>>(bytes.toString(Charsets.UTF_8), type) ?: emptyMap()
        } catch (e: Throwable) {
            throw BackupException("trust.json 格式损坏：${e.message ?: e.javaClass.simpleName}", e)
        }
    }
}

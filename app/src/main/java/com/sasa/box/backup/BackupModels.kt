package com.sasa.box.backup

/** 备份包格式 schema 版本；不兼容版本必须在导入前拒绝。 */
const val BACKUP_SCHEMA_VERSION = 1
const val BACKUP_FORMAT = "dockbox-backup"
const val LIBRARY_SCHEMA_VERSION_CURRENT = 1

enum class BackupImportMode { MERGE, OVERWRITE }

data class BackupManifest(
    val format: String = BACKUP_FORMAT,
    val schemaVersion: Int = BACKUP_SCHEMA_VERSION,
    val createdAt: String = "",
    val appVersion: String = "",
    val librarySchemaVersion: Int = LIBRARY_SCHEMA_VERSION_CURRENT,
    val sections: List<String> = emptyList(),
    val note: String = "",
)

data class BackupShelf(
    val sourceId: String = "",
    val itemId: String = "",
    val title: String = "",
    val subtitle: String? = null,
    val cover: String? = null,
    val contentType: String = "COMIC",
    val sourceName: String? = null,
    val addedAt: Long = 0L,
)

data class BackupHistory(
    val sourceId: String = "",
    val itemId: String = "",
    val title: String = "",
    val subtitle: String? = null,
    val cover: String? = null,
    val contentType: String = "COMIC",
    val sourceName: String? = null,
    val chapterId: String = "",
    val chapterTitle: String = "",
    val updatedAt: Long = 0L,
)

data class BackupProgress(
    val sourceId: String = "",
    val itemId: String = "",
    val chapterId: String = "",
    val page: Int = 0,
    val total: Int = 0,
    val updatedAt: Long = 0L,
)

data class BackupLibrary(
    val schemaVersion: Int = LIBRARY_SCHEMA_VERSION_CURRENT,
    val shelf: List<BackupShelf> = emptyList(),
    val history: List<BackupHistory> = emptyList(),
    val progress: List<BackupProgress> = emptyList(),
)

data class BackupSourceConfigs(
    val recordsJson: String? = null,
    val disabledJson: String? = null,
    /** zip 内源配置文件条目（source-configs/ 与 mihon-sources/ 下的文件），内容为原样密文/文件字节。 */
    val files: List<String> = emptyList(),
)

data class BackupPluginInfo(
    val id: String = "",
    val name: String = "",
    val version: String = "",
    val kind: String = "",
    val engine: String = "",
    val parentId: String? = null,
    val extensionPointId: String? = null,
    val enabled: Boolean = true,
)

data class BackupPlugins(
    val disabledIds: List<String> = emptyList(),
    val manifests: List<BackupPluginInfo> = emptyList(),
)

data class BackupSettings(
    val marketIndexUrls: List<String> = emptyList(),
    val dynamicColor: Boolean = true,
    val pureBlack: Boolean = false,
    val edgeOnlyPageSwipe: Boolean = false,
    val sidebarOrder: String? = null,
    val cleartextAllowedHosts: List<String> = emptyList(),
    /** Calm 主题源：wallpaper/sky/.../custom；旧备份缺省为 sky。 */
    val themeSource: String? = null,
    /** 自定义主色 #RRGGBB；仅 themeSource=custom 使用。 */
    val customAccent: String? = null,
    /** 信息密度：compact / comfortable；旧备份缺省 compact。 */
    val density: String? = null,
    /** 书库显示模式：compact / comfortable / list；旧备份缺省 comfortable。 */
    val libraryLayout: String? = null,
)

data class BackupBundle(
    val manifest: BackupManifest = BackupManifest(),
    val library: BackupLibrary = BackupLibrary(),
    val sourceConfigs: BackupSourceConfigs = BackupSourceConfigs(),
    val plugins: BackupPlugins = BackupPlugins(),
    val settings: BackupSettings = BackupSettings(),
    /** 仅 TOFU 公钥信任库：pubkeyId 到 SPKI DER Base64 的映射。 */
    val trust: Map<String, String> = emptyMap(),
)

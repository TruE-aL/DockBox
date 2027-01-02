package com.sasa.box.library

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.sasa.box.backup.BackupHistory
import com.sasa.box.backup.BackupImportMode
import com.sasa.box.backup.BackupLibrary
import com.sasa.box.backup.BackupProgress
import com.sasa.box.backup.BackupShelf
import com.sasa.box.backup.LIBRARY_SCHEMA_VERSION_CURRENT
import com.sasa.box.kernel.model.ContentType
import com.sasa.box.kernel.model.MediaItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 书架 / 历史 / 进度共用的一条内容记录。 */
data class LibraryItem(
    val sourceId: String,
    val itemId: String,
    val title: String,
    val subtitle: String?,
    val cover: String?,
    val contentType: ContentType,
    val sourceName: String?,
)

data class ShelfRecord(
    val item: LibraryItem,
    val addedAt: Long,
)

data class HistoryRecord(
    val item: LibraryItem,
    val chapterId: String,
    val chapterTitle: String,
    val page: Int,
    val total: Int,
    val updatedAt: Long,
)

/**
 * 本地消费闭环存储（SQLite，无 Room 注解处理依赖）：
 * - shelf_items：书架（source_id + item_id 唯一）
 * - history_entries：阅读历史（source_id + item_id 唯一）
 * - progress_entries：章节进度（source_id + item_id 唯一）
 */
object LibraryStore {

    private const val DB_NAME = "dockbox_library.db"
    private const val DB_VERSION = LIBRARY_SCHEMA_VERSION_CURRENT
    const val SCHEMA_VERSION = LIBRARY_SCHEMA_VERSION_CURRENT
    private const val TABLE_SHELF = "shelf_items"
    private const val TABLE_HISTORY = "history_entries"
    private const val TABLE_PROGRESS = "progress_entries"

    @Volatile
    private var helper: Helper? = null

    private val _revision = MutableStateFlow(0L)
    val revision: StateFlow<Long> = _revision.asStateFlow()

    fun attach(context: Context) {
        if (helper == null) {
            synchronized(this) {
                if (helper == null) helper = Helper(context.applicationContext)
            }
        }
    }

    private fun db(context: Context): SQLiteDatabase {
        attach(context)
        return helper!!.writableDatabase
    }

    // ── 书架 ────────────────────────────────────────

    fun isOnShelf(context: Context, sourceId: String, itemId: String): Boolean =
        db(context).rawQuery(
            "SELECT 1 FROM $TABLE_SHELF WHERE source_id=? AND item_id=? LIMIT 1",
            arrayOf(sourceId, itemId),
        ).use { it.moveToFirst() }

    fun setOnShelf(
        context: Context,
        item: MediaItem,
        sourceId: String,
        contentType: ContentType,
        sourceName: String?,
        onShelf: Boolean,
    ) {
        if (onShelf) {
            val values = ContentValues().apply {
                put("source_id", sourceId)
                put("item_id", item.id)
                put("title", item.title)
                put("subtitle", item.subtitle)
                put("cover", item.cover)
                put("content_type", contentType.name)
                put("source_name", sourceName)
                put("added_at", System.currentTimeMillis())
            }
            db(context).insertWithOnConflict(TABLE_SHELF, null, values, SQLiteDatabase.CONFLICT_REPLACE)
        } else {
            db(context).delete(TABLE_SHELF, "source_id=? AND item_id=?", arrayOf(sourceId, item.id))
        }
        bump()
    }

    fun shelf(context: Context): List<ShelfRecord> {
        val list = ArrayList<ShelfRecord>()
        db(context).rawQuery(
            "SELECT source_id,item_id,title,subtitle,cover,content_type,source_name,added_at " +
                "FROM $TABLE_SHELF ORDER BY added_at DESC",
            null,
        ).use { cursor ->
            while (cursor.moveToNext()) {
                list += ShelfRecord(
                    item = cursor.toLibraryItem(),
                    addedAt = cursor.long("added_at"),
                )
            }
        }
        return list
    }

    // ── 历史 / 进度 ─────────────────────────────────

    fun recordHistory(
        context: Context,
        item: MediaItem,
        sourceId: String,
        contentType: ContentType,
        sourceName: String?,
        chapterId: String,
        chapterTitle: String,
    ) {
        val now = System.currentTimeMillis()
        val database = db(context)
        val historyValues = ContentValues().apply {
            put("source_id", sourceId)
            put("item_id", item.id)
            put("title", item.title)
            put("subtitle", item.subtitle)
            put("cover", item.cover)
            put("content_type", contentType.name)
            put("source_name", sourceName)
            put("chapter_id", chapterId)
            put("chapter_title", chapterTitle)
            put("updated_at", now)
        }
        database.insertWithOnConflict(TABLE_HISTORY, null, historyValues, SQLiteDatabase.CONFLICT_REPLACE)
        val progressValues = ContentValues().apply {
            put("source_id", sourceId)
            put("item_id", item.id)
            put("chapter_id", chapterId)
            put("page", 0)
            put("total", 0)
            put("updated_at", now)
        }
        database.insertWithOnConflict(TABLE_PROGRESS, null, progressValues, SQLiteDatabase.CONFLICT_REPLACE)
        bump()
    }

    fun saveProgress(
        context: Context,
        sourceId: String,
        itemId: String,
        chapterId: String,
        page: Int,
        total: Int,
    ) {
        val now = System.currentTimeMillis()
        val database = db(context)
        val values = ContentValues().apply {
            put("source_id", sourceId)
            put("item_id", itemId)
            put("chapter_id", chapterId)
            put("page", page.coerceAtLeast(0))
            put("total", total.coerceAtLeast(0))
            put("updated_at", now)
        }
        database.insertWithOnConflict(TABLE_PROGRESS, null, values, SQLiteDatabase.CONFLICT_REPLACE)
        val history = ContentValues().apply {
            put("updated_at", now)
            put("chapter_id", chapterId)
        }
        database.update(
            TABLE_HISTORY,
            history,
            "source_id=? AND item_id=?",
            arrayOf(sourceId, itemId),
        )
        bump()
    }

    fun history(context: Context, limit: Int = 50): List<HistoryRecord> {
        val sql = """
            SELECT h.source_id, h.item_id, h.title, h.subtitle, h.cover, h.content_type, h.source_name,
                   h.chapter_id, h.chapter_title, h.updated_at,
                   COALESCE(p.page, 0) AS page, COALESCE(p.total, 0) AS total
            FROM $TABLE_HISTORY h
            LEFT JOIN $TABLE_PROGRESS p ON p.source_id = h.source_id AND p.item_id = h.item_id
                AND p.chapter_id = h.chapter_id
            ORDER BY h.updated_at DESC
            LIMIT ?
        """.trimIndent()
        val list = ArrayList<HistoryRecord>()
        db(context).rawQuery(sql, arrayOf(limit.toString())).use { cursor ->
            while (cursor.moveToNext()) {
                list += HistoryRecord(
                    item = cursor.toLibraryItem(),
                    chapterId = cursor.string("chapter_id"),
                    chapterTitle = cursor.string("chapter_title"),
                    page = cursor.int("page"),
                    total = cursor.int("total"),
                    updatedAt = cursor.long("updated_at"),
                )
            }
        }
        return list
    }

    fun continueReading(context: Context, limit: Int = 20): List<HistoryRecord> = history(context, limit)

    // ── 备份导出 / 导入 ─────────────────────────────

    /** 导出三张表的完整快照（含 schemaVersion，供备份包迁移钩子使用）。 */
    fun exportBackup(context: Context): BackupLibrary {
        val shelf = ArrayList<BackupShelf>()
        db(context).rawQuery(
            "SELECT source_id,item_id,title,subtitle,cover,content_type,source_name,added_at FROM $TABLE_SHELF",
            null,
        ).use { c ->
            while (c.moveToNext()) {
                shelf += BackupShelf(
                    sourceId = c.string("source_id"),
                    itemId = c.string("item_id"),
                    title = c.string("title"),
                    subtitle = c.string("subtitle").takeIf { it.isNotEmpty() },
                    cover = c.string("cover").takeIf { it.isNotEmpty() },
                    contentType = c.string("content_type").ifEmpty { ContentType.COMIC.name },
                    sourceName = c.string("source_name").takeIf { it.isNotEmpty() },
                    addedAt = c.long("added_at"),
                )
            }
        }
        val history = ArrayList<BackupHistory>()
        db(context).rawQuery(
            "SELECT source_id,item_id,title,subtitle,cover,content_type,source_name," +
                "chapter_id,chapter_title,updated_at FROM $TABLE_HISTORY",
            null,
        ).use { c ->
            while (c.moveToNext()) {
                history += BackupHistory(
                    sourceId = c.string("source_id"),
                    itemId = c.string("item_id"),
                    title = c.string("title"),
                    subtitle = c.string("subtitle").takeIf { it.isNotEmpty() },
                    cover = c.string("cover").takeIf { it.isNotEmpty() },
                    contentType = c.string("content_type").ifEmpty { ContentType.COMIC.name },
                    sourceName = c.string("source_name").takeIf { it.isNotEmpty() },
                    chapterId = c.string("chapter_id"),
                    chapterTitle = c.string("chapter_title"),
                    updatedAt = c.long("updated_at"),
                )
            }
        }
        val progress = ArrayList<BackupProgress>()
        db(context).rawQuery(
            "SELECT source_id,item_id,chapter_id,page,total,updated_at FROM $TABLE_PROGRESS",
            null,
        ).use { c ->
            while (c.moveToNext()) {
                progress += BackupProgress(
                    sourceId = c.string("source_id"),
                    itemId = c.string("item_id"),
                    chapterId = c.string("chapter_id"),
                    page = c.int("page"),
                    total = c.int("total"),
                    updatedAt = c.long("updated_at"),
                )
            }
        }
        return BackupLibrary(
            schemaVersion = SCHEMA_VERSION,
            shelf = shelf,
            history = history,
            progress = progress,
        )
    }

    /**
     * 导入备份快照。
     * - OVERWRITE：先清空三张表再写入；
     * - MERGE：保留原有记录，同名主键用备份覆盖（不删除现有其他记录）。
     * 版本高于当前 schema 的数据拒绝导入；低版本经 migrate 钩子迁移。
     */
    fun importBackup(
        context: Context,
        data: BackupLibrary,
        mode: BackupImportMode,
        migrate: (BackupLibrary) -> BackupLibrary = { it },
    ) {
        if (data.schemaVersion < 1 || data.schemaVersion > SCHEMA_VERSION) {
            throw IllegalArgumentException(
                "书架/历史备份版本不兼容：备份 ${data.schemaVersion}，当前支持 $SCHEMA_VERSION",
            )
        }
        val migrated = migrate(data)
        val database = db(context)
        database.beginTransaction()
        try {
            if (mode == BackupImportMode.OVERWRITE) {
                database.delete(TABLE_SHELF, null, null)
                database.delete(TABLE_HISTORY, null, null)
                database.delete(TABLE_PROGRESS, null, null)
            }
            migrated.shelf.forEach { row ->
                database.insertWithOnConflict(
                    TABLE_SHELF,
                    null,
                    ContentValues().apply {
                        put("source_id", row.sourceId)
                        put("item_id", row.itemId)
                        put("title", row.title)
                        put("subtitle", row.subtitle)
                        put("cover", row.cover)
                        put("content_type", row.contentType)
                        put("source_name", row.sourceName)
                        put("added_at", row.addedAt)
                    },
                    SQLiteDatabase.CONFLICT_REPLACE,
                )
            }
            migrated.history.forEach { row ->
                database.insertWithOnConflict(
                    TABLE_HISTORY,
                    null,
                    ContentValues().apply {
                        put("source_id", row.sourceId)
                        put("item_id", row.itemId)
                        put("title", row.title)
                        put("subtitle", row.subtitle)
                        put("cover", row.cover)
                        put("content_type", row.contentType)
                        put("source_name", row.sourceName)
                        put("chapter_id", row.chapterId)
                        put("chapter_title", row.chapterTitle)
                        put("updated_at", row.updatedAt)
                    },
                    SQLiteDatabase.CONFLICT_REPLACE,
                )
            }
            migrated.progress.forEach { row ->
                database.insertWithOnConflict(
                    TABLE_PROGRESS,
                    null,
                    ContentValues().apply {
                        put("source_id", row.sourceId)
                        put("item_id", row.itemId)
                        put("chapter_id", row.chapterId)
                        put("page", row.page)
                        put("total", row.total)
                        put("updated_at", row.updatedAt)
                    },
                    SQLiteDatabase.CONFLICT_REPLACE,
                )
            }
            database.setTransactionSuccessful()
        } finally {
            database.endTransaction()
        }
        bump()
    }

    /** 清空书架 / 历史 / 进度（覆盖导入或测试使用）。 */
    fun clearAll(context: Context) {
        val database = db(context)
        database.beginTransaction()
        try {
            database.delete(TABLE_SHELF, null, null)
            database.delete(TABLE_HISTORY, null, null)
            database.delete(TABLE_PROGRESS, null, null)
            database.setTransactionSuccessful()
        } finally {
            database.endTransaction()
        }
        bump()
    }

    private fun bump() {
        _revision.value += 1
    }

    private fun Cursor.toLibraryItem(): LibraryItem = LibraryItem(
        sourceId = string("source_id"),
        itemId = string("item_id"),
        title = string("title"),
        subtitle = string("subtitle").takeIf { it.isNotEmpty() },
        cover = string("cover").takeIf { it.isNotEmpty() },
        contentType = runCatching { ContentType.valueOf(string("content_type")) }
            .getOrDefault(ContentType.COMIC),
        sourceName = string("source_name").takeIf { it.isNotEmpty() },
    )

    private fun Cursor.string(name: String): String {
        val index = getColumnIndex(name)
        if (index < 0) return ""
        return getString(index) ?: ""
    }

    private fun Cursor.long(name: String): Long {
        val index = getColumnIndex(name)
        if (index < 0) return 0L
        return getLong(index)
    }

    private fun Cursor.int(name: String): Int {
        val index = getColumnIndex(name)
        if (index < 0) return 0
        return getInt(index)
    }

    private class Helper(context: Context) : SQLiteOpenHelper(context, DB_NAME, null, DB_VERSION) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS $TABLE_SHELF(
                    source_id TEXT NOT NULL,
                    item_id TEXT NOT NULL,
                    title TEXT NOT NULL,
                    subtitle TEXT,
                    cover TEXT,
                    content_type TEXT NOT NULL,
                    source_name TEXT,
                    added_at INTEGER NOT NULL,
                    PRIMARY KEY(source_id, item_id)
                )
                """.trimIndent(),
            )
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS $TABLE_HISTORY(
                    source_id TEXT NOT NULL,
                    item_id TEXT NOT NULL,
                    title TEXT NOT NULL,
                    subtitle TEXT,
                    cover TEXT,
                    content_type TEXT NOT NULL,
                    source_name TEXT,
                    chapter_id TEXT NOT NULL,
                    chapter_title TEXT NOT NULL,
                    updated_at INTEGER NOT NULL,
                    PRIMARY KEY(source_id, item_id)
                )
                """.trimIndent(),
            )
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS $TABLE_PROGRESS(
                    source_id TEXT NOT NULL,
                    item_id TEXT NOT NULL,
                    chapter_id TEXT NOT NULL,
                    page INTEGER NOT NULL DEFAULT 0,
                    total INTEGER NOT NULL DEFAULT 0,
                    updated_at INTEGER NOT NULL,
                    PRIMARY KEY(source_id, item_id)
                )
                """.trimIndent(),
            )
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    }
}

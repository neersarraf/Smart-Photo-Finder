package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

import com.example.data.ai.PhotoSceneTagService

data class FtsRecord(
    val photoId: Long,
    val fileName: String,
    val folderName: String,
    val city: String,
    val country: String,
    val ocrText: String,
    val aiTags: String = ""
)

@Database(
    entities = [
        IndexedPhotoEntity::class,
        PhotoFaceEntity::class,
        FaceClusterEntity::class,
        FaceRejectionEntity::class,
        LocationCacheEntity::class,
        SavedSearchShortcutEntity::class,
        SavedAutoAlbumEntity::class
    ],
    version = 9,
    exportSchema = false
)
abstract class SmartPhotoDatabase : RoomDatabase() {
    abstract fun smartPhotoDao(): SmartPhotoDao

    fun upsertFtsEntry(
        photoId: Long,
        fileName: String,
        folderName: String,
        city: String,
        country: String,
        ocrText: String,
        aiTags: String = ""
    ) {
        upsertFtsBatch(listOf(FtsRecord(photoId, fileName, folderName, city, country, ocrText, aiTags)))
    }

    fun upsertFtsBatch(records: List<FtsRecord>) {
        if (records.isEmpty()) return
        val db = openHelper.writableDatabase
        ensureFtsTable(db)
        db.beginTransaction()
        try {
            val deleteStmt = db.compileStatement("DELETE FROM photo_ocr_fts WHERE rowid = ?")
            val insertStmt = db.compileStatement(
                "INSERT INTO photo_ocr_fts(rowid, fileName, folderName, city, country, ocrText, aiTags) VALUES (?, ?, ?, ?, ?, ?, ?)"
            )
            for (r in records) {
                deleteStmt.bindLong(1, r.photoId)
                deleteStmt.executeUpdateDelete()
                deleteStmt.clearBindings()

                insertStmt.bindLong(1, r.photoId)
                insertStmt.bindString(2, r.fileName)
                insertStmt.bindString(3, r.folderName)
                insertStmt.bindString(4, r.city)
                insertStmt.bindString(5, r.country)
                insertStmt.bindString(6, r.ocrText)
                insertStmt.bindString(7, r.aiTags)
                insertStmt.executeInsert()
                insertStmt.clearBindings()
            }
            db.setTransactionSuccessful()
        } catch (_: Exception) {
        } finally {
            db.endTransaction()
        }
    }

    fun deleteFtsEntry(photoId: Long) {
        try {
            openHelper.writableDatabase.execSQL(
                "DELETE FROM photo_ocr_fts WHERE rowid = ?",
                arrayOf<Any>(photoId)
            )
        } catch (_: Exception) {
        }
    }

    fun clearFtsTable() {
        try {
            val db = openHelper.writableDatabase
            ensureFtsTable(db)
            db.execSQL("DELETE FROM photo_ocr_fts")
            isFtsPopulated = false
        } catch (_: Exception) {
        }
    }

    /**
     * One-time automatic bulk backfill (~150-300ms for 35k rows) for existing databases where
     * MIGRATION_5_6 recreated photo_ocr_fts empty. Once populated, isFtsPopulated = true lets
     * FilterQueryBuilder avoid slow 35k-row ocrText/aiTags LIKE table scans forever.
     */
    fun ensureFtsBackfilledIfEmpty(): Boolean {
        return try {
            val db = openHelper.writableDatabase
            ensureFtsTable(db)
            var ftsCount = 0L
            db.query("SELECT COUNT(*) FROM photo_ocr_fts").use { c ->
                if (c.moveToFirst()) ftsCount = c.getLong(0)
            }
            if (ftsCount > 0L) {
                isFtsPopulated = true
                return false
            }
            var photoCount = 0L
            db.query("SELECT COUNT(*) FROM indexed_photos").use { c ->
                if (c.moveToFirst()) photoCount = c.getLong(0)
            }
            if (photoCount <= 0L) {
                isFtsPopulated = true
                return false
            }
            db.beginTransaction()
            try {
                db.execSQL(
                    """
                    INSERT INTO photo_ocr_fts(rowid, fileName, folderName, city, country, ocrText, aiTags)
                    SELECT id, fileName, folderName, COALESCE(city, ''), COALESCE(country, ''), ocrText, aiTags
                    FROM indexed_photos
                    """.trimIndent()
                )
                db.setTransactionSuccessful()
                isFtsPopulated = true
                true
            } finally {
                db.endTransaction()
            }
        } catch (_: Exception) {
            false
        }
    }

    fun searchFtsPhotoIds(rawQuery: String, limit: Int = 600): List<Long> {
        val tokens = rawQuery.trim()
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length >= 2 }
            .take(8)
        if (tokens.isEmpty()) return emptyList()
        val db = openHelper.readableDatabase
        val isFts5 = hasFts5Support(db)

        // Build fast prefix FTS query with bilingual Hinglish/English synonyms
        val primaryExpr = if (isFts5) {
            tokens.joinToString(" ") { token ->
                val syns = PhotoSceneTagService.expandSearchSynonyms(token.lowercase())
                    .map { it.replace(Regex("[^\\p{L}\\p{N}]"), "") }
                    .filter { it.length >= 2 }
                    .distinct()
                    .take(5)
                if (syns.size <= 1) "${token}*" else "(${syns.joinToString(" OR ") { "${it}*" }})"
            }
        } else {
            tokens.joinToString(" ") { "${it}*" }
        }

        fun runMatch(expr: String): List<Long> {
            val ids = ArrayList<Long>(64)
            try {
                db.query(
                    "SELECT rowid FROM photo_ocr_fts WHERE photo_ocr_fts MATCH ? LIMIT ?",
                    arrayOf<Any>(expr, limit)
                ).use { cursor ->
                    while (cursor.moveToNext()) {
                        ids.add(cursor.getLong(0))
                    }
                }
            } catch (_: Exception) {
            }
            return ids
        }

        val results = runMatch(primaryExpr)
        if (results.isNotEmpty() || tokens.size <= 1) return results

        // Fallback if multi-token AND returned empty: try plain prefix without parentheses
        val simpleExpr = tokens.joinToString(" ") { "${it}*" }
        return if (simpleExpr != primaryExpr) runMatch(simpleExpr) else emptyList()
    }

    companion object {
        @Volatile
        private var INSTANCE: SmartPhotoDatabase? = null

        @Volatile
        private var ftsInitialized: Boolean = false

        @Volatile
        var isFtsPopulated: Boolean = false

        @Volatile
        private var cachedFts5Support: Boolean? = null

        private fun hasColumn(db: SupportSQLiteDatabase, table: String, column: String): Boolean {
            return try {
                db.query("PRAGMA table_info($table)").use { cursor ->
                    val nameIdx = cursor.getColumnIndex("name")
                    while (cursor.moveToNext()) {
                        if (nameIdx >= 0 && cursor.getString(nameIdx).equals(column, ignoreCase = true)) {
                            return true
                        }
                    }
                }
                false
            } catch (_: Throwable) {
                false
            }
        }

        private fun addColumnIfMissing(db: SupportSQLiteDatabase, table: String, column: String, sqlDef: String) {
            if (!hasColumn(db, table, column)) {
                db.execSQL("ALTER TABLE $table ADD COLUMN $column $sqlDef")
            }
        }

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                addColumnIfMissing(db, "photo_faces", "faceThumbPath", "TEXT")
                addColumnIfMissing(db, "face_clusters", "representativeThumbPath", "TEXT")
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val hadFaceIndexed = hasColumn(db, "indexed_photos", "faceIndexed")
                addColumnIfMissing(db, "indexed_photos", "faceIndexed", "INTEGER NOT NULL DEFAULT 0")
                addColumnIfMissing(db, "indexed_photos", "ocrIndexed", "INTEGER NOT NULL DEFAULT 0")
                if (!hadFaceIndexed) {
                    db.execSQL("UPDATE indexed_photos SET faceIndexed = isIndexed, ocrIndexed = isIndexed")
                }
                db.execSQL("CREATE INDEX IF NOT EXISTS index_indexed_photos_faceIndexed ON indexed_photos(faceIndexed)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_indexed_photos_ocrIndexed ON indexed_photos(ocrIndexed)")

                addColumnIfMissing(db, "photo_faces", "smilingProb", "REAL NOT NULL DEFAULT -1.0")
                addColumnIfMissing(db, "photo_faces", "leftEyeOpenProb", "REAL NOT NULL DEFAULT -1.0")
                addColumnIfMissing(db, "photo_faces", "rightEyeOpenProb", "REAL NOT NULL DEFAULT -1.0")
                addColumnIfMissing(db, "photo_faces", "headYaw", "REAL NOT NULL DEFAULT 0.0")
                addColumnIfMissing(db, "photo_faces", "headRoll", "REAL NOT NULL DEFAULT 0.0")
                addColumnIfMissing(db, "photo_faces", "faceAreaRatio", "REAL NOT NULL DEFAULT 0.0")

                addColumnIfMissing(db, "face_clusters", "isPinned", "INTEGER NOT NULL DEFAULT 0")
                addColumnIfMissing(db, "face_clusters", "isHidden", "INTEGER NOT NULL DEFAULT 0")
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                addColumnIfMissing(db, "photo_faces", "userConfirmed", "INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS face_rejections (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        faceId INTEGER NOT NULL,
                        clusterId INTEGER NOT NULL,
                        createdAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_face_rejections_faceId_clusterId ON face_rejections(faceId, clusterId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_face_rejections_clusterId ON face_rejections(clusterId)")
            }
        }

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                addColumnIfMissing(db, "indexed_photos", "isFavorite", "INTEGER NOT NULL DEFAULT 0")
                addColumnIfMissing(db, "indexed_photos", "visualSignature", "TEXT NOT NULL DEFAULT ''")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_indexed_photos_isFavorite ON indexed_photos(isFavorite)")
            }
        }

        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                addColumnIfMissing(db, "indexed_photos", "aiTags", "TEXT NOT NULL DEFAULT ''")
                // Recreate FTS virtual table with aiTags column on next open
                db.execSQL("DROP TABLE IF EXISTS photo_ocr_fts")
                ftsInitialized = false
            }
        }

        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS saved_search_shortcuts (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        title TEXT NOT NULL,
                        iconKey TEXT NOT NULL DEFAULT 'SEARCH',
                        criteriaJson TEXT NOT NULL,
                        createdAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_indexed_photos_createdAt_category ON indexed_photos(createdAt, category)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_indexed_photos_folderName_createdAt ON indexed_photos(folderName, createdAt)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_photo_faces_clusterId_photoId ON photo_faces(clusterId, photoId)")
            }
        }

        private val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                addColumnIfMissing(db, "indexed_photos", "isLocked", "INTEGER NOT NULL DEFAULT 0")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_indexed_photos_isLocked ON indexed_photos(isLocked)")
            }
        }

        private val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS saved_auto_albums (
                        albumId TEXT NOT NULL PRIMARY KEY,
                        defaultTitle TEXT NOT NULL,
                        customTitle TEXT,
                        subtitle TEXT NOT NULL,
                        type TEXT NOT NULL,
                        startMillis INTEGER NOT NULL,
                        endMillis INTEGER NOT NULL,
                        dateRangeLabel TEXT NOT NULL,
                        locationLabel TEXT,
                        distanceFromHomeKm INTEGER,
                        centerLatitude REAL,
                        centerLongitude REAL,
                        photoIdsCsv TEXT NOT NULL,
                        highlightIdsCsv TEXT NOT NULL,
                        coverUrisCsv TEXT NOT NULL,
                        isPinned INTEGER NOT NULL DEFAULT 0,
                        isHidden INTEGER NOT NULL DEFAULT 0,
                        updatedAt INTEGER NOT NULL DEFAULT 0
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_saved_auto_albums_isPinned ON saved_auto_albums(isPinned)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_saved_auto_albums_isHidden ON saved_auto_albums(isHidden)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_saved_auto_albums_endMillis ON saved_auto_albums(endMillis)")
            }
        }

        fun getInstance(context: Context): SmartPhotoDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    SmartPhotoDatabase::class.java,
                    "smart_photo_finder.db"
                )
                    .addMigrations(
                        MIGRATION_1_2,
                        MIGRATION_2_3,
                        MIGRATION_3_4,
                        MIGRATION_4_5,
                        MIGRATION_5_6,
                        MIGRATION_6_7,
                        MIGRATION_7_8,
                        MIGRATION_8_9
                    )
                    .addCallback(object : Callback() {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            super.onCreate(db)
                            ftsInitialized = false
                            ensureFtsTable(db)
                        }

                        override fun onOpen(db: SupportSQLiteDatabase) {
                            super.onOpen(db)
                            ensureFtsTable(db)
                        }
                    })
                    .fallbackToDestructiveMigrationOnDowngrade(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }

        private fun hasFts5Support(db: SupportSQLiteDatabase): Boolean {
            cachedFts5Support?.let { return it }
            val supported = try {
                var found = false
                db.query("PRAGMA compile_options").use { cursor ->
                    while (cursor.moveToNext()) {
                        val opt = cursor.getString(0) ?: continue
                        if (opt.equals("ENABLE_FTS5", ignoreCase = true)) {
                            found = true
                            break
                        }
                    }
                }
                found
            } catch (_: Exception) {
                false
            }
            cachedFts5Support = supported
            return supported
        }

        private fun ensureFtsTable(db: SupportSQLiteDatabase) {
            if (ftsInitialized) return
            try {
                if (hasFts5Support(db)) {
                    db.execSQL(
                        """
                        CREATE VIRTUAL TABLE IF NOT EXISTS photo_ocr_fts USING fts5(
                            fileName,
                            folderName,
                            city,
                            country,
                            ocrText,
                            aiTags,
                            tokenize='unicode61'
                        )
                        """.trimIndent()
                    )
                } else {
                    db.execSQL(
                        """
                        CREATE VIRTUAL TABLE IF NOT EXISTS photo_ocr_fts USING fts4(
                            fileName,
                            folderName,
                            city,
                            country,
                            ocrText,
                            aiTags,
                            tokenize=unicode61
                        )
                        """.trimIndent()
                    )
                }
                ftsInitialized = true
            } catch (_: Exception) {
            }
        }
    }
}

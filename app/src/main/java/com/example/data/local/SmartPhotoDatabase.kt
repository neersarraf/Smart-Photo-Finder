package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

data class FtsRecord(
    val photoId: Long,
    val fileName: String,
    val folderName: String,
    val city: String,
    val country: String,
    val ocrText: String
)

@Database(
    entities = [
        IndexedPhotoEntity::class,
        PhotoFaceEntity::class,
        FaceClusterEntity::class,
        FaceRejectionEntity::class,
        LocationCacheEntity::class
    ],
    version = 4,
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
        ocrText: String
    ) {
        upsertFtsBatch(listOf(FtsRecord(photoId, fileName, folderName, city, country, ocrText)))
    }

    fun upsertFtsBatch(records: List<FtsRecord>) {
        if (records.isEmpty()) return
        val db = openHelper.writableDatabase
        ensureFtsTable(db)
        db.beginTransaction()
        try {
            val deleteStmt = db.compileStatement("DELETE FROM photo_ocr_fts WHERE rowid = ?")
            val insertStmt = db.compileStatement(
                "INSERT INTO photo_ocr_fts(rowid, fileName, folderName, city, country, ocrText) VALUES (?, ?, ?, ?, ?, ?)"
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
        } catch (_: Exception) {
        }
    }

    fun searchFtsPhotoIds(rawQuery: String, limit: Int = 250): List<Long> {
        val tokens = rawQuery.trim()
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length >= 2 }
            .take(8)
        if (tokens.isEmpty()) return emptyList()
        // Space-separated prefix terms act as implicit AND in both SQLite FTS4 and FTS5
        val matchExpr = tokens.joinToString(" ") { "${it}*" }
        val results = mutableListOf<Long>()
        val db = openHelper.readableDatabase
        try {
            db.query(
                "SELECT rowid FROM photo_ocr_fts WHERE photo_ocr_fts MATCH ? LIMIT ?",
                arrayOf<Any>(matchExpr, limit)
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    results.add(cursor.getLong(0))
                }
            }
        } catch (_: Exception) {
            // Fallback handled by LIKE clauses in FilterQueryBuilder
        }
        return results
    }

    companion object {
        @Volatile
        private var INSTANCE: SmartPhotoDatabase? = null

        @Volatile
        private var ftsInitialized: Boolean = false

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE indexed_photos ADD COLUMN faceIndexed INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE indexed_photos ADD COLUMN ocrIndexed INTEGER NOT NULL DEFAULT 0")
                db.execSQL("UPDATE indexed_photos SET faceIndexed = isIndexed, ocrIndexed = isIndexed")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_indexed_photos_faceIndexed ON indexed_photos(faceIndexed)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_indexed_photos_ocrIndexed ON indexed_photos(ocrIndexed)")

                db.execSQL("ALTER TABLE photo_faces ADD COLUMN smilingProb REAL NOT NULL DEFAULT -1.0")
                db.execSQL("ALTER TABLE photo_faces ADD COLUMN leftEyeOpenProb REAL NOT NULL DEFAULT -1.0")
                db.execSQL("ALTER TABLE photo_faces ADD COLUMN rightEyeOpenProb REAL NOT NULL DEFAULT -1.0")
                db.execSQL("ALTER TABLE photo_faces ADD COLUMN headYaw REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE photo_faces ADD COLUMN headRoll REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE photo_faces ADD COLUMN faceAreaRatio REAL NOT NULL DEFAULT 0.0")

                db.execSQL("ALTER TABLE face_clusters ADD COLUMN isPinned INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE face_clusters ADD COLUMN isHidden INTEGER NOT NULL DEFAULT 0")
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE photo_faces ADD COLUMN userConfirmed INTEGER NOT NULL DEFAULT 0")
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

        fun getInstance(context: Context): SmartPhotoDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    SmartPhotoDatabase::class.java,
                    "smart_photo_finder.db"
                )
                    .addMigrations(MIGRATION_2_3, MIGRATION_3_4)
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
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }

        private fun hasFts5Support(db: SupportSQLiteDatabase): Boolean {
            return try {
                db.query("PRAGMA compile_options").use { cursor ->
                    while (cursor.moveToNext()) {
                        val opt = cursor.getString(0) ?: continue
                        if (opt.equals("ENABLE_FTS5", ignoreCase = true)) return true
                    }
                }
                false
            } catch (_: Exception) {
                false
            }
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

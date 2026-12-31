package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.Update
import androidx.sqlite.db.SupportSQLiteQuery
import kotlinx.coroutines.flow.Flow

@Dao
interface SmartPhotoDao {

    @RawQuery(observedEntities = [IndexedPhotoEntity::class, PhotoFaceEntity::class, FaceClusterEntity::class])
    fun observeFilteredPhotos(query: SupportSQLiteQuery): Flow<List<IndexedPhotoEntity>>

    @RawQuery(observedEntities = [IndexedPhotoEntity::class, PhotoFaceEntity::class, FaceClusterEntity::class])
    fun observeFilteredCount(query: SupportSQLiteQuery): Flow<Int>

    @Query("SELECT * FROM indexed_photos WHERE id = :photoId LIMIT 1")
    fun observePhotoById(photoId: Long): Flow<IndexedPhotoEntity?>

    @Query("SELECT * FROM indexed_photos WHERE id = :photoId LIMIT 1")
    suspend fun getPhotoById(photoId: Long): IndexedPhotoEntity?

    @Query("SELECT * FROM indexed_photos WHERE assetId = :assetId LIMIT 1")
    suspend fun getPhotoByAssetId(assetId: String): IndexedPhotoEntity?

    @Query("SELECT assetId, modifiedAt, fileSizeBytes, isIndexed FROM indexed_photos")
    suspend fun getAllAssetTimestamps(): List<AssetSyncSnapshot>

    @Query("SELECT * FROM indexed_photos WHERE isIndexed = 0 ORDER BY createdAt DESC LIMIT :limit")
    suspend fun getUnindexedPhotosBatch(limit: Int): List<IndexedPhotoEntity>

    @Query("SELECT * FROM indexed_photos WHERE faceIndexed = 0 ORDER BY createdAt DESC LIMIT :limit")
    suspend fun getUnindexedFacePhotosBatch(limit: Int): List<IndexedPhotoEntity>

    @Query("SELECT COUNT(*) FROM indexed_photos WHERE faceIndexed = 0")
    suspend fun countUnindexedFacePhotos(): Int

    @Query(
        """
        SELECT * FROM indexed_photos
        WHERE ocrIndexed = 0
        ORDER BY
            CASE WHEN faceCount = 0 THEN 0 ELSE 1 END,
            CASE
                WHEN lower(folderName) LIKE '%screenshot%'
                  OR lower(folderName) LIKE '%whatsapp%'
                  OR lower(folderName) LIKE '%download%'
                  OR lower(folderName) LIKE '%doc%'
                THEN 0 ELSE 1
            END,
            createdAt DESC
        LIMIT :limit
        """
    )
    suspend fun getUnindexedOcrPhotosBatch(limit: Int): List<IndexedPhotoEntity>

    @Query("SELECT COUNT(*) FROM indexed_photos WHERE ocrIndexed = 0")
    suspend fun countUnindexedOcrPhotos(): Int

    @Query(
        """
        SELECT * FROM indexed_photos
        WHERE ocrIndexed = 0
          AND (
              category = 'SCREENSHOT'
              OR lower(folderName) LIKE '%screenshot%'
              OR lower(fileName) LIKE 'screenshot%'
              OR lower(fileName) LIKE 'screen_shot%'
          )
        ORDER BY createdAt DESC
        LIMIT :limit
        """
    )
    suspend fun getUnindexedScreenshotOcrBatch(limit: Int): List<IndexedPhotoEntity>

    @Query(
        """
        SELECT COUNT(*) FROM indexed_photos
        WHERE ocrIndexed = 0
          AND (
              category = 'SCREENSHOT'
              OR lower(folderName) LIKE '%screenshot%'
              OR lower(fileName) LIKE 'screenshot%'
              OR lower(fileName) LIKE 'screen_shot%'
          )
        """
    )
    suspend fun countUnindexedScreenshotOcr(): Int

    @Query(
        """
        UPDATE indexed_photos
        SET ocrIndexed = 1, isIndexed = 1
        WHERE ocrIndexed = 0
          AND faceIndexed = 1
          AND faceCount >= :minFaces
          AND hasExifCamera = 1
          AND lower(folderName) NOT LIKE '%screenshot%'
          AND lower(folderName) NOT LIKE '%whatsapp%'
          AND lower(folderName) NOT LIKE '%download%'
          AND lower(folderName) NOT LIKE '%doc%'
          AND lower(folderName) NOT LIKE '%scan%'
          AND lower(folderName) NOT LIKE '%note%'
        """
    )
    suspend fun fastMarkCameraFacePhotosOcrDone(minFaces: Int): Int

    /**
     * Skips Face Detection on obvious screenshots (which rarely contain useful People portraits
     * and instead clutter clusters with UI/social avatars), cutting thousands of photos from Stage 1
     * in milliseconds while keeping them queued for crisp Stage 2 OCR.
     */
    @Query(
        """
        UPDATE indexed_photos
        SET faceIndexed = 1, faceCount = 0
        WHERE faceIndexed = 0
          AND (
              category = 'SCREENSHOT'
              OR lower(folderName) LIKE '%screenshot%'
              OR lower(fileName) LIKE 'screenshot%'
              OR lower(fileName) LIKE 'screen_shot%'
          )
        """
    )
    suspend fun fastMarkObviousScreenshotsFaceDone(): Int

    /**
     * Skips tiny icons/stickers/thumbnails (<96px or <6KB) that contain neither recognizable faces
     * nor readable document text.
     */
    @Query(
        """
        UPDATE indexed_photos
        SET faceIndexed = 1, ocrIndexed = 1, isIndexed = 1
        WHERE (faceIndexed = 0 OR ocrIndexed = 0)
          AND (
              (width > 0 AND width < 96)
              OR (height > 0 AND height < 96)
              OR (fileSizeBytes > 0 AND fileSizeBytes < 6144)
          )
        """
    )
    suspend fun fastMarkTinyImagesDone(): Int

    @Query("SELECT COUNT(*) FROM indexed_photos WHERE isIndexed = 0")
    suspend fun countUnindexedPhotos(): Int

    @Query("SELECT COUNT(*) FROM indexed_photos")
    fun observeTotalPhotoCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM indexed_photos")
    suspend fun getTotalPhotoCountNow(): Int

    @Query("SELECT COUNT(*) FROM indexed_photos WHERE isIndexed = 1")
    fun observeIndexedPhotoCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM indexed_photos WHERE faceIndexed = 1")
    fun observeFaceIndexedPhotoCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPhoto(photo: IndexedPhotoEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertPhotosIgnore(photos: List<IndexedPhotoEntity>): List<Long>

    @Update
    suspend fun updatePhoto(photo: IndexedPhotoEntity)

    @Update
    suspend fun updatePhotos(photos: List<IndexedPhotoEntity>)

    @Query("UPDATE indexed_photos SET userOverrideCategory = :overrideCategory WHERE id = :photoId")
    suspend fun setUserCategoryOverride(photoId: Long, overrideCategory: String?)

    @Query("UPDATE indexed_photos SET isFavorite = :favorite WHERE id = :photoId")
    suspend fun setPhotoFavorite(photoId: Long, favorite: Boolean)

    @Query("UPDATE indexed_photos SET visualSignature = :signature WHERE id = :photoId")
    suspend fun updateVisualSignature(photoId: Long, signature: String)

    @Query(
        """
        UPDATE indexed_photos
        SET category = :category,
            categoryConfidence = :categoryConfidence,
            ocrText = :ocrText,
            visualSignature = CASE WHEN :visualSignature != '' THEN :visualSignature ELSE visualSignature END,
            ocrIndexed = 1,
            isIndexed = CASE WHEN faceIndexed = 1 THEN 1 ELSE isIndexed END
        WHERE id = :photoId
        """
    )
    suspend fun updateOnDemandOcrAndVisual(
        photoId: Long,
        category: String,
        categoryConfidence: Float,
        ocrText: String,
        visualSignature: String
    )

    @Query("UPDATE indexed_photos SET aiTags = :aiTags WHERE id = :photoId")
    suspend fun updateOnDemandAiTags(photoId: Long, aiTags: String)

    @Query(
        """
        UPDATE indexed_photos
        SET faceCount = :faceCount,
            faceIndexed = 1,
            aiTags = CASE WHEN :aiTags != '' THEN :aiTags ELSE aiTags END,
            isIndexed = CASE WHEN ocrIndexed = 1 THEN 1 ELSE isIndexed END
        WHERE id = :photoId
        """
    )
    suspend fun updateOnDemandFaceAndTags(photoId: Long, faceCount: Int, aiTags: String)

    @Query("SELECT aiTags FROM indexed_photos WHERE aiTags != '' ORDER BY createdAt DESC LIMIT :limit")
    fun observeRecentAiTags(limit: Int = 800): Flow<List<String>>

    @Query("SELECT * FROM indexed_photos ORDER BY createdAt DESC")
    suspend fun getAllPhotosSnapshot(): List<IndexedPhotoEntity>

    @Query("SELECT id, contentUri FROM indexed_photos")
    suspend fun getAllPhotoIdAndUri(): List<PhotoIdUriRow>

    @Query("SELECT COUNT(*) FROM indexed_photos WHERE isFavorite = 1")
    fun observeFavoriteCount(): Flow<Int>

    @Query(
        """
        SELECT COALESCE(SUM(cnt), 0) FROM (
            SELECT COUNT(*) AS cnt FROM indexed_photos
            WHERE sizeHash != ''
            GROUP BY sizeHash
            HAVING COUNT(*) > 1
        )
        """
    )
    fun observeDuplicatePhotoCount(): Flow<Int>

    @Query(
        """
        SELECT COALESCE(SUM(totalBytes), 0) FROM (
            SELECT SUM(fileSizeBytes) AS totalBytes FROM indexed_photos
            WHERE sizeHash != ''
            GROUP BY sizeHash
            HAVING COUNT(*) > 1
        )
        """
    )
    fun observeDuplicateTotalBytes(): Flow<Long>

    @Query("SELECT COUNT(*) FROM indexed_photos WHERE fileSizeBytes >= 5242880")
    fun observeLargePhotoCount(): Flow<Int>

    @Query("SELECT COALESCE(SUM(fileSizeBytes), 0) FROM indexed_photos WHERE fileSizeBytes >= 5242880")
    fun observeLargePhotoBytes(): Flow<Long>

    @Query("SELECT COUNT(*) FROM indexed_photos WHERE isLocked = 0 AND COALESCE(userOverrideCategory, category) = 'SCREENSHOT'")
    fun observeScreenshotCount(): Flow<Int>

    @Query("SELECT COALESCE(SUM(fileSizeBytes), 0) FROM indexed_photos WHERE isLocked = 0 AND COALESCE(userOverrideCategory, category) = 'SCREENSHOT'")
    fun observeScreenshotBytes(): Flow<Long>

    @Query("SELECT COUNT(*) FROM indexed_photos WHERE isLocked = 0 AND COALESCE(userOverrideCategory, category) = 'SCREENSHOT' AND createdAt > 0 AND createdAt < :cutoffMillis")
    fun observeOldScreenshotCount(cutoffMillis: Long): Flow<Int>

    @Query("SELECT COALESCE(SUM(fileSizeBytes), 0) FROM indexed_photos WHERE isLocked = 0 AND COALESCE(userOverrideCategory, category) = 'SCREENSHOT' AND createdAt > 0 AND createdAt < :cutoffMillis")
    fun observeOldScreenshotBytes(cutoffMillis: Long): Flow<Long>

    @Query("SELECT COUNT(*) FROM indexed_photos WHERE isLocked = 0 AND LOWER(folderName) LIKE '%whatsapp%'")
    fun observeWhatsappPhotoCount(): Flow<Int>

    @Query("SELECT COALESCE(SUM(fileSizeBytes), 0) FROM indexed_photos WHERE isLocked = 0 AND LOWER(folderName) LIKE '%whatsapp%'")
    fun observeWhatsappPhotoBytes(): Flow<Long>

    @Query("SELECT DISTINCT folderName FROM indexed_photos WHERE isLocked = 0 AND LOWER(folderName) LIKE '%whatsapp%'")
    suspend fun getWhatsappFolderNames(): List<String>

    @Query(
        """
        SELECT id, sizeHash, fileSizeBytes, width, height, createdAt
        FROM indexed_photos
        WHERE isLocked = 0
          AND sizeHash != ''
          AND sizeHash IN (
              SELECT sizeHash FROM indexed_photos
              WHERE isLocked = 0 AND sizeHash != ''
              GROUP BY sizeHash
              HAVING COUNT(*) > 1
          )
        ORDER BY sizeHash ASC, (width * height) DESC, createdAt DESC
        """
    )
    fun observeDuplicateCandidateRows(): Flow<List<DuplicatePhotoRow>>

    @Query(
        """
        SELECT id, contentUri, latitude, longitude, city, country, createdAt
        FROM indexed_photos
        WHERE isLocked = 0
          AND latitude IS NOT NULL
          AND longitude IS NOT NULL
          AND (latitude != 0.0 OR longitude != 0.0)
        ORDER BY createdAt DESC
        LIMIT 12000
        """
    )
    suspend fun getGeoTaggedPhotosForMap(): List<MapPhotoPinRow>

    @Query("DELETE FROM indexed_photos WHERE assetId IN (:assetIds)")
    suspend fun deleteByAssetIds(assetIds: List<String>)

    @Query("DELETE FROM indexed_photos WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    @Query("UPDATE indexed_photos SET isIndexed = 0, faceIndexed = 0, ocrIndexed = 0, ocrText = '', aiTags = '', faceCount = 0, category = 'PHOTO', categoryConfidence = 0, visualSignature = ''")
    suspend fun resetAllIndexingFlags()

    @Query("UPDATE indexed_photos SET faceIndexed = 0, faceCount = 0")
    suspend fun resetFaceIndexingOnly()

    @Query("DELETE FROM indexed_photos")
    suspend fun deleteAllPhotos()

    // Document category counts
    @Query(
        """
        SELECT COALESCE(userOverrideCategory, category) AS effectiveCategory, COUNT(*) AS totalCount
        FROM indexed_photos
        GROUP BY COALESCE(userOverrideCategory, category)
        """
    )
    fun observeCategoryCounts(): Flow<List<CategoryCountRow>>

    // Source folders with counts
    @Query(
        """
        SELECT folderName, COUNT(*) AS totalCount
        FROM indexed_photos
        WHERE folderName != ''
        GROUP BY folderName
        ORDER BY totalCount DESC
        """
    )
    fun observeFolders(): Flow<List<FolderCountRow>>

    // Places grouped by Country + City
    @Query(
        """
        SELECT COALESCE(NULLIF(country, ''), 'Unknown Country') AS country,
               COALESCE(NULLIF(city, ''), 'Unknown City') AS city,
               COUNT(*) AS totalCount,
               MAX(contentUri) AS samplePhotoUri
        FROM indexed_photos
        WHERE (city IS NOT NULL AND city != '') OR (country IS NOT NULL AND country != '')
        GROUP BY country, city
        ORDER BY totalCount DESC
        """
    )
    fun observePlaces(): Flow<List<PlaceCountRow>>

    // Faces & Clusters
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFace(face: PhotoFaceEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFaces(faces: List<PhotoFaceEntity>)

    @Query("DELETE FROM photo_faces WHERE photoId = :photoId")
    suspend fun deleteFacesForPhoto(photoId: Long)

    @Query("DELETE FROM photo_faces WHERE photoId IN (:photoIds)")
    suspend fun deleteFacesForPhotos(photoIds: List<Long>)

    @Query("DELETE FROM photo_faces")
    suspend fun deleteAllFaces()

    @Query("SELECT * FROM photo_faces")
    suspend fun getAllFaces(): List<PhotoFaceEntity>

    @Query("SELECT COUNT(*) FROM photo_faces")
    suspend fun getFaceCountNow(): Int

    @Query("SELECT COUNT(*) FROM face_clusters WHERE displayName NOT LIKE 'Person %' OR contactName IS NOT NULL")
    suspend fun countNamedClustersNow(): Int

    @Query("SELECT length(embeddingBlob) FROM photo_faces LIMIT 1")
    suspend fun getSampleFaceEmbeddingBytes(): Int?

    @Query("SELECT embeddingBlob FROM photo_faces LIMIT :limit")
    suspend fun getSampleFaceEmbeddings(limit: Int = 12): List<ByteArray>

    @Query("SELECT * FROM photo_faces WHERE id = :faceId LIMIT 1")
    suspend fun getFaceById(faceId: Long): PhotoFaceEntity?

    @Query("SELECT * FROM photo_faces WHERE clusterId = :clusterId ORDER BY userConfirmed DESC, faceAreaRatio DESC")
    suspend fun getFacesForCluster(clusterId: Long): List<PhotoFaceEntity>

    @Query(
        """
        SELECT f.id AS faceId, f.photoId AS photoId, p.contentUri AS photoUri,
               f.clusterId AS clusterId, f.faceThumbPath AS faceThumbPath,
               f.boxLeft AS boxLeft, f.boxTop AS boxTop, f.boxWidth AS boxWidth, f.boxHeight AS boxHeight,
               f.embeddingBlob AS embeddingBlob, f.headYaw AS headYaw,
               f.userConfirmed AS userConfirmed
        FROM photo_faces f
        INNER JOIN indexed_photos p ON f.photoId = p.id
        """
    )
    suspend fun getAllFacesWithPhotoMeta(): List<FaceWithPhotoMetaRow>

    @Query("UPDATE photo_faces SET clusterId = :targetClusterId WHERE id = :faceId")
    suspend fun reassignSingleFace(faceId: Long, targetClusterId: Long)

    @Query("UPDATE photo_faces SET clusterId = :targetClusterId WHERE id IN (:faceIds)")
    suspend fun bulkAssignFacesToCluster(faceIds: List<Long>, targetClusterId: Long)

    @Query("SELECT id FROM photo_faces WHERE photoId IN (:photoIds) AND clusterId = :clusterId")
    suspend fun getFaceIdsForPhotosInCluster(photoIds: List<Long>, clusterId: Long): List<Long>

    @Query("UPDATE photo_faces SET clusterId = :targetClusterId, userConfirmed = :confirmed WHERE id = :faceId")
    suspend fun reassignAndConfirmFace(faceId: Long, targetClusterId: Long, confirmed: Boolean = true)

    @Query("UPDATE photo_faces SET userConfirmed = :confirmed WHERE id = :faceId")
    suspend fun setFaceUserConfirmed(faceId: Long, confirmed: Boolean)

    @Query(
        """
        SELECT f.id AS faceId, f.photoId AS photoId, f.clusterId AS clusterId,
               c.displayName AS displayName, c.contactId AS contactId, c.contactName AS contactName,
               COALESCE(f.faceThumbPath, c.representativeThumbPath) AS faceThumbPath,
               f.boxLeft AS boxLeft, f.boxTop AS boxTop, f.boxWidth AS boxWidth, f.boxHeight AS boxHeight,
               f.smilingProb AS smilingProb, f.leftEyeOpenProb AS leftEyeOpenProb,
               f.rightEyeOpenProb AS rightEyeOpenProb, f.faceAreaRatio AS faceAreaRatio
        FROM photo_faces f
        LEFT JOIN face_clusters c ON f.clusterId = c.id
        WHERE f.photoId = :photoId
        """
    )
    fun observeFacesForPhoto(photoId: Long): Flow<List<FaceWithClusterRow>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCluster(cluster: FaceClusterEntity): Long

    @Update
    suspend fun updateCluster(cluster: FaceClusterEntity)

    @Query(
        """
        UPDATE face_clusters
        SET centroidBlob = :centroidBlob,
            photoCount = :photoCount,
            representativeThumbPath = COALESCE(:representativeThumbPath, representativeThumbPath)
        WHERE id = :clusterId
        """
    )
    suspend fun updateClusterCentroidAndCount(
        clusterId: Long,
        centroidBlob: ByteArray,
        photoCount: Int,
        representativeThumbPath: String?
    )

    @Query("SELECT * FROM face_clusters ORDER BY isPinned DESC, photoCount DESC, displayName ASC")
    fun observeFaceClusters(): Flow<List<FaceClusterEntity>>

    @Query("SELECT * FROM face_clusters")
    suspend fun getAllFaceClusters(): List<FaceClusterEntity>

    @Query("SELECT * FROM face_clusters WHERE id = :clusterId LIMIT 1")
    suspend fun getClusterById(clusterId: Long): FaceClusterEntity?

    @Query("UPDATE face_clusters SET displayName = :newName WHERE id = :clusterId")
    suspend fun renameCluster(clusterId: Long, newName: String)

    @Query("UPDATE face_clusters SET isPinned = :pinned WHERE id = :clusterId")
    suspend fun setClusterPinned(clusterId: Long, pinned: Boolean)

    @Query("UPDATE face_clusters SET isHidden = :hidden WHERE id = :clusterId")
    suspend fun setClusterHidden(clusterId: Long, hidden: Boolean)

    @Query("UPDATE face_clusters SET contactId = :contactId, contactName = :contactName, displayName = :contactName WHERE id = :clusterId")
    suspend fun linkClusterToContact(clusterId: Long, contactId: String, contactName: String)

    @Query("UPDATE photo_faces SET clusterId = :targetClusterId WHERE clusterId = :sourceClusterId")
    suspend fun reassignFacesToCluster(sourceClusterId: Long, targetClusterId: Long)

    @Query("UPDATE photo_faces SET clusterId = :targetClusterId, userConfirmed = 1 WHERE clusterId = :sourceClusterId")
    suspend fun reassignAndConfirmFacesToCluster(sourceClusterId: Long, targetClusterId: Long)

    @Query("UPDATE photo_faces SET clusterId = :targetClusterId, userConfirmed = 1 WHERE id IN (:faceIds)")
    suspend fun bulkAssignAndConfirmFaces(faceIds: List<Long>, targetClusterId: Long)

    @Query("DELETE FROM face_clusters WHERE id = :clusterId")
    suspend fun deleteClusterById(clusterId: Long)

    @Query("DELETE FROM face_clusters WHERE id IN (:clusterIds)")
    suspend fun deleteClustersByIds(clusterIds: List<Long>)

    @Query("DELETE FROM face_clusters")
    suspend fun deleteAllClusters()

    @Query(
        """
        UPDATE face_clusters
        SET photoCount = (
            SELECT COUNT(DISTINCT photoId) FROM photo_faces WHERE clusterId = face_clusters.id
        )
        """
    )
    suspend fun refreshAllClusterCounts()

    @Query("DELETE FROM face_clusters WHERE photoCount <= 0")
    suspend fun pruneEmptyClusters()

    // Face match negative rejections (active Yes/No learning)
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertFaceRejection(rejection: FaceRejectionEntity)

    @Query("SELECT * FROM face_rejections")
    suspend fun getAllFaceRejections(): List<FaceRejectionEntity>

    @Query("DELETE FROM face_rejections WHERE faceId = :faceId AND clusterId = :clusterId")
    suspend fun deleteFaceRejection(faceId: Long, clusterId: Long)

    @Query("DELETE FROM face_rejections")
    suspend fun deleteAllFaceRejections()

    // Location cache
    @Query("SELECT * FROM location_cache WHERE gridKey = :gridKey LIMIT 1")
    suspend fun getLocationCache(gridKey: String): LocationCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLocationCache(cache: LocationCacheEntity)

    @Query("DELETE FROM location_cache")
    suspend fun clearLocationCache()

    // Fast Year & Month timeline jump buckets (indexed GROUP BY on createdAt — <12ms on 50k photos)
    @Query(
        """
        SELECT
            CAST(strftime('%Y', createdAt / 1000, 'unixepoch', 'localtime') AS INTEGER) AS year,
            CAST(strftime('%m', createdAt / 1000, 'unixepoch', 'localtime') AS INTEGER) AS month,
            COUNT(*) AS totalCount
        FROM indexed_photos
        WHERE createdAt > 0
        GROUP BY year, month
        ORDER BY year DESC, month DESC
        """
    )
    fun observeTimelineMonthBuckets(): Flow<List<TimelineMonthBucketRow>>

    @Query("SELECT COUNT(*) FROM photo_faces")
    suspend fun getTotalFaceCountNow(): Int

    /**
     * Ultra-fast (<2ms) covering-index person-name lookup using face_clusters + photo_faces(clusterId, photoId).
     * Eliminates 35,000-row correlated EXISTS scans when searching by a person's name (e.g., "B2").
     */
    @Query(
        """
        SELECT DISTINCT pf.photoId
        FROM photo_faces pf
        INNER JOIN face_clusters fc ON pf.clusterId = fc.id
        WHERE fc.isHidden = 0
          AND (fc.displayName LIKE :likeQuery OR fc.contactName LIKE :likeQuery)
        """
    )
    suspend fun findPhotoIdsByPersonNameLike(likeQuery: String): List<Long>

    // Saved 1-tap search shortcuts
    @Query("SELECT * FROM saved_search_shortcuts ORDER BY createdAt DESC")
    fun observeSavedSearchShortcuts(): Flow<List<SavedSearchShortcutEntity>>

    @Query("SELECT * FROM saved_search_shortcuts ORDER BY createdAt DESC")
    suspend fun getAllSavedSearchShortcuts(): List<SavedSearchShortcutEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSavedSearchShortcut(shortcut: SavedSearchShortcutEntity): Long

    @Query("DELETE FROM saved_search_shortcuts WHERE id = :id")
    suspend fun deleteSavedSearchShortcut(id: Long)

    // Private Locked Vault (Fingerprint / Device Screen Lock / Offline PIN)
    @Query("SELECT COUNT(*) FROM indexed_photos WHERE isLocked = 1")
    fun observeLockedPhotoCount(): Flow<Int>

    @Query("UPDATE indexed_photos SET isLocked = :locked WHERE id = :photoId")
    suspend fun setPhotoLocked(photoId: Long, locked: Boolean)

    @Query("UPDATE indexed_photos SET isLocked = :locked WHERE id IN (:photoIds)")
    suspend fun setPhotosLocked(photoIds: List<Long>, locked: Boolean)

    // Backup & Restore helpers (compact snapshot of user-customized photo states)
    @Query(
        """
        SELECT * FROM indexed_photos
        WHERE isFavorite = 1 OR isLocked = 1 OR userOverrideCategory IS NOT NULL
        """
    )
    suspend fun getCustomizedPhotosForBackup(): List<IndexedPhotoEntity>

    @Query("SELECT * FROM indexed_photos WHERE fileName = :fileName AND fileSizeBytes = :fileSizeBytes LIMIT 1")
    suspend fun findPhotoByNameAndSize(fileName: String, fileSizeBytes: Long): IndexedPhotoEntity?

    // Best-Shot & Blurry/Closed-Eyes Cleaner queries
    @Query(
        """
        SELECT * FROM indexed_photos
        WHERE isLocked = 0 AND createdAt > 0
          AND COALESCE(userOverrideCategory, category) = 'PHOTO'
        ORDER BY createdAt DESC
        LIMIT :limit
        """
    )
    suspend fun getRecentPhotosForBestShotScan(limit: Int = 5000): List<IndexedPhotoEntity>

    @Query(
        """
        SELECT DISTINCT p.* FROM indexed_photos p
        INNER JOIN photo_faces pf ON pf.photoId = p.id
        WHERE p.isLocked = 0
          AND pf.leftEyeOpenProb >= 0.0 AND pf.leftEyeOpenProb < 0.35
          AND pf.rightEyeOpenProb >= 0.0 AND pf.rightEyeOpenProb < 0.35
        ORDER BY p.createdAt DESC
        LIMIT :limit
        """
    )
    suspend fun getClosedEyePhotos(limit: Int = 250): List<IndexedPhotoEntity>

    // Fast lightweight projection for Auto-Album Generator (GPS + Date clustering over 35k+ photos)
    @Query(
        """
        SELECT id, contentUri, createdAt, latitude, longitude, city, country, faceCount, isFavorite, width, height, aiTags
        FROM indexed_photos
        WHERE isLocked = 0
          AND createdAt > 0
          AND COALESCE(userOverrideCategory, category) = 'PHOTO'
        ORDER BY createdAt ASC
        """
    )
    suspend fun getPhotosForAutoAlbums(): List<AutoAlbumPhotoRow>

    @Query("SELECT * FROM indexed_photos WHERE id IN (:ids)")
    suspend fun getPhotosByIds(ids: List<Long>): List<IndexedPhotoEntity>

    // Permanent Auto-Album Cache & User Overrides (Rename / Pin / Hide)
    @Query("SELECT * FROM saved_auto_albums ORDER BY isPinned DESC, endMillis DESC")
    fun observeSavedAutoAlbums(): Flow<List<SavedAutoAlbumEntity>>

    @Query("SELECT * FROM saved_auto_albums")
    suspend fun getAllSavedAutoAlbums(): List<SavedAutoAlbumEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSavedAutoAlbums(albums: List<SavedAutoAlbumEntity>)

    @Query("DELETE FROM saved_auto_albums WHERE albumId IN (:albumIds)")
    suspend fun deleteSavedAutoAlbumsByIds(albumIds: List<String>)

    @Query("UPDATE saved_auto_albums SET customTitle = :customTitle, updatedAt = :updatedAt WHERE albumId = :albumId")
    suspend fun renameSavedAutoAlbum(albumId: String, customTitle: String?, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE saved_auto_albums SET isPinned = :pinned, updatedAt = :updatedAt WHERE albumId = :albumId")
    suspend fun setSavedAutoAlbumPinned(albumId: String, pinned: Boolean, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE saved_auto_albums SET isHidden = :hidden, updatedAt = :updatedAt WHERE albumId = :albumId")
    suspend fun setSavedAutoAlbumHidden(albumId: String, hidden: Boolean, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE saved_auto_albums SET isHidden = 0")
    suspend fun unhideAllSavedAutoAlbums()

    // Best sharp/smiling photos for a named person's Highlight Reel
    @Query(
        """
        SELECT p.id, p.contentUri, p.createdAt, p.latitude, p.longitude, p.city, p.country,
               p.faceCount, p.isFavorite, p.width, p.height, p.aiTags
        FROM indexed_photos p
        INNER JOIN photo_faces pf ON pf.photoId = p.id
        WHERE pf.clusterId = :clusterId
          AND p.isLocked = 0
          AND COALESCE(p.userOverrideCategory, p.category) = 'PHOTO'
        GROUP BY p.id
        ORDER BY p.isFavorite DESC,
                 MAX(pf.smilingProb) DESC,
                 MAX(pf.faceAreaRatio) DESC,
                 p.createdAt DESC
        LIMIT :limit
        """
    )
    suspend fun getBestPhotosForPersonHighlight(clusterId: Long, limit: Int = 18): List<AutoAlbumPhotoRow>
}

data class AssetSyncSnapshot(
    val assetId: String,
    val modifiedAt: Long,
    val fileSizeBytes: Long,
    val isIndexed: Boolean
)

data class PhotoIdUriRow(
    val id: Long,
    val contentUri: String
)

data class AutoAlbumPhotoRow(
    val id: Long,
    val contentUri: String,
    val createdAt: Long,
    val latitude: Double?,
    val longitude: Double?,
    val city: String?,
    val country: String?,
    val faceCount: Int,
    val isFavorite: Boolean,
    val width: Int,
    val height: Int,
    val aiTags: String
)

data class DuplicatePhotoRow(
    val id: Long,
    val sizeHash: String,
    val fileSizeBytes: Long,
    val width: Int,
    val height: Int,
    val createdAt: Long
)

data class MapPhotoPinRow(
    val id: Long,
    val contentUri: String,
    val latitude: Double,
    val longitude: Double,
    val city: String?,
    val country: String?,
    val createdAt: Long
)



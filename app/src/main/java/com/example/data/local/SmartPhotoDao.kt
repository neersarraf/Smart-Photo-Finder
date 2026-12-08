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

    @Query("SELECT assetId, modifiedAt, isIndexed FROM indexed_photos")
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

    @Query("DELETE FROM indexed_photos WHERE assetId IN (:assetIds)")
    suspend fun deleteByAssetIds(assetIds: List<String>)

    @Query("DELETE FROM indexed_photos WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    @Query("UPDATE indexed_photos SET isIndexed = 0, faceIndexed = 0, ocrIndexed = 0, ocrText = '', faceCount = 0, category = 'PHOTO', categoryConfidence = 0")
    suspend fun resetAllIndexingFlags()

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

    @Query("SELECT * FROM photo_faces WHERE id = :faceId LIMIT 1")
    suspend fun getFaceById(faceId: Long): PhotoFaceEntity?

    @Query("UPDATE photo_faces SET clusterId = :targetClusterId WHERE id = :faceId")
    suspend fun reassignSingleFace(faceId: Long, targetClusterId: Long)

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
            representativeThumbPath = COALESCE(representativeThumbPath, :representativeThumbPath)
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

    @Query("DELETE FROM face_clusters WHERE id = :clusterId")
    suspend fun deleteClusterById(clusterId: Long)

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

    // Location cache
    @Query("SELECT * FROM location_cache WHERE gridKey = :gridKey LIMIT 1")
    suspend fun getLocationCache(gridKey: String): LocationCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLocationCache(cache: LocationCacheEntity)

    @Query("DELETE FROM location_cache")
    suspend fun clearLocationCache()
}

data class AssetSyncSnapshot(
    val assetId: String,
    val modifiedAt: Long,
    val isIndexed: Boolean
)

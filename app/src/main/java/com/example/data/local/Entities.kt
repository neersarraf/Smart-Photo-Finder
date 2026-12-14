package com.example.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.domain.model.PhotoCategory

@Entity(
    tableName = "indexed_photos",
    indices = [
        Index(value = ["assetId"], unique = true),
        Index(value = ["category"]),
        Index(value = ["userOverrideCategory"]),
        Index(value = ["fileSizeBytes"]),
        Index(value = ["createdAt"]),
        Index(value = ["folderName"]),
        Index(value = ["city"]),
        Index(value = ["country"]),
        Index(value = ["faceCount"]),
        Index(value = ["mimeType"]),
        Index(value = ["orientation"]),
        Index(value = ["sizeHash"]),
        Index(value = ["faceIndexed"]),
        Index(value = ["ocrIndexed"]),
        Index(value = ["isFavorite"]),
        Index(value = ["isLocked"]),
        Index(value = ["createdAt", "category"]),
        Index(value = ["folderName", "createdAt"])
    ]
)
data class IndexedPhotoEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val assetId: String,
    val contentUri: String,
    val filePath: String,
    val fileName: String,
    val folderName: String,
    val fileSizeBytes: Long,
    val width: Int,
    val height: Int,
    val mimeType: String,
    val formatTag: String,
    val orientation: String,
    val createdAt: Long,
    val modifiedAt: Long,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val city: String? = null,
    val state: String? = null,
    val country: String? = null,
    val category: String = PhotoCategory.PHOTO.dbValue,
    val categoryConfidence: Float = 0f,
    val userOverrideCategory: String? = null,
    val faceCount: Int = 0,
    val ocrText: String = "",
    val hasExifCamera: Boolean = false,
    val cameraMakeModel: String? = null,
    val sizeHash: String = "",
    val isIndexed: Boolean = false,
    val faceIndexed: Boolean = false,
    val ocrIndexed: Boolean = false,
    val isFavorite: Boolean = false,
    val isLocked: Boolean = false,
    val visualSignature: String = "",
    val aiTags: String = ""
) {
    val effectiveCategory: PhotoCategory
        get() = PhotoCategory.fromDb(userOverrideCategory ?: category)
}

@Entity(
    tableName = "photo_faces",
    foreignKeys = [
        ForeignKey(
            entity = IndexedPhotoEntity::class,
            parentColumns = ["id"],
            childColumns = ["photoId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["photoId"]),
        Index(value = ["clusterId"]),
        Index(value = ["clusterId", "photoId"])
    ]
)
data class PhotoFaceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val photoId: Long,
    val clusterId: Long? = null,
    val boxLeft: Float,
    val boxTop: Float,
    val boxWidth: Float,
    val boxHeight: Float,
    val faceThumbPath: String? = null,
    @ColumnInfo(typeAffinity = ColumnInfo.BLOB)
    val embeddingBlob: ByteArray,
    val smilingProb: Float = -1f,
    val leftEyeOpenProb: Float = -1f,
    val rightEyeOpenProb: Float = -1f,
    val headYaw: Float = 0f,
    val headRoll: Float = 0f,
    val faceAreaRatio: Float = 0f,
    val userConfirmed: Boolean = false
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is PhotoFaceEntity) return false
        return id == other.id && photoId == other.photoId && clusterId == other.clusterId
    }

    override fun hashCode(): Int = (id * 31 + photoId).toInt()
}

@Entity(
    tableName = "face_clusters",
    indices = [
        Index(value = ["contactId"]),
        Index(value = ["displayName"])
    ]
)
data class FaceClusterEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val displayName: String,
    val contactId: String? = null,
    val contactName: String? = null,
    val representativePhotoId: Long? = null,
    val representativePhotoUri: String? = null,
    val representativeThumbPath: String? = null,
    val representativeBoxLeft: Float = 0f,
    val representativeBoxTop: Float = 0f,
    val representativeBoxWidth: Float = 1f,
    val representativeBoxHeight: Float = 1f,
    @ColumnInfo(typeAffinity = ColumnInfo.BLOB)
    val centroidBlob: ByteArray,
    val photoCount: Int = 1,
    val isPinned: Boolean = false,
    val isHidden: Boolean = false
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is FaceClusterEntity) return false
        return id == other.id &&
            displayName == other.displayName &&
            contactId == other.contactId &&
            representativePhotoUri == other.representativePhotoUri &&
            representativeThumbPath == other.representativeThumbPath &&
            representativeBoxLeft == other.representativeBoxLeft &&
            representativeBoxTop == other.representativeBoxTop &&
            representativeBoxWidth == other.representativeBoxWidth &&
            representativeBoxHeight == other.representativeBoxHeight &&
            photoCount == other.photoCount &&
            isPinned == other.isPinned &&
            isHidden == other.isHidden
    }

    override fun hashCode(): Int = id.hashCode()
}

/**
 * Persistent negative feedback pairs recorded when the user taps "No, Different" during
 * Yes/No face match confirmation or splits a face out of a person cluster.
 */
@Entity(
    tableName = "face_rejections",
    indices = [
        Index(value = ["faceId", "clusterId"], unique = true),
        Index(value = ["clusterId"])
    ]
)
data class FaceRejectionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val faceId: Long,
    val clusterId: Long,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "location_cache")
data class LocationCacheEntity(
    @PrimaryKey val gridKey: String,
    val locality: String? = null,
    val city: String? = null,
    val state: String? = null,
    val country: String? = null,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "saved_search_shortcuts")
data class SavedSearchShortcutEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val iconKey: String = "SEARCH",
    val criteriaJson: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "saved_auto_albums",
    indices = [
        Index(value = ["isPinned"]),
        Index(value = ["isHidden"]),
        Index(value = ["endMillis"])
    ]
)
data class SavedAutoAlbumEntity(
    @PrimaryKey val albumId: String,
    val defaultTitle: String,
    val customTitle: String? = null,
    val subtitle: String,
    val type: String,
    val startMillis: Long,
    val endMillis: Long,
    val dateRangeLabel: String,
    val locationLabel: String? = null,
    val distanceFromHomeKm: Int? = null,
    val centerLatitude: Double? = null,
    val centerLongitude: Double? = null,
    val photoIdsCsv: String,
    val highlightIdsCsv: String,
    val coverUrisCsv: String,
    val isPinned: Boolean = false,
    val isHidden: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis()
)

data class TimelineMonthBucketRow(
    val year: Int,
    val month: Int,
    val totalCount: Int
)

data class CategoryCountRow(
    val effectiveCategory: String,
    val totalCount: Int
)

data class FolderCountRow(
    val folderName: String,
    val totalCount: Int
)

data class PlaceCountRow(
    val country: String,
    val city: String,
    val totalCount: Int,
    val samplePhotoUri: String?
)

data class FaceWithClusterRow(
    val faceId: Long,
    val photoId: Long,
    val clusterId: Long?,
    val displayName: String?,
    val contactId: String?,
    val contactName: String?,
    val faceThumbPath: String?,
    val boxLeft: Float,
    val boxTop: Float,
    val boxWidth: Float,
    val boxHeight: Float,
    val smilingProb: Float = -1f,
    val leftEyeOpenProb: Float = -1f,
    val rightEyeOpenProb: Float = -1f,
    val faceAreaRatio: Float = 0f
)

data class FaceWithPhotoMetaRow(
    val faceId: Long,
    val photoId: Long,
    val photoUri: String,
    val clusterId: Long?,
    val faceThumbPath: String?,
    val boxLeft: Float = 0f,
    val boxTop: Float = 0f,
    val boxWidth: Float = 1f,
    val boxHeight: Float = 1f,
    @ColumnInfo(typeAffinity = ColumnInfo.BLOB)
    val embeddingBlob: ByteArray,
    val headYaw: Float = 0f,
    val userConfirmed: Boolean = false
)

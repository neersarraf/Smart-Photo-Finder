package com.example.data.repository

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import com.example.data.ai.FaceRecognitionService
import com.example.data.ai.LocationExifService
import com.example.data.ai.OcrDocumentClassifierService
import com.example.data.contacts.ContactsService
import com.example.data.indexing.PhotoIndexingOrchestrator
import com.example.data.local.CategoryCountRow
import com.example.data.local.FaceClusterEntity
import com.example.data.local.FaceWithClusterRow
import com.example.data.local.FilterQueryBuilder
import com.example.data.local.FolderCountRow
import com.example.data.local.IndexedPhotoEntity
import com.example.data.local.PlaceCountRow
import com.example.data.local.PreferencesRepository
import com.example.data.local.SmartPhotoDatabase
import com.example.data.update.GitHubUpdateChecker
import com.example.domain.model.AppSettings
import com.example.domain.model.DeviceContact
import com.example.domain.model.IndexingProgress
import com.example.domain.model.PhotoCategory
import com.example.domain.model.PhotoFilterCriteria
import com.example.domain.model.ThemeMode
import com.example.domain.model.UpdateCheckState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

data class VisualSearchResult(
    val matchedPhotoIds: List<Long>,
    val summaryLabel: String,
    val extractedText: String = ""
)

class SmartPhotoRepository(
    private val context: Context,
    private val database: SmartPhotoDatabase,
    private val preferences: PreferencesRepository,
    val ocrClassifier: OcrDocumentClassifierService,
    val faceRecognition: FaceRecognitionService,
    val locationExifService: LocationExifService,
    private val contactsService: ContactsService,
    val indexer: PhotoIndexingOrchestrator,
    private val updateChecker: GitHubUpdateChecker = GitHubUpdateChecker()
) {
    private val dao = database.smartPhotoDao()

    val settingsFlow: Flow<AppSettings> = preferences.settingsFlow
    val indexingProgress: StateFlow<IndexingProgress> = indexer.progress
    val totalPhotoCount: Flow<Int> = dao.observeTotalPhotoCount()
    val indexedPhotoCount: Flow<Int> = dao.observeIndexedPhotoCount()
    val categoryCounts: Flow<List<CategoryCountRow>> = dao.observeCategoryCounts()
    val folders: Flow<List<FolderCountRow>> = dao.observeFolders()
    val places: Flow<List<PlaceCountRow>> = dao.observePlaces()
    val faceClusters: Flow<List<FaceClusterEntity>> = dao.observeFaceClusters()

    fun observeFilteredPhotos(criteria: PhotoFilterCriteria): Flow<List<IndexedPhotoEntity>> {
        val ftsIds = if (criteria.searchQuery.isNotBlank()) {
            database.searchFtsPhotoIds(criteria.searchQuery)
        } else {
            emptyList()
        }
        return dao.observeFilteredPhotos(FilterQueryBuilder.buildPhotosQuery(criteria, ftsIds))
    }

    fun observeFilteredCount(criteria: PhotoFilterCriteria): Flow<Int> {
        val ftsIds = if (criteria.searchQuery.isNotBlank()) {
            database.searchFtsPhotoIds(criteria.searchQuery)
        } else {
            emptyList()
        }
        return dao.observeFilteredCount(FilterQueryBuilder.buildCountQuery(criteria, ftsIds))
    }

    fun observePhotoById(photoId: Long): Flow<IndexedPhotoEntity?> = dao.observePhotoById(photoId)

    fun observeFacesForPhoto(photoId: Long): Flow<List<FaceWithClusterRow>> = dao.observeFacesForPhoto(photoId)

    suspend fun setUserCategoryOverride(photoId: Long, category: PhotoCategory) {
        dao.setUserCategoryOverride(photoId, category.dbValue)
    }

    suspend fun deletePhotosFromIndex(photoIds: List<Long>) {
        if (photoIds.isEmpty()) return
        dao.deleteByIds(photoIds)
        photoIds.forEach { database.deleteFtsEntry(it) }
        dao.refreshAllClusterCounts()
        dao.pruneEmptyClusters()
    }

    suspend fun renameCluster(clusterId: Long, newName: String) {
        val trimmed = newName.trim()
        if (trimmed.isNotEmpty()) {
            dao.renameCluster(clusterId, trimmed)
        }
    }

    suspend fun linkClusterToContact(clusterId: Long, contact: DeviceContact) {
        dao.linkClusterToContact(clusterId, contact.id, contact.name)
    }

    suspend fun mergeClusters(sourceClusterId: Long, targetClusterId: Long) {
        if (sourceClusterId == targetClusterId) return
        val source = dao.getClusterById(sourceClusterId) ?: return
        val target = dao.getClusterById(targetClusterId) ?: return
        val mergedCentroid = FaceRecognitionService.blendCentroid(
            existing = FaceRecognitionService.fromByteArray(target.centroidBlob),
            incoming = FaceRecognitionService.fromByteArray(source.centroidBlob),
            existingWeight = target.photoCount
        )
        dao.reassignFacesToCluster(sourceClusterId, targetClusterId)
        dao.updateCluster(
            target.copy(
                centroidBlob = FaceRecognitionService.toByteArray(mergedCentroid),
                photoCount = target.photoCount + source.photoCount
            )
        )
        dao.deleteClusterById(sourceClusterId)
        dao.refreshAllClusterCounts()
    }

    suspend fun loadContacts(query: String = ""): List<DeviceContact> =
        contactsService.loadDeviceContacts(query)

    suspend fun visualFaceSearch(bitmap: Bitmap): VisualSearchResult = withContext(Dispatchers.Default) {
        val threshold = preferences.settingsFlow.first().faceMatchThreshold
        val queryFaces = faceRecognition.detectAndEmbed(bitmap)
        if (queryFaces.isEmpty()) {
            return@withContext VisualSearchResult(emptyList(), "No face detected in camera frame")
        }
        val primaryEmbedding = queryFaces.first().embedding
        val storedFaces = dao.getAllFaces()
        val photoBestScore = mutableMapOf<Long, Float>()
        for (face in storedFaces) {
            val storedVec = FaceRecognitionService.fromByteArray(face.embeddingBlob)
            val sim = FaceRecognitionService.cosineSimilarity(primaryEmbedding, storedVec)
            if (sim >= threshold * 0.88f) {
                val prev = photoBestScore[face.photoId] ?: -1f
                if (sim > prev) photoBestScore[face.photoId] = sim
            }
        }
        val rankedIds = photoBestScore.entries
            .sortedByDescending { it.value }
            .map { it.key }
        VisualSearchResult(
            matchedPhotoIds = rankedIds,
            summaryLabel = "Camera Face Match (${rankedIds.size})"
        )
    }

    suspend fun visualDocumentSearch(bitmap: Bitmap): VisualSearchResult = withContext(Dispatchers.Default) {
        val (fullText, keywords) = ocrClassifier.extractSearchKeywords(bitmap)
        if (keywords.isEmpty()) {
            return@withContext VisualSearchResult(emptyList(), "No readable text found in camera frame", fullText)
        }
        val idScores = mutableMapOf<Long, Int>()
        // Query FTS5 per keyword so partial document matches rank cleanly
        for (kw in keywords) {
            val hits = database.searchFtsPhotoIds(kw, limit = 120)
            for (id in hits) {
                idScores[id] = (idScores[id] ?: 0) + 1
            }
        }
        val rankedIds = idScores.entries
            .sortedByDescending { it.value }
            .map { it.key }
        VisualSearchResult(
            matchedPhotoIds = rankedIds,
            summaryLabel = "Doc Match: ${keywords.take(3).joinToString(", ")}",
            extractedText = fullText
        )
    }

    suspend fun getCurrentLocation(): Pair<Double, Double>? =
        locationExifService.getCurrentDeviceLocation()

    suspend fun clearAiCaches() {
        indexer.stop()
        dao.resetAllIndexingFlags()
        dao.deleteAllFaces()
        dao.deleteAllClusters()
        dao.clearLocationCache()
        database.clearFtsTable()
        com.example.data.ai.BitmapSafeDecoder.clearFaceThumbnailCache(context)
    }

    suspend fun setFaceMatchThreshold(threshold: Float) = preferences.setFaceMatchThreshold(threshold)
    suspend fun setChargingOnlyIndexing(enabled: Boolean) = preferences.setChargingOnlyIndexing(enabled)
    suspend fun setThemeMode(mode: ThemeMode) = preferences.setThemeMode(mode)
    suspend fun setOnboardingCompleted(done: Boolean) = preferences.setOnboardingCompleted(done)
    suspend fun addCustomFolderUri(uri: Uri) = preferences.addCustomFolderUri(uri.toString())
    suspend fun removeCustomFolderUri(uriString: String) = preferences.removeCustomFolderUri(uriString)
    suspend fun setGitHubRepoSlug(slug: String) = preferences.setGitHubRepoSlug(slug)
    suspend fun setAutoCheckUpdates(enabled: Boolean) = preferences.setAutoCheckUpdates(enabled)
    suspend fun setDismissedUpdateTag(tag: String) = preferences.setDismissedUpdateTag(tag)

    suspend fun checkForGitHubUpdate(repoSlug: String): UpdateCheckState =
        updateChecker.checkLatestRelease(repoSlug)

    companion object {
        @Volatile
        private var INSTANCE: SmartPhotoRepository? = null

        fun getInstance(context: Context): SmartPhotoRepository {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: run {
                    val appContext = context.applicationContext
                    val db = SmartPhotoDatabase.getInstance(appContext)
                    val prefs = PreferencesRepository(appContext)
                    val ocr = OcrDocumentClassifierService(appContext)
                    val face = FaceRecognitionService(appContext)
                    val loc = LocationExifService(appContext, db.smartPhotoDao())
                    val contacts = ContactsService(appContext)
                    val indexer = PhotoIndexingOrchestrator(
                        context = appContext,
                        database = db,
                        preferences = prefs,
                        ocrClassifier = ocr,
                        faceRecognition = face,
                        locationExifService = loc
                    )
                    SmartPhotoRepository(
                        context = appContext,
                        database = db,
                        preferences = prefs,
                        ocrClassifier = ocr,
                        faceRecognition = face,
                        locationExifService = loc,
                        contactsService = contacts,
                        indexer = indexer
                    ).also { INSTANCE = it }
                }
            }
        }
    }
}

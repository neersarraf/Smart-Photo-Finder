package com.example.data.repository

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import com.example.data.ai.BitmapSafeDecoder
import com.example.data.ai.FaceRecognitionService
import com.example.data.ai.LocationExifService
import com.example.data.ai.OcrDocumentClassifierService
import com.example.data.contacts.ContactsService
import com.example.data.indexing.PhotoIndexingOrchestrator
import com.example.data.local.CategoryCountRow
import com.example.data.local.FaceClusterEntity
import com.example.data.local.FaceRejectionEntity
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

data class SimilarClusterSuggestion(
    val source: FaceClusterEntity,
    val target: FaceClusterEntity,
    val similarity: Float
) {
    val pairKey: String
        get() = "${minOf(source.id, target.id)}_${maxOf(source.id, target.id)}"
}

/**
 * A borderline face match candidate surfaced for rapid Google Photos-style Yes / No confirmation.
 */
data class FaceMatchCandidate(
    val faceId: Long,
    val photoId: Long,
    val photoUri: String,
    val faceThumbPath: String?,
    val currentClusterId: Long?,
    val targetCluster: FaceClusterEntity,
    val similarity: Float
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
    val faceIndexedPhotoCount: Flow<Int> = dao.observeFaceIndexedPhotoCount()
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

    suspend fun setClusterPinned(clusterId: Long, pinned: Boolean) {
        dao.setClusterPinned(clusterId, pinned)
    }

    suspend fun setClusterHidden(clusterId: Long, hidden: Boolean) {
        dao.setClusterHidden(clusterId, hidden)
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
                photoCount = target.photoCount + source.photoCount,
                isPinned = target.isPinned || source.isPinned,
                isHidden = false
            )
        )
        dao.deleteClusterById(sourceClusterId)
        dao.refreshAllClusterCounts()
    }

    suspend fun reassignFaceToCluster(faceId: Long, targetClusterId: Long) {
        val face = dao.getFaceById(faceId) ?: return
        if (face.clusterId == targetClusterId) return
        val target = dao.getClusterById(targetClusterId) ?: return
        val blended = FaceRecognitionService.blendCentroid(
            existing = FaceRecognitionService.fromByteArray(target.centroidBlob),
            incoming = FaceRecognitionService.fromByteArray(face.embeddingBlob),
            existingWeight = target.photoCount
        )
        dao.reassignSingleFace(faceId, targetClusterId)
        dao.updateCluster(
            target.copy(
                centroidBlob = FaceRecognitionService.toByteArray(blended),
                isHidden = false
            )
        )
        dao.refreshAllClusterCounts()
        dao.pruneEmptyClusters()
    }

    suspend fun splitFaceToNewCluster(faceId: Long, photoUri: String, newName: String) {
        val face = dao.getFaceById(faceId) ?: return
        val oldClusterId = face.clusterId
        val cleanName = newName.trim().ifEmpty { "Person ${dao.getAllFaceClusters().size + 1}" }
        val newClusterId = dao.insertCluster(
            FaceClusterEntity(
                displayName = cleanName,
                representativePhotoId = face.photoId,
                representativePhotoUri = photoUri,
                representativeThumbPath = face.faceThumbPath,
                representativeBoxLeft = face.boxLeft,
                representativeBoxTop = face.boxTop,
                representativeBoxWidth = face.boxWidth,
                representativeBoxHeight = face.boxHeight,
                centroidBlob = face.embeddingBlob,
                photoCount = 1
            )
        )
        dao.reassignAndConfirmFace(faceId, newClusterId, confirmed = true)
        if (oldClusterId != null && oldClusterId != newClusterId) {
            dao.insertFaceRejection(FaceRejectionEntity(faceId = faceId, clusterId = oldClusterId))
            recomputeClusterCentroid(oldClusterId)
        }
        dao.refreshAllClusterCounts()
        dao.pruneEmptyClusters()
    }

    /**
     * Computes borderline face match candidates for named people (or a specific person) using
     * multi-prototype neural similarity against unnamed clusters, filtering out user rejections.
     */
    suspend fun computeBorderlineMatchCandidates(
        targetClusterId: Long? = null,
        maxCandidates: Int = 30
    ): List<FaceMatchCandidate> = withContext(Dispatchers.Default) {
        val threshold = preferences.settingsFlow.first().faceMatchThreshold
        val minBorderline = (threshold - 0.16f).coerceAtLeast(0.42f)

        val allClusters = dao.getAllFaceClusters().filter { !it.isHidden && it.photoCount > 0 }
        if (allClusters.isEmpty()) return@withContext emptyList()
        val clusterById = allClusters.associateBy { it.id }

        val namedTargets = if (targetClusterId != null) {
            listOfNotNull(clusterById[targetClusterId])
        } else {
            allClusters.filter { !it.displayName.startsWith("Person ") || !it.contactName.isNullOrBlank() }
        }
        if (namedTargets.isEmpty()) return@withContext emptyList()

        val allFaces = dao.getAllFacesWithPhotoMeta()
        if (allFaces.isEmpty()) return@withContext emptyList()

        val facesByCluster = allFaces.groupBy { it.clusterId }
        val rejectedPairs = dao.getAllFaceRejections()
            .map { "${it.faceId}_${it.clusterId}" }
            .toHashSet()

        // Build multi-prototype anchor pool (centroid + up to 8 confirmed/best faces) per target person
        val targetPrototypes = namedTargets.associate { cluster ->
            val centroid = FaceRecognitionService.fromByteArray(cluster.centroidBlob)
            val anchors = mutableListOf(centroid)
            val clusterFaces = facesByCluster[cluster.id].orEmpty()
                .sortedByDescending { if (it.userConfirmed) 2 else 1 }
            for (f in clusterFaces) {
                if (anchors.size >= 9) break
                val vec = FaceRecognitionService.fromByteArray(f.embeddingBlob)
                if (f.userConfirmed || anchors.none { FaceRecognitionService.cosineSimilarity(it, vec) >= 0.88f }) {
                    anchors.add(vec)
                }
            }
            cluster.id to anchors
        }

        // Only propose faces from UNNAMED clusters (never steal faces already assigned to another named person)
        val candidatePool = allFaces.filter { face ->
            val owner = face.clusterId?.let { clusterById[it] }
            val ownerIsNamed = owner != null && (!owner.displayName.startsWith("Person ") || !owner.contactName.isNullOrBlank())
            !ownerIsNamed
        }

        val matches = mutableListOf<FaceMatchCandidate>()
        for (face in candidatePool) {
            val faceVec = FaceRecognitionService.fromByteArray(face.embeddingBlob)
            var bestTarget: FaceClusterEntity? = null
            var bestSim = -1f

            for (target in namedTargets) {
                if (face.clusterId == target.id) continue
                if ("${face.faceId}_${target.id}" in rejectedPairs) continue
                val prototypes = targetPrototypes[target.id] ?: continue
                var maxProtoSim = -1f
                for (proto in prototypes) {
                    val s = FaceRecognitionService.cosineSimilarity(faceVec, proto)
                    if (s > maxProtoSim) maxProtoSim = s
                }
                if (maxProtoSim >= minBorderline && maxProtoSim > bestSim) {
                    bestSim = maxProtoSim
                    bestTarget = target
                }
            }

            if (bestTarget != null) {
                matches.add(
                    FaceMatchCandidate(
                        faceId = face.faceId,
                        photoId = face.photoId,
                        photoUri = face.photoUri,
                        faceThumbPath = face.faceThumbPath,
                        currentClusterId = face.clusterId,
                        targetCluster = bestTarget,
                        similarity = bestSim
                    )
                )
            }
        }

        matches.sortedByDescending { it.similarity }.take(maxCandidates)
    }

    /**
     * User tapped "Yes, Same Person": assigns face to target person, marks it as a confirmed
     * identity anchor, recomputes weighted centroid, and pulls along closely matching siblings
     * from the same unnamed cluster.
     */
    suspend fun confirmFaceMatch(faceId: Long, targetClusterId: Long): Int = withContext(Dispatchers.IO) {
        val face = dao.getFaceById(faceId) ?: return@withContext 0
        val oldClusterId = face.clusterId
        val confirmedVec = FaceRecognitionService.fromByteArray(face.embeddingBlob)
        val threshold = preferences.settingsFlow.first().faceMatchThreshold

        dao.reassignAndConfirmFace(faceId, targetClusterId, confirmed = true)
        dao.deleteFaceRejection(faceId, targetClusterId)
        var addedCount = 1

        // Ripple auto-pull: if the old unnamed cluster has sibling faces that strongly match this confirmed face, pull them too!
        if (oldClusterId != null && oldClusterId != targetClusterId) {
            val oldCluster = dao.getClusterById(oldClusterId)
            val oldIsUnnamed = oldCluster != null && oldCluster.displayName.startsWith("Person ") && oldCluster.contactName.isNullOrBlank()
            if (oldIsUnnamed) {
                val rejectedSet = dao.getAllFaceRejections()
                    .filter { it.clusterId == targetClusterId }
                    .map { it.faceId }
                    .toHashSet()
                val siblings = dao.getFacesForCluster(oldClusterId)
                for (sib in siblings) {
                    if (sib.id == faceId || sib.id in rejectedSet) continue
                    val sibVec = FaceRecognitionService.fromByteArray(sib.embeddingBlob)
                    val sim = FaceRecognitionService.cosineSimilarity(confirmedVec, sibVec)
                    if (sim >= maxOf(threshold, 0.62f)) {
                        dao.reassignSingleFace(sib.id, targetClusterId)
                        addedCount++
                    }
                }
            }
        }

        recomputeClusterCentroid(targetClusterId)
        if (oldClusterId != null && oldClusterId != targetClusterId) {
            recomputeClusterCentroid(oldClusterId)
        }
        dao.refreshAllClusterCounts()
        dao.pruneEmptyClusters()
        addedCount
    }

    /**
     * User tapped "No, Different": permanently records rejection so this face is never
     * suggested for this person again.
     */
    suspend fun rejectFaceMatch(faceId: Long, targetClusterId: Long) {
        dao.insertFaceRejection(FaceRejectionEntity(faceId = faceId, clusterId = targetClusterId))
    }

    private suspend fun recomputeClusterCentroid(clusterId: Long) {
        val cluster = dao.getClusterById(clusterId) ?: return
        val faces = dao.getFacesForCluster(clusterId)
        if (faces.isEmpty()) return
        val weighted = faces.map { f ->
            val weight = if (f.userConfirmed) 2.2f else 1.0f
            FaceRecognitionService.fromByteArray(f.embeddingBlob) to weight
        }
        val newCentroid = FaceRecognitionService.computeWeightedCentroid(weighted) ?: return
        dao.updateCluster(
            cluster.copy(
                centroidBlob = FaceRecognitionService.toByteArray(newCentroid),
                photoCount = faces.map { it.photoId }.distinct().size
            )
        )
    }

    fun computeSimilarClusterSuggestions(
        clusters: List<FaceClusterEntity>,
        dismissedPairs: Set<String>,
        minSimilarity: Float = 0.72f
    ): List<SimilarClusterSuggestion> {
        val visible = clusters.filter { !it.isHidden && it.photoCount > 0 }.take(60)
        if (visible.size < 2) return emptyList()
        val vectors = visible.associate { it.id to FaceRecognitionService.fromByteArray(it.centroidBlob) }
        val suggestions = mutableListOf<SimilarClusterSuggestion>()
        for (i in visible.indices) {
            for (j in i + 1 until visible.size) {
                val a = visible[i]
                val b = visible[j]
                val key = "${minOf(a.id, b.id)}_${maxOf(a.id, b.id)}"
                if (key in dismissedPairs) continue
                val vecA = vectors[a.id] ?: continue
                val vecB = vectors[b.id] ?: continue
                val sim = FaceRecognitionService.cosineSimilarity(vecA, vecB)
                if (sim >= minSimilarity) {
                    // Suggest merging the smaller/unnamed cluster into the larger/named cluster
                    val aNamed = !a.displayName.startsWith("Person ")
                    val bNamed = !b.displayName.startsWith("Person ")
                    val (target, source) = when {
                        aNamed && !bNamed -> a to b
                        bNamed && !aNamed -> b to a
                        a.photoCount >= b.photoCount -> a to b
                        else -> b to a
                    }
                    suggestions.add(SimilarClusterSuggestion(source = source, target = target, similarity = sim))
                }
            }
        }
        return suggestions.sortedByDescending { it.similarity }.take(5)
    }

    suspend fun loadContacts(query: String = ""): List<DeviceContact> =
        contactsService.loadDeviceContacts(query)

    suspend fun visualFaceSearch(
        bitmap: Bitmap,
        labelPrefix: String = "Camera Face Match"
    ): VisualSearchResult = withContext(Dispatchers.Default) {
        val threshold = preferences.settingsFlow.first().faceMatchThreshold
        val queryFaces = faceRecognition.detectAndEmbed(bitmap)
        if (queryFaces.isEmpty()) {
            return@withContext VisualSearchResult(emptyList(), "No clear face detected in selected photo")
        }
        // Pick the largest prominent face in the query image
        val primaryFace = queryFaces.maxByOrNull { it.faceAreaRatio } ?: queryFaces.first()
        val primaryEmbedding = primaryFace.embedding
        val storedFaces = dao.getAllFaces()
        val photoBestScore = mutableMapOf<Long, Float>()
        for (face in storedFaces) {
            val storedVec = FaceRecognitionService.fromByteArray(face.embeddingBlob)
            val sim = FaceRecognitionService.cosineSimilarity(primaryEmbedding, storedVec)
            if (sim >= threshold * 0.86f) {
                val prev = photoBestScore[face.photoId] ?: -1f
                if (sim > prev) photoBestScore[face.photoId] = sim
            }
        }
        val rankedIds = photoBestScore.entries
            .sortedByDescending { it.value }
            .map { it.key }
        VisualSearchResult(
            matchedPhotoIds = rankedIds,
            summaryLabel = "$labelPrefix (${rankedIds.size})"
        )
    }

    suspend fun visualFaceSearchFromUri(uri: Uri): VisualSearchResult = withContext(Dispatchers.IO) {
        val bitmap = BitmapSafeDecoder.decodeFastThumbnail(context, uri, maxDimension = 720)
            ?: return@withContext VisualSearchResult(emptyList(), "Could not read selected photo")
        try {
            visualFaceSearch(bitmap, labelPrefix = "Photo Face Match")
        } finally {
            bitmap.recycle()
        }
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
        dao.deleteAllFaceRejections()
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

    val installedSigningCertSha256: String? by lazy {
        com.example.data.update.AppSigningInfoHelper.getInstalledSigningCertSha256(context)
    }

    suspend fun checkForGitHubUpdate(repoSlug: String): UpdateCheckState =
        updateChecker.checkLatestRelease(
            rawRepoSlug = repoSlug,
            installedSigningCertSha256 = installedSigningCertSha256
        )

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

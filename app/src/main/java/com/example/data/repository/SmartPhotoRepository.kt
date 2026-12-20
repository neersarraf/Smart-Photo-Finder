package com.example.data.repository

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import com.example.data.ai.BitmapSafeDecoder
import com.example.data.ai.FaceRecognitionService
import com.example.data.ai.LocationExifService
import com.example.data.ai.OcrDocumentClassifierService
import com.example.data.ai.PhotoSceneTagService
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
import com.example.data.local.SavedAutoAlbumEntity
import com.example.data.local.SavedSearchShortcutEntity
import com.example.data.local.SmartPhotoDatabase
import com.example.data.update.GitHubUpdateChecker
import com.example.domain.model.AppSettings
import com.example.domain.model.AutoAlbum
import com.example.domain.model.AutoAlbumType
import com.example.domain.model.DeviceContact
import com.example.domain.model.IndexingProgress
import com.example.domain.model.OnThisDayMemory
import com.example.domain.model.PeopleHighlightReel
import com.example.domain.model.PhotoCategory
import com.example.domain.model.PhotoFilterCriteria
import com.example.data.ai.SimilarPhotoEngine
import com.example.data.ai.SimilarSearchResult
import com.example.domain.model.CleanupSummary
import com.example.domain.model.MapPhotoCluster
import com.example.domain.model.SavedSearchCriteriaPayload
import com.example.domain.model.ThemeMode
import com.example.domain.model.TimelineMonthSummary
import com.example.domain.model.TimelineYearSummary
import com.example.domain.model.UpdateCheckState
import com.example.domain.model.toPhotoFilterCriteria
import com.example.domain.model.toSavedPayload
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.text.DateFormatSymbols
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext

data class VisualSearchResult(
    val matchedPhotoIds: List<Long>,
    val summaryLabel: String,
    val extractedText: String = "",
    val matchedClusterId: Long? = null,
    val queryFacePreview: Bitmap? = null,
    val queryEmbedding: FloatArray? = null,
    val isPersonSearch: Boolean = false,
    val strictMode: Boolean = false
)

data class DetectedQueryFace(
    val index: Int,
    val previewBitmap: Bitmap,
    val embedding: FloatArray,
    val boxLeft: Float,
    val boxTop: Float,
    val boxWidth: Float,
    val boxHeight: Float,
    val matchedClusterId: Long? = null,
    val matchedClusterName: String? = null
)

sealed class PhotoPersonSearchOutcome {
    data class Matched(val result: VisualSearchResult) : PhotoPersonSearchOutcome()
    data class NeedsFaceSelection(val faces: List<DetectedQueryFace>) : PhotoPersonSearchOutcome()
    data class NoFaceFound(val message: String) : PhotoPersonSearchOutcome()
}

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
    val boxLeft: Float = 0f,
    val boxTop: Float = 0f,
    val boxWidth: Float = 1f,
    val boxHeight: Float = 1f,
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
    val sceneTagger: PhotoSceneTagService,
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
    val favoriteCount: Flow<Int> = dao.observeFavoriteCount()
    val lockedPhotoCount: Flow<Int> = dao.observeLockedPhotoCount()
    val recentSearchesFlow: Flow<List<String>> = preferences.recentSearchesFlow
    val recentAiTags: Flow<List<String>> = dao.observeRecentAiTags(800)
    val savedSearchShortcuts: Flow<List<SavedSearchShortcutEntity>> = dao.observeSavedSearchShortcuts()

    private val shortcutJson = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    private val backupService by lazy {
        com.example.data.backup.IndexBackupService(context, dao, preferences)
    }

    val timelineYears: Flow<List<TimelineYearSummary>> = dao.observeTimelineMonthBuckets().map { buckets ->
        val shortMonths = DateFormatSymbols.getInstance(Locale.getDefault()).shortMonths
        val fullMonths = DateFormatSymbols.getInstance(Locale.getDefault()).months
        buckets
            .filter { it.year in 1990..2100 && it.month in 1..12 }
            .groupBy { it.year }
            .entries
            .sortedByDescending { it.key }
            .map { (year, rows) ->
                val monthItems = rows
                    .sortedByDescending { it.month }
                    .map { r ->
                        val shortName = shortMonths.getOrNull(r.month - 1)?.takeIf { it.isNotBlank() } ?: "M${r.month}"
                        val fullName = fullMonths.getOrNull(r.month - 1)?.takeIf { it.isNotBlank() } ?: shortName
                        TimelineMonthSummary(
                            year = r.year,
                            month = r.month,
                            shortLabel = shortName,
                            fullLabel = "$fullName ${r.year}",
                            totalCount = r.totalCount
                        )
                    }
                TimelineYearSummary(
                    year = year,
                    totalCount = rows.sumOf { it.totalCount },
                    months = monthItems
                )
            }
    }

    suspend fun saveSearchShortcut(title: String, criteria: PhotoFilterCriteria): Long = withContext(Dispatchers.IO) {
        val iconKey = when {
            criteria.selectedClusterIds.isNotEmpty() || criteria.faceFilterMode != null -> "PERSON"
            criteria.categories.any { it.isDocumentType } -> "DOCUMENT"
            criteria.selectedCities.isNotEmpty() || criteria.selectedCountries.isNotEmpty() || criteria.locationFilterMode != null -> "PLACE"
            criteria.dateFromMillis != null || criteria.dateToMillis != null || criteria.datePreset != null -> "DATE"
            criteria.favoritesOnly -> "FAVORITE"
            else -> "SEARCH"
        }
        val json = shortcutJson.encodeToString(criteria.toSavedPayload())
        dao.insertSavedSearchShortcut(
            SavedSearchShortcutEntity(
                title = title.trim().take(40),
                iconKey = iconKey,
                criteriaJson = json
            )
        )
    }

    suspend fun deleteSearchShortcut(id: Long) = withContext(Dispatchers.IO) {
        dao.deleteSavedSearchShortcut(id)
    }

    fun decodeShortcutCriteria(shortcut: SavedSearchShortcutEntity): PhotoFilterCriteria? = runCatching {
        shortcutJson.decodeFromString<SavedSearchCriteriaPayload>(shortcut.criteriaJson).toPhotoFilterCriteria()
    }.getOrNull()

    // In-memory decoded face embedding cache for <15ms person searches & Strict Match toggles on 35k+ libraries
    private val faceCacheLock = Any()
    @Volatile
    private var cachedFaceRowCount: Int = -1
    @Volatile
    private var cachedDecodedFaces: List<Pair<com.example.data.local.PhotoFaceEntity, FloatArray>>? = null
    @Volatile
    private var cachedFacesByCluster: Map<Long, List<Pair<com.example.data.local.PhotoFaceEntity, FloatArray>>>? = null

    fun invalidateFaceEmbeddingCache() {
        synchronized(faceCacheLock) {
            cachedFaceRowCount = -1
            cachedDecodedFaces = null
            cachedFacesByCluster = null
        }
    }

    private suspend fun getOrLoadDecodedFaceCache(): Pair<
        List<Pair<com.example.data.local.PhotoFaceEntity, FloatArray>>,
        Map<Long, List<Pair<com.example.data.local.PhotoFaceEntity, FloatArray>>>
        > {
        val currentCount = dao.getTotalFaceCountNow()
        synchronized(faceCacheLock) {
            val faces = cachedDecodedFaces
            val byCluster = cachedFacesByCluster
            if (currentCount == cachedFaceRowCount && faces != null && byCluster != null) {
                return faces to byCluster
            }
        }
        val storedFaces = dao.getAllFaces()
        val decoded = ArrayList<Pair<com.example.data.local.PhotoFaceEntity, FloatArray>>(storedFaces.size)
        val byCluster = HashMap<Long, MutableList<Pair<com.example.data.local.PhotoFaceEntity, FloatArray>>>()
        for (face in storedFaces) {
            val vec = FaceRecognitionService.fromByteArray(face.embeddingBlob)
            if (FaceRecognitionService.isLegacyFallbackEmbedding(vec)) continue
            val pair = face to vec
            decoded.add(pair)
            val cid = face.clusterId
            if (cid != null) {
                byCluster.getOrPut(cid) { ArrayList() }.add(pair)
            }
        }
        synchronized(faceCacheLock) {
            cachedFaceRowCount = currentCount
            cachedDecodedFaces = decoded
            cachedFacesByCluster = byCluster
        }
        return decoded to byCluster
    }

    private val oldScreenshotCutoffMillis: Long
        get() = System.currentTimeMillis() - 30L * 24L * 3600L * 1000L

    val cleanupSummary: Flow<CleanupSummary> = combine(
        combine(
            dao.observeDuplicatePhotoCount(),
            dao.observeDuplicateTotalBytes(),
            dao.observeDuplicateCandidateRows()
        ) { c, b, rows -> Triple(c, b, rows) },
        combine(dao.observeLargePhotoCount(), dao.observeLargePhotoBytes()) { c, b -> c to b },
        combine(dao.observeScreenshotCount(), dao.observeScreenshotBytes()) { c, b -> c to b },
        combine(
            dao.observeOldScreenshotCount(oldScreenshotCutoffMillis),
            dao.observeOldScreenshotBytes(oldScreenshotCutoffMillis)
        ) { c, b -> c to b },
        combine(dao.observeWhatsappPhotoCount(), dao.observeWhatsappPhotoBytes()) { c, b -> c to b }
    ) { dupTriple, large, screen, oldScreen, whatsapp ->
        val dupRows = dupTriple.third
        val redundantIds = ArrayList<Long>()
        var redundantBytes = 0L
        if (dupRows.isNotEmpty()) {
            val grouped = dupRows.groupBy { it.sizeHash }
            for ((_, group) in grouped) {
                if (group.size <= 1) continue
                // Keep the highest-resolution (or newest) copy, mark remaining as safely redundant
                val sorted = group.sortedWith(
                    compareByDescending<com.example.data.local.DuplicatePhotoRow> { it.width.toLong() * it.height.toLong() }
                        .thenByDescending { it.createdAt }
                )
                for (i in 1 until sorted.size) {
                    redundantIds.add(sorted[i].id)
                    redundantBytes += sorted[i].fileSizeBytes
                }
            }
        }
        CleanupSummary(
            duplicateCount = dupTriple.first,
            duplicateBytes = dupTriple.second,
            redundantDuplicateIds = redundantIds,
            redundantDuplicateBytes = redundantBytes,
            largeCount = large.first,
            largeBytes = large.second,
            screenshotCount = screen.first,
            screenshotBytes = screen.second,
            oldScreenshotCount = oldScreen.first,
            oldScreenshotBytes = oldScreen.second,
            whatsappCount = whatsapp.first,
            whatsappBytes = whatsapp.second
        )
    }

    suspend fun getWhatsappFolderNames(): List<String> = withContext(Dispatchers.IO) {
        dao.getWhatsappFolderNames()
    }

    suspend fun ensureFtsBackfilledIfEmpty(): Boolean = withContext(Dispatchers.IO) {
        database.ensureFtsBackfilledIfEmpty()
    }

    /**
     * Resolves both person-name photo IDs (via covering index in <2ms) and FTS5/FTS4 text/OCR/tag IDs (<5ms).
     * Also supports smart multi-token combos like "B2 Delhi" -> intersects B2's photos with Delhi's photos in <5ms!
     */
    private suspend fun resolvePreIndexedSearchIds(rawSearchQuery: String): Pair<List<Long>, List<Long>> {
        val cleanQuery = if (rawSearchQuery.isNotBlank()) {
            FilterQueryBuilder.extractCleanFtsQuery(rawSearchQuery)
        } else {
            ""
        }
        if (cleanQuery.isBlank()) return emptyList<Long>() to emptyList()

        return withContext(Dispatchers.IO) {
            val tokens = cleanQuery.split(Regex("\\s+")).filter { it.isNotEmpty() }
            val fullPattern = if (cleanQuery.length == 1) "$cleanQuery%" else "%$cleanQuery%"
            val directPersonIds = dao.findPhotoIdsByPersonNameLike(fullPattern)
            val directFtsIds = database.searchFtsPhotoIds(cleanQuery)

            if (directPersonIds.isNotEmpty() || directFtsIds.isNotEmpty() || tokens.size <= 1) {
                return@withContext directFtsIds to directPersonIds
            }

            // Smart multi-token Person + Place/OCR/Tag combo (e.g. "B2 Delhi" or "B2 birthday"):
            // Find any token that matches a person cluster and intersect with FTS results for remaining tokens.
            for (idx in tokens.indices) {
                val tok = tokens[idx]
                if (tok.length < 2) continue
                val pIds = dao.findPhotoIdsByPersonNameLike("%$tok%")
                if (pIds.isNotEmpty()) {
                    val remaining = tokens.filterIndexed { i, _ -> i != idx }.joinToString(" ")
                    val otherFts = database.searchFtsPhotoIds(remaining)
                    if (otherFts.isNotEmpty()) {
                        val otherSet = otherFts.toHashSet()
                        val intersected = pIds.filter { it in otherSet }
                        return@withContext emptyList<Long>() to intersected
                    }
                }
            }
            directFtsIds to directPersonIds
        }
    }

    fun observeFilteredPhotos(
        criteria: PhotoFilterCriteria,
        limit: Int? = null
    ): Flow<List<IndexedPhotoEntity>> = flow {
        val (ftsIds, personIds) = resolvePreIndexedSearchIds(criteria.searchQuery)
        emitAll(
            dao.observeFilteredPhotos(
                FilterQueryBuilder.buildPhotosQuery(
                    criteria = criteria,
                    ftsMatchedIds = ftsIds,
                    personMatchedIds = personIds,
                    skipHeavyBlobLikeFallback = SmartPhotoDatabase.isFtsPopulated,
                    limit = limit
                )
            )
        )
    }

    fun observeFilteredCount(criteria: PhotoFilterCriteria): Flow<Int> = flow {
        val (ftsIds, personIds) = resolvePreIndexedSearchIds(criteria.searchQuery)
        emitAll(
            dao.observeFilteredCount(
                FilterQueryBuilder.buildCountQuery(
                    criteria = criteria,
                    ftsMatchedIds = ftsIds,
                    personMatchedIds = personIds,
                    skipHeavyBlobLikeFallback = SmartPhotoDatabase.isFtsPopulated
                )
            )
        )
    }

    fun observePhotoById(photoId: Long): Flow<IndexedPhotoEntity?> = dao.observePhotoById(photoId)

    fun observeFacesForPhoto(photoId: Long): Flow<List<FaceWithClusterRow>> = dao.observeFacesForPhoto(photoId)

    suspend fun setUserCategoryOverride(photoId: Long, category: PhotoCategory) {
        dao.setUserCategoryOverride(photoId, category.dbValue)
    }

    suspend fun setPhotoFavorite(photoId: Long, favorite: Boolean) {
        dao.setPhotoFavorite(photoId, favorite)
    }

    suspend fun setPhotoLocked(photoId: Long, locked: Boolean) {
        dao.setPhotoLocked(photoId, locked)
    }

    suspend fun setPhotosLocked(photoIds: List<Long>, locked: Boolean) {
        if (photoIds.isEmpty()) return
        photoIds.chunked(500).forEach { chunk ->
            dao.setPhotosLocked(chunk, locked)
        }
    }

    suspend fun setVaultPin(pin: String) = preferences.setVaultPin(pin)

    suspend fun verifyVaultPin(pin: String): Boolean = preferences.verifyVaultPin(pin)

    suspend fun exportBackupToUri(destinationUri: Uri) = backupService.exportToUri(destinationUri)

    suspend fun importBackupFromUri(sourceUri: Uri) = backupService.importFromUri(sourceUri)

    suspend fun analyzeBestShots(): com.example.data.ai.BestShotScanReport =
        com.example.data.ai.BestShotAnalyzer.analyzeLibrary(context, dao)

    suspend fun exportPhotosToPdf(
        photos: List<IndexedPhotoEntity>,
        titlePrefix: String = "SmartPhoto"
    ) = com.example.data.export.MultiPhotoPdfExporter.exportPhotosToPdf(context, photos, titlePrefix)

    suspend fun findSimilarToPhoto(photoId: Long): SimilarSearchResult {
        val ref = dao.getPhotoById(photoId)
            ?: return SimilarSearchResult(emptyList(), "Photo not found")
        // Smart Face-Aware Routing: if the user runs "Find Similar" on a person photo (non-document,
        // non-screenshot, minimal text) with a clear prominent face, find ALL photos of that person!
        val isDocOrScreenshot = ref.effectiveCategory.isDocumentType ||
            ref.effectiveCategory == PhotoCategory.SCREENSHOT ||
            ref.ocrText.length >= 45
        if (!isDocOrScreenshot) {
            val existingFaces = withContext(Dispatchers.IO) {
                dao.getAllFaces().filter { it.photoId == photoId }
            }
            val prominent = existingFaces.maxByOrNull { it.faceAreaRatio }
            if (prominent != null && existingFaces.size == 1 && prominent.faceAreaRatio >= 0.022f) {
                val emb = FaceRecognitionService.fromByteArray(prominent.embeddingBlob)
                val personResult = searchPhotosByFaceEmbedding(
                    queryEmbedding = emb,
                    labelPrefix = "Same Person",
                    includePhotoId = photoId
                )
                if (personResult.matchedPhotoIds.size > 1) {
                    return SimilarSearchResult(
                        matchedPhotoIds = personResult.matchedPhotoIds,
                        summaryLabel = personResult.summaryLabel
                    )
                }
            }
        }
        val allPhotos = dao.getAllPhotosSnapshot()
        return SimilarPhotoEngine.findSimilarToPhoto(
            context = context,
            reference = ref,
            allPhotos = allPhotos,
            database = database,
            dao = dao,
            ocrClassifier = ocrClassifier
        )
    }

    suspend fun findSimilarToUri(uri: Uri): SimilarSearchResult {
        // Smart Face-Aware Routing: detect whether the picked photo is a clear solo person portrait
        // (and not a marksheet/receipt/screenshot with text) — if so, find ALL photos of that person!
        val probe = withContext(Dispatchers.IO) {
            BitmapSafeDecoder.decodeFastThumbnail(context, uri, maxDimension = 640)
        }
        if (probe != null) {
            try {
                val detectedFaces = withContext(Dispatchers.Default) {
                    faceRecognition.detectAndEmbed(probe, minFacePixels = 20)
                }
                val topFace = detectedFaces.maxByOrNull { it.faceAreaRatio }
                if (detectedFaces.size == 1 && topFace != null && topFace.faceAreaRatio >= 0.025f) {
                    val (_, keywords) = withContext(Dispatchers.Default) {
                        ocrClassifier.extractSearchKeywords(probe)
                    }
                    if (keywords.size <= 3) {
                        val personResult = searchPhotosByFaceEmbedding(topFace.embedding, labelPrefix = "Same Person")
                        if (personResult.matchedPhotoIds.isNotEmpty()) {
                            return SimilarSearchResult(
                                matchedPhotoIds = personResult.matchedPhotoIds,
                                summaryLabel = personResult.summaryLabel
                            )
                        }
                    }
                }
            } finally {
                probe.recycle()
            }
        }
        val allPhotos = dao.getAllPhotosSnapshot()
        return SimilarPhotoEngine.findSimilarToUri(
            context = context,
            referenceUri = uri,
            allPhotos = allPhotos,
            database = database,
            dao = dao,
            ocrClassifier = ocrClassifier
        )
    }

    /**
     * On-demand offline AI analysis when a user opens a photo that hasn't been face/scene-tagged yet:
     * runs ML Kit Face Detection + Umeyama MobileFaceNet + ML Kit Image Labeling immediately so
     * People tags, "Find Person", and AI Scene Tags appear right away even before background scan finishes.
     */
    suspend fun ensurePhotoAnalyzedOnDemand(photoId: Long) = withContext(Dispatchers.Default) {
        val photo = dao.getPhotoById(photoId) ?: return@withContext
        if (photo.faceIndexed && photo.aiTags.isNotBlank()) return@withContext

        val uri = runCatching { Uri.parse(photo.contentUri) }.getOrNull() ?: return@withContext
        val bitmap = withContext(Dispatchers.IO) {
            BitmapSafeDecoder.decodeFastThumbnail(context, uri, maxDimension = 640)
        } ?: return@withContext

        try {
            val visualLabels = sceneTagger.recognizeVisualTags(bitmap)
            var finalFaceCount = photo.faceCount
            var detectedNow = emptyList<com.example.data.ai.DetectedFaceEmbedding>()

            if (!photo.faceIndexed) {
                detectedNow = faceRecognition.detectAndEmbed(bitmap, minFacePixels = 20)
                finalFaceCount = detectedNow.size
                if (detectedNow.isNotEmpty()) {
                    val threshold = preferences.settingsFlow.first().faceMatchThreshold.coerceIn(0.48f, 0.82f)
                    val clusters = dao.getAllFaceClusters()
                    val allFaces = dao.getAllFaces()
                    val facesByCluster = allFaces.groupBy { it.clusterId }
                    val usedClusterIds = HashSet<Long>()
                    val newEntities = mutableListOf<com.example.data.local.PhotoFaceEntity>()

                    detectedNow.forEachIndexed { idx, face ->
                        var bestClusterId: Long? = null
                        var bestSim = -1f
                        for (c in clusters) {
                            if (c.id in usedClusterIds) continue
                            val centroid = FaceRecognitionService.fromByteArray(c.centroidBlob)
                            val cSim = FaceRecognitionService.cosineSimilarity(face.embedding, centroid)
                            if (cSim < (threshold - 0.055f).coerceAtLeast(0.45f)) continue
                            var maxSim = cSim
                            val cFaces = facesByCluster[c.id].orEmpty().take(6)
                            for (cf in cFaces) {
                                val s = FaceRecognitionService.cosineSimilarity(
                                    face.embedding,
                                    FaceRecognitionService.fromByteArray(cf.embeddingBlob)
                                )
                                if (s > maxSim) maxSim = s
                            }
                            if (maxSim >= threshold && maxSim > bestSim) {
                                bestSim = maxSim
                                bestClusterId = c.id
                            }
                        }

                        val thumbPath = BitmapSafeDecoder.saveCroppedFaceThumbnail(
                            context = context,
                            source = bitmap,
                            boxLeft = face.boxLeft,
                            boxTop = face.boxTop,
                            boxWidth = face.boxWidth,
                            boxHeight = face.boxHeight,
                            fileName = "face_${photo.id}_$idx.jpg"
                        )

                        val assignedClusterId = bestClusterId ?: dao.insertCluster(
                            FaceClusterEntity(
                                displayName = "Person ${clusters.size + usedClusterIds.size + 1}",
                                representativePhotoId = photo.id,
                                representativePhotoUri = photo.contentUri,
                                representativeThumbPath = thumbPath,
                                representativeBoxLeft = face.boxLeft,
                                representativeBoxTop = face.boxTop,
                                representativeBoxWidth = face.boxWidth,
                                representativeBoxHeight = face.boxHeight,
                                centroidBlob = FaceRecognitionService.toByteArray(face.embedding),
                                photoCount = 1
                            )
                        )
                        usedClusterIds.add(assignedClusterId)
                        newEntities.add(
                            com.example.data.local.PhotoFaceEntity(
                                photoId = photo.id,
                                clusterId = assignedClusterId,
                                boxLeft = face.boxLeft,
                                boxTop = face.boxTop,
                                boxWidth = face.boxWidth,
                                boxHeight = face.boxHeight,
                                faceThumbPath = thumbPath,
                                embeddingBlob = FaceRecognitionService.toByteArray(face.embedding),
                                smilingProb = face.smilingProb,
                                leftEyeOpenProb = face.leftEyeOpenProb,
                                rightEyeOpenProb = face.rightEyeOpenProb,
                                headYaw = face.headYaw,
                                headRoll = face.headRoll,
                                faceAreaRatio = face.faceAreaRatio
                            )
                        )
                    }
                    dao.deleteFacesForPhoto(photo.id)
                    dao.insertFaces(newEntities)
                    dao.refreshAllClusterCounts()
                }
            }

            val mergedVisual = (PhotoSceneTagService.parseTags(photo.aiTags) + visualLabels).distinct()
            val composedTags = sceneTagger.composePhotoTags(
                visualLabels = mergedVisual,
                category = photo.effectiveCategory,
                ocrText = photo.ocrText,
                faces = detectedNow,
                width = photo.width.takeIf { it > 0 } ?: bitmap.width,
                height = photo.height.takeIf { it > 0 } ?: bitmap.height
            )
            dao.updateOnDemandFaceAndTags(
                photoId = photo.id,
                faceCount = finalFaceCount,
                aiTags = composedTags
            )
            if (composedTags.isNotEmpty() || photo.ocrText.isNotEmpty()) {
                database.upsertFtsEntry(
                    photoId = photo.id,
                    fileName = photo.fileName,
                    folderName = photo.folderName,
                    city = photo.city.orEmpty(),
                    country = photo.country.orEmpty(),
                    ocrText = photo.ocrText,
                    aiTags = composedTags
                )
            }
        } finally {
            bitmap.recycle()
        }
    }

    suspend fun deletePhotosFromIndex(photoIds: List<Long>) {
        if (photoIds.isEmpty()) return
        dao.deleteByIds(photoIds)
        photoIds.forEach { database.deleteFtsEntry(it) }
        dao.refreshAllClusterCounts()
        dao.pruneEmptyClusters()
    }

    suspend fun renameCluster(clusterId: Long, newName: String): Int {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return 0
        dao.renameCluster(clusterId, trimmed)
        return autoMergeHighConfidenceMatches(targetClusterId = clusterId)
    }

    suspend fun linkClusterToContact(clusterId: Long, contact: DeviceContact): Int {
        dao.linkClusterToContact(clusterId, contact.id, contact.name)
        return autoMergeHighConfidenceMatches(targetClusterId = clusterId)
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
        invalidateFaceEmbeddingCache()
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
        invalidateFaceEmbeddingCache()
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
        invalidateFaceEmbeddingCache()
    }

    /**
     * Re-groups all stored 192-D face embeddings into clean, pure person clusters in ~1-2s
     * without re-decoding or re-scanning photo files.
     */
    suspend fun reclusterStoredFacesCleanly(thresholdOverride: Float? = null): Int {
        val count = indexer.reclusterStoredFacesCleanly(thresholdOverride)
        invalidateFaceEmbeddingCache()
        return count
    }

    suspend fun ensureClusterPurityUpgradedIfNeeded(): Boolean =
        indexer.ensureClusterPurityUpgradedIfNeeded()

    /**
     * Removes one or more wrongly-grouped photos from a person's album ("Not this person"),
     * records permanent negative rejections so they never merge back into this person,
     * moves them into a separate unnamed cluster, and recomputes the person's pure centroid.
     */
    suspend fun removePhotosFromCluster(photoIds: List<Long>, clusterId: Long): Int = withContext(Dispatchers.IO) {
        if (photoIds.isEmpty()) return@withContext 0
        val faceIds = dao.getFaceIdsForPhotosInCluster(photoIds, clusterId)
        if (faceIds.isEmpty()) return@withContext 0

        val faces = faceIds.mapNotNull { dao.getFaceById(it) }
        if (faces.isEmpty()) return@withContext 0

        val firstFace = faces.first()
        val repPhotoUri = dao.getPhotoById(firstFace.photoId)?.contentUri
        val nextNum = dao.getAllFaceClusters().size + 1
        val splitClusterId = dao.insertCluster(
            FaceClusterEntity(
                displayName = "Person $nextNum",
                representativePhotoId = firstFace.photoId,
                representativePhotoUri = repPhotoUri,
                representativeThumbPath = firstFace.faceThumbPath,
                representativeBoxLeft = firstFace.boxLeft,
                representativeBoxTop = firstFace.boxTop,
                representativeBoxWidth = firstFace.boxWidth,
                representativeBoxHeight = firstFace.boxHeight,
                centroidBlob = firstFace.embeddingBlob,
                photoCount = faces.map { it.photoId }.distinct().size
            )
        )

        for (face in faces) {
            dao.insertFaceRejection(FaceRejectionEntity(faceId = face.id, clusterId = clusterId))
            dao.reassignAndConfirmFace(face.id, splitClusterId, confirmed = false)
        }
        recomputeClusterCentroid(clusterId)
        recomputeClusterCentroid(splitClusterId)
        dao.refreshAllClusterCounts()
        dao.pruneEmptyClusters()
        faces.size
    }

    /**
     * Automatically merges clear high-confidence (>=72%) matches without bothering the user:
     * 1) Pulls unnamed faces whose multi-prototype similarity to a named person is >= 0.72f
     *    (with hard centroid floor & same-photo must-not-link protection)
     * 2) Merges duplicate unnamed clusters whose centroid similarity is >= 0.72f and never co-occur in a photo.
     * Always respects user rejections and never merges two differently named people.
     */
    suspend fun autoMergeHighConfidenceMatches(
        targetClusterId: Long? = null,
        autoMergeThreshold: Float = AUTO_MERGE_HIGH_CONFIDENCE
    ): Int = withContext(Dispatchers.Default) {
        val allClusters = dao.getAllFaceClusters().filter { !it.isHidden && it.photoCount > 0 }
        if (allClusters.size < 2) return@withContext 0
        val clusterById = allClusters.associateBy { it.id }

        val namedTargets = if (targetClusterId != null) {
            listOfNotNull(clusterById[targetClusterId])
        } else {
            allClusters.filter { !it.displayName.startsWith("Person ") || !it.contactName.isNullOrBlank() }
        }

        val allFaces = dao.getAllFacesWithPhotoMeta()
        val rejectedPairs = dao.getAllFaceRejections()
            .map { "${it.faceId}_${it.clusterId}" }
            .toHashSet()

        val photosByCluster = HashMap<Long, HashSet<Long>>(allClusters.size * 2)
        for (f in allFaces) {
            val cid = f.clusterId ?: continue
            photosByCluster.getOrPut(cid) { HashSet() }.add(f.photoId)
        }

        val affectedClusterIds = mutableSetOf<Long>()
        var mergedFacesCount = 0

        // Pass 1: Automatically pull >=72% matching unnamed faces into named people
        if (namedTargets.isNotEmpty() && allFaces.isNotEmpty()) {
            val facesByCluster = allFaces.groupBy { it.clusterId }
            val targetPrototypes = namedTargets.associate { cluster ->
                val centroid = FaceRecognitionService.fromByteArray(cluster.centroidBlob)
                val anchors = mutableListOf(centroid)
                val clusterFaces = facesByCluster[cluster.id].orEmpty()
                    .sortedByDescending { if (it.userConfirmed) 2 else 1 }
                for (f in clusterFaces) {
                    if (anchors.size >= 7) break
                    val vec = FaceRecognitionService.fromByteArray(f.embeddingBlob)
                    if (f.userConfirmed || anchors.none { FaceRecognitionService.cosineSimilarity(it, vec) >= 0.88f }) {
                        anchors.add(vec)
                    }
                }
                cluster.id to anchors
            }

            val unnamedFacePool = allFaces.filter { face ->
                val owner = face.clusterId?.let { clusterById[it] }
                val ownerIsNamed = owner != null && (!owner.displayName.startsWith("Person ") || !owner.contactName.isNullOrBlank())
                !ownerIsNamed
            }

            for (face in unnamedFacePool) {
                val faceVec = FaceRecognitionService.fromByteArray(face.embeddingBlob)
                var bestTargetId: Long? = null
                var bestSim = -1f
                for (target in namedTargets) {
                    if (face.clusterId == target.id) continue
                    if ("${face.faceId}_${target.id}" in rejectedPairs) continue
                    // Same-photo must-not-link guard
                    if (face.photoId in photosByCluster[target.id].orEmpty()) continue

                    val prototypes = targetPrototypes[target.id] ?: continue
                    val centroidSim = FaceRecognitionService.cosineSimilarity(faceVec, prototypes[0])
                    if (centroidSim < autoMergeThreshold - 0.05f) continue
                    var maxSim = centroidSim
                    for (idx in 1 until prototypes.size) {
                        val s = FaceRecognitionService.cosineSimilarity(faceVec, prototypes[idx])
                        if (s > maxSim) maxSim = s
                    }
                    if (maxSim >= autoMergeThreshold && maxSim > bestSim) {
                        bestSim = maxSim
                        bestTargetId = target.id
                    }
                }
                if (bestTargetId != null) {
                    dao.reassignSingleFace(face.faceId, bestTargetId)
                    photosByCluster.getOrPut(bestTargetId) { HashSet() }.add(face.photoId)
                    affectedClusterIds.add(bestTargetId)
                    face.clusterId?.let { affectedClusterIds.add(it) }
                    mergedFacesCount++
                }
            }
        }

        // Pass 2: Strictly non-transitive duplicate cluster merge at >=72% with same-photo guard
        if (targetClusterId == null) {
            val freshClusters = dao.getAllFaceClusters()
                .filter { !it.isHidden && it.photoCount > 0 }
                .sortedByDescending { it.photoCount }
            val vectors = freshClusters.associate { it.id to FaceRecognitionService.fromByteArray(it.centroidBlob) }
            val absorbed = HashSet<Long>()

            for (i in freshClusters.indices) {
                val a = freshClusters[i]
                if (a.id in absorbed) continue
                val vecA = vectors[a.id] ?: continue
                val aNamed = !a.displayName.startsWith("Person ") || !a.contactName.isNullOrBlank()
                val photosA = photosByCluster[a.id].orEmpty()

                for (j in i + 1 until freshClusters.size) {
                    val b = freshClusters[j]
                    if (b.id in absorbed) continue
                    val bNamed = !b.displayName.startsWith("Person ") || !b.contactName.isNullOrBlank()
                    if (aNamed && bNamed) continue
                    val vecB = vectors[b.id] ?: continue
                    val sim = FaceRecognitionService.cosineSimilarity(vecA, vecB)
                    if (sim >= autoMergeThreshold) {
                        val photosB = photosByCluster[b.id].orEmpty()
                        if (photosA.any { it in photosB }) continue

                        val (keepId, dropId) = when {
                            aNamed && !bNamed -> a.id to b.id
                            bNamed && !aNamed -> b.id to a.id
                            else -> a.id to b.id
                        }
                        dao.reassignFacesToCluster(dropId, keepId)
                        dao.deleteClusterById(dropId)
                        absorbed.add(dropId)
                        photosByCluster.getOrPut(keepId) { HashSet() }.addAll(photosB)
                        affectedClusterIds.add(keepId)
                        mergedFacesCount++
                        if (dropId == a.id) break
                    }
                }
            }
        }

        if (mergedFacesCount > 0) {
            for (cid in affectedClusterIds) {
                recomputeClusterCentroid(cid)
            }
            dao.refreshAllClusterCounts()
            dao.pruneEmptyClusters()
        }
        mergedFacesCount
    }

    /**
     * Computes ONLY rare, genuinely uncertain edge-case face matches (e.g. heavy sunglasses,
     * tough lighting, extreme angles in the narrow [threshold - 0.09, threshold) band).
     * Clear matches (>= threshold) are handled automatically and NEVER spammed for confirmation.
     */
    suspend fun computeBorderlineMatchCandidates(
        targetClusterId: Long? = null,
        maxCandidates: Int = 12
    ): List<FaceMatchCandidate> = withContext(Dispatchers.Default) {
        val threshold = preferences.settingsFlow.first().faceMatchThreshold.coerceIn(0.48f, 0.82f)
        val minBorderline = (threshold - 0.08f).coerceIn(0.44f, 0.60f)
        val maxBorderlineExclusive = threshold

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
        val photosByCluster = HashMap<Long, HashSet<Long>>(allClusters.size * 2)
        for (f in allFaces) {
            val cid = f.clusterId ?: continue
            photosByCluster.getOrPut(cid) { HashSet() }.add(f.photoId)
        }
        val rejectedPairs = dao.getAllFaceRejections()
            .map { "${it.faceId}_${it.clusterId}" }
            .toHashSet()

        val targetPrototypes = namedTargets.associate { cluster ->
            val centroid = FaceRecognitionService.fromByteArray(cluster.centroidBlob)
            val anchors = mutableListOf(centroid)
            val clusterFaces = facesByCluster[cluster.id].orEmpty()
                .sortedByDescending { if (it.userConfirmed) 2 else 1 }
            for (f in clusterFaces) {
                if (anchors.size >= 6) break
                val vec = FaceRecognitionService.fromByteArray(f.embeddingBlob)
                if (f.userConfirmed || anchors.none { FaceRecognitionService.cosineSimilarity(it, vec) >= 0.88f }) {
                    anchors.add(vec)
                }
            }
            cluster.id to anchors
        }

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
                if (face.photoId in photosByCluster[target.id].orEmpty()) continue

                val prototypes = targetPrototypes[target.id] ?: continue
                val centroidSim = FaceRecognitionService.cosineSimilarity(faceVec, prototypes[0])
                if (centroidSim < minBorderline - 0.03f) continue

                var maxProtoSim = centroidSim
                for (idx in 1 until prototypes.size) {
                    val s = FaceRecognitionService.cosineSimilarity(faceVec, prototypes[idx])
                    if (s > maxProtoSim) maxProtoSim = s
                }
                if (maxProtoSim >= minBorderline && maxProtoSim < maxBorderlineExclusive && maxProtoSim > bestSim) {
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
                        boxLeft = face.boxLeft,
                        boxTop = face.boxTop,
                        boxWidth = face.boxWidth,
                        boxHeight = face.boxHeight,
                        currentClusterId = face.clusterId,
                        targetCluster = bestTarget,
                        similarity = bestSim
                    )
                )
            }
        }

        // Diversity-deduplicated cap per person: if multiple borderline faces look nearly identical
        // (sim >= 0.66 to an already-queued candidate for the same person), show ONLY 1 representative.
        // Confirming (or rejecting) that 1 photo automatically cascades to all its similar siblings!
        val selectedByPerson = HashMap<Long, MutableList<FloatArray>>()
        val candidateVecMap = HashMap<Long, FloatArray>(matches.size)
        for (face in candidatePool) {
            if (matches.any { it.faceId == face.faceId }) {
                candidateVecMap[face.faceId] = FaceRecognitionService.fromByteArray(face.embeddingBlob)
            }
        }
        matches
            .sortedByDescending { it.similarity }
            .filter { cand ->
                val list = selectedByPerson.getOrPut(cand.targetCluster.id) { ArrayList(4) }
                if (list.size >= 4) return@filter false
                val vec = candidateVecMap[cand.faceId]
                if (vec != null && list.any { FaceRecognitionService.cosineSimilarity(it, vec) >= 0.66f }) {
                    return@filter false
                }
                if (vec != null) list.add(vec)
                true
            }
            .take(maxCandidates)
    }

    /**
     * User tapped "Yes, Same Person":
     * 1. Assigns & confirms this face as a high-weight anchor for `targetClusterId`.
     * 2. Smart Cascade Auto-Confirm across the ENTIRE library: immediately auto-pulls ALL other
     *    unnamed faces that closely match this newly confirmed look/lighting/angle (`sim >= 0.61`
     *    to confirmed face + safe centroid support `>= 0.51`), respecting rejections & same-photo
     *    must-not-link — so the user NEVER has to confirm similar 61% photos again!
     */
    suspend fun confirmFaceMatch(faceId: Long, targetClusterId: Long): Int = withContext(Dispatchers.IO) {
        val face = dao.getFaceById(faceId) ?: return@withContext 0
        val oldClusterId = face.clusterId
        val confirmedVec = FaceRecognitionService.fromByteArray(face.embeddingBlob)
        val threshold = preferences.settingsFlow.first().faceMatchThreshold.coerceIn(0.50f, 0.82f)

        dao.reassignAndConfirmFace(faceId, targetClusterId, confirmed = true)
        dao.deleteFaceRejection(faceId, targetClusterId)
        var addedCount = 1

        val allClusters = dao.getAllFaceClusters()
        val clusterById = allClusters.associateBy { it.id }
        val targetCluster = clusterById[targetClusterId]
        val targetCentroid = targetCluster?.let { FaceRecognitionService.fromByteArray(it.centroidBlob) }

        val rejectedSet = dao.getAllFaceRejections()
            .filter { it.clusterId == targetClusterId }
            .map { it.faceId }
            .toHashSet()

        val (decodedFaces, _) = getOrLoadDecodedFaceCache()
        val targetPhotoIds = HashSet<Long>()
        for ((f, _) in decodedFaces) {
            if (f.clusterId == targetClusterId) targetPhotoIds.add(f.photoId)
        }
        targetPhotoIds.add(face.photoId)

        val affectedOldClusterIds = HashSet<Long>()
        if (oldClusterId != null && oldClusterId != targetClusterId) {
            affectedOldClusterIds.add(oldClusterId)
        }

        // Cascade threshold: once user confirms a 61% edge look (e.g. sunglasses, lighting, angle),
        // auto-assign every other unnamed face across the library that matches this exact confirmed look!
        val sameClusterCascadeFloor = (threshold - 0.04f).coerceIn(0.56f, 0.62f)
        val libraryCascadeFloor = maxOf(0.61f, threshold - 0.01f)
        val safeCentroidSupportFloor = 0.51f

        val autoConfirmedFaceIds = ArrayList<Long>()
        for ((otherFace, otherVec) in decodedFaces) {
            if (otherFace.id == faceId || otherFace.clusterId == targetClusterId) continue
            if (otherFace.id in rejectedSet) continue
            if (otherFace.photoId in targetPhotoIds) continue

            // Never steal from another explicitly named person
            val ownerCluster = otherFace.clusterId?.let { clusterById[it] }
            val ownerIsNamed = ownerCluster != null &&
                (!ownerCluster.displayName.startsWith("Person ") || !ownerCluster.contactName.isNullOrBlank())
            if (ownerIsNamed) continue

            val simToConfirmed = FaceRecognitionService.cosineSimilarity(confirmedVec, otherVec)
            val simToCentroid = if (targetCentroid != null && !FaceRecognitionService.isLegacyFallbackEmbedding(targetCentroid)) {
                FaceRecognitionService.cosineSimilarity(targetCentroid, otherVec)
            } else {
                simToConfirmed
            }

            val isSiblingInOldCluster = oldClusterId != null && otherFace.clusterId == oldClusterId
            val shouldAutoPull = if (isSiblingInOldCluster) {
                simToConfirmed >= sameClusterCascadeFloor && simToCentroid >= 0.49f
            } else {
                simToConfirmed >= libraryCascadeFloor && simToCentroid >= safeCentroidSupportFloor
            }

            if (shouldAutoPull) {
                autoConfirmedFaceIds.add(otherFace.id)
                targetPhotoIds.add(otherFace.photoId)
                otherFace.clusterId?.let { affectedOldClusterIds.add(it) }
            }
        }

        for (pullId in autoConfirmedFaceIds) {
            dao.reassignAndConfirmFace(pullId, targetClusterId, confirmed = true)
            dao.deleteFaceRejection(pullId, targetClusterId)
            addedCount++
        }

        recomputeClusterCentroid(targetClusterId)
        for (oldCid in affectedOldClusterIds) {
            recomputeClusterCentroid(oldCid)
        }
        dao.refreshAllClusterCounts()
        dao.pruneEmptyClusters()
        invalidateFaceEmbeddingCache()
        addedCount
    }

    /**
     * User tapped "No, Different": permanently records rejection for this face AND any tightly
     * matching sibling faces (sim >= 0.70) in the same unnamed cluster so the user is never asked
     * repeatedly about the same wrong person.
     */
    suspend fun rejectFaceMatch(faceId: Long, targetClusterId: Long) = withContext(Dispatchers.IO) {
        dao.insertFaceRejection(FaceRejectionEntity(faceId = faceId, clusterId = targetClusterId))
        val rejectedFace = dao.getFaceById(faceId) ?: return@withContext
        val rejectedVec = FaceRecognitionService.fromByteArray(rejectedFace.embeddingBlob)
        if (FaceRecognitionService.isLegacyFallbackEmbedding(rejectedVec)) return@withContext
        val oldCid = rejectedFace.clusterId ?: return@withContext
        val siblings = dao.getFacesForCluster(oldCid)
        for (sib in siblings) {
            if (sib.id == faceId) continue
            val sibVec = FaceRecognitionService.fromByteArray(sib.embeddingBlob)
            if (FaceRecognitionService.cosineSimilarity(rejectedVec, sibVec) >= 0.70f) {
                dao.insertFaceRejection(FaceRejectionEntity(faceId = sib.id, clusterId = targetClusterId))
            }
        }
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
        minSimilarity: Float = 0.57f
    ): List<SimilarClusterSuggestion> {
        val visible = clusters.filter { !it.isHidden && it.photoCount >= 2 }.take(50)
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
                // Only suggest genuinely borderline pairs below the auto-merge ceiling
                if (sim >= minSimilarity && sim < AUTO_MERGE_HIGH_CONFIDENCE) {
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
        return suggestions.sortedByDescending { it.similarity }.take(3)
    }

    /**
     * Pro Deep Person Recall: whenever the user taps a person's face to view their photos,
     * scans all unnamed stored face embeddings in <40ms using up to 8 diverse anchors of that
     * person and auto-pulls any missed/fragmented clear matches directly into their album
     * (respecting user rejections and same-photo must-not-link).
     */
    suspend fun expandAndRecallClusterPhotos(clusterId: Long): Int = withContext(Dispatchers.Default) {
        val targetCluster = dao.getClusterById(clusterId) ?: return@withContext 0
        val savedThreshold = preferences.settingsFlow.first().faceMatchThreshold.coerceIn(0.54f, 0.84f)
        val threshold = maxOf(savedThreshold, 0.62f)
        val hardCentroidFloor = (threshold - 0.03f).coerceAtLeast(0.58f)

        val allClusters = dao.getAllFaceClusters()
        val clusterById = allClusters.associateBy { it.id }
        val allFaces = dao.getAllFacesWithPhotoMeta()
        if (allFaces.isEmpty()) return@withContext 0

        val targetFaces = allFaces.filter { it.clusterId == clusterId }
        if (targetFaces.isEmpty()) return@withContext 0

        val centroid = FaceRecognitionService.fromByteArray(targetCluster.centroidBlob)
        val prototypes = mutableListOf(centroid)
        val sortedTarget = targetFaces.sortedWith(
            compareByDescending<com.example.data.local.FaceWithPhotoMetaRow> { it.userConfirmed }
                .thenBy { kotlin.math.abs(it.headYaw) }
        )
        for (f in sortedTarget) {
            if (prototypes.size >= 8) break
            val vec = FaceRecognitionService.fromByteArray(f.embeddingBlob)
            if (f.userConfirmed || prototypes.none { FaceRecognitionService.cosineSimilarity(it, vec) >= 0.88f }) {
                prototypes.add(vec)
            }
        }

        val targetPhotoIds = targetFaces.map { it.photoId }.toHashSet()
        val rejectedFaceIds = dao.getAllFaceRejections()
            .filter { it.clusterId == clusterId }
            .map { it.faceId }
            .toHashSet()

        val pulledFaceIds = mutableListOf<Long>()
        val affectedOldClusterIds = mutableSetOf<Long>()

        for (face in allFaces) {
            if (face.clusterId == clusterId) continue
            if (face.faceId in rejectedFaceIds) continue
            if (face.photoId in targetPhotoIds) continue

            // Never steal faces from another user-named person
            val owner = face.clusterId?.let { clusterById[it] }
            val ownerIsNamed = owner != null &&
                (!owner.displayName.startsWith("Person ") || !owner.contactName.isNullOrBlank())
            if (ownerIsNamed) continue

            val vec = FaceRecognitionService.fromByteArray(face.embeddingBlob)
            val centroidSim = FaceRecognitionService.cosineSimilarity(vec, prototypes[0])
            if (centroidSim < hardCentroidFloor) continue

            var maxSim = centroidSim
            for (idx in 1 until prototypes.size) {
                val s = FaceRecognitionService.cosineSimilarity(vec, prototypes[idx])
                if (s > maxSim) maxSim = s
            }
            if (maxSim >= threshold) {
                pulledFaceIds.add(face.faceId)
                targetPhotoIds.add(face.photoId)
                face.clusterId?.let { affectedOldClusterIds.add(it) }
            }
        }

        if (pulledFaceIds.isNotEmpty()) {
            pulledFaceIds.chunked(400).forEach { chunk ->
                dao.bulkAssignFacesToCluster(chunk, clusterId)
            }
            recomputeClusterCentroid(clusterId)
            for (oldId in affectedOldClusterIds) {
                recomputeClusterCentroid(oldId)
            }
            dao.refreshAllClusterCounts()
            dao.pruneEmptyClusters()
        }
        pulledFaceIds.size
    }

    /**
     * High-Precision "ONLY This Person" Face Embedding Search:
     * 1) Scans EVERY stored neural face embedding directly against `queryEmbedding` with Flip-TTA
     *    calibrated thresholds so strangers are strictly excluded.
     * 2) Identifies at most the SINGLE highest-matching person cluster (never unioning multiple
     *    unrelated clusters!) and verifies EVERY member face inside that cluster against
     *    `queryEmbedding` before adding it, so any mis-clustered stranger inside a cluster is filtered out.
     * 3) Always guarantees `includePhotoId` (if picked from gallery) ranks #1.
     */
    suspend fun searchPhotosByFaceEmbedding(
        queryEmbedding: FloatArray,
        labelPrefix: String = "Selected Person",
        strictMode: Boolean = false,
        previewBitmap: Bitmap? = null,
        includePhotoId: Long? = null
    ): VisualSearchResult = withContext(Dispatchers.Default) {
        val savedThreshold = preferences.settingsFlow.first().faceMatchThreshold.coerceIn(0.54f, 0.84f)
        val directFaceFloor = if (strictMode) {
            maxOf(savedThreshold + 0.06f, 0.68f).coerceAtMost(0.84f)
        } else {
            maxOf(savedThreshold, 0.62f)
        }
        val clusterCentroidFloor = (directFaceFloor - 0.02f).coerceAtLeast(0.58f)
        val clusterAnchorFloor = (directFaceFloor + 0.04f).coerceAtMost(0.86f)
        val clusterMemberFloor = (directFaceFloor - 0.06f).coerceAtLeast(0.55f)

        val allClusters = dao.getAllFaceClusters().filter { !it.isHidden }
        val (decodedFaces, facesByCluster) = getOrLoadDecodedFaceCache()
        if (decodedFaces.isEmpty()) {
            val fallbackIds = listOfNotNull(includePhotoId)
            return@withContext VisualSearchResult(
                matchedPhotoIds = fallbackIds,
                summaryLabel = if (fallbackIds.isNotEmpty()) "$labelPrefix (scanning gallery…)" else "No indexed faces found yet — scan is running",
                queryFacePreview = previewBitmap,
                queryEmbedding = queryEmbedding.copyOf(),
                isPersonSearch = true,
                strictMode = strictMode
            )
        }

        val photoBestScore = HashMap<Long, Float>(128)
        if (includePhotoId != null) {
            photoBestScore[includePhotoId] = 2.0f
        }

        // 1. Direct per-face embedding scan across ALL stored faces (exact match against selected face)
        for ((face, storedVec) in decodedFaces) {
            val sim = FaceRecognitionService.dotProductNormalized(queryEmbedding, storedVec)
            if (sim >= directFaceFloor) {
                val prev = photoBestScore[face.photoId] ?: -1f
                if (sim > prev) {
                    photoBestScore[face.photoId] = sim
                }
            }
        }

        // 2. Find ONLY the single strongest matching person cluster (never union multiple people!)
        var bestCluster: FaceClusterEntity? = null
        var bestClusterScore = -1f
        for (cluster in allClusters) {
            val cFaces = facesByCluster[cluster.id].orEmpty()
            if (cFaces.isEmpty()) continue
            val centroid = FaceRecognitionService.fromByteArray(cluster.centroidBlob)
            if (FaceRecognitionService.isLegacyFallbackEmbedding(centroid)) continue
            val centroidSim = FaceRecognitionService.dotProductNormalized(queryEmbedding, centroid)
            if (centroidSim < clusterCentroidFloor) continue

            var bestAnchorSim = centroidSim
            val anchors = cFaces
                .sortedWith(
                    compareByDescending<Pair<com.example.data.local.PhotoFaceEntity, FloatArray>> { it.first.userConfirmed }
                        .thenByDescending { it.first.faceAreaRatio }
                )
                .take(6)
            for ((_, anchorVec) in anchors) {
                val s = FaceRecognitionService.dotProductNormalized(queryEmbedding, anchorVec)
                if (s > bestAnchorSim) bestAnchorSim = s
            }

            if (bestAnchorSim >= clusterAnchorFloor && bestAnchorSim > bestClusterScore) {
                bestClusterScore = bestAnchorSim
                bestCluster = cluster
            }
        }

        // 3. Verified cluster recall: pull angled/lighting-shifted photos from THAT single person's
        //    cluster ONLY if each face still passes `clusterMemberFloor` against the selected face!
        if (bestCluster != null) {
            val memberFaces = facesByCluster[bestCluster.id].orEmpty()
            for ((cf, memberVec) in memberFaces) {
                val memberSim = FaceRecognitionService.dotProductNormalized(queryEmbedding, memberVec)
                if (memberSim >= clusterMemberFloor) {
                    val prev = photoBestScore[cf.photoId] ?: -1f
                    if (memberSim > prev) {
                        photoBestScore[cf.photoId] = memberSim
                    }
                }
            }
        }

        val rankedIds = photoBestScore.entries
            .sortedByDescending { it.value }
            .map { it.key }

        val topNamed = bestCluster?.takeIf { !it.displayName.startsWith("Person ") || !it.contactName.isNullOrBlank() }
        val baseName = topNamed?.displayName ?: labelPrefix
        val summary = when {
            rankedIds.isEmpty() -> "No matching photos found for this person"
            else -> "$baseName · ${rankedIds.size} photo${if (rankedIds.size == 1) "" else "s"}"
        }
        VisualSearchResult(
            matchedPhotoIds = rankedIds,
            summaryLabel = summary,
            matchedClusterId = bestCluster?.id,
            queryFacePreview = previewBitmap,
            queryEmbedding = queryEmbedding.copyOf(),
            isPersonSearch = true,
            strictMode = strictMode
        )
    }

    /**
     * Analyzes any photo Bitmap for person search:
     * - 0 faces -> NoFaceFound
     * - 1 face -> immediately crops preview + returns ONLY matching photos of that person
     * - 2+ faces -> returns cropped preview faces so user can pick WHICH person in the group photo to find!
     */
    suspend fun analyzeBitmapForPersonSearch(
        bitmap: Bitmap,
        labelPrefix: String = "Selected Person",
        includePhotoId: Long? = null
    ): PhotoPersonSearchOutcome = withContext(Dispatchers.Default) {
        val queryFaces = faceRecognition.detectAndEmbed(bitmap, minFacePixels = 18)
        if (queryFaces.isEmpty()) {
            return@withContext PhotoPersonSearchOutcome.NoFaceFound("No clear face detected in selected photo")
        }
        if (queryFaces.size == 1) {
            val single = queryFaces.first()
            val preview = BitmapSafeDecoder.cropFaceSquareBitmap(
                source = bitmap,
                boxLeft = single.boxLeft,
                boxTop = single.boxTop,
                boxWidth = single.boxWidth,
                boxHeight = single.boxHeight,
                targetSize = 168
            )
            val result = searchPhotosByFaceEmbedding(
                queryEmbedding = single.embedding,
                labelPrefix = labelPrefix,
                previewBitmap = preview,
                includePhotoId = includePhotoId
            )
            return@withContext PhotoPersonSearchOutcome.Matched(result)
        }

        // Group photo: prepare crisp square face previews + optional existing name hints
        val clusters = dao.getAllFaceClusters().filter { !it.isHidden }
        val clusterCentroids = clusters.map { it to FaceRecognitionService.fromByteArray(it.centroidBlob) }
        val topFaces = queryFaces
            .sortedByDescending { it.faceAreaRatio }
            .take(10)

        val choices = topFaces.mapIndexedNotNull { idx, face ->
            val preview = BitmapSafeDecoder.cropFaceSquareBitmap(
                source = bitmap,
                boxLeft = face.boxLeft,
                boxTop = face.boxTop,
                boxWidth = face.boxWidth,
                boxHeight = face.boxHeight,
                targetSize = 168
            ) ?: return@mapIndexedNotNull null

            val bestCluster = clusterCentroids
                .map { (c, vec) -> c to FaceRecognitionService.cosineSimilarity(face.embedding, vec) }
                .filter { it.second >= 0.62f }
                .maxByOrNull { it.second }
                ?.first

            DetectedQueryFace(
                index = idx,
                previewBitmap = preview,
                embedding = face.embedding,
                boxLeft = face.boxLeft,
                boxTop = face.boxTop,
                boxWidth = face.boxWidth,
                boxHeight = face.boxHeight,
                matchedClusterId = bestCluster?.id,
                matchedClusterName = bestCluster?.takeIf { !it.displayName.startsWith("Person ") }?.displayName
            )
        }

        if (choices.size == 1) {
            val only = choices.first()
            val result = searchPhotosByFaceEmbedding(
                queryEmbedding = only.embedding,
                labelPrefix = only.matchedClusterName ?: labelPrefix,
                previewBitmap = only.previewBitmap,
                includePhotoId = includePhotoId
            )
            PhotoPersonSearchOutcome.Matched(result)
        } else if (choices.isEmpty()) {
            PhotoPersonSearchOutcome.NoFaceFound("Could not crop faces in selected photo")
        } else {
            PhotoPersonSearchOutcome.NeedsFaceSelection(choices)
        }
    }

    suspend fun analyzePhotoUriForPersonSearch(
        uri: Uri,
        includePhotoId: Long? = null
    ): PhotoPersonSearchOutcome = withContext(Dispatchers.IO) {
        val bitmap = BitmapSafeDecoder.decodeFastThumbnail(context, uri, maxDimension = 1024)
            ?: return@withContext PhotoPersonSearchOutcome.NoFaceFound("Could not read selected photo")
        try {
            analyzeBitmapForPersonSearch(
                bitmap = bitmap,
                labelPrefix = "Selected Person",
                includePhotoId = includePhotoId
            )
        } finally {
            bitmap.recycle()
        }
    }

    suspend fun analyzePhotoIdForPersonSearch(photoId: Long): PhotoPersonSearchOutcome = withContext(Dispatchers.IO) {
        val photo = dao.getPhotoById(photoId)
            ?: return@withContext PhotoPersonSearchOutcome.NoFaceFound("Photo not found")
        val uri = runCatching { Uri.parse(photo.contentUri) }.getOrNull()
            ?: return@withContext PhotoPersonSearchOutcome.NoFaceFound("Invalid photo URI")
        analyzePhotoUriForPersonSearch(uri, includePhotoId = photoId)
    }

    suspend fun loadContacts(query: String = ""): List<DeviceContact> =
        contactsService.loadDeviceContacts(query)

    suspend fun visualFaceSearch(
        bitmap: Bitmap,
        labelPrefix: String = "Camera Face Match"
    ): VisualSearchResult = withContext(Dispatchers.Default) {
        val queryFaces = faceRecognition.detectAndEmbed(bitmap, minFacePixels = 18)
        if (queryFaces.isEmpty()) {
            return@withContext VisualSearchResult(emptyList(), "No clear face detected in selected photo")
        }
        val primaryFace = queryFaces.maxByOrNull { it.faceAreaRatio } ?: queryFaces.first()
        searchPhotosByFaceEmbedding(primaryFace.embedding, labelPrefix = labelPrefix)
    }

    suspend fun visualFaceSearchFromUri(uri: Uri): VisualSearchResult = withContext(Dispatchers.IO) {
        val bitmap = BitmapSafeDecoder.decodeFastThumbnail(context, uri, maxDimension = 1024)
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
        preferences.clearSyncCheckpoint()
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
    suspend fun addRecentSearch(query: String) = preferences.addRecentSearch(query)
    suspend fun removeRecentSearch(query: String) = preferences.removeRecentSearch(query)
    suspend fun clearRecentSearches() = preferences.clearRecentSearches()

    val installedSigningCertSha256: String? by lazy {
        com.example.data.update.AppSigningInfoHelper.getInstalledSigningCertSha256(context)
    }

    suspend fun checkForGitHubUpdate(repoSlug: String): UpdateCheckState =
        updateChecker.checkLatestRelease(
            rawRepoSlug = repoSlug,
            installedSigningCertSha256 = installedSigningCertSha256
        )

    val savedAutoAlbums: Flow<List<AutoAlbum>> = dao.observeSavedAutoAlbums().map { entities ->
        entities.map { it.toDomainAutoAlbum() }
    }

    suspend fun syncAutoAlbumsCache(): Pair<List<OnThisDayMemory>, List<PeopleHighlightReel>> =
        withContext(Dispatchers.Default) {
            val rows = dao.getPhotosForAutoAlbums()
            val generated = com.example.data.albums.AutoAlbumGenerator.generateAlbums(rows)
            val existingById = dao.getAllSavedAutoAlbums().associateBy { it.albumId }
            val now = System.currentTimeMillis()

            val mergedEntities = generated.map { album ->
                val prev = existingById[album.id]
                SavedAutoAlbumEntity(
                    albumId = album.id,
                    defaultTitle = album.title,
                    customTitle = prev?.customTitle,
                    subtitle = album.subtitle,
                    type = album.type.name,
                    startMillis = album.startMillis,
                    endMillis = album.endMillis,
                    dateRangeLabel = album.dateRangeLabel,
                    locationLabel = album.locationLabel,
                    distanceFromHomeKm = album.distanceFromHomeKm,
                    centerLatitude = album.centerLatitude,
                    centerLongitude = album.centerLongitude,
                    photoIdsCsv = album.photoIds.joinToString(","),
                    highlightIdsCsv = album.highlightPhotoIds.joinToString(","),
                    coverUrisCsv = album.coverUris.joinToString("\n"),
                    isPinned = prev?.isPinned ?: false,
                    isHidden = prev?.isHidden ?: false,
                    updatedAt = now
                )
            }
            if (mergedEntities.isNotEmpty()) {
                dao.upsertSavedAutoAlbums(mergedEntities)
            }

            val freshIds = generated.map { it.id }.toHashSet()
            val staleIds = existingById.values
                .filter { it.albumId !in freshIds && !it.isPinned && !it.isHidden && it.customTitle.isNullOrBlank() }
                .map { it.albumId }
            if (staleIds.isNotEmpty()) {
                dao.deleteSavedAutoAlbumsByIds(staleIds)
            }

            val onThisDay = com.example.data.albums.AutoAlbumGenerator.generateOnThisDayMemories(rows)
            val peopleReels = computePeopleHighlightReelsInternal()
            onThisDay to peopleReels
        }

    private suspend fun computePeopleHighlightReelsInternal(): List<PeopleHighlightReel> {
        val clusters = dao.getAllFaceClusters()
            .filter { c ->
                !c.isHidden &&
                    c.photoCount >= 3 &&
                    (!c.displayName.startsWith("Person ") || !c.contactName.isNullOrBlank())
            }
            .sortedWith(
                compareByDescending<FaceClusterEntity> { it.isPinned }
                    .thenByDescending { it.photoCount }
            )
            .take(10)

        if (clusters.isEmpty()) return emptyList()
        val reels = mutableListOf<PeopleHighlightReel>()
        for (cluster in clusters) {
            val bestRows = dao.getBestPhotosForPersonHighlight(cluster.id, limit = 18)
            if (bestRows.size < 2) continue
            reels.add(
                PeopleHighlightReel(
                    clusterId = cluster.id,
                    personName = cluster.displayName,
                    faceThumbPath = cluster.representativeThumbPath,
                    photoCount = cluster.photoCount,
                    photoIds = bestRows.map { it.id },
                    coverUris = bestRows.take(4).map { it.contentUri }
                )
            )
        }
        return reels
    }

    suspend fun renameAutoAlbum(albumId: String, newName: String?) = withContext(Dispatchers.IO) {
        val clean = newName?.trim()?.takeIf { it.isNotEmpty() }
        dao.renameSavedAutoAlbum(albumId, clean)
    }

    suspend fun setAutoAlbumPinned(albumId: String, pinned: Boolean) = withContext(Dispatchers.IO) {
        dao.setSavedAutoAlbumPinned(albumId, pinned)
    }

    suspend fun setAutoAlbumHidden(albumId: String, hidden: Boolean) = withContext(Dispatchers.IO) {
        dao.setSavedAutoAlbumHidden(albumId, hidden)
    }

    suspend fun unhideAllAutoAlbums() = withContext(Dispatchers.IO) {
        dao.unhideAllSavedAutoAlbums()
    }

    private fun SavedAutoAlbumEntity.toDomainAutoAlbum(): AutoAlbum {
        val parsedPhotoIds = photoIdsCsv.split(',').mapNotNull { it.trim().toLongOrNull() }
        val parsedHighlightIds = highlightIdsCsv.split(',').mapNotNull { it.trim().toLongOrNull() }
        val parsedCovers = coverUrisCsv.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
        val parsedType = AutoAlbumType.entries.firstOrNull { it.name == type } ?: AutoAlbumType.EVENT
        return AutoAlbum(
            id = albumId,
            title = customTitle?.takeIf { it.isNotBlank() } ?: defaultTitle,
            subtitle = subtitle,
            type = parsedType,
            startMillis = startMillis,
            endMillis = endMillis,
            dateRangeLabel = dateRangeLabel,
            locationLabel = locationLabel,
            distanceFromHomeKm = distanceFromHomeKm,
            centerLatitude = centerLatitude,
            centerLongitude = centerLongitude,
            photoIds = parsedPhotoIds,
            coverUris = parsedCovers,
            highlightPhotoIds = parsedHighlightIds.ifEmpty { parsedPhotoIds.take(24) },
            defaultTitle = defaultTitle,
            isPinned = isPinned,
            isHidden = isHidden
        )
    }

    suspend fun generateAutoAlbums(): List<AutoAlbum> = withContext(Dispatchers.Default) {
        val rows = dao.getPhotosForAutoAlbums()
        com.example.data.albums.AutoAlbumGenerator.generateAlbums(rows)
    }

    suspend fun getPhotosByIdsPreservingOrder(ids: List<Long>): List<IndexedPhotoEntity> = withContext(Dispatchers.IO) {
        if (ids.isEmpty()) return@withContext emptyList()
        val fetched = HashMap<Long, IndexedPhotoEntity>(ids.size)
        for (chunk in ids.distinct().chunked(500)) {
            dao.getPhotosByIds(chunk).forEach { fetched[it.id] = it }
        }
        ids.mapNotNull { fetched[it] }
    }

    suspend fun computeMapPhotoClusters(): List<MapPhotoCluster> = withContext(Dispatchers.Default) {
        val pins = dao.getGeoTaggedPhotosForMap()
        if (pins.isEmpty()) return@withContext emptyList()

        // Cluster by named city when available, otherwise by ~25 km quantized lat/lng grid cell
        val grouped = LinkedHashMap<String, MutableList<com.example.data.local.MapPhotoPinRow>>()
        for (pin in pins) {
            val cleanCity = pin.city?.trim().orEmpty()
            val cleanCountry = pin.country?.trim().orEmpty()
            val key = if (cleanCity.isNotEmpty()) {
                "city:${cleanCity.lowercase(Locale.US)}|${cleanCountry.lowercase(Locale.US)}"
            } else {
                val latCell = kotlin.math.round(pin.latitude * 4.0) / 4.0
                val lngCell = kotlin.math.round(pin.longitude * 4.0) / 4.0
                "geo:$latCell,$lngCell"
            }
            grouped.getOrPut(key) { ArrayList() }.add(pin)
        }

        grouped.entries
            .map { (key, rows) ->
                val avgLat = rows.map { it.latitude }.average()
                val avgLng = rows.map { it.longitude }.average()
                val primary = rows.first()
                val cityLabel = primary.city?.trim()?.takeIf { it.isNotEmpty() }
                    ?: String.format(Locale.US, "%.2f°, %.2f°", avgLat, avgLng)
                val countryLabel = primary.country?.trim()?.takeIf { it.isNotEmpty() } ?: "GPS Pin"
                MapPhotoCluster(
                    id = key,
                    label = cityLabel,
                    country = countryLabel,
                    latitude = avgLat,
                    longitude = avgLng,
                    photoCount = rows.size,
                    samplePhotoUri = primary.contentUri,
                    photoIds = rows.map { it.id }
                )
            }
            .sortedByDescending { it.photoCount }
            .take(80)
    }

    companion object {
        const val AUTO_MERGE_HIGH_CONFIDENCE = 0.65f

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
                    val sceneTagger = PhotoSceneTagService(appContext)
                    val contacts = ContactsService(appContext)
                    val indexer = PhotoIndexingOrchestrator(
                        context = appContext,
                        database = db,
                        preferences = prefs,
                        ocrClassifier = ocr,
                        faceRecognition = face,
                        locationExifService = loc,
                        sceneTagger = sceneTagger
                    )
                    SmartPhotoRepository(
                        context = appContext,
                        database = db,
                        preferences = prefs,
                        ocrClassifier = ocr,
                        faceRecognition = face,
                        locationExifService = loc,
                        sceneTagger = sceneTagger,
                        contactsService = contacts,
                        indexer = indexer
                    ).also { INSTANCE = it }
                }
            }
        }
    }
}

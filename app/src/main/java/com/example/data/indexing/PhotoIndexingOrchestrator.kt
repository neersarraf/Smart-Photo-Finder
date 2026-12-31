package com.example.data.indexing

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import androidx.room.withTransaction
import com.example.data.ai.BitmapSafeDecoder
import com.example.data.ai.FaceRecognitionService
import com.example.data.ai.LocationExifService
import com.example.data.ai.OcrDocumentClassifierService
import com.example.data.ai.PhotoSceneTagService
import com.example.data.local.FaceClusterEntity
import com.example.data.local.FtsRecord
import com.example.data.local.IndexedPhotoEntity
import com.example.data.local.PhotoFaceEntity
import com.example.data.local.PreferencesRepository
import com.example.data.local.SmartPhotoDatabase
import com.example.data.permissions.PermissionManager
import com.example.domain.model.IndexingProgress
import com.example.domain.model.OrientationFilter
import com.example.domain.model.PhotoCategory
import com.google.mlkit.vision.face.FaceDetector
import com.google.mlkit.vision.label.ImageLabeler
import com.google.mlkit.vision.text.TextRecognizer
import org.tensorflow.lite.Interpreter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.abs

data class DiscoveredMediaAsset(
    val assetId: String,
    val contentUri: Uri,
    val filePath: String,
    val fileName: String,
    val folderName: String,
    val fileSizeBytes: Long,
    val width: Int,
    val height: Int,
    val mimeType: String,
    val createdAt: Long,
    val modifiedAt: Long
)

private data class InMemoryCluster(
    val id: Long,
    var entity: FaceClusterEntity,
    var centroid: FloatArray,
    val anchors: MutableList<FloatArray> = mutableListOf(),
    val confirmedAnchors: MutableList<FloatArray> = mutableListOf(),
    val rejectedAnchors: MutableList<FloatArray> = mutableListOf(),
    var photoCount: Int,
    var representativeThumbPath: String?,
    var dirty: Boolean = false
)

private data class Stage1FaceResult(
    val updatedPhoto: IndexedPhotoEntity,
    val faces: List<PhotoFaceEntity>,
    val ftsRecord: FtsRecord?
)

private data class Stage2OcrResult(
    val updatedPhoto: IndexedPhotoEntity,
    val ftsRecord: FtsRecord?
)

private data class PreservedPersonMeta(
    val displayName: String,
    val contactId: String?,
    val contactName: String?,
    val isPinned: Boolean,
    val repBoxLeft: Float,
    val repBoxTop: Float,
    var restored: Boolean = false
)

/**
 * Pro Offline Photo Indexing Engine:
 * - Zero-Index Instant Discovery (<1s): Bulk MediaStore + SAF sync with upfront Screenshot & metadata tagging
 *   so filename, folder, date, size, resolution, orientation, format, duplicates, and screenshots work immediately.
 * - Stage 1 (Single-Pass 512px Neural Face + Scene AI + Smart EXIF): Dedicated per-worker ML Kit FaceDetector,
 *   5-point Umeyama-aligned MobileFaceNet Flip-TTA session, ML Kit ImageLabeler (objects/scenes), and TextRecognizer
 *   on a single decoded bitmap per photo.
 * - Stage 2 (Prioritized OCR & Docs): Runs on remaining non-face/document/screenshot photos and updates FTS + AI tags.
 */
class PhotoIndexingOrchestrator(
    private val context: Context,
    private val database: SmartPhotoDatabase,
    private val preferences: PreferencesRepository,
    private val ocrClassifier: OcrDocumentClassifierService,
    private val faceRecognition: FaceRecognitionService,
    private val locationExifService: LocationExifService,
    private val sceneTagger: PhotoSceneTagService
) {
    private val dao = database.smartPhotoDao()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var indexingJob: Job? = null

    private val _progress = MutableStateFlow(IndexingProgress())
    val progress: StateFlow<IndexingProgress> = _progress.asStateFlow()

    @Volatile
    private var paused: Boolean = false

    @Volatile
    private var lastBatteryCheckMs: Long = 0L

    @Volatile
    private var lastThermalPaceCheckMs: Long = 0L

    @Volatile
    private var lastSyncedMediaFingerprint: String? = null

    @Volatile
    private var lastSyncCompletedAtMs: Long = 0L

    private val reclusterMutex = Mutex()

    fun startIncrementalSync(
        forceFullReindex: Boolean = false,
        useForegroundService: Boolean = true,
        fromResume: Boolean = false
    ) {
        if (indexingJob?.isActive == true) {
            if (paused) resume()
            return
        }
        paused = false
        indexingJob = scope.launch {
            if (!forceFullReindex && fromResume && shouldSkipUnchangedResumeSync()) {
                return@launch
            }
            runIndexingPipeline(
                forceFullReindex = forceFullReindex,
                forceFaceRescanOnly = false,
                allowForegroundService = useForegroundService
            )
        }
    }

    /**
     * Re-scans faces across the library with the upgraded 960px full-frame ACCURATE ML Kit +
     * MobileFaceNet 192-D Neural AI engine while preserving all user-named/contact-linked/pinned
     * people AND keeping OCR text, EXIF, GPS, Vault, and Favorites 100% intact.
     */
    fun startDeepFaceRescanOnly(useForegroundService: Boolean = true) {
        paused = false
        indexingJob?.cancel()
        indexingJob = scope.launch {
            runIndexingPipeline(
                forceFullReindex = false,
                forceFaceRescanOnly = true,
                allowForegroundService = useForegroundService
            )
        }
    }

    /**
     * Checks in <5ms whether there are unindexed photos remaining in Room or whether the library
     * has never been discovered yet. Used by WorkManager to avoid unnecessary background wakeups.
     */
    suspend fun hasPendingUnindexedWork(): Boolean = withContext(Dispatchers.IO) {
        try {
            val total = dao.getTotalPhotoCountNow()
            if (total == 0) return@withContext PermissionManager.snapshot(context).canScanGallery
            dao.countUnindexedFacePhotos() > 0 || dao.countUnindexedOcrPhotos() > 0
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * Entry point for WorkManager's BackgroundIndexingWorker: joins any active in-process scan
     * or launches the full incremental pipeline headlessly, returning true once 100% indexed.
     */
    suspend fun runBackgroundSyncAndAwait(useForegroundService: Boolean = false): Boolean {
        val activeJob = indexingJob
        if (activeJob != null && activeJob.isActive) {
            if (paused) resume()
            activeJob.join()
        } else {
            paused = false
            val job = scope.launch {
                runIndexingPipeline(
                    forceFullReindex = false,
                    forceFaceRescanOnly = false,
                    allowForegroundService = useForegroundService
                )
            }
            indexingJob = job
            job.join()
        }
        return withContext(Dispatchers.IO) {
            runCatching {
                dao.countUnindexedFacePhotos() == 0 && dao.countUnindexedOcrPhotos() == 0
            }.getOrDefault(false)
        }
    }

    /**
     * Ultra-fast (<15ms) check persisted across app restarts and APK updates:
     * If all photos are already indexed and MediaStore's image count + max _ID + max DATE_ADDED
     * + custom folders match the persisted DataStore checkpoint, skip completely with zero UI flicker
     * and zero Foreground Service starts.
     */
    private suspend fun shouldSkipUnchangedResumeSync(): Boolean = withContext(Dispatchers.IO) {
        try {
            val totalInDb = dao.getTotalPhotoCountNow()
            if (totalInDb <= 0) return@withContext false

            if (preferences.getFaceEngineVersion() < FaceRecognitionService.NEURAL_ENGINE_VERSION) {
                return@withContext false
            }

            val pendingFaces = dao.countUnindexedFacePhotos()
            val pendingOcr = dao.countUnindexedOcrPhotos()
            if (pendingFaces > 0 || pendingOcr > 0) return@withContext false

            val now = System.currentTimeMillis()
            val prevCompletedAt = if (lastSyncCompletedAtMs > 0L) {
                lastSyncCompletedAtMs
            } else {
                preferences.getLastSyncCompletedAt().also { lastSyncCompletedAtMs = it }
            }
            val prevFp = lastSyncedMediaFingerprint?.takeIf { it.isNotEmpty() }
                ?: preferences.getLastSyncedMediaFingerprint().takeIf { it.isNotEmpty() }
                    ?.also { lastSyncedMediaFingerprint = it }
                ?: return@withContext false

            if (now - prevCompletedAt < RESUME_SYNC_COOLDOWN_MS) {
                return@withContext true
            }

            val settings = preferences.settingsFlow.first()
            val currentFp = computeMediaStoreFingerprint(settings.customFolderUris)
            if (currentFp != null && currentFp == prevFp) {
                lastSyncCompletedAtMs = now
                return@withContext true
            }
            false
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * Stable fingerprint based on COUNT + MAX(_ID) + MAX(DATE_ADDED) + custom folders.
     * Deliberately excludes DATE_MODIFIED so OEM/cloud backup mtime touches never trigger rescans.
     */
    private fun computeMediaStoreFingerprint(customFolders: Set<String>): String? {
        if (!PermissionManager.snapshot(context).canScanGallery) return null
        val collectionUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        }
        return try {
            var count = 0
            var maxId = 0L
            var maxAdded = 0L
            context.contentResolver.query(
                collectionUri,
                arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.DATE_ADDED),
                null,
                null,
                null
            )?.use { c ->
                count = c.count
                val idIdx = c.getColumnIndex(MediaStore.Images.Media._ID)
                val addIdx = c.getColumnIndex(MediaStore.Images.Media.DATE_ADDED)
                while (c.moveToNext()) {
                    if (idIdx >= 0) {
                        val id = c.getLong(idIdx)
                        if (id > maxId) maxId = id
                    }
                    if (addIdx >= 0) {
                        val a = c.getLong(addIdx)
                        if (a > maxAdded) maxAdded = a
                    }
                }
            }
            "v2:$count:$maxId:$maxAdded:${customFolders.sorted().joinToString("|")}"
        } catch (_: Throwable) {
            null
        }
    }

    fun importPickedUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        scope.launch {
            val assets = uris.mapNotNull { uri -> buildAssetFromArbitraryUri(uri, folderFallback = "Imported") }
            if (assets.isEmpty()) return@launch
            val entities = assets.map { toInitialEntity(it) }
            val insertedRowIds = dao.insertPhotosIgnore(entities)
            val ftsBatch = buildList {
                entities.forEachIndexed { idx, e ->
                    val rowId = insertedRowIds.getOrElse(idx) { -1L }
                    if (rowId > 0L) {
                        add(FtsRecord(rowId, e.fileName, e.folderName, "", "", ""))
                    }
                }
            }
            database.upsertFtsBatch(ftsBatch)
            startIncrementalSync(forceFullReindex = false, useForegroundService = true)
        }
    }

    fun pause() {
        paused = true
        _progress.update { it.copy(isPaused = true, statusMessage = "Paused") }
        val p = _progress.value
        PhotoIndexingForegroundService.updateNotification(
            context = context,
            indexed = p.indexedCount,
            total = p.totalCount,
            subtitle = "Paused — tap Resume anytime",
            isPaused = true
        )
    }

    fun resume() {
        paused = false
        _progress.update { it.copy(isPaused = false, statusMessage = "Resuming…") }
        val p = _progress.value
        PhotoIndexingForegroundService.updateNotification(
            context = context,
            indexed = p.indexedCount,
            total = p.totalCount,
            subtitle = "Scanning in background…",
            isPaused = false
        )
    }

    fun stop() {
        paused = false
        indexingJob?.cancel()
        indexingJob = null
        _progress.update { it.copy(isRunning = false, isPaused = false, statusMessage = "Stopped") }
        BackgroundIndexingScheduler.cancelContinuation(context)
        PhotoIndexingForegroundService.stop(context)
    }

    private suspend fun waitIfPausedOrLowBattery() {
        val now = System.currentTimeMillis()
        if (!paused && now - lastBatteryCheckMs >= BATTERY_CHECK_INTERVAL_MS) {
            lastBatteryCheckMs = now
            if (isBatteryCriticallyLow()) {
                paused = true
                _progress.update {
                    it.copy(
                        isPaused = true,
                        statusMessage = "Paused • Low battery (<15%)"
                    )
                }
            }
        }
        while (paused && scope.isActive) {
            delay(250)
        }
        applyBatteryThermalPacingIfNeeded()
    }

    /**
     * Battery & Thermal-Aware Pacing for 35,000+ background scans:
     * Gently yields between chunks when the device warms up (PowerManager thermal status)
     * or Battery Saver / low battery (<20% unplugged) is active — zero extra permissions needed.
     */
    private suspend fun applyBatteryThermalPacingIfNeeded() {
        val now = System.currentTimeMillis()
        if (now - lastThermalPaceCheckMs < THERMAL_CHECK_INTERVAL_MS) return
        lastThermalPaceCheckMs = now

        var paceDelayMs = 0L
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        if (pm != null) {
            if (pm.isPowerSaveMode) {
                paceDelayMs = maxOf(paceDelayMs, 280L)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val thermal = runCatching { pm.currentThermalStatus }.getOrDefault(PowerManager.THERMAL_STATUS_NONE)
                when {
                    thermal >= PowerManager.THERMAL_STATUS_SEVERE -> paceDelayMs = maxOf(paceDelayMs, 1200L)
                    thermal >= PowerManager.THERMAL_STATUS_MODERATE -> paceDelayMs = maxOf(paceDelayMs, 450L)
                }
            }
        }

        if (paceDelayMs == 0L && !isDeviceCharging()) {
            val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
            val pct = runCatching { bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: 100 }
                .getOrDefault(100)
            if (pct in 1..19) {
                paceDelayMs = 350L
            }
        }

        if (paceDelayMs > 0L) {
            delay(paceDelayMs)
        }
    }

    private suspend fun runIndexingPipeline(
        forceFullReindex: Boolean,
        forceFaceRescanOnly: Boolean = false,
        allowForegroundService: Boolean
    ) {
        var startedForegroundService = false
        try {
            val settings = preferences.settingsFlow.first()
            if (settings.chargingOnlyIndexing && !isDeviceCharging()) {
                _progress.value = IndexingProgress(
                    isRunning = false,
                    statusMessage = "Waiting for charger (auto-starts when plugged in)"
                )
                BackgroundIndexingScheduler.scheduleContinuation(
                    context = context,
                    chargingOnly = true,
                    initialDelaySeconds = 10L
                )
                return
            }

            val savedFaceVersion = preferences.getFaceEngineVersion()
            val preservedPersonMetaByPhotoId = HashMap<Long, MutableList<PreservedPersonMeta>>()

            if (forceFullReindex) {
                preferences.clearSyncCheckpoint()
                lastSyncedMediaFingerprint = null
                dao.resetAllIndexingFlags()
                dao.deleteAllFaces()
                dao.deleteAllClusters()
                dao.deleteAllFaceRejections()
                database.clearFtsTable()
                BitmapSafeDecoder.clearFaceThumbnailCache(context)
                if (faceRecognition.isUsingMobileFaceNetTflite) {
                    preferences.setFaceEngineVersion(FaceRecognitionService.NEURAL_ENGINE_VERSION)
                }
                preferences.setFaceClusteringVersion(FaceRecognitionService.CLUSTERING_PURITY_VERSION)
            } else if (forceFaceRescanOnly || faceRecognition.isUsingMobileFaceNetTflite) {
                val totalExistingPhotos = dao.getTotalPhotoCountNow()
                val existingFaceCount = dao.getFaceCountNow()
                val sampleBlobs = if (existingFaceCount > 0) dao.getSampleFaceEmbeddings(12) else emptyList()
                val hasLegacyFallbackFaces = sampleBlobs.any { blob ->
                    FaceRecognitionService.isLegacyFallbackEmbedding(
                        FaceRecognitionService.fromByteArray(blob)
                    )
                }
                // Upgrade to v5 (full-frame 960px EXIF decoding + ACCURATE ML Kit + illumination-normalized
                // 5-point Umeyama MobileFaceNet + Flip-TTA) cleanly while preserving all user-named,
                // contact-linked, and pinned people AND keeping OCR, EXIF, GPS, Vault, and Favorites intact!
                val needsNeuralEngineUpgrade = forceFaceRescanOnly || (
                    totalExistingPhotos > 0 &&
                        (hasLegacyFallbackFaces || savedFaceVersion < FaceRecognitionService.NEURAL_ENGINE_VERSION)
                    )

                if (needsNeuralEngineUpgrade && totalExistingPhotos > 0) {
                    val existingClusters = dao.getAllFaceClusters()
                    for (c in existingClusters) {
                        val isNamedOrPinned = !c.displayName.startsWith("Person ") ||
                            !c.contactName.isNullOrBlank() ||
                            c.isPinned
                        val repPhotoId = c.representativePhotoId
                        if (isNamedOrPinned && repPhotoId != null) {
                            preservedPersonMetaByPhotoId.getOrPut(repPhotoId) { mutableListOf() }.add(
                                PreservedPersonMeta(
                                    displayName = c.displayName,
                                    contactId = c.contactId,
                                    contactName = c.contactName,
                                    isPinned = c.isPinned,
                                    repBoxLeft = c.representativeBoxLeft,
                                    repBoxTop = c.representativeBoxTop
                                )
                            )
                        }
                    }
                    dao.resetFaceIndexingOnly()
                    dao.deleteAllFaces()
                    dao.deleteAllClusters()
                    dao.deleteAllFaceRejections()
                    BitmapSafeDecoder.clearFaceThumbnailCache(context)
                    preferences.clearSyncCheckpoint()
                    lastSyncedMediaFingerprint = null
                }
                if (faceRecognition.isUsingMobileFaceNetTflite && savedFaceVersion < FaceRecognitionService.NEURAL_ENGINE_VERSION) {
                    preferences.setFaceEngineVersion(FaceRecognitionService.NEURAL_ENGINE_VERSION)
                }
            }

            if (!forceFullReindex && !forceFaceRescanOnly) {
                ensureClusterPurityUpgradedIfNeeded()
            }

            // Step 1: Silent fast delta discovery (no Foreground Service or scan banner unless work exists)
            val discovered = mutableListOf<DiscoveredMediaAsset>()
            if (PermissionManager.snapshot(context).canScanGallery) {
                discovered.addAll(queryAllMediaStoreImages())
            }
            for (treeUriStr in settings.customFolderUris) {
                discovered.addAll(querySafFolder(Uri.parse(treeUriStr)))
            }

            // Step 2: Ultra-fast bulk Delta Sync (only new or genuinely edited files are touched)
            val existingSnapshots = dao.getAllAssetTimestamps().associateBy { it.assetId }
            val discoveredIds = HashSet<String>(discovered.size * 2)
            val newAssets = mutableListOf<IndexedPhotoEntity>()
            val modifiedAssetIds = mutableListOf<String>()

            for (asset in discovered) {
                discoveredIds.add(asset.assetId)
                val snap = existingSnapshots[asset.assetId]
                if (snap == null) {
                    newAssets.add(toInitialEntity(asset))
                } else {
                    // Only re-index an existing file if BOTH size changed meaningfully (>128 bytes)
                    // AND modifiedAt moved forward (>10s), ignoring OEM/backup timestamp jitter.
                    val sizeChanged = asset.fileSizeBytes > 0L && snap.fileSizeBytes > 0L &&
                        abs(snap.fileSizeBytes - asset.fileSizeBytes) > 128L
                    val modifiedForward = asset.modifiedAt > snap.modifiedAt + 10_000L
                    if (sizeChanged && modifiedForward) {
                        modifiedAssetIds.add(asset.assetId)
                    }
                }
            }

            val deletedIds = existingSnapshots.keys.filter { id ->
                !id.startsWith("picker:") && id !in discoveredIds
            }
            if (deletedIds.isNotEmpty()) {
                deletedIds.chunked(400).forEach { chunk ->
                    dao.deleteByAssetIds(chunk)
                }
            }

            if (newAssets.isNotEmpty()) {
                newAssets.chunked(500).forEach { chunk ->
                    val rowIds = dao.insertPhotosIgnore(chunk)
                    val ftsBatch = ArrayList<FtsRecord>(chunk.size)
                    chunk.forEachIndexed { idx, entity ->
                        val rowId = rowIds.getOrElse(idx) { -1L }
                        if (rowId > 0L) {
                            ftsBatch.add(FtsRecord(rowId, entity.fileName, entity.folderName, "", "", ""))
                        }
                    }
                    database.upsertFtsBatch(ftsBatch)
                }
            }

            for (modId in modifiedAssetIds) {
                dao.getPhotoByAssetId(modId)?.let { existing ->
                    dao.updatePhoto(
                        existing.copy(
                            isIndexed = false,
                            faceIndexed = false,
                            ocrIndexed = false
                        )
                    )
                }
            }

            // Pre-pass SQL fast-skips (<5ms):
            // 1. Skip tiny icons/stickers (<96px or <6KB)
            // 2. Skip Face Detection on obvious screenshots (cuts 5,000-12,000 files from Stage 1
            //    and prevents UI/YouTube avatars from cluttering People clusters, while keeping them for Stage 2 OCR)
            dao.fastMarkTinyImagesDone()
            dao.fastMarkObviousScreenshotsFaceDone()

            val totalLibraryCount = dao.getTotalPhotoCountNow()
            val remainingFaces = dao.countUnindexedFacePhotos()
            val remainingOcr = dao.countUnindexedOcrPhotos()
            val totalWorkAtStart = remainingFaces + remainingOcr

            if (remainingFaces <= 0 && remainingOcr <= 0) {
                val fp = computeMediaStoreFingerprint(settings.customFolderUris).orEmpty()
                val now = System.currentTimeMillis()
                lastSyncedMediaFingerprint = fp
                lastSyncCompletedAtMs = now
                if (fp.isNotEmpty()) {
                    preferences.saveSyncCheckpoint(fp, now)
                }
                BackgroundIndexingScheduler.cancelContinuation(context)
                _progress.value = IndexingProgress(
                    isRunning = false,
                    indexedCount = totalLibraryCount,
                    totalCount = totalLibraryCount,
                    stageNumber = 0,
                    stageLabel = "",
                    statusMessage = "All $totalLibraryCount photos indexed"
                )
                return
            }

            // Real indexing work exists: start Foreground Service + schedule periodic catch-up
            // (WorkManager immediate continuation is handed off on swipe-away / timeout / destroy
            // so it never clashes with the active Foreground Service notification)
            if (allowForegroundService && totalWorkAtStart >= MIN_PHOTOS_FOR_FOREGROUND_SERVICE) {
                PhotoIndexingForegroundService.start(context)
                startedForegroundService = true
            }
            if (totalWorkAtStart >= MIN_PHOTOS_FOR_FOREGROUND_SERVICE) {
                BackgroundIndexingScheduler.schedulePeriodicCatchUp(
                    context = context,
                    chargingOnly = settings.chargingOnlyIndexing
                )
            }

            val faceThreshold = settings.faceMatchThreshold
            var lastNotificationTime = 0L
            val pipelineStartMs = System.currentTimeMillis()

            // =========================================================================
            // FAST PRE-PASS: SCREENSHOTS OCR FIRST (15-30s)
            // Runs before 35,000+ camera photos so Screenshots search & Find Similar
            // Marksheets/Receipts/UPI work almost immediately!
            // =========================================================================
            val remainingScreenshotOcr = dao.countUnindexedScreenshotOcr()
            if (remainingScreenshotOcr > 0 && scope.isActive) {
                var ssDone = 0
                val ssStartMs = System.currentTimeMillis()
                val ssWorkers = Runtime.getRuntime().availableProcessors().coerceIn(3, 5)
                val ssRecognizers = List(ssWorkers) { ocrClassifier.createWorkerTextRecognizer() }
                val ssThumbDim = if (remainingScreenshotOcr > 2000) 384 else 480
                _progress.value = IndexingProgress(
                    isRunning = true,
                    indexedCount = 0,
                    totalCount = remainingScreenshotOcr,
                    stageNumber = 1,
                    stageLabel = "Screenshots • Reading text…",
                    statusMessage = "Indexing $remainingScreenshotOcr screenshots first…"
                )
                try {
                    while (scope.isActive) {
                        waitIfPausedOrLowBattery()
                        val chunk = dao.getUnindexedScreenshotOcrBatch(STAGE2_CHUNK_SIZE)
                        if (chunk.isEmpty()) break

                        coroutineScope {
                            val inputChannel = Channel<IndexedPhotoEntity>(capacity = STAGE2_CHANNEL_CAPACITY)
                            val resultChannel = Channel<Stage2OcrResult>(capacity = STAGE2_CHANNEL_CAPACITY)

                            val producer = launch(Dispatchers.IO) {
                                for (photo in chunk) {
                                    waitIfPausedOrLowBattery()
                                    inputChannel.send(photo)
                                }
                                inputChannel.close()
                            }

                            val workers = ssRecognizers.map { recognizer ->
                                launch(Dispatchers.Default) {
                                    for (photo in inputChannel) {
                                        waitIfPausedOrLowBattery()
                                        val analyzed = analyzeStage2OcrAndDocs(
                                            photo = photo,
                                            thumbDim = ssThumbDim,
                                            workerTextRecognizer = recognizer,
                                            skipImageLabeling = true
                                        )
                                        resultChannel.send(analyzed)
                                    }
                                }
                            }

                            val closer = launch {
                                workers.joinAll()
                                resultChannel.close()
                            }

                            val commitBuffer = ArrayList<Stage2OcrResult>(STAGE2_COMMIT_SIZE)
                            suspend fun flushSsBuffer() {
                                if (commitBuffer.isEmpty()) return
                                val batch = ArrayList(commitBuffer)
                                commitBuffer.clear()
                                database.withTransaction {
                                    dao.updatePhotos(batch.map { it.updatedPhoto })
                                }
                                val ftsUpdates = batch.mapNotNull { it.ftsRecord }
                                if (ftsUpdates.isNotEmpty()) {
                                    database.upsertFtsBatch(ftsUpdates)
                                }
                                ssDone = (ssDone + batch.size).coerceAtMost(remainingScreenshotOcr)
                                val elapsedSec = ((System.currentTimeMillis() - ssStartMs) / 1000f).coerceAtLeast(0.25f)
                                val speed = ssDone / elapsedSec
                                val rem = (remainingScreenshotOcr - ssDone).coerceAtLeast(0)
                                val etaSec = if (speed > 0.5f) (rem / speed).toInt() else -1
                                _progress.value = IndexingProgress(
                                    isRunning = true,
                                    isPaused = paused,
                                    indexedCount = ssDone,
                                    totalCount = remainingScreenshotOcr,
                                    photosPerSecond = speed,
                                    etaSeconds = etaSec,
                                    currentFileName = batch.lastOrNull()?.updatedPhoto?.fileName.orEmpty(),
                                    stageNumber = 1,
                                    stageLabel = "Screenshots OCR",
                                    statusMessage = "Screenshots indexed: $ssDone / $remainingScreenshotOcr"
                                )
                                val now = System.currentTimeMillis()
                                if (now - lastNotificationTime >= 900L) {
                                    lastNotificationTime = now
                                    val etaLabel = formatShortEta(etaSec)
                                    PhotoIndexingForegroundService.updateNotification(
                                        context = context,
                                        indexed = ssDone,
                                        total = remainingScreenshotOcr,
                                        subtitle = "Screenshots OCR · ${speed.toInt()}/sec$etaLabel · safe to close app",
                                        isPaused = paused
                                    )
                                }
                            }

                            for (res in resultChannel) {
                                commitBuffer.add(res)
                                if (commitBuffer.size >= STAGE2_COMMIT_SIZE) {
                                    flushSsBuffer()
                                }
                            }
                            flushSsBuffer()
                            producer.join()
                            closer.join()
                        }
                    }
                } finally {
                    ssRecognizers.forEach { runCatching { it.close() } }
                }
            }

            _progress.value = IndexingProgress(
                isRunning = true,
                indexedCount = (totalLibraryCount - remainingFaces).coerceAtLeast(0),
                totalCount = totalLibraryCount,
                stageNumber = 1,
                stageLabel = "Indexing in background…",
                statusMessage = "Scanning ${maxOf(remainingFaces, dao.countUnindexedOcrPhotos())} photo(s)…"
            )

            // =========================================================================
            // STAGE 1: MULTI-CORE NEURAL FACE RECOGNITION + SMART EXIF STREAM
            // Scales up to 5 CPU workers with fast dot-product matching & lazy thumbnail I/O
            // =========================================================================
            if (remainingFaces > 0 && scope.isActive) {
                val clusterMutex = Mutex()
                val rejectionsStage1 = dao.getAllFaceRejections()
                val rejectedVecsByClusterStage1: Map<Long, List<FloatArray>> = if (rejectionsStage1.isEmpty()) {
                    emptyMap()
                } else {
                    val faceVecById = dao.getAllFaces().associate { f ->
                        f.id to FaceRecognitionService.fromByteArray(f.embeddingBlob)
                    }
                    val map = HashMap<Long, MutableList<FloatArray>>()
                    for (rej in rejectionsStage1) {
                        val vec = faceVecById[rej.faceId] ?: continue
                        val list = map.getOrPut(rej.clusterId) { mutableListOf() }
                        if (list.size < MAX_CONFIRMED_ANCHORS_PER_CLUSTER &&
                            list.none { FaceRecognitionService.dotProductNormalized(it, vec) >= 0.90f }
                        ) {
                            list.add(vec)
                        }
                    }
                    map
                }

                val inMemoryClusters = dao.getAllFaceClusters().map { entity ->
                    val centroid = FaceRecognitionService.fromByteArray(entity.centroidBlob)
                    val existingFaces = dao.getFacesForCluster(entity.id)
                    val preloadedAnchors = mutableListOf<FloatArray>()
                    val preloadedConfirmed = mutableListOf<FloatArray>()
                    for (f in existingFaces) {
                        val vec = FaceRecognitionService.fromByteArray(f.embeddingBlob)
                        if (f.userConfirmed && preloadedConfirmed.size < MAX_CONFIRMED_ANCHORS_PER_CLUSTER) {
                            val distinctConfirmed = preloadedConfirmed.none {
                                FaceRecognitionService.dotProductNormalized(it, vec) >= 0.90f
                            }
                            if (distinctConfirmed) {
                                preloadedConfirmed.add(vec)
                            }
                        }
                        if (preloadedAnchors.size < MAX_ANCHORS_PER_CLUSTER) {
                            val distinctEnough = preloadedAnchors.none {
                                FaceRecognitionService.dotProductNormalized(it, vec) >= 0.88f
                            }
                            if (distinctEnough || f.userConfirmed) {
                                preloadedAnchors.add(vec)
                            }
                        }
                    }
                    if (preloadedAnchors.isEmpty()) preloadedAnchors.add(centroid)
                    InMemoryCluster(
                        id = entity.id,
                        entity = entity,
                        centroid = centroid,
                        anchors = preloadedAnchors,
                        confirmedAnchors = preloadedConfirmed,
                        rejectedAnchors = rejectedVecsByClusterStage1[entity.id].orEmpty().toMutableList(),
                        photoCount = entity.photoCount,
                        representativeThumbPath = entity.representativeThumbPath
                    )
                }.toMutableList()

                var facesDone = (totalLibraryCount - remainingFaces).coerceAtLeast(0)
                val stage1StartMs = System.currentTimeMillis()
                var stage1ProcessedNow = 0
                val cpuCores = Runtime.getRuntime().availableProcessors()
                // Core-matched worker count avoids thread oversubscription & thermal throttling on 35k+ libraries
                val stage1Workers = when {
                    cpuCores >= 8 -> 4
                    cpuCores >= 6 -> 3
                    else -> 2
                }
                val tfliteThreadsPerWorker = if (cpuCores >= 8) 2 else 1
                val fastExifMode = remainingFaces > 400
                // Full-frame EXIF-aware 960px decoding captures every person in wide group photos,
                // tall portraits, and candid shots without MediaStore's 1:1 square thumbnail cropping.
                val stage1ThumbDim = 960
                val stage1MinFaceSize = 0.03f
                val stage1MinFacePixels = 16
                val skipFaceClassification = false
                // Larger commit batches on huge libraries dramatically cut SQLite WAL flushes & Room UI invalidations
                val stage1CommitSize = when {
                    remainingFaces > 10_000 -> 260
                    remainingFaces > 2500 -> 180
                    else -> STAGE1_COMMIT_SIZE
                }

                // Single-pass worker pool: each worker owns its own ML Kit FaceDetector,
                // zero-allocation XNNPACK TfliteWorkerSession (Umeyama + Flip-TTA), ML Kit ImageLabeler
                // (offline scene/object recognition), and ML Kit TextRecognizer so each photo is decoded ONCE!
                data class SinglePassWorkerBundle(
                    val detector: FaceDetector,
                    val session: FaceRecognitionService.TfliteWorkerSession?,
                    val imageLabeler: ImageLabeler,
                    val textRecognizer: TextRecognizer
                )

                val workerResources = List(stage1Workers) {
                    SinglePassWorkerBundle(
                        detector = faceRecognition.createWorkerDetector(
                            minFaceSize = stage1MinFaceSize,
                            skipClassification = skipFaceClassification
                        ),
                        session = faceRecognition.createWorkerSession(numThreads = tfliteThreadsPerWorker),
                        imageLabeler = sceneTagger.createWorkerLabeler(),
                        textRecognizer = ocrClassifier.createWorkerTextRecognizer()
                    )
                }

                try {
                    while (scope.isActive) {
                        waitIfPausedOrLowBattery()
                        val chunk = dao.getUnindexedFacePhotosBatch(STAGE1_CHUNK_SIZE)
                        if (chunk.isEmpty()) break

                        coroutineScope {
                            val inputChannel = Channel<IndexedPhotoEntity>(capacity = STAGE1_CHANNEL_CAPACITY)
                            val resultChannel = Channel<Stage1FaceResult>(capacity = STAGE1_CHANNEL_CAPACITY)

                            val producer = launch(Dispatchers.IO) {
                                for (photo in chunk) {
                                    waitIfPausedOrLowBattery()
                                    inputChannel.send(photo)
                                }
                                inputChannel.close()
                            }

                            val workers = workerResources.map { bundle ->
                                launch(Dispatchers.Default) {
                                    for (photo in inputChannel) {
                                        waitIfPausedOrLowBattery()
                                        val analyzed = analyzeStage1FaceAndExif(
                                            photo = photo,
                                            thumbDim = stage1ThumbDim,
                                            minFacePixels = stage1MinFacePixels,
                                            fastExifMode = fastExifMode,
                                            workerDetector = bundle.detector,
                                            workerSession = bundle.session,
                                            workerImageLabeler = bundle.imageLabeler,
                                            workerTextRecognizer = bundle.textRecognizer,
                                            faceThreshold = faceThreshold,
                                            clusterMutex = clusterMutex,
                                            inMemoryClusters = inMemoryClusters,
                                            preservedPersonMetaByPhotoId = preservedPersonMetaByPhotoId
                                        )
                                        resultChannel.send(analyzed)
                                    }
                                }
                            }

                            val closer = launch {
                                workers.joinAll()
                                resultChannel.close()
                            }

                            val commitBuffer = ArrayList<Stage1FaceResult>(stage1CommitSize)
                            suspend fun flushStage1Buffer(flushClusters: Boolean) {
                                if (commitBuffer.isEmpty() && !flushClusters) return
                                val batch = ArrayList(commitBuffer)
                                commitBuffer.clear()

                                val dirtySnapshots = if (flushClusters) {
                                    clusterMutex.withLock {
                                        inMemoryClusters.filter { it.dirty }.map { c ->
                                            c.dirty = false
                                            Triple(
                                                c.id,
                                                FaceRecognitionService.toByteArray(c.centroid),
                                                c.photoCount to c.representativeThumbPath
                                            )
                                        }
                                    }
                                } else {
                                    emptyList()
                                }

                                if (batch.isNotEmpty() || dirtySnapshots.isNotEmpty()) {
                                    database.withTransaction {
                                        if (batch.isNotEmpty()) {
                                            dao.updatePhotos(batch.map { it.updatedPhoto })
                                            dao.deleteFacesForPhotos(batch.map { it.updatedPhoto.id })
                                            val allFaces = batch.flatMap { it.faces }
                                            if (allFaces.isNotEmpty()) {
                                                dao.insertFaces(allFaces)
                                            }
                                        }
                                        for ((clusterId, centroidBytes, countAndThumb) in dirtySnapshots) {
                                            dao.updateClusterCentroidAndCount(
                                                clusterId = clusterId,
                                                centroidBlob = centroidBytes,
                                                photoCount = countAndThumb.first,
                                                representativeThumbPath = countAndThumb.second
                                            )
                                        }
                                    }
                                    val ftsUpdates = batch.mapNotNull { it.ftsRecord }
                                    if (ftsUpdates.isNotEmpty()) {
                                        database.upsertFtsBatch(ftsUpdates)
                                    }
                                }

                                if (batch.isNotEmpty()) {
                                    facesDone = (facesDone + batch.size).coerceAtMost(totalLibraryCount)
                                    stage1ProcessedNow += batch.size
                                    val elapsedSec = ((System.currentTimeMillis() - stage1StartMs) / 1000f).coerceAtLeast(0.25f)
                                    val speed = stage1ProcessedNow / elapsedSec
                                    val remainingNow = (totalLibraryCount - facesDone).coerceAtLeast(0)
                                    val etaSec = if (speed > 0.5f) (remainingNow / speed).toInt() else -1
                                    val latestName = batch.lastOrNull()?.updatedPhoto?.fileName.orEmpty()
                                    _progress.value = IndexingProgress(
                                        isRunning = true,
                                        isPaused = paused,
                                        indexedCount = facesDone,
                                        totalCount = totalLibraryCount,
                                        photosPerSecond = speed,
                                        etaSeconds = etaSec,
                                        currentFileName = latestName,
                                        stageNumber = 1,
                                        stageLabel = "Stage 1/2 • Background Face Scan",
                                        statusMessage = "Faces scanned: $facesDone / $totalLibraryCount"
                                    )

                                    val now = System.currentTimeMillis()
                                    if (now - lastNotificationTime >= 900L) {
                                        lastNotificationTime = now
                                        val etaLabel = formatShortEta(etaSec)
                                        PhotoIndexingForegroundService.updateNotification(
                                            context = context,
                                            indexed = facesDone,
                                            total = totalLibraryCount,
                                            subtitle = "Stage 1/2 Faces · ${speed.toInt()}/sec$etaLabel · safe to close app",
                                            isPaused = paused
                                        )
                                    }
                                }
                            }

                            for (res in resultChannel) {
                                commitBuffer.add(res)
                                if (commitBuffer.size >= stage1CommitSize) {
                                    flushStage1Buffer(flushClusters = false)
                                }
                            }
                            flushStage1Buffer(flushClusters = true)
                            producer.join()
                            closer.join()
                        }
                    }
                } finally {
                    workerResources.forEach { bundle ->
                        runCatching { bundle.detector.close() }
                        runCatching { bundle.session?.close() }
                        runCatching { bundle.imageLabeler.close() }
                        runCatching { bundle.textRecognizer.close() }
                    }
                }

                // Post-scan iterative multi-prototype auto-consolidation of split clusters of the same person
                consolidateDuplicateClusters(mergeThreshold = (faceThreshold + 0.03f).coerceIn(0.46f, 0.66f))
                dao.refreshAllClusterCounts()
                dao.pruneEmptyClusters()
                if (faceRecognition.isUsingMobileFaceNetTflite) {
                    preferences.setFaceEngineVersion(FaceRecognitionService.NEURAL_ENGINE_VERSION)
                }
                preferences.setFaceClusteringVersion(FaceRecognitionService.CLUSTERING_PURITY_VERSION)
            }

            // =========================================================================
            // STAGE 2: 5-MINUTE BUDGET ADAPTIVE PRIORITIZED OCR & DOCUMENTS STREAM
            // =========================================================================
            // 1. Always fast-skip plain Camera group photos (2+ people from camera are never text docs)
            dao.fastMarkCameraFacePhotosOcrDone(minFaces = 2)
            var ocrRemainingNow = dao.countUnindexedOcrPhotos()
            // 2. For large libraries (>600 remaining), also fast-skip plain Camera portraits so all
            //    Screenshots, WhatsApp, Downloads, Notes & non-face docs finish well within 5 minutes.
            if (ocrRemainingNow > 600) {
                dao.fastMarkCameraFacePhotosOcrDone(minFaces = 1)
                ocrRemainingNow = dao.countUnindexedOcrPhotos()
            }

            if (ocrRemainingNow > 0 && scope.isActive) {
                var ocrDone = (totalLibraryCount - ocrRemainingNow).coerceAtLeast(0)
                val stage2StartMs = System.currentTimeMillis()
                var stage2ProcessedNow = 0
                val stage2Workers = Runtime.getRuntime().availableProcessors().coerceIn(3, 5)
                val stage2CommitSize = when {
                    ocrRemainingNow > 10_000 -> 220
                    ocrRemainingNow > 2500 -> 150
                    else -> STAGE2_COMMIT_SIZE
                }
                val workerRecognizers = List(stage2Workers) {
                    ocrClassifier.createWorkerTextRecognizer()
                }

                try {
                    while (scope.isActive) {
                        waitIfPausedOrLowBattery()
                        val chunk = dao.getUnindexedOcrPhotosBatch(STAGE2_CHUNK_SIZE)
                        if (chunk.isEmpty()) break

                        // Adaptive 5-minute budget controller
                        val elapsedTotalSec = ((System.currentTimeMillis() - pipelineStartMs) / 1000f)
                        val remainingBudgetSec = (TARGET_MAX_TOTAL_SECONDS - elapsedTotalSec).coerceAtLeast(15f)
                        val remainingForStage2 = (totalLibraryCount - ocrDone).coerceAtLeast(1)
                        val requiredRate = remainingForStage2 / remainingBudgetSec

                        val stage2ThumbDim = when {
                            requiredRate > 35f || remainingForStage2 > 3000 -> 320
                            requiredRate > 16f || remainingForStage2 > 1200 -> 384
                            else -> 480
                        }
                        val skipLabeling = requiredRate > 10f || remainingForStage2 > 500

                        coroutineScope {
                            val inputChannel = Channel<IndexedPhotoEntity>(capacity = STAGE2_CHANNEL_CAPACITY)
                            val resultChannel = Channel<Stage2OcrResult>(capacity = STAGE2_CHANNEL_CAPACITY)

                            val producer = launch(Dispatchers.IO) {
                                for (photo in chunk) {
                                    waitIfPausedOrLowBattery()
                                    inputChannel.send(photo)
                                }
                                inputChannel.close()
                            }

                            val workers = workerRecognizers.map { recognizer ->
                                launch(Dispatchers.Default) {
                                    for (photo in inputChannel) {
                                        waitIfPausedOrLowBattery()
                                        val analyzed = analyzeStage2OcrAndDocs(
                                            photo = photo,
                                            thumbDim = stage2ThumbDim,
                                            workerTextRecognizer = recognizer,
                                            skipImageLabeling = skipLabeling
                                        )
                                        resultChannel.send(analyzed)
                                    }
                                }
                            }

                            val closer = launch {
                                workers.joinAll()
                                resultChannel.close()
                            }

                            val commitBuffer = ArrayList<Stage2OcrResult>(stage2CommitSize)
                            suspend fun flushStage2Buffer() {
                                if (commitBuffer.isEmpty()) return
                                val batch = ArrayList(commitBuffer)
                                commitBuffer.clear()

                                database.withTransaction {
                                    dao.updatePhotos(batch.map { it.updatedPhoto })
                                }
                                val ftsUpdates = batch.mapNotNull { it.ftsRecord }
                                if (ftsUpdates.isNotEmpty()) {
                                    database.upsertFtsBatch(ftsUpdates)
                                }

                                ocrDone = (ocrDone + batch.size).coerceAtMost(totalLibraryCount)
                                stage2ProcessedNow += batch.size
                                val elapsedSec = ((System.currentTimeMillis() - stage2StartMs) / 1000f).coerceAtLeast(0.25f)
                                val speed = stage2ProcessedNow / elapsedSec
                                val remainingNow = (totalLibraryCount - ocrDone).coerceAtLeast(0)
                                val etaSec = if (speed > 0.5f) (remainingNow / speed).toInt() else -1
                                val latestName = batch.lastOrNull()?.updatedPhoto?.fileName.orEmpty()
                                _progress.value = IndexingProgress(
                                    isRunning = true,
                                    isPaused = paused,
                                    indexedCount = ocrDone,
                                    totalCount = totalLibraryCount,
                                    photosPerSecond = speed,
                                    etaSeconds = etaSec,
                                    currentFileName = latestName,
                                    stageNumber = 2,
                                    stageLabel = "Stage 2/2 • Background OCR & Docs",
                                    statusMessage = "Text & Docs indexed: $ocrDone / $totalLibraryCount"
                                )

                                val now = System.currentTimeMillis()
                                if (now - lastNotificationTime >= 900L) {
                                    lastNotificationTime = now
                                    val etaLabel = formatShortEta(etaSec)
                                    PhotoIndexingForegroundService.updateNotification(
                                        context = context,
                                        indexed = ocrDone,
                                        total = totalLibraryCount,
                                        subtitle = "Stage 2/2 Text & Docs · ${speed.toInt()}/sec$etaLabel · safe to close app",
                                        isPaused = paused
                                    )
                                }
                            }

                            for (res in resultChannel) {
                                commitBuffer.add(res)
                                if (commitBuffer.size >= stage2CommitSize) {
                                    flushStage2Buffer()
                                }
                            }
                            flushStage2Buffer()
                            producer.join()
                            closer.join()
                        }
                    }
                } finally {
                    workerRecognizers.forEach { runCatching { it.close() } }
                }
            }

            val fp = computeMediaStoreFingerprint(settings.customFolderUris).orEmpty()
            val now = System.currentTimeMillis()
            lastSyncedMediaFingerprint = fp
            lastSyncCompletedAtMs = now
            if (fp.isNotEmpty()) {
                preferences.saveSyncCheckpoint(fp, now)
            }

            BackgroundIndexingScheduler.cancelContinuation(context)
            if (startedForegroundService && totalWorkAtStart >= 50) {
                PhotoIndexingForegroundService.showCompletedNotification(context, totalLibraryCount)
            }

            _progress.value = IndexingProgress(
                isRunning = false,
                isPaused = false,
                indexedCount = totalLibraryCount,
                totalCount = totalLibraryCount,
                stageNumber = 0,
                stageLabel = "",
                statusMessage = "Indexed $totalLibraryCount / $totalLibraryCount photos"
            )
        } catch (t: Throwable) {
            _progress.update {
                it.copy(
                    isRunning = false,
                    isPaused = false,
                    statusMessage = "Indexing paused",
                    errorMessage = t.message
                )
            }
        } finally {
            if (startedForegroundService) {
                PhotoIndexingForegroundService.stop(context)
            }
        }
    }

    private fun formatShortEta(etaSeconds: Int): String {
        if (etaSeconds !in 2..14_400) return ""
        val hours = etaSeconds / 3600
        val mins = (etaSeconds % 3600) / 60
        val secs = etaSeconds % 60
        return when {
            hours > 0 -> " · ~${hours}h ${mins}m left"
            mins > 0 -> " · ~${mins}m left"
            else -> " · ~${secs}s left"
        }
    }

    private suspend fun analyzeStage1FaceAndExif(
        photo: IndexedPhotoEntity,
        thumbDim: Int,
        minFacePixels: Int,
        fastExifMode: Boolean,
        workerDetector: FaceDetector,
        workerSession: FaceRecognitionService.TfliteWorkerSession?,
        workerImageLabeler: ImageLabeler,
        workerTextRecognizer: TextRecognizer,
        faceThreshold: Float,
        clusterMutex: Mutex,
        inMemoryClusters: MutableList<InMemoryCluster>,
        preservedPersonMetaByPhotoId: Map<Long, MutableList<PreservedPersonMeta>>
    ): Stage1FaceResult = coroutineScope {
        val uri = Uri.parse(photo.contentUri)

        val exifDeferred = async(Dispatchers.IO) {
            locationExifService.extractExif(uri, photo.formatTag, photo.folderName, fastMode = fastExifMode)
        }
        val bitmapDeferred = async(Dispatchers.IO) {
            BitmapSafeDecoder.decodeForFaceRecognition(context, uri, maxDimension = thumbDim)
        }

        val exif = exifDeferred.await()
        val placeDeferred = async(Dispatchers.IO) {
            if (exif.latitude != null && exif.longitude != null) {
                locationExifService.resolvePlaceWithGridCache(exif.latitude, exif.longitude)
            } else {
                null
            }
        }

        val bitmap = bitmapDeferred.await()
        val savedFaces = mutableListOf<PhotoFaceEntity>()
        val fastScreenshot = ocrClassifier.isObviousScreenshot(photo.fileName, photo.folderName)
        var docCategory = if (fastScreenshot) PhotoCategory.SCREENSHOT.dbValue else photo.category
        var docConfidence = if (fastScreenshot) 0.95f else photo.categoryConfidence
        var ocrText = photo.ocrText
        var visualSig = photo.visualSignature
        var aiTags = photo.aiTags
        var ocrDoneInSinglePass = photo.ocrIndexed

        if (bitmap != null) {
            try {
                // 1. Face Detection + 5-Point Umeyama Similarity Alignment + Flip-TTA MobileFaceNet
                val detectedFaces = faceRecognition.detectAndEmbed(
                    bitmap = bitmap,
                    workerDetector = workerDetector,
                    workerSession = workerSession,
                    minFacePixels = minFacePixels
                )
                val samePhotoClusterIds = HashSet<Long>(detectedFaces.size * 2)
                detectedFaces.forEachIndexed { faceIndex, face ->
                    val (clusterId, needsThumb) = matchOrCreateClusterInMemory(
                        embedding = face.embedding,
                        headYaw = face.headYaw,
                        faceAreaRatio = face.faceAreaRatio,
                        photoId = photo.id,
                        photoUri = photo.contentUri,
                        boxLeft = face.boxLeft,
                        boxTop = face.boxTop,
                        boxWidth = face.boxWidth,
                        boxHeight = face.boxHeight,
                        threshold = faceThreshold,
                        excludedClusterIds = samePhotoClusterIds,
                        clusterMutex = clusterMutex,
                        inMemoryClusters = inMemoryClusters,
                        preservedPersonMetaByPhotoId = preservedPersonMetaByPhotoId
                    )
                    samePhotoClusterIds.add(clusterId)

                    val thumbPath = if (needsThumb) {
                        val savedPath = BitmapSafeDecoder.saveCroppedFaceThumbnail(
                            context = context,
                            source = bitmap,
                            boxLeft = face.boxLeft,
                            boxTop = face.boxTop,
                            boxWidth = face.boxWidth,
                            boxHeight = face.boxHeight,
                            fileName = "face_${photo.id}_$faceIndex.jpg"
                        )
                        if (savedPath != null) {
                            clusterMutex.withLock {
                                inMemoryClusters.firstOrNull { it.id == clusterId }?.let { c ->
                                    if (c.representativeThumbPath == null) {
                                        c.representativeThumbPath = savedPath
                                        c.dirty = true
                                    }
                                }
                            }
                        }
                        savedPath
                    } else {
                        null
                    }

                    savedFaces.add(
                        PhotoFaceEntity(
                            photoId = photo.id,
                            clusterId = clusterId,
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

                // 2. Compute ultra-fast visual signature (<0.2ms) on the SAME in-memory bitmap
                if (visualSig.length != 28) {
                    visualSig = com.example.data.ai.SimilarPhotoEngine.computeVisualSignatureFromBitmap(bitmap)
                }

                // 3. Offline AI Visual Scene & Object Recognition on the SAME in-memory bitmap
                val visualLabels = sceneTagger.recognizeVisualTags(
                    bitmap = bitmap,
                    workerLabeler = workerImageLabeler
                )

                // 4. Single-Pass Smart OCR Gate (eliminates double decoding across 35,000+ photos!):
                if (!ocrDoneInSinglePass) {
                    val folderLower = photo.folderName.lowercase(Locale.US)
                    val isDocLikelyFolder = fastScreenshot ||
                        folderLower.contains("screenshot") ||
                        folderLower.contains("doc") ||
                        folderLower.contains("scan") ||
                        folderLower.contains("note") ||
                        folderLower.contains("download") ||
                        folderLower.contains("whatsapp") ||
                        folderLower.contains("telegram")
                    if (savedFaces.isNotEmpty() && !isDocLikelyFolder) {
                        ocrDoneInSinglePass = true
                    } else if (savedFaces.isEmpty() || isDocLikelyFolder) {
                        val docResult = ocrClassifier.analyze(
                            bitmap = bitmap,
                            fileName = photo.fileName,
                            folderName = photo.folderName,
                            formatTag = photo.formatTag,
                            width = photo.width.takeIf { it > 0 } ?: bitmap.width,
                            height = photo.height.takeIf { it > 0 } ?: bitmap.height,
                            hasExifCamera = exif.hasExifCamera,
                            faceCount = savedFaces.size,
                            workerTextRecognizer = workerTextRecognizer,
                            skipImageLabeling = true
                        )
                        docCategory = docResult.category.dbValue
                        docConfidence = docResult.confidence
                        ocrText = docResult.extractedText
                        ocrDoneInSinglePass = true
                    }
                }

                // 5. Compose rich searchable AI tags (visual objects + face scenes + doc/OCR semantics)
                aiTags = sceneTagger.composePhotoTags(
                    visualLabels = visualLabels,
                    category = PhotoCategory.fromDb(photo.userOverrideCategory ?: docCategory),
                    ocrText = ocrText,
                    faces = detectedFaces,
                    width = photo.width.takeIf { it > 0 } ?: bitmap.width,
                    height = photo.height.takeIf { it > 0 } ?: bitmap.height
                )
            } finally {
                bitmap.recycle()
            }
        } else {
            // Unreadable/corrupted image: mark both done so it never stalls future scans
            ocrDoneInSinglePass = true
        }

        val place = placeDeferred.await()

        val updated = photo.copy(
            latitude = exif.latitude,
            longitude = exif.longitude,
            city = place?.city,
            state = place?.state,
            country = place?.country,
            hasExifCamera = exif.hasExifCamera,
            cameraMakeModel = exif.cameraMakeModel,
            category = docCategory,
            categoryConfidence = docConfidence,
            ocrText = ocrText,
            visualSignature = visualSig,
            aiTags = aiTags,
            faceCount = savedFaces.size,
            faceIndexed = true,
            ocrIndexed = ocrDoneInSinglePass,
            isIndexed = ocrDoneInSinglePass
        )

        val ftsNeeded = !updated.city.isNullOrEmpty() ||
            !updated.country.isNullOrEmpty() ||
            updated.ocrText.isNotEmpty() ||
            updated.aiTags.isNotEmpty()
        Stage1FaceResult(
            updatedPhoto = updated,
            faces = savedFaces,
            ftsRecord = if (ftsNeeded) {
                FtsRecord(
                    photoId = updated.id,
                    fileName = updated.fileName,
                    folderName = updated.folderName,
                    city = updated.city.orEmpty(),
                    country = updated.country.orEmpty(),
                    ocrText = updated.ocrText,
                    aiTags = updated.aiTags
                )
            } else {
                null
            }
        )
    }

    private suspend fun analyzeStage2OcrAndDocs(
        photo: IndexedPhotoEntity,
        thumbDim: Int,
        workerTextRecognizer: TextRecognizer,
        skipImageLabeling: Boolean
    ): Stage2OcrResult {
        val uri = Uri.parse(photo.contentUri)
        val bitmap = withContext(Dispatchers.IO) {
            BitmapSafeDecoder.decodeFastThumbnail(context, uri, maxDimension = thumbDim)
        }
        var docCategory = photo.category
        var docConfidence = photo.categoryConfidence
        var ocrText = photo.ocrText
        var visualSig = photo.visualSignature
        var aiTags = photo.aiTags

        if (bitmap != null) {
            try {
                if (visualSig.length != 28) {
                    visualSig = com.example.data.ai.SimilarPhotoEngine.computeVisualSignatureFromBitmap(bitmap)
                }
                val docResult = ocrClassifier.analyze(
                    bitmap = bitmap,
                    fileName = photo.fileName,
                    folderName = photo.folderName,
                    formatTag = photo.formatTag,
                    width = photo.width.takeIf { it > 0 } ?: bitmap.width,
                    height = photo.height.takeIf { it > 0 } ?: bitmap.height,
                    hasExifCamera = photo.hasExifCamera,
                    faceCount = photo.faceCount,
                    workerTextRecognizer = workerTextRecognizer,
                    skipImageLabeling = skipImageLabeling
                )
                docCategory = docResult.category.dbValue
                docConfidence = docResult.confidence
                ocrText = docResult.extractedText

                val existingVisual = PhotoSceneTagService.parseTags(aiTags)
                aiTags = sceneTagger.composePhotoTags(
                    visualLabels = existingVisual,
                    category = PhotoCategory.fromDb(photo.userOverrideCategory ?: docCategory),
                    ocrText = ocrText,
                    faces = emptyList(),
                    width = photo.width.takeIf { it > 0 } ?: bitmap.width,
                    height = photo.height.takeIf { it > 0 } ?: bitmap.height
                )
            } finally {
                bitmap.recycle()
            }
        }

        val updated = photo.copy(
            category = docCategory,
            categoryConfidence = docConfidence,
            ocrText = ocrText,
            visualSignature = visualSig,
            aiTags = aiTags,
            ocrIndexed = true,
            isIndexed = photo.faceIndexed
        )

        return Stage2OcrResult(
            updatedPhoto = updated,
            ftsRecord = if (updated.ocrText.isNotEmpty() || updated.aiTags.isNotEmpty()) {
                FtsRecord(
                    photoId = updated.id,
                    fileName = updated.fileName,
                    folderName = updated.folderName,
                    city = updated.city.orEmpty(),
                    country = updated.country.orEmpty(),
                    ocrText = updated.ocrText,
                    aiTags = updated.aiTags
                )
            } else {
                null
            }
        )
    }

    /**
     * Anti-chaining pure cluster matcher:
     * 1) Enforces a hard centroid similarity floor (threshold - 0.04) BEFORE anchors are checked
     *    so a single outlier anchor can never hijack a cluster into absorbing strangers.
     * 2) Respects same-photo must-not-link exclusions so two people standing side-by-side never collide.
     * 3) Only blends high-confidence crisp frontal faces into centroids & anchors to prevent drift.
     */
    private suspend fun matchOrCreateClusterInMemory(
        embedding: FloatArray,
        headYaw: Float,
        faceAreaRatio: Float,
        photoId: Long,
        photoUri: String,
        boxLeft: Float,
        boxTop: Float,
        boxWidth: Float,
        boxHeight: Float,
        threshold: Float,
        excludedClusterIds: Set<Long>,
        clusterMutex: Mutex,
        inMemoryClusters: MutableList<InMemoryCluster>,
        preservedPersonMetaByPhotoId: Map<Long, MutableList<PreservedPersonMeta>> = emptyMap()
    ): Pair<Long, Boolean> = clusterMutex.withLock {
        val effectiveThreshold = threshold.coerceIn(0.38f, 0.76f)
        val hardCentroidFloor = (effectiveThreshold - 0.075f).coerceAtLeast(0.36f)
        val isAngledOrSmall = abs(headYaw) > 24f || faceAreaRatio < 0.012f

        var best: InMemoryCluster? = null
        var bestScore = -1f
        var bestCentroidSim = -1f

        for (cluster in inMemoryClusters) {
            if (cluster.id in excludedClusterIds) continue
            if (cluster.rejectedAnchors.any { FaceRecognitionService.dotProductNormalized(embedding, it) >= 0.48f }) {
                continue
            }
            val centroidSim = FaceRecognitionService.dotProductNormalized(embedding, cluster.centroid)
            val clusterCentroidFloor = if (cluster.confirmedAnchors.isNotEmpty()) {
                (hardCentroidFloor - 0.035f).coerceAtLeast(0.33f)
            } else {
                hardCentroidFloor
            }
            if (centroidSim < clusterCentroidFloor) continue

            var maxA = centroidSim
            var secondA = -1f
            if (cluster.anchors.size >= 2) {
                for (anchor in cluster.anchors) {
                    val s = FaceRecognitionService.dotProductNormalized(embedding, anchor)
                    if (s > maxA) {
                        secondA = maxA
                        maxA = s
                    } else if (s > secondA) {
                        secondA = s
                    }
                }
            }
            var maxConfirmedSim = -1f
            if (cluster.confirmedAnchors.isNotEmpty()) {
                for (anchor in cluster.confirmedAnchors) {
                    val s = FaceRecognitionService.dotProductNormalized(embedding, anchor)
                    if (s > maxConfirmedSim) maxConfirmedSim = s
                }
            }
            val score = if (cluster.anchors.size >= 2) maxOf(centroidSim, maxA * 0.98f) else centroidSim
            val candidConsensusMatch = isAngledOrSmall &&
                cluster.anchors.size >= 2 &&
                (secondA >= effectiveThreshold - 0.045f || maxA >= effectiveThreshold - 0.02f)
            val confirmedMemoryMatch = cluster.confirmedAnchors.isNotEmpty() &&
                maxConfirmedSim >= (effectiveThreshold - 0.055f).coerceAtLeast(0.41f) &&
                centroidSim >= clusterCentroidFloor
            val effectiveScore = if (confirmedMemoryMatch) maxOf(score, maxConfirmedSim) else score

            if ((score >= effectiveThreshold || candidConsensusMatch || confirmedMemoryMatch) && effectiveScore > bestScore) {
                bestScore = effectiveScore
                bestCentroidSim = centroidSim
                best = cluster
            }
        }
        // Check if this photo originally represented a user-named / pinned person during an AI engine upgrade
        val preservedMatch = preservedPersonMetaByPhotoId[photoId]
            ?.filter { !it.restored }
            ?.minByOrNull { abs(it.repBoxLeft - boxLeft) + abs(it.repBoxTop - boxTop) }
            ?.takeIf { abs(it.repBoxLeft - boxLeft) + abs(it.repBoxTop - boxTop) < 0.35f }

        if (best != null) {
            // If a preserved named person matched an existing unnamed cluster, restore its name onto the cluster!
            if (preservedMatch != null && best.entity.displayName.startsWith("Person ")) {
                preservedMatch.restored = true
                val renamed = best.entity.copy(
                    displayName = preservedMatch.displayName,
                    contactId = preservedMatch.contactId,
                    contactName = preservedMatch.contactName,
                    isPinned = preservedMatch.isPinned
                )
                best.entity = renamed
                dao.updateCluster(renamed)
            }
            val isCrispFrontal = abs(headYaw) <= 28f && faceAreaRatio >= 0.006f
            val canUpdateCentroid = (bestScore >= effectiveThreshold + 0.025f && isCrispFrontal) ||
                (best.photoCount < 4 && bestScore >= effectiveThreshold + 0.01f && abs(headYaw) <= 34f)
            if (canUpdateCentroid) {
                best.centroid = FaceRecognitionService.blendCentroid(
                    existing = best.centroid,
                    incoming = embedding,
                    existingWeight = best.photoCount.coerceAtMost(40)
                )
            }
            if (best.anchors.size < MAX_ANCHORS_PER_CLUSTER &&
                bestScore >= effectiveThreshold + 0.02f &&
                bestCentroidSim >= (effectiveThreshold - 0.02f).coerceAtLeast(0.38f) &&
                abs(headYaw) <= 34f &&
                faceAreaRatio >= 0.006f
            ) {
                val isDiverse = best.anchors.none {
                    FaceRecognitionService.dotProductNormalized(it, embedding) >= 0.85f
                }
                if (isDiverse) {
                    best.anchors.add(embedding)
                }
            }
            best.photoCount += 1
            best.dirty = true
            val needsThumb = best.representativeThumbPath == null || best.photoCount <= 3
            best.id to needsThumb
        } else {
            val nextNumber = inMemoryClusters.size + 1
            if (preservedMatch != null) preservedMatch.restored = true
            val baseEntity = FaceClusterEntity(
                displayName = preservedMatch?.displayName ?: "Person $nextNumber",
                contactId = preservedMatch?.contactId,
                contactName = preservedMatch?.contactName,
                representativePhotoId = photoId,
                representativePhotoUri = photoUri,
                representativeThumbPath = null,
                representativeBoxLeft = boxLeft,
                representativeBoxTop = boxTop,
                representativeBoxWidth = boxWidth,
                representativeBoxHeight = boxHeight,
                centroidBlob = FaceRecognitionService.toByteArray(embedding),
                photoCount = 1,
                isPinned = preservedMatch?.isPinned ?: false
            )
            val newId = dao.insertCluster(baseEntity)
            inMemoryClusters.add(
                InMemoryCluster(
                    id = newId,
                    entity = baseEntity.copy(id = newId),
                    centroid = embedding,
                    anchors = mutableListOf(embedding),
                    photoCount = 1,
                    representativeThumbPath = null,
                    dirty = false
                )
            )
            newId to true
        }
    }

    /**
     * Post-scan iterative multi-prototype consolidation (up to 3 agglomerative rounds):
     * merges split clusters of the same person across indoor/outdoor/angle/glasses variations
     * using diverse per-cluster anchors + centroid similarity, while enforcing same-photo
     * must-not-link so two people in the same photo never collide.
     */
    private suspend fun consolidateDuplicateClusters(mergeThreshold: Float) {
        val strictThreshold = mergeThreshold.coerceIn(0.46f, 0.68f)
        val centroidFloor = (strictThreshold - 0.07f).coerceAtLeast(0.40f)

        repeat(3) {
            val clusters = dao.getAllFaceClusters()
                .filter { !it.isHidden && it.photoCount > 0 }
                .sortedByDescending { it.photoCount }
            if (clusters.size < 2) return

            val allFaces = dao.getAllFaces()
            val photosByCluster = HashMap<Long, HashSet<Long>>(clusters.size * 2)
            val facesByCluster = HashMap<Long, MutableList<PhotoFaceEntity>>(clusters.size * 2)
            for (f in allFaces) {
                val cid = f.clusterId ?: continue
                photosByCluster.getOrPut(cid) { HashSet() }.add(f.photoId)
                facesByCluster.getOrPut(cid) { mutableListOf() }.add(f)
            }

            val vectors = clusters.associate { it.id to FaceRecognitionService.fromByteArray(it.centroidBlob) }
            val anchorsByCluster = HashMap<Long, List<FloatArray>>(clusters.size * 2)
            for (c in clusters) {
                val cFaces = facesByCluster[c.id].orEmpty()
                    .sortedWith(
                        compareByDescending<PhotoFaceEntity> { it.userConfirmed }
                            .thenByDescending { abs(it.headYaw) <= 24f }
                            .thenByDescending { it.faceAreaRatio }
                    )
                val anchors = ArrayList<FloatArray>(8)
                for (f in cFaces) {
                    if (anchors.size >= 8) break
                    val v = FaceRecognitionService.fromByteArray(f.embeddingBlob)
                    if (anchors.none { FaceRecognitionService.dotProductNormalized(it, v) >= 0.86f }) {
                        anchors.add(v)
                    }
                }
                anchorsByCluster[c.id] = anchors
            }

            val absorbed = HashSet<Long>()
            var mergedThisRound = 0

            for (i in clusters.indices) {
                val a = clusters[i]
                if (a.id in absorbed) continue
                val vecA = vectors[a.id] ?: continue
                val anchorsA = anchorsByCluster[a.id].orEmpty()
                val aNamed = !a.displayName.startsWith("Person ") || !a.contactName.isNullOrBlank()
                val photosA = photosByCluster[a.id].orEmpty()

                for (j in i + 1 until clusters.size) {
                    val b = clusters[j]
                    if (b.id in absorbed) continue
                    val bNamed = !b.displayName.startsWith("Person ") || !b.contactName.isNullOrBlank()
                    // Never auto-merge two differently named people
                    if (aNamed && bNamed) continue

                    val vecB = vectors[b.id] ?: continue
                    val anchorsB = anchorsByCluster[b.id].orEmpty()
                    val centroidSim = FaceRecognitionService.dotProductNormalized(vecA, vecB)
                    val multiSim = FaceRecognitionService.multiPrototypeSimilarity(vecA, anchorsA, vecB, anchorsB)
                    // Require both solid multi-prototype similarity AND non-stranger centroid floor
                    if (multiSim >= strictThreshold && centroidSim >= centroidFloor) {
                        // Same-photo must-not-link guard: two people standing together in a photo are distinct
                        val photosB = photosByCluster[b.id].orEmpty()
                        val coOccurInPhoto = photosA.any { it in photosB }
                        if (coOccurInPhoto) continue

                        val (targetId, sourceId) = when {
                            aNamed && !bNamed -> a.id to b.id
                            bNamed && !aNamed -> b.id to a.id
                            else -> a.id to b.id
                        }
                        dao.reassignFacesToCluster(sourceId, targetId)
                        dao.deleteClusterById(sourceId)
                        absorbed.add(sourceId)
                        mergedThisRound++
                        photosByCluster.getOrPut(targetId) { HashSet() }.addAll(photosByCluster[sourceId].orEmpty())
                        if (sourceId == a.id) break
                    }
                }
            }
            if (mergedThisRound == 0) return
            dao.refreshAllClusterCounts()
            dao.pruneEmptyClusters()
        }
    }

    /**
     * One-time automatic migration for users who previously scanned with the older loose threshold:
     * re-clusters stored 192-D neural embeddings cleanly in ~1-2 seconds without re-scanning photos.
     */
    suspend fun ensureClusterPurityUpgradedIfNeeded(): Boolean {
        val savedVersion = preferences.getFaceClusteringVersion()
        if (savedVersion >= FaceRecognitionService.CLUSTERING_PURITY_VERSION) return false
        val faceCount = withContext(Dispatchers.IO) { dao.getFaceCountNow() }
        if (faceCount <= 0) {
            preferences.setFaceClusteringVersion(FaceRecognitionService.CLUSTERING_PURITY_VERSION)
            return false
        }
        val settings = preferences.settingsFlow.first()
        reclusterStoredFacesCleanly(thresholdOverride = settings.faceMatchThreshold)
        return true
    }

    /**
     * Ultra-fast (~1-2s for 30,000+ faces) offline face re-clustering from stored 192-D embeddings.
     * Eliminates historical cluster mixing without re-reading or re-decoding photo files:
     * - Preserves all user-named, contact-linked, and pinned people (re-purifying their centroids
     *   from user-confirmed faces or their cleanest representative portrait).
     * - Orders faces quality-first (crisp frontal close-ups seed centroids before side angles).
     * - Applies hard centroid floors + same-photo must-not-link + persistent face rejections.
     */
    suspend fun reclusterStoredFacesCleanly(thresholdOverride: Float? = null): Int = reclusterMutex.withLock {
        withContext(Dispatchers.Default) {
            val rawThreshold = thresholdOverride ?: preferences.settingsFlow.first().faceMatchThreshold
            val effectiveThreshold = rawThreshold.coerceIn(0.38f, 0.76f)
            val hardCentroidFloor = (effectiveThreshold - 0.075f).coerceAtLeast(0.36f)

            val allFaces = dao.getAllFaces()
            if (allFaces.isEmpty()) {
                preferences.setFaceClusteringVersion(FaceRecognitionService.CLUSTERING_PURITY_VERSION)
                return@withContext 0
            }

            val existingClusters = dao.getAllFaceClusters()
            val rejections = dao.getAllFaceRejections()
            val rejectedPairs = HashSet<String>(rejections.size * 2).apply {
                for (r in rejections) add("${r.faceId}_${r.clusterId}")
            }
            val photoUriMap = dao.getAllPhotoIdAndUri().associate { it.id to it.contentUri }

            class FaceItem(
                val entity: PhotoFaceEntity,
                val vec: FloatArray,
                val qualityScore: Float
            )

            class PureCluster(
                val preservedEntity: FaceClusterEntity?,
                var centroid: FloatArray,
                val anchors: MutableList<FloatArray>,
                val confirmedAnchors: MutableList<FloatArray> = mutableListOf(),
                val faceIds: MutableList<Long>,
                val photoIds: HashSet<Long>,
                var repFace: PhotoFaceEntity,
                var repThumbPath: String?,
                var repQuality: Float
            )

            val faceItems = ArrayList<FaceItem>(allFaces.size)
            for (f in allFaces) {
                val vec = FaceRecognitionService.fromByteArray(f.embeddingBlob)
                var normSq = 0f
                for (v in vec) normSq += v * v
                if (normSq < 1e-4f) continue
                val yawPenalty = (abs(f.headYaw) / 45f).coerceIn(0f, 1.2f)
                val areaBonus = f.faceAreaRatio.coerceIn(0f, 0.25f) * 4f
                val thumbBonus = if (!f.faceThumbPath.isNullOrEmpty() && java.io.File(f.faceThumbPath).exists()) 0.35f else 0f
                val confirmedBonus = if (f.userConfirmed) 2.5f else 0f
                val quality = confirmedBonus + areaBonus + thumbBonus - yawPenalty
                faceItems.add(FaceItem(f, vec, quality))
            }

            if (faceItems.isEmpty()) {
                preferences.setFaceClusteringVersion(FaceRecognitionService.CLUSTERING_PURITY_VERSION)
                return@withContext 0
            }

            val faceVecById = HashMap<Long, FloatArray>(faceItems.size * 2)
            for (fi in faceItems) {
                faceVecById[fi.entity.id] = fi.vec
            }
            val rejectedVectorsByCluster = HashMap<Long, MutableList<FloatArray>>()
            for (r in rejections) {
                val vec = faceVecById[r.faceId] ?: continue
                val list = rejectedVectorsByCluster.getOrPut(r.clusterId) { mutableListOf() }
                if (list.size < MAX_CONFIRMED_ANCHORS_PER_CLUSTER &&
                    list.none { FaceRecognitionService.dotProductNormalized(it, vec) >= 0.90f }
                ) {
                    list.add(vec)
                }
            }

            val facesByOldCluster = faceItems.groupBy { it.entity.clusterId }
            val clusters = ArrayList<PureCluster>(256)
            val preAssignedFaceIds = HashSet<Long>()
            val preservedClusterIds = HashSet<Long>()

            // 1. Seed preserved clusters (user-named, contact-linked, or pinned) cleanly
            val preservedEntities = existingClusters.filter {
                !it.displayName.startsWith("Person ") || !it.contactName.isNullOrBlank() || it.isPinned
            }
            for (c in preservedEntities) {
                val oldFaces = facesByOldCluster[c.id].orEmpty()
                if (oldFaces.isEmpty()) continue
                val confirmed = oldFaces.filter { it.entity.userConfirmed }
                val seedPool = if (confirmed.isNotEmpty()) {
                    confirmed
                } else {
                    // Pick the single cleanest representative face so a previously mixed named cluster
                    // purifies back to the true person instead of inheriting stranger faces.
                    val repMatch = oldFaces.firstOrNull {
                        c.representativePhotoId != null && it.entity.photoId == c.representativePhotoId
                    }
                    val bestCrisp = repMatch ?: oldFaces.maxByOrNull { it.qualityScore }
                    listOfNotNull(bestCrisp)
                }
                if (seedPool.isEmpty()) continue

                val seedCentroid = FaceRecognitionService.computeWeightedCentroid(
                    seedPool.map { it.vec to (if (it.entity.userConfirmed) 2.0f else 1.0f) }
                ) ?: seedPool.first().vec

                val repItem = seedPool.maxByOrNull { it.qualityScore } ?: seedPool.first()
                val initialThumb = c.representativeThumbPath?.takeIf { java.io.File(it).exists() }
                    ?: repItem.entity.faceThumbPath?.takeIf { java.io.File(it).exists() }

                val pure = PureCluster(
                    preservedEntity = c,
                    centroid = seedCentroid,
                    anchors = mutableListOf(seedCentroid),
                    confirmedAnchors = mutableListOf(),
                    faceIds = mutableListOf(),
                    photoIds = HashSet(),
                    repFace = repItem.entity,
                    repThumbPath = initialThumb,
                    repQuality = repItem.qualityScore
                )
                for (seed in seedPool) {
                    pure.faceIds.add(seed.entity.id)
                    pure.photoIds.add(seed.entity.photoId)
                    preAssignedFaceIds.add(seed.entity.id)
                    if (seed.entity.userConfirmed &&
                        pure.confirmedAnchors.size < MAX_CONFIRMED_ANCHORS_PER_CLUSTER &&
                        pure.confirmedAnchors.none { FaceRecognitionService.dotProductNormalized(it, seed.vec) >= 0.90f }
                    ) {
                        pure.confirmedAnchors.add(seed.vec)
                    }
                    if (pure.anchors.size < MAX_ANCHORS_PER_CLUSTER &&
                        pure.anchors.none { FaceRecognitionService.dotProductNormalized(it, seed.vec) >= 0.88f }
                    ) {
                        pure.anchors.add(seed.vec)
                    }
                }
                clusters.add(pure)
                preservedClusterIds.add(c.id)
            }

            // 2. Quality-first ordering so crisp frontal close-ups form pure centroids FIRST
            val remainingFaces = faceItems
                .filter { it.entity.id !in preAssignedFaceIds }
                .sortedWith(
                    compareByDescending<FaceItem> { it.entity.userConfirmed }
                        .thenByDescending { abs(it.entity.headYaw) <= 22f && it.entity.faceAreaRatio >= 0.015f }
                        .thenByDescending { it.qualityScore }
                )

            // 3. Anti-chaining pure assignment pass with quality-aware multi-prototype matching
            for (item in remainingFaces) {
                val f = item.entity
                val emb = item.vec
                val isAngledOrSmall = abs(f.headYaw) > 24f || f.faceAreaRatio < 0.012f
                var bestCluster: PureCluster? = null
                var bestScore = -1f
                var bestCentroidSim = -1f

                for (cluster in clusters) {
                    // Same-photo must-not-link: two people in one photo belong to separate clusters
                    if (f.photoId in cluster.photoIds) continue
                    val preservedId = cluster.preservedEntity?.id
                    if (preservedId != null) {
                        if ("${f.id}_$preservedId" in rejectedPairs) continue
                        val rejVecs = rejectedVectorsByCluster[preservedId]
                        if (rejVecs != null && rejVecs.any { FaceRecognitionService.dotProductNormalized(emb, it) >= 0.48f }) {
                            continue
                        }
                    }

                    val centroidSim = FaceRecognitionService.dotProductNormalized(emb, cluster.centroid)
                    val clusterCentroidFloor = if (cluster.confirmedAnchors.isNotEmpty()) {
                        (hardCentroidFloor - 0.035f).coerceAtLeast(0.33f)
                    } else {
                        hardCentroidFloor
                    }
                    if (centroidSim < clusterCentroidFloor) continue

                    var maxA = centroidSim
                    var secondA = -1f
                    if (cluster.anchors.size >= 2) {
                        for (anchor in cluster.anchors) {
                            val s = FaceRecognitionService.dotProductNormalized(emb, anchor)
                            if (s > maxA) {
                                secondA = maxA
                                maxA = s
                            } else if (s > secondA) {
                                secondA = s
                            }
                        }
                    }
                    var maxConfirmedSim = -1f
                    if (cluster.confirmedAnchors.isNotEmpty()) {
                        for (anchor in cluster.confirmedAnchors) {
                            val s = FaceRecognitionService.dotProductNormalized(emb, anchor)
                            if (s > maxConfirmedSim) maxConfirmedSim = s
                        }
                    }
                    val score = if (cluster.anchors.size >= 2) maxOf(centroidSim, maxA * 0.98f) else centroidSim
                    val candidConsensusMatch = isAngledOrSmall &&
                        cluster.anchors.size >= 2 &&
                        (secondA >= effectiveThreshold - 0.045f || maxA >= effectiveThreshold - 0.02f)
                    val confirmedMemoryMatch = cluster.confirmedAnchors.isNotEmpty() &&
                        maxConfirmedSim >= (effectiveThreshold - 0.055f).coerceAtLeast(0.41f) &&
                        centroidSim >= clusterCentroidFloor
                    val effectiveScore = if (confirmedMemoryMatch) maxOf(score, maxConfirmedSim) else score

                    if ((score >= effectiveThreshold || candidConsensusMatch || confirmedMemoryMatch) && effectiveScore > bestScore) {
                        bestScore = effectiveScore
                        bestCentroidSim = centroidSim
                        bestCluster = cluster
                    }
                }

                if (bestCluster != null) {
                    val existingCount = bestCluster.faceIds.size
                    val isCrispFrontal = abs(f.headYaw) <= 28f && f.faceAreaRatio >= 0.006f
                    val canUpdateCentroid = (bestScore >= effectiveThreshold + 0.025f && isCrispFrontal) ||
                        (existingCount < 4 && bestScore >= effectiveThreshold + 0.01f && abs(f.headYaw) <= 34f)
                    if (canUpdateCentroid) {
                        bestCluster.centroid = FaceRecognitionService.blendCentroid(
                            existing = bestCluster.centroid,
                            incoming = emb,
                            existingWeight = existingCount.coerceAtMost(40)
                        )
                    }
                    if (bestCluster.anchors.size < MAX_ANCHORS_PER_CLUSTER &&
                        bestScore >= effectiveThreshold + 0.02f &&
                        bestCentroidSim >= (effectiveThreshold - 0.02f).coerceAtLeast(0.38f) &&
                        abs(f.headYaw) <= 34f &&
                        f.faceAreaRatio >= 0.006f
                    ) {
                        val isDiverse = bestCluster.anchors.none {
                            FaceRecognitionService.dotProductNormalized(it, emb) >= 0.85f
                        }
                        if (isDiverse) {
                            bestCluster.anchors.add(emb)
                        }
                    }
                    bestCluster.faceIds.add(f.id)
                    bestCluster.photoIds.add(f.photoId)

                    // Upgrade representative portrait if this face is cleaner or brings an existing cropped thumb
                    val candidateThumb = f.faceThumbPath?.takeIf { java.io.File(it).exists() }
                    if (bestCluster.repThumbPath == null && candidateThumb != null) {
                        bestCluster.repThumbPath = candidateThumb
                        bestCluster.repFace = f
                        bestCluster.repQuality = item.qualityScore
                    } else if (item.qualityScore > bestCluster.repQuality + 0.3f && bestScore >= effectiveThreshold + 0.04f) {
                        bestCluster.repFace = f
                        bestCluster.repQuality = item.qualityScore
                        if (candidateThumb != null) bestCluster.repThumbPath = candidateThumb
                    }
                } else {
                    val thumb = f.faceThumbPath?.takeIf { java.io.File(it).exists() }
                    clusters.add(
                        PureCluster(
                            preservedEntity = null,
                            centroid = emb,
                            anchors = mutableListOf(emb),
                            faceIds = mutableListOf(f.id),
                            photoIds = HashSet<Long>().apply { add(f.photoId) },
                            repFace = f,
                            repThumbPath = thumb,
                            repQuality = item.qualityScore
                        )
                    )
                }
            }

            // 4. Sort newly created unnamed clusters by photo count so "Person 1" is the top person
            val preservedResults = clusters.filter { it.preservedEntity != null }
            val unnamedResults = clusters
                .filter { it.preservedEntity == null }
                .sortedByDescending { it.photoIds.size }

            val oldClusterIdsToDelete = existingClusters
                .map { it.id }
                .filter { it !in preservedClusterIds }

            val newlyCreatedWithoutThumb = mutableListOf<Triple<Long, PhotoFaceEntity, String>>()

            // 5. Commit atomically inside a single Room transaction (~100ms)
            database.withTransaction {
                if (oldClusterIdsToDelete.isNotEmpty()) {
                    oldClusterIdsToDelete.chunked(450).forEach { chunk ->
                        dao.deleteClustersByIds(chunk)
                    }
                }

                for (pc in preservedResults) {
                    val base = pc.preservedEntity ?: continue
                    val rep = pc.repFace
                    val repUri = photoUriMap[rep.photoId] ?: base.representativePhotoUri
                    dao.updateCluster(
                        base.copy(
                            representativePhotoId = rep.photoId,
                            representativePhotoUri = repUri,
                            representativeThumbPath = pc.repThumbPath ?: base.representativeThumbPath,
                            representativeBoxLeft = rep.boxLeft,
                            representativeBoxTop = rep.boxTop,
                            representativeBoxWidth = rep.boxWidth,
                            representativeBoxHeight = rep.boxHeight,
                            centroidBlob = FaceRecognitionService.toByteArray(pc.centroid),
                            photoCount = pc.photoIds.size
                        )
                    )
                    pc.faceIds.chunked(450).forEach { chunk ->
                        dao.bulkAssignFacesToCluster(chunk, base.id)
                    }
                }

                var personIndex = 1
                for (uc in unnamedResults) {
                    val rep = uc.repFace
                    val repUri = photoUriMap[rep.photoId]
                    val newId = dao.insertCluster(
                        FaceClusterEntity(
                            displayName = "Person $personIndex",
                            representativePhotoId = rep.photoId,
                            representativePhotoUri = repUri,
                            representativeThumbPath = uc.repThumbPath,
                            representativeBoxLeft = rep.boxLeft,
                            representativeBoxTop = rep.boxTop,
                            representativeBoxWidth = rep.boxWidth,
                            representativeBoxHeight = rep.boxHeight,
                            centroidBlob = FaceRecognitionService.toByteArray(uc.centroid),
                            photoCount = uc.photoIds.size
                        )
                    )
                    personIndex++
                    uc.faceIds.chunked(450).forEach { chunk ->
                        dao.bulkAssignFacesToCluster(chunk, newId)
                    }
                    if (uc.repThumbPath == null && repUri != null && newlyCreatedWithoutThumb.size < 64) {
                        newlyCreatedWithoutThumb.add(Triple(newId, rep, repUri))
                    }
                }

                dao.refreshAllClusterCounts()
                dao.pruneEmptyClusters()
            }

            // Second-pass iterative multi-prototype consolidation merges remaining split clusters of the same person
            consolidateDuplicateClusters(mergeThreshold = (effectiveThreshold + 0.03f).coerceIn(0.46f, 0.66f))
            dao.refreshAllClusterCounts()
            dao.pruneEmptyClusters()

            preferences.setFaceClusteringVersion(FaceRecognitionService.CLUSTERING_PURITY_VERSION)

            // 6. Best-effort fast cropped face avatars for top newly split clusters missing a cached thumb
            if (newlyCreatedWithoutThumb.isNotEmpty()) {
                withContext(Dispatchers.IO) {
                    for ((clusterId, rep, repUri) in newlyCreatedWithoutThumb) {
                        runCatching {
                            val bmp = BitmapSafeDecoder.decodeForFaceRecognition(context, Uri.parse(repUri), maxDimension = 640)
                                ?: return@runCatching
                            try {
                                val saved = BitmapSafeDecoder.saveCroppedFaceThumbnail(
                                    context = context,
                                    source = bmp,
                                    boxLeft = rep.boxLeft,
                                    boxTop = rep.boxTop,
                                    boxWidth = rep.boxWidth,
                                    boxHeight = rep.boxHeight,
                                    fileName = "face_${rep.photoId}_${rep.id}.jpg"
                                )
                                if (saved != null) {
                                    dao.getClusterById(clusterId)?.let { latest ->
                                        dao.updateCluster(latest.copy(representativeThumbPath = saved))
                                    }
                                }
                            } finally {
                                bmp.recycle()
                            }
                        }
                    }
                }
            }

            preservedResults.size + unnamedResults.size
        }
    }

    /**
     * Queries ALL images across every mounted volume (internal storage + SD cards on API 29+)
     * without skipping any file even if optional metadata columns are null.
     */
    private suspend fun queryAllMediaStoreImages(): List<DiscoveredMediaAsset> = withContext(Dispatchers.IO) {
        val list = ArrayList<DiscoveredMediaAsset>(1024)
        val collectionUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        }

        val projection = buildList {
            add(MediaStore.Images.Media._ID)
            add(MediaStore.Images.Media.DISPLAY_NAME)
            add(MediaStore.Images.Media.SIZE)
            add(MediaStore.Images.Media.WIDTH)
            add(MediaStore.Images.Media.HEIGHT)
            add(MediaStore.Images.Media.MIME_TYPE)
            add(MediaStore.Images.Media.DATE_TAKEN)
            add(MediaStore.Images.Media.DATE_ADDED)
            add(MediaStore.Images.Media.DATE_MODIFIED)
            add(MediaStore.Images.Media.BUCKET_DISPLAY_NAME)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(MediaStore.Images.Media.RELATIVE_PATH)
            } else {
                @Suppress("DEPRECATION")
                add(MediaStore.Images.Media.DATA)
            }
        }.toTypedArray()

        try {
            context.contentResolver.query(
                collectionUri,
                projection,
                null,
                null,
                "${MediaStore.Images.Media.DATE_ADDED} DESC"
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                val nameCol = cursor.getColumnIndex(MediaStore.Images.Media.DISPLAY_NAME)
                val sizeCol = cursor.getColumnIndex(MediaStore.Images.Media.SIZE)
                val wCol = cursor.getColumnIndex(MediaStore.Images.Media.WIDTH)
                val hCol = cursor.getColumnIndex(MediaStore.Images.Media.HEIGHT)
                val mimeCol = cursor.getColumnIndex(MediaStore.Images.Media.MIME_TYPE)
                val takenCol = cursor.getColumnIndex(MediaStore.Images.Media.DATE_TAKEN)
                val addedCol = cursor.getColumnIndex(MediaStore.Images.Media.DATE_ADDED)
                val modCol = cursor.getColumnIndex(MediaStore.Images.Media.DATE_MODIFIED)
                val bucketCol = cursor.getColumnIndex(MediaStore.Images.Media.BUCKET_DISPLAY_NAME)
                val pathCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Images.Media.RELATIVE_PATH)
                } else {
                    @Suppress("DEPRECATION")
                    cursor.getColumnIndex(MediaStore.Images.Media.DATA)
                }

                while (cursor.moveToNext()) {
                    val mediaId = cursor.getLong(idCol)
                    val uri = ContentUris.withAppendedId(collectionUri, mediaId)
                    val name = (if (nameCol >= 0) cursor.getString(nameCol) else null)
                        ?.takeIf { it.isNotBlank() } ?: "IMG_$mediaId.jpg"
                    val size = if (sizeCol >= 0) cursor.getLong(sizeCol) else 0L
                    val w = if (wCol >= 0) cursor.getInt(wCol) else 0
                    val h = if (hCol >= 0) cursor.getInt(hCol) else 0
                    val mime = (if (mimeCol >= 0) cursor.getString(mimeCol) else null) ?: "image/jpeg"
                    val dateTaken = if (takenCol >= 0) cursor.getLong(takenCol) else 0L
                    val dateAddedMs = (if (addedCol >= 0) cursor.getLong(addedCol) else 0L) * 1000L
                    val dateModMs = (if (modCol >= 0) cursor.getLong(modCol) else 0L) * 1000L
                    val bucket = (if (bucketCol >= 0) cursor.getString(bucketCol) else null)
                        ?.takeIf { it.isNotBlank() } ?: "Gallery"
                    val relPath = (if (pathCol >= 0) cursor.getString(pathCol) else null).orEmpty()

                    list.add(
                        DiscoveredMediaAsset(
                            assetId = "ms:$mediaId",
                            contentUri = uri,
                            filePath = if (relPath.endsWith(name)) relPath else "$relPath$name",
                            fileName = name,
                            folderName = bucket,
                            fileSizeBytes = size,
                            width = w,
                            height = h,
                            mimeType = mime,
                            createdAt = when {
                                dateTaken > 0L -> dateTaken
                                dateAddedMs > 0L -> dateAddedMs
                                dateModMs > 0L -> dateModMs
                                else -> System.currentTimeMillis()
                            },
                            modifiedAt = dateModMs
                        )
                    )
                }
            }
        } catch (_: Throwable) {
        }
        list
    }

    private suspend fun querySafFolder(treeUri: Uri): List<DiscoveredMediaAsset> = withContext(Dispatchers.IO) {
        val results = mutableListOf<DiscoveredMediaAsset>()
        try {
            val root = DocumentFile.fromTreeUri(context, treeUri) ?: return@withContext emptyList()
            val folderName = root.name ?: "Custom Folder"
            traverseSaf(root, folderName, results, depth = 0)
        } catch (_: Throwable) {
        }
        results
    }

    private fun traverseSaf(
        dir: DocumentFile,
        folderName: String,
        out: MutableList<DiscoveredMediaAsset>,
        depth: Int
    ) {
        if (depth > 8) return
        for (file in dir.listFiles()) {
            if (file.isDirectory) {
                traverseSaf(file, file.name ?: folderName, out, depth + 1)
            } else if (file.isFile && isImageFile(file)) {
                val name = file.name ?: "photo.jpg"
                out.add(
                    DiscoveredMediaAsset(
                        assetId = "saf:${file.uri}",
                        contentUri = file.uri,
                        filePath = "$folderName/$name",
                        fileName = name,
                        folderName = folderName,
                        fileSizeBytes = file.length(),
                        width = 0,
                        height = 0,
                        mimeType = file.type ?: "image/jpeg",
                        createdAt = file.lastModified().takeIf { it > 0L } ?: System.currentTimeMillis(),
                        modifiedAt = file.lastModified()
                    )
                )
            }
        }
    }

    private fun isImageFile(file: DocumentFile): Boolean {
        val type = file.type?.lowercase(Locale.US).orEmpty()
        if (type.startsWith("image/")) return true
        val ext = file.name?.substringAfterLast('.', "")?.lowercase(Locale.US).orEmpty()
        return ext in setOf("jpg", "jpeg", "png", "webp", "heic", "heif", "bmp", "gif")
    }

    private suspend fun buildAssetFromArbitraryUri(uri: Uri, folderFallback: String): DiscoveredMediaAsset? =
        withContext(Dispatchers.IO) {
            try {
                try {
                    context.contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                } catch (_: Throwable) {
                }
                var name = "Imported_${System.currentTimeMillis()}.jpg"
                var size = 0L
                context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        val nameIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sizeIdx = c.getColumnIndex(OpenableColumns.SIZE)
                        if (nameIdx >= 0) name = c.getString(nameIdx) ?: name
                        if (sizeIdx >= 0) size = c.getLong(sizeIdx)
                    }
                }
                val mime = context.contentResolver.getType(uri) ?: "image/jpeg"
                val now = System.currentTimeMillis()
                val stableAssetId = if (uri.authority == MediaStore.AUTHORITY) {
                    val mediaId = runCatching { ContentUris.parseId(uri) }.getOrNull()
                    if (mediaId != null && mediaId > 0L) "ms:$mediaId" else "picker:$uri"
                } else {
                    "picker:$uri"
                }
                DiscoveredMediaAsset(
                    assetId = stableAssetId,
                    contentUri = uri,
                    filePath = "$folderFallback/$name",
                    fileName = name,
                    folderName = folderFallback,
                    fileSizeBytes = size,
                    width = 0,
                    height = 0,
                    mimeType = mime,
                    createdAt = now,
                    modifiedAt = now
                )
            } catch (_: Throwable) {
                null
            }
        }

    private fun toInitialEntity(asset: DiscoveredMediaAsset): IndexedPhotoEntity {
        val formatTag = resolveFormatTag(asset.mimeType, asset.fileName)
        val orientation = OrientationFilter.fromDimensions(asset.width, asset.height).dbValue
        val sizeHash = if (asset.fileSizeBytes > 0) {
            "${asset.fileSizeBytes}_${asset.width}x${asset.height}"
        } else {
            ""
        }
        val isObviousScreen = ocrClassifier.isObviousScreenshot(asset.fileName, asset.folderName)
        return IndexedPhotoEntity(
            assetId = asset.assetId,
            contentUri = asset.contentUri.toString(),
            filePath = asset.filePath,
            fileName = asset.fileName,
            folderName = asset.folderName,
            fileSizeBytes = asset.fileSizeBytes,
            width = asset.width,
            height = asset.height,
            mimeType = asset.mimeType,
            formatTag = formatTag,
            orientation = orientation,
            createdAt = asset.createdAt,
            modifiedAt = asset.modifiedAt,
            sizeHash = sizeHash,
            category = if (isObviousScreen) PhotoCategory.SCREENSHOT.dbValue else PhotoCategory.PHOTO.dbValue,
            categoryConfidence = if (isObviousScreen) 0.95f else 0f,
            isIndexed = false
        )
    }

    private fun resolveFormatTag(mimeType: String, fileName: String): String {
        val lowerMime = mimeType.lowercase(Locale.US)
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)
        return when {
            lowerMime.contains("png") || ext == "png" -> "PNG"
            lowerMime.contains("webp") || ext == "webp" -> "WEBP"
            lowerMime.contains("heic") || lowerMime.contains("heif") || ext == "heic" || ext == "heif" -> "HEIC"
            else -> "JPG"
        }
    }

    private fun isDeviceCharging(): Boolean {
        val status = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            ?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        return status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
    }

    private fun isBatteryCriticallyLow(): Boolean {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return false
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        if (charging) return false
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        if (level < 0 || scale <= 0) return false
        val pct = (level * 100) / scale
        return pct < LOW_BATTERY_PAUSE_PCT
    }

    companion object {
        private const val TARGET_MAX_TOTAL_SECONDS = 290f
        private const val BATTERY_CHECK_INTERVAL_MS = 10_000L
        private const val THERMAL_CHECK_INTERVAL_MS = 2_500L
        private const val RESUME_SYNC_COOLDOWN_MS = 30_000L
        private const val MIN_PHOTOS_FOR_FOREGROUND_SERVICE = 15

        private const val STAGE1_CHUNK_SIZE = 640
        private const val STAGE1_CHANNEL_CAPACITY = 96
        private const val STAGE1_COMMIT_SIZE = 96

        private const val STAGE2_CHUNK_SIZE = 480
        private const val STAGE2_CHANNEL_CAPACITY = 64
        private const val STAGE2_COMMIT_SIZE = 96

        private const val LOW_BATTERY_PAUSE_PCT = 15
        private const val MAX_ANCHORS_PER_CLUSTER = 12
        private const val MAX_CONFIRMED_ANCHORS_PER_CLUSTER = 32
    }
}

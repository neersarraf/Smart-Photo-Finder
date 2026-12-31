package com.example.presentation.viewmodel

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.ai.PhotoSceneTagService
import com.example.data.local.FaceClusterEntity
import com.example.data.local.FaceWithClusterRow
import com.example.data.local.FilterQueryBuilder
import com.example.data.local.FolderCountRow
import com.example.data.local.IndexedPhotoEntity
import com.example.data.local.PlaceCountRow
import com.example.data.local.SavedSearchShortcutEntity
import com.example.data.permissions.PermissionManager
import com.example.data.permissions.PermissionSnapshot
import com.example.data.repository.DetectedQueryFace
import com.example.data.repository.FaceMatchCandidate
import com.example.data.repository.PhotoPersonSearchOutcome
import com.example.data.repository.SimilarClusterSuggestion
import com.example.data.repository.SmartPhotoRepository
import com.example.data.repository.VisualSearchResult
import com.example.data.studio.SavedStudioPhoto
import com.example.data.update.GitHubUpdateChecker
import com.example.data.update.InAppApkUpdater
import com.example.data.indexing.MediaStoreAutoObserver
import com.example.data.export.AudioBeatAndTrimProcessor
import com.example.data.export.CollageBitmapRenderer
import com.example.data.export.OnlineAudioSearchService
import com.example.data.export.SlideshowVideoExporter
import com.example.domain.model.AppSettings
import com.example.domain.model.AudioAnalysisResult
import com.example.domain.model.AutoAlbum
import com.example.domain.model.AutoAlbumType
import com.example.domain.model.CleanupSummary
import com.example.domain.model.CollageConfig
import com.example.domain.model.CollageExportState
import com.example.domain.model.CollageLayout
import com.example.domain.model.DeviceContact
import com.example.domain.model.FaceFilterMode
import com.example.domain.model.GitHubReleaseInfo
import com.example.domain.model.IndexingProgress
import com.example.domain.model.LocationFilterMode
import com.example.domain.model.MapPhotoCluster
import com.example.domain.model.OnThisDayMemory
import com.example.domain.model.OnlineAudioTrack
import com.example.domain.model.PeopleHighlightReel
import com.example.domain.model.PhotoCategory
import com.example.domain.model.PhotoFilterCriteria
import com.example.domain.model.PhotoSortOption
import com.example.domain.model.SlideshowConfig
import com.example.domain.model.SlideshowExportState
import com.example.domain.model.ThemeMode
import com.example.domain.model.TimelineYearSummary
import com.example.domain.model.UpdateCheckState
import com.example.domain.model.UpdateDownloadState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import java.io.File
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class SmartPhotoViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = SmartPhotoRepository.getInstance(application)

    /**
     * Null until DataStore emits its real persisted preferences (~5–15ms).
     * SmartPhotoApp waits for non-null before mounting NavHost so startDestination
     * never mutates mid-frame (eliminating the Onboarding -> Home launch race).
     */
    val settingsState: StateFlow<AppSettings?> = repository.settingsFlow
        .catch { emit(AppSettings()) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = null
        )

    val settings: StateFlow<AppSettings> = settingsState
        .map { it ?: AppSettings() }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = AppSettings()
        )

    private val _isUsingTfliteMobileFaceNet = MutableStateFlow(false)
    val isUsingTfliteMobileFaceNet: StateFlow<Boolean> = _isUsingTfliteMobileFaceNet.asStateFlow()

    private val _installedSigningCertSha256 = MutableStateFlow<String?>(null)
    val installedSigningCertSha256: StateFlow<String?> = _installedSigningCertSha256.asStateFlow()

    private val _permissions = MutableStateFlow(
        runCatching { PermissionManager.snapshot(application) }.getOrDefault(PermissionSnapshot())
    )
    val permissions: StateFlow<PermissionSnapshot> = _permissions.asStateFlow()

    val indexingProgress: StateFlow<IndexingProgress> = repository.indexingProgress

    val totalPhotoCount: StateFlow<Int> = repository.totalPhotoCount
        .catch { emit(0) }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5000),
            0
        )

    val indexedPhotoCount: StateFlow<Int> = repository.indexedPhotoCount
        .catch { emit(0) }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5000),
            0
        )

    val faceIndexedPhotoCount: StateFlow<Int> = repository.faceIndexedPhotoCount
        .catch { emit(0) }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5000),
            0
        )

    private val _filterCriteria = MutableStateFlow(PhotoFilterCriteria())
    val filterCriteria: StateFlow<PhotoFilterCriteria> = _filterCriteria.asStateFlow()

    private val _draftCriteria = MutableStateFlow(PhotoFilterCriteria())
    val draftCriteria: StateFlow<PhotoFilterCriteria> = _draftCriteria.asStateFlow()

    private val _galleryPageLimit = MutableStateFlow(INITIAL_GALLERY_PAGE_SIZE)

    /**
     * Windowed, lightweight gallery query:
     * - Loads first 600 photos instantly (<15ms even on 50,000-photo libraries) and expands smoothly on scroll.
     * - User filter/search changes respond immediately (0ms), while background Room batch invalidations
     *   during an active scan are coalesced to every ~1.6s so scanning never competes with UI recompositions.
     */
    val filteredPhotos: StateFlow<List<IndexedPhotoEntity>> = combine(
        _filterCriteria,
        _galleryPageLimit
    ) { criteria, pageLimit -> criteria to pageLimit }
        .flatMapLatest { (criteria, pageLimit) ->
            val effectiveLimit = if (criteria.hasAnyActiveFilters()) {
                maxOf(pageLimit, FILTERED_MIN_PAGE_SIZE)
            } else {
                pageLimit
            }
            var firstEmission = true
            repository.observeFilteredPhotos(criteria, limit = effectiveLimit)
                .conflate()
                .debounce {
                    if (firstEmission) {
                        firstEmission = false
                        0L
                    } else if (repository.indexingProgress.value.isRunning) {
                        1600L
                    } else {
                        80L
                    }
                }
                .catch { emit(emptyList()) }
        }
        .catch { emit(emptyList()) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    val filteredMatchCount: StateFlow<Int> = _filterCriteria
        .flatMapLatest { criteria ->
            var first = true
            repository.observeFilteredCount(criteria)
                .conflate()
                .debounce {
                    if (first) {
                        first = false
                        0L
                    } else if (repository.indexingProgress.value.isRunning) {
                        1600L
                    } else {
                        80L
                    }
                }
                .catch { emit(0) }
        }
        .catch { emit(0) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = 0
        )

    fun loadMorePhotos() {
        val currentLoaded = filteredPhotos.value.size
        val currentLimit = _galleryPageLimit.value
        val totalAvailable = filteredMatchCount.value
        if (currentLoaded >= currentLimit && (totalAvailable <= 0 || currentLimit < totalAvailable)) {
            _galleryPageLimit.value = (currentLimit + GALLERY_PAGE_STEP).coerceAtMost(MAX_GALLERY_PAGE_SIZE)
        }
    }

    private fun resetGalleryWindow() {
        if (_galleryPageLimit.value != INITIAL_GALLERY_PAGE_SIZE) {
            _galleryPageLimit.value = INITIAL_GALLERY_PAGE_SIZE
        }
    }

    val draftMatchCount: StateFlow<Int> = _draftCriteria
        .debounce(40)
        .flatMapLatest { criteria ->
            repository.observeFilteredCount(criteria).catch { emit(0) }
        }
        .catch { emit(0) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = 0
        )

    val categoryCounts: StateFlow<Map<PhotoCategory, Int>> = repository.categoryCounts
        .conflate()
        .debounce { if (repository.indexingProgress.value.isRunning) 1500L else 0L }
        .map { rows ->
            rows.associate { PhotoCategory.fromDb(it.effectiveCategory) to it.totalCount }
        }
        .catch { emit(emptyMap()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    val folders: StateFlow<List<FolderCountRow>> = repository.folders
        .conflate()
        .debounce { if (repository.indexingProgress.value.isRunning) 1800L else 0L }
        .catch { emit(emptyList()) }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5000),
            emptyList()
        )

    val places: StateFlow<List<PlaceCountRow>> = repository.places
        .conflate()
        .debounce { if (repository.indexingProgress.value.isRunning) 1800L else 0L }
        .catch { emit(emptyList()) }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5000),
            emptyList()
        )

    val placesByCountry: StateFlow<Map<String, List<PlaceCountRow>>> = places
        .map { rows -> rows.groupBy { it.country } }
        .catch { emit(emptyMap()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    val faceClusters: StateFlow<List<FaceClusterEntity>> = repository.faceClusters
        .conflate()
        .debounce { if (repository.indexingProgress.value.isRunning) 1400L else 0L }
        .catch { emit(emptyList()) }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5000),
            emptyList()
        )

    private val _showHiddenClusters = MutableStateFlow(false)
    val showHiddenClusters: StateFlow<Boolean> = _showHiddenClusters.asStateFlow()

    private val _optimisticDismissedMergePairs = MutableStateFlow<Set<String>>(emptySet())
    private val _optimisticSkippedCandidateKeys = MutableStateFlow<Set<String>>(emptySet())
    private val _answeredReviewFaceIds = MutableStateFlow<Set<Long>>(emptySet())
    private val inFlightReviewFaceIds = HashSet<Long>()
    private val _borderlineCandidates = MutableStateFlow<List<FaceMatchCandidate>>(emptyList())

    private val persistedSkippedCandidateKeys: Flow<Set<String>> = repository.skippedFacePairsFlow
        .catch { emit(emptySet()) }

    private val persistedDismissedMergePairs: Flow<Set<String>> = repository.dismissedMergePairsFlow
        .catch { emit(emptySet()) }

    val borderlineCandidates: StateFlow<List<FaceMatchCandidate>> = combine(
        _borderlineCandidates,
        persistedSkippedCandidateKeys,
        _optimisticSkippedCandidateKeys,
        _answeredReviewFaceIds
    ) { list, persistedSkipped, optimisticSkipped, answeredIds ->
        val allSkipped = persistedSkipped + optimisticSkipped
        list.filter { cand ->
            cand.faceId !in answeredIds &&
                "${cand.faceId}_${cand.targetCluster.id}" !in allSkipped
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val similarClusterSuggestions: StateFlow<List<SimilarClusterSuggestion>> = combine(
        faceClusters,
        persistedDismissedMergePairs,
        _optimisticDismissedMergePairs
    ) { clusters, persistedDismissed, optimisticDismissed ->
        val allDismissed = persistedDismissed + optimisticDismissed
        runCatching { repository.computeSimilarClusterSuggestions(clusters, allDismissed) }
            .getOrDefault(emptyList())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _selectedPhotoIds = MutableStateFlow<Set<Long>>(emptySet())
    val selectedPhotoIds: StateFlow<Set<Long>> = _selectedPhotoIds.asStateFlow()

    private val _deviceContacts = MutableStateFlow<List<DeviceContact>>(emptyList())
    val deviceContacts: StateFlow<List<DeviceContact>> = _deviceContacts.asStateFlow()

    private val _visualSearchBusy = MutableStateFlow(false)
    val visualSearchBusy: StateFlow<Boolean> = _visualSearchBusy.asStateFlow()

    private val _isReclusteringFaces = MutableStateFlow(false)
    val isReclusteringFaces: StateFlow<Boolean> = _isReclusteringFaces.asStateFlow()

    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    val favoriteCount: StateFlow<Int> = repository.favoriteCount
        .catch { emit(0) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val lockedPhotoCount: StateFlow<Int> = repository.lockedPhotoCount
        .catch { emit(0) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    private val _isExportingPdf = MutableStateFlow(false)
    val isExportingPdf: StateFlow<Boolean> = _isExportingPdf.asStateFlow()

    private val _isBackupBusy = MutableStateFlow(false)
    val isBackupBusy: StateFlow<Boolean> = _isBackupBusy.asStateFlow()

    private val _isScanningBestShots = MutableStateFlow(false)
    val isScanningBestShots: StateFlow<Boolean> = _isScanningBestShots.asStateFlow()

    private val _bestShotReport = MutableStateFlow<com.example.data.ai.BestShotScanReport?>(null)
    val bestShotReport: StateFlow<com.example.data.ai.BestShotScanReport?> = _bestShotReport.asStateFlow()

    val cleanupSummary: StateFlow<CleanupSummary> = repository.cleanupSummary
        .conflate()
        .debounce { if (repository.indexingProgress.value.isRunning) 2500L else 0L }
        .catch { emit(CleanupSummary()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), CleanupSummary())

    val recentSearches: StateFlow<List<String>> = repository.recentSearchesFlow
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val savedSearchShortcuts: StateFlow<List<SavedSearchShortcutEntity>> = repository.savedSearchShortcuts
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val timelineYears: StateFlow<List<TimelineYearSummary>> = repository.timelineYears
        .conflate()
        .debounce { if (repository.indexingProgress.value.isRunning) 2500L else 0L }
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _selectedTimelineYear = MutableStateFlow<Int?>(null)
    val selectedTimelineYear: StateFlow<Int?> = _selectedTimelineYear.asStateFlow()

    private val _selectedTimelineMonth = MutableStateFlow<Int?>(null)
    val selectedTimelineMonth: StateFlow<Int?> = _selectedTimelineMonth.asStateFlow()

    /**
     * Top offline AI-recognized objects/scenes across the user's library (e.g., Food, Dog, Car,
     * Mountain, Marksheet, Group Photo) for instant 1-tap visual discovery in Search.
     */
    val topSceneTags: StateFlow<List<String>> = repository.recentAiTags
        .conflate()
        .debounce { if (repository.indexingProgress.value.isRunning) 2500L else 0L }
        .map { rows ->
            val counts = HashMap<String, Int>(64)
            for (raw in rows) {
                for (tag in PhotoSceneTagService.parseTags(raw)) {
                    if (tag.equals("4K HD", ignoreCase = true)) continue
                    counts[tag] = (counts[tag] ?: 0) + 1
                }
            }
            counts.entries
                .sortedByDescending { it.value }
                .map { it.key }
                .take(14)
        }
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _pendingFacePickChoices = MutableStateFlow<List<DetectedQueryFace>>(emptyList())
    val pendingFacePickChoices: StateFlow<List<DetectedQueryFace>> = _pendingFacePickChoices.asStateFlow()

    private val _activePersonSearchPreview = MutableStateFlow<Bitmap?>(null)
    val activePersonSearchPreview: StateFlow<Bitmap?> = _activePersonSearchPreview.asStateFlow()

    private val _activePersonSearchStrict = MutableStateFlow(false)
    val activePersonSearchStrict: StateFlow<Boolean> = _activePersonSearchStrict.asStateFlow()

    private val _isPersonVisualSearchActive = MutableStateFlow(false)
    val isPersonVisualSearchActive: StateFlow<Boolean> = _isPersonVisualSearchActive.asStateFlow()

    private var activePersonSearchEmbedding: FloatArray? = null
    private var activePersonSearchLabelPrefix: String = "Selected Person"
    private var activePersonSearchIncludePhotoId: Long? = null
    private var pendingFacePickIncludePhotoId: Long? = null

    private var onPendingFacePickComplete: ((Boolean) -> Unit)? = null
    private val inFlightOnDemandPhotoIds = HashSet<Long>()

    private val _updateState = MutableStateFlow<UpdateCheckState>(UpdateCheckState.Idle)
    val updateState: StateFlow<UpdateCheckState> = _updateState.asStateFlow()

    private val apkUpdater = InAppApkUpdater()
    private var updateDownloadJob: Job? = null
    private val _updateDownloadState = MutableStateFlow<UpdateDownloadState>(UpdateDownloadState.Idle)
    val updateDownloadState: StateFlow<UpdateDownloadState> = _updateDownloadState.asStateFlow()

    private var hasCheckedUpdatesOnLaunch: Boolean = false

    private val mediaStoreObserver = MediaStoreAutoObserver(
        context = application,
        scope = viewModelScope,
        debounceMillis = 2500L,
        onMediaStoreChanged = {
            val perm = runCatching { PermissionManager.snapshot(getApplication()) }.getOrNull()
            if (perm?.canScanGallery == true && !repository.indexingProgress.value.isPaused) {
                runCatching {
                    repository.indexer.startIncrementalSync(
                        forceFullReindex = false,
                        fromResume = true
                    )
                }
            }
        }
    )

    init {
        mediaStoreObserver.register()
        // Load static device/AI capabilities & auto-purify legacy mixed clusters off the Main Thread
        viewModelScope.launch(Dispatchers.IO) {
            _isUsingTfliteMobileFaceNet.value = runCatching {
                repository.faceRecognition.isUsingMobileFaceNetTflite
            }.getOrDefault(false)
            _installedSigningCertSha256.value = runCatching {
                repository.installedSigningCertSha256
            }.getOrNull()
            // One-time ~200ms FTS backfill for existing 35k+ databases so text/OCR/tag search stays <10ms
            runCatching { repository.ensureFtsBackfilledIfEmpty() }
            // One-time ~1s migration: cleans up any older loose/mixed person clusters without re-scanning photos
            runCatching {
                val upgraded = repository.ensureClusterPurityUpgradedIfNeeded()
                if (upgraded) {
                    _borderlineCandidates.value = repository.computeBorderlineMatchCandidates()
                }
            }
        }

        viewModelScope.launch {
            combine(
                repository.faceClusters.catch { emit(emptyList()) },
                repository.indexingProgress.map { it.isRunning }.distinctUntilChanged()
            ) { _, isRunning -> isRunning }
                .debounce(900L)
                .collect { isRunning ->
                    // Never compete with active scanning for CPU/SQLite bandwidth
                    if (!isRunning) {
                        try {
                            val candidates = withContext(Dispatchers.IO) {
                                repository.computeBorderlineMatchCandidates()
                            }
                            _borderlineCandidates.value = candidates
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (_: Throwable) {
                            // Never allow background face maintenance to crash the app
                        }
                    }
                }
        }

        // Live Auto-Refresh: if the user searched for a person while background scanning is still running,
        // automatically refresh their matching photos as new faces finish indexing!
        viewModelScope.launch {
            var lastIndexedFacesCount = -1
            faceIndexedPhotoCount
                .debounce(2200L)
                .collect { indexedCount ->
                    val emb = activePersonSearchEmbedding
                    val isActive = _isPersonVisualSearchActive.value && _filterCriteria.value.visualMatchedPhotoIds != null
                    if (emb != null && isActive && indexedCount > lastIndexedFacesCount && indexedCount > 0) {
                        lastIndexedFacesCount = indexedCount
                        runCatching {
                            val updated = repository.searchPhotosByFaceEmbedding(
                                queryEmbedding = emb,
                                labelPrefix = activePersonSearchLabelPrefix,
                                strictMode = _activePersonSearchStrict.value,
                                previewBitmap = _activePersonSearchPreview.value,
                                includePhotoId = activePersonSearchIncludePhotoId
                            )
                            if (updated.matchedPhotoIds.isNotEmpty() && _isPersonVisualSearchActive.value) {
                                _filterCriteria.update { cur ->
                                    if (cur.visualMatchedPhotoIds == null) cur
                                    else cur.copy(
                                        visualMatchedPhotoIds = updated.matchedPhotoIds,
                                        visualMatchLabel = updated.summaryLabel
                                    )
                                }
                            }
                        }
                    } else if (emb == null) {
                        lastIndexedFacesCount = indexedCount
                    }
                }
        }
    }

    fun refreshPermissions(autoSyncIfGranted: Boolean = false) {
        val snap = runCatching { PermissionManager.snapshot(getApplication()) }
            .getOrDefault(PermissionSnapshot())
        _permissions.value = snap
        if (autoSyncIfGranted && snap.canScanGallery) {
            runCatching {
                repository.indexer.startIncrementalSync(
                    forceFullReindex = false,
                    fromResume = true
                )
            }
        }
    }

    fun completeOnboardingAndSync() {
        viewModelScope.launch {
            runCatching { repository.setOnboardingCompleted(true) }
            val snap = runCatching { PermissionManager.snapshot(getApplication()) }
                .getOrDefault(PermissionSnapshot())
            _permissions.value = snap
            if (snap.canScanGallery) {
                runCatching {
                    repository.indexer.startIncrementalSync(forceFullReindex = false)
                }
            }
        }
    }

    fun startIncrementalSync(forceFullReindex: Boolean = false) {
        repository.indexer.startIncrementalSync(forceFullReindex = forceFullReindex)
    }

    fun pauseIndexing() = repository.indexer.pause()
    fun resumeIndexing() = repository.indexer.resume()
    fun stopIndexing() = repository.indexer.stop()

    fun importPickedPhotos(uris: List<Uri>) {
        if (uris.isEmpty()) return
        repository.indexer.importPickedUris(uris)
        showMessage("Importing ${uris.size} photo(s) for offline indexing…")
    }

    fun registerSavedStudioCopy(saved: SavedStudioPhoto) {
        val uri = runCatching { Uri.parse(saved.uriString) }.getOrNull()
        if (uri != null) {
            repository.indexer.importPickedUris(listOf(uri))
        }
        showMessage("Saved HD copy to Pictures/SmartPhoto Studio (Original safe)")
    }

    fun addCustomFolder(treeUri: Uri) {
        viewModelScope.launch {
            repository.addCustomFolderUri(treeUri)
            repository.indexer.startIncrementalSync(forceFullReindex = false)
            showMessage("Added custom folder to offline index")
        }
    }

    fun removeCustomFolder(uriString: String) {
        viewModelScope.launch {
            repository.removeCustomFolderUri(uriString)
            showMessage("Removed custom folder")
        }
    }

    // --- Search & Filter Controls ---

    fun updateSearchQuery(query: String) {
        _filterCriteria.update {
            it.copy(
                searchQuery = query,
                sortBy = if (query.isNotBlank() && it.sortBy == PhotoSortOption.DATE_DESC) {
                    PhotoSortOption.RELEVANCE
                } else if (query.isBlank() && it.sortBy == PhotoSortOption.RELEVANCE && it.visualMatchedPhotoIds == null) {
                    PhotoSortOption.DATE_DESC
                } else {
                    it.sortBy
                }
            )
        }
    }

    /**
     * Instant search submission:
     * 1. Multi-person "A and B" / "B2 aur Neeraj" -> ONLY photos where ALL mentioned people appear TOGETHER (peopleMatchAll = true).
     * 2. Single named person (e.g. "B2", "B2 2024") -> routes straight to that person's indexed face cluster (<5ms).
     * 3. Otherwise -> fast FTS + natural language search.
     */
    fun submitSearchQuery(rawQuery: String) {
        val trimmed = rawQuery.trim()
        if (trimmed.isEmpty()) {
            updateSearchQuery("")
            return
        }
        val parsed = FilterQueryBuilder.parseNaturalSearchQuery(trimmed, preserveConjunctions = true)

        // 1. Multi-person TOGETHER search ("A and B", "B2 aur Neeraj 2024", "A & B")
        val togetherPeople = resolveMultiPersonTogether(parsed.remainingQuery)
        if (togetherPeople.size >= 2) {
            applyParsedPeopleFilter(
                clusters = togetherPeople,
                matchAllTogether = true,
                parsed = parsed,
                historyLabel = trimmed,
                message = "Showing photos with ${togetherPeople.joinToString(" & ") { it.displayName }} together"
            )
            return
        }

        // 2. Single exact person match (supports optional date/category/favorite modifiers too, e.g. "B2 2024")
        val exactMatchedClusters = findExactPersonMatches(parsed.remainingQuery)
        if (exactMatchedClusters.isNotEmpty()) {
            applyParsedPeopleFilter(
                clusters = exactMatchedClusters,
                matchAllTogether = false,
                parsed = parsed,
                historyLabel = trimmed,
                message = null
            )
            return
        }

        resetGalleryWindow()
        _filterCriteria.update {
            it.copy(
                searchQuery = trimmed,
                visualMatchedPhotoIds = null,
                visualMatchLabel = null,
                sortBy = PhotoSortOption.RELEVANCE
            )
        }
        commitSearchToHistory(trimmed)
    }

    fun selectPeopleTogetherFromSearch(clusterIds: Set<Long>, namesLabel: String) {
        if (clusterIds.size < 2) return
        clearActivePersonSearchState()
        _selectedTimelineYear.value = null
        _selectedTimelineMonth.value = null
        resetGalleryWindow()
        _filterCriteria.value = PhotoFilterCriteria(
            faceFilterMode = FaceFilterMode.SPECIFIC_PEOPLE,
            selectedClusterIds = clusterIds,
            peopleMatchAll = true,
            sortBy = PhotoSortOption.DATE_DESC
        )
        commitSearchToHistory(namesLabel)
        showMessage("Showing photos with $namesLabel together")
    }

    private fun applyParsedPeopleFilter(
        clusters: List<FaceClusterEntity>,
        matchAllTogether: Boolean,
        parsed: FilterQueryBuilder.NaturalQueryParsed,
        historyLabel: String,
        message: String?
    ) {
        clearActivePersonSearchState()
        _selectedTimelineYear.value = null
        _selectedTimelineMonth.value = null
        resetGalleryWindow()
        val matchedIds = clusters.map { it.id }.toSet()
        val hasDate = parsed.dateFromMillis != null || parsed.dateToMillis != null
        _filterCriteria.value = PhotoFilterCriteria(
            faceFilterMode = FaceFilterMode.SPECIFIC_PEOPLE,
            selectedClusterIds = matchedIds,
            peopleMatchAll = matchAllTogether,
            onlySingleFace = parsed.soloOnly && !matchAllTogether,
            smilingOnly = parsed.smilingOnly,
            categories = parsed.categories,
            favoritesOnly = parsed.favoritesOnly,
            datePreset = if (hasDate) com.example.domain.model.DatePreset.CUSTOM else null,
            dateFromMillis = parsed.dateFromMillis,
            dateToMillis = parsed.dateToMillis,
            sortBy = PhotoSortOption.DATE_DESC
        )
        commitSearchToHistory(historyLabel)
        if (!matchAllTogether && matchedIds.size == 1) {
            launchDeferredClusterRecall(matchedIds.first())
        }
        if (message != null) {
            showMessage(message)
        }
    }

    private fun resolveMultiPersonTogether(remainingQuery: String): List<FaceClusterEntity> {
        val segments = FilterQueryBuilder.splitMultiPersonQuerySegments(remainingQuery)
        if (segments.size < 2) return emptyList()
        val activeClusters = faceClusters.value
            .filter { !it.isHidden }
            .sortedWith(
                compareByDescending<FaceClusterEntity> { it.isPinned }
                    .thenByDescending { it.photoCount }
            )
        if (activeClusters.size < 2) return emptyList()

        val resolved = mutableListOf<FaceClusterEntity>()
        val usedIds = HashSet<Long>()

        for (segment in segments) {
            val seg = segment.trim()
            if (seg.isEmpty()) return emptyList()
            val segLower = seg.lowercase()

            // Tier 1: Exact case-insensitive match (works even for 1-letter names like "A" and "B")
            val match = activeClusters.firstOrNull { c ->
                c.id !in usedIds && (
                    c.displayName.equals(seg, ignoreCase = true) ||
                        c.contactName?.equals(seg, ignoreCase = true) == true
                    )
            } ?: if (seg.length >= 2) {
                // Tier 2: Prefix match (e.g. "Neer" -> "Neeraj")
                activeClusters.firstOrNull { c ->
                    c.id !in usedIds && (
                        c.displayName.lowercase().startsWith(segLower) ||
                            c.contactName?.lowercase()?.startsWith(segLower) == true
                        )
                }
            } else {
                null
            } ?: if (seg.length >= 3) {
                // Tier 3: Substring match (e.g. "Sharma" -> "Rahul Sharma")
                activeClusters.firstOrNull { c ->
                    c.id !in usedIds && (
                        c.displayName.lowercase().contains(segLower) ||
                            c.contactName?.lowercase()?.contains(segLower) == true
                        )
                }
            } else {
                null
            }

            if (match == null) return emptyList()
            usedIds.add(match.id)
            resolved.add(match)
        }
        return if (resolved.size >= 2) resolved else emptyList()
    }

    private fun findExactPersonMatches(name: String): List<FaceClusterEntity> {
        val clean = name.trim()
        if (clean.isEmpty()) return emptyList()
        return faceClusters.value.filter { cluster ->
            !cluster.isHidden && (
                cluster.displayName.equals(clean, ignoreCase = true) ||
                    cluster.contactName?.equals(clean, ignoreCase = true) == true
                )
        }
    }

    private fun launchDeferredClusterRecall(clusterId: Long) {
        viewModelScope.launch {
            // Let the instant (<5ms) SQLite photo grid render first before background recall runs
            delay(350L)
            runCatching {
                val pulled = repository.expandAndRecallClusterPhotos(clusterId)
                if (pulled > 0) {
                    showMessage("Found +$pulled more matching photo${if (pulled == 1) "" else "s"}")
                }
            }
        }
    }

    fun updateSort(sortOption: PhotoSortOption) {
        _filterCriteria.update { it.copy(sortBy = sortOption) }
    }

    fun clearAllFilters() {
        clearActivePersonSearchState()
        _selectedTimelineYear.value = null
        _selectedTimelineMonth.value = null
        resetGalleryWindow()
        _filterCriteria.value = PhotoFilterCriteria()
        _draftCriteria.value = PhotoFilterCriteria()
    }

    fun applyVoiceSearchQuery(transcript: String) {
        val clean = transcript.trim()
        if (clean.isEmpty()) return
        val parsed = FilterQueryBuilder.parseNaturalSearchQuery(clean, preserveConjunctions = true)

        // 1. Multi-person voice search: "A and B", "B2 aur Neeraj ke photos dikhao", "A with B 2024"
        // Shows ONLY photos where ALL spoken people appear TOGETHER!
        val togetherPeople = resolveMultiPersonTogether(parsed.remainingQuery)
        if (togetherPeople.size >= 2) {
            val namesLabel = togetherPeople.joinToString(" & ") { it.displayName }
            applyParsedPeopleFilter(
                clusters = togetherPeople,
                matchAllTogether = true,
                parsed = parsed,
                historyLabel = clean,
                message = "Showing photos with $namesLabel together"
            )
            return
        }

        // 2. Single person voice search: "B2", "B2 ke photos dikhao", "B2 2024" -> opens B2 directly (<5ms)
        val exactPerson = if (parsed.remainingQuery.isNotEmpty()) {
            findExactPersonMatches(parsed.remainingQuery)
        } else {
            emptyList()
        }
        if (exactPerson.isNotEmpty()) {
            applyParsedPeopleFilter(
                clusters = exactPerson,
                matchAllTogether = false,
                parsed = parsed,
                historyLabel = clean,
                message = "Showing ${exactPerson.first().displayName}'s photos"
            )
            return
        }

        clearActivePersonSearchState()
        _selectedTimelineYear.value = null
        _selectedTimelineMonth.value = null
        resetGalleryWindow()
        _filterCriteria.update {
            it.copy(
                searchQuery = clean,
                visualMatchedPhotoIds = null,
                visualMatchLabel = null,
                sortBy = PhotoSortOption.RELEVANCE
            )
        }
        commitSearchToHistory(clean)
        showMessage("Voice search: \"$clean\"")
    }

    fun selectTimelineYear(year: Int?) {
        resetGalleryWindow()
        if (year == null || _selectedTimelineYear.value == year && _selectedTimelineMonth.value == null) {
            _selectedTimelineYear.value = null
            _selectedTimelineMonth.value = null
            _filterCriteria.update {
                it.copy(datePreset = null, dateFromMillis = null, dateToMillis = null)
            }
        } else {
            val (fromMs, toMs) = FilterQueryBuilder.yearBoundsMillis(year)
            _selectedTimelineYear.value = year
            _selectedTimelineMonth.value = null
            _filterCriteria.update {
                it.copy(
                    datePreset = com.example.domain.model.DatePreset.CUSTOM,
                    dateFromMillis = fromMs,
                    dateToMillis = toMs
                )
            }
        }
    }

    fun selectTimelineMonth(year: Int, month: Int?) {
        resetGalleryWindow()
        if (month == null || (_selectedTimelineYear.value == year && _selectedTimelineMonth.value == month)) {
            val (fromMs, toMs) = FilterQueryBuilder.yearBoundsMillis(year)
            _selectedTimelineYear.value = year
            _selectedTimelineMonth.value = null
            _filterCriteria.update {
                it.copy(
                    datePreset = com.example.domain.model.DatePreset.CUSTOM,
                    dateFromMillis = fromMs,
                    dateToMillis = toMs
                )
            }
        } else {
            val (fromMs, toMs) = FilterQueryBuilder.monthBoundsMillis(year, month)
            _selectedTimelineYear.value = year
            _selectedTimelineMonth.value = month
            _filterCriteria.update {
                it.copy(
                    datePreset = com.example.domain.model.DatePreset.CUSTOM,
                    dateFromMillis = fromMs,
                    dateToMillis = toMs
                )
            }
        }
    }

    fun filterByFolder(folderName: String) {
        clearActivePersonSearchState()
        resetGalleryWindow()
        _filterCriteria.value = PhotoFilterCriteria(
            folders = setOf(folderName),
            sortBy = PhotoSortOption.DATE_DESC
        )
    }

    fun saveCurrentSearchShortcut(title: String) {
        val current = _filterCriteria.value
        val cleanTitle = title.trim().ifEmpty { buildDefaultShortcutTitle(current) }
        viewModelScope.launch {
            repository.saveSearchShortcut(cleanTitle, current)
            showMessage("Saved shortcut: $cleanTitle")
        }
    }

    fun applySavedSearchShortcut(shortcut: SavedSearchShortcutEntity) {
        val restored = repository.decodeShortcutCriteria(shortcut) ?: return
        clearActivePersonSearchState()
        _selectedTimelineYear.value = null
        _selectedTimelineMonth.value = null
        resetGalleryWindow()
        _filterCriteria.value = restored
        showMessage("Applied: ${shortcut.title}")
    }

    fun deleteSavedSearchShortcut(shortcut: SavedSearchShortcutEntity) {
        viewModelScope.launch {
            repository.deleteSearchShortcut(shortcut.id)
            showMessage("Removed shortcut: ${shortcut.title}")
        }
    }

    fun buildDefaultShortcutTitle(criteria: PhotoFilterCriteria): String {
        val parts = mutableListOf<String>()
        if (criteria.selectedClusterIds.isNotEmpty()) {
            val names = faceClusters.value
                .filter { it.id in criteria.selectedClusterIds }
                .take(2)
                .map { it.displayName }
            if (names.isNotEmpty()) parts.add(names.joinToString(" & "))
        }
        if (criteria.searchQuery.isNotBlank()) parts.add(criteria.searchQuery.trim().take(18))
        if (criteria.categories.isNotEmpty()) parts.add(criteria.categories.first().shortBadge)
        if (criteria.folders.isNotEmpty()) parts.add(criteria.folders.first())
        if (criteria.selectedCities.isNotEmpty()) parts.add(criteria.selectedCities.first())
        if (criteria.onlySingleFace) parts.add("Solo")
        if (criteria.favoritesOnly) parts.add("Favorites")
        _selectedTimelineYear.value?.let { y -> parts.add(y.toString()) }
        return parts.take(3).joinToString(" · ").ifBlank { "My Search" }
    }

    fun clearVisualSearch() {
        clearActivePersonSearchState()
        _filterCriteria.update {
            it.copy(
                visualMatchedPhotoIds = null,
                visualMatchLabel = null,
                onlySingleFace = false,
                sortBy = PhotoSortOption.DATE_DESC
            )
        }
    }

    private fun clearActivePersonSearchState(keepPreview: Bitmap? = null) {
        activePersonSearchEmbedding = null
        activePersonSearchLabelPrefix = "Selected Person"
        activePersonSearchIncludePhotoId = null
        _isPersonVisualSearchActive.value = false
        _activePersonSearchStrict.value = false
        val old = _activePersonSearchPreview.value
        _activePersonSearchPreview.value = keepPreview
        if (old != null && old !== keepPreview) {
            runCatching { if (!old.isRecycled) old.recycle() }
        }
    }

    fun commitSearchToHistory(query: String) {
        val clean = query.trim()
        if (clean.length < 2) return
        viewModelScope.launch { repository.addRecentSearch(clean) }
    }

    fun removeRecentSearch(query: String) {
        viewModelScope.launch { repository.removeRecentSearch(query) }
    }

    fun clearRecentSearches() {
        viewModelScope.launch { repository.clearRecentSearches() }
    }

    fun toggleQuickFilter(chipKey: String) {
        _filterCriteria.update { current ->
            when (chipKey) {
                "ALL" -> PhotoFilterCriteria(searchQuery = current.searchQuery, sortBy = current.sortBy)
                "FAVORITES" -> current.copy(favoritesOnly = !current.favoritesOnly)
                "FACES" -> current.copy(
                    faceFilterMode = if (current.faceFilterMode == FaceFilterMode.ANY_FACE) null else FaceFilterMode.ANY_FACE
                )
                "HANDWRITTEN" -> toggleCategory(current, PhotoCategory.HANDWRITTEN_PAPER)
                "TYPED" -> toggleCategory(current, PhotoCategory.TYPED_DOCUMENT)
                "SCREENSHOTS" -> toggleCategory(current, PhotoCategory.SCREENSHOT).copy(excludeScreenshots = false)
                "PLACES" -> current.copy(
                    locationFilterMode = if (current.locationFilterMode == LocationFilterMode.HAS_LOCATION) null else LocationFilterMode.HAS_LOCATION
                )
                "LARGE" -> current.copy(
                    onlyLargeOrDuplicates = !current.onlyLargeOrDuplicates,
                    onlyExactDuplicates = false,
                    sortBy = if (!current.onlyLargeOrDuplicates) PhotoSortOption.SIZE_DESC else PhotoSortOption.DATE_DESC
                )
                "WHATSAPP" -> {
                    val hasWa = current.folders.any { it.equals("WhatsApp", ignoreCase = true) }
                    current.copy(
                        folders = if (hasWa) {
                            current.folders.filterNot { it.equals("WhatsApp", ignoreCase = true) }.toSet()
                        } else {
                            current.folders + "WhatsApp"
                        }
                    )
                }
                else -> current
            }
        }
    }

    fun openCleanupFilter(mode: String) {
        when (mode) {
            "DUPLICATES" -> {
                _filterCriteria.value = PhotoFilterCriteria(
                    onlyExactDuplicates = true,
                    sortBy = PhotoSortOption.SIZE_DESC
                )
            }
            "LARGE" -> {
                _filterCriteria.value = PhotoFilterCriteria(
                    minSizeBytes = 5L * 1024L * 1024L,
                    sortBy = PhotoSortOption.SIZE_DESC
                )
            }
            "SCREENSHOTS" -> {
                _filterCriteria.value = PhotoFilterCriteria(
                    categories = setOf(PhotoCategory.SCREENSHOT),
                    sortBy = PhotoSortOption.DATE_DESC
                )
            }
            "OLD_SCREENSHOTS" -> {
                val cutoff = System.currentTimeMillis() - 30L * 24L * 3600L * 1000L
                _filterCriteria.value = PhotoFilterCriteria(
                    categories = setOf(PhotoCategory.SCREENSHOT),
                    dateToMillis = cutoff,
                    sortBy = PhotoSortOption.DATE_ASC
                )
            }
            "WHATSAPP" -> {
                viewModelScope.launch {
                    val waFolders = repository.getWhatsappFolderNames().toSet()
                    if (waFolders.isNotEmpty()) {
                        _filterCriteria.value = PhotoFilterCriteria(
                            folders = waFolders,
                            sortBy = PhotoSortOption.SIZE_DESC
                        )
                    } else {
                        showMessage("No WhatsApp media folders indexed yet")
                    }
                }
            }
            else -> _filterCriteria.value = PhotoFilterCriteria()
        }
    }

    fun selectRedundantDuplicatesForCleanup() {
        val redundant = cleanupSummary.value.redundantDuplicateIds
        _filterCriteria.value = PhotoFilterCriteria(
            onlyExactDuplicates = true,
            sortBy = PhotoSortOption.SIZE_DESC
        )
        if (redundant.isNotEmpty()) {
            _selectedPhotoIds.value = redundant.toSet()
            showMessage("Selected ${redundant.size} redundant copies · Highest-res originals kept safe")
        }
    }

    fun toggleExcludeScreenshots() {
        _filterCriteria.update { cur ->
            val next = !cur.excludeScreenshots
            cur.copy(
                excludeScreenshots = next,
                categories = if (next) cur.categories - PhotoCategory.SCREENSHOT else cur.categories
            )
        }
    }

    private fun toggleCategory(current: PhotoFilterCriteria, cat: PhotoCategory): PhotoFilterCriteria {
        val next = if (cat in current.categories) current.categories - cat else current.categories + cat
        return current.copy(categories = next)
    }

    // Draft filter sheet lifecycle
    fun openFilterSheet() {
        _draftCriteria.value = _filterCriteria.value
    }

    fun updateDraft(transform: (PhotoFilterCriteria) -> PhotoFilterCriteria) {
        _draftCriteria.update(transform)
    }

    fun resetDraftFilters() {
        _draftCriteria.value = PhotoFilterCriteria(searchQuery = _filterCriteria.value.searchQuery)
    }

    fun applyDraftFilters() {
        _filterCriteria.value = _draftCriteria.value
    }

    // Drill-down helpers from Explore tabs
    fun filterByCategory(category: PhotoCategory) {
        _filterCriteria.value = PhotoFilterCriteria(categories = setOf(category))
    }

    fun filterByCluster(clusterId: Long) {
        clearActivePersonSearchState()
        resetGalleryWindow()
        _filterCriteria.value = PhotoFilterCriteria(
            faceFilterMode = FaceFilterMode.SPECIFIC_PEOPLE,
            selectedClusterIds = setOf(clusterId),
            peopleMatchAll = true
        )
        // Pro Deep Person Recall (deferred 350ms so instant grid renders first without SQLite contention)
        launchDeferredClusterRecall(clusterId)
    }

    fun selectPersonFromSearch(clusterId: Long) {
        clearActivePersonSearchState()
        resetGalleryWindow()
        var newlySelected = false
        _filterCriteria.update { cur ->
            if (cur.selectedClusterIds == setOf(clusterId) && cur.excludedClusterIds.isEmpty()) {
                PhotoFilterCriteria(sortBy = PhotoSortOption.DATE_DESC)
            } else {
                newlySelected = true
                PhotoFilterCriteria(
                    faceFilterMode = FaceFilterMode.SPECIFIC_PEOPLE,
                    selectedClusterIds = setOf(clusterId),
                    peopleMatchAll = true,
                    sortBy = PhotoSortOption.DATE_DESC
                )
            }
        }
        if (newlySelected) {
            launchDeferredClusterRecall(clusterId)
        }
    }

    fun searchByAiTag(tag: String) {
        val clean = tag.trim()
        if (clean.isEmpty()) return
        resetGalleryWindow()
        _filterCriteria.value = PhotoFilterCriteria(
            searchQuery = clean,
            sortBy = PhotoSortOption.RELEVANCE
        )
        commitSearchToHistory(clean)
    }

    fun ensurePhotoAnalyzed(photoId: Long) {
        if (!inFlightOnDemandPhotoIds.add(photoId)) return
        viewModelScope.launch {
            try {
                runCatching { repository.ensurePhotoAnalyzedOnDemand(photoId) }
            } finally {
                inFlightOnDemandPhotoIds.remove(photoId)
            }
        }
    }

    fun filterByPeople(
        includedIds: Set<Long>,
        excludedIds: Set<Long> = emptySet(),
        matchAllTogether: Boolean = true,
        smilingOnly: Boolean = false
    ) {
        if (includedIds.isEmpty() && excludedIds.isEmpty()) return
        val mode = if (includedIds.isNotEmpty()) FaceFilterMode.SPECIFIC_PEOPLE else null
        _filterCriteria.value = PhotoFilterCriteria(
            faceFilterMode = mode,
            selectedClusterIds = includedIds,
            excludedClusterIds = excludedIds - includedIds,
            peopleMatchAll = matchAllTogether,
            smilingOnly = smilingOnly
        )
    }

    fun togglePeopleMatchMode() {
        _filterCriteria.update { it.copy(peopleMatchAll = !it.peopleMatchAll) }
    }

    fun toggleSmilingFilter() {
        _filterCriteria.update { it.copy(smilingOnly = !it.smilingOnly) }
    }

    fun toggleEyesOpenFilter() {
        _filterCriteria.update { it.copy(eyesOpenOnly = !it.eyesOpenOnly) }
    }

    fun toggleFrontFacingFilter() {
        _filterCriteria.update { it.copy(frontFacingOnly = !it.frontFacingOnly) }
    }

    fun toggleCloseUpFilter() {
        _filterCriteria.update { it.copy(closeUpOnly = !it.closeUpOnly) }
    }

    fun toggleSoloPersonOnly() {
        _filterCriteria.update { it.copy(onlySingleFace = !it.onlySingleFace) }
    }

    fun togglePersonSearchStrictMode() {
        val emb = activePersonSearchEmbedding ?: return
        val nextStrict = !_activePersonSearchStrict.value
        _activePersonSearchStrict.value = nextStrict
        viewModelScope.launch {
            _visualSearchBusy.value = true
            try {
                val result = repository.searchPhotosByFaceEmbedding(
                    queryEmbedding = emb,
                    labelPrefix = activePersonSearchLabelPrefix,
                    strictMode = nextStrict,
                    previewBitmap = _activePersonSearchPreview.value,
                    includePhotoId = activePersonSearchIncludePhotoId
                )
                if (result.matchedPhotoIds.isNotEmpty()) {
                    _filterCriteria.update { cur ->
                        cur.copy(
                            visualMatchedPhotoIds = result.matchedPhotoIds,
                            visualMatchLabel = result.summaryLabel,
                            sortBy = PhotoSortOption.RELEVANCE
                        )
                    }
                    showMessage(
                        if (nextStrict) "Strict mode: ${result.matchedPhotoIds.size} exact match(es)"
                        else "Balanced mode: ${result.matchedPhotoIds.size} photo(s)"
                    )
                } else {
                    showMessage("No strict matches found — try Balanced mode")
                }
            } finally {
                _visualSearchBusy.value = false
            }
        }
    }

    fun clearPeopleFilter() {
        _filterCriteria.update {
            it.copy(
                selectedClusterIds = emptySet(),
                excludedClusterIds = emptySet(),
                faceFilterMode = null,
                peopleMatchAll = true,
                smilingOnly = false,
                eyesOpenOnly = false,
                frontFacingOnly = false,
                closeUpOnly = false,
                onlySingleFace = false
            )
        }
    }

    fun filterByCity(city: String) {
        _filterCriteria.value = PhotoFilterCriteria(selectedCities = setOf(city))
    }

    fun filterByCountry(country: String) {
        _filterCriteria.value = PhotoFilterCriteria(selectedCountries = setOf(country))
    }

    fun activateNearMeFilter(onReady: (() -> Unit)? = null) {
        viewModelScope.launch {
            val coords = repository.getCurrentLocation()
            if (coords != null) {
                _filterCriteria.update {
                    it.copy(
                        locationFilterMode = LocationFilterMode.NEAR_ME,
                        nearLatitude = coords.first,
                        nearLongitude = coords.second
                    )
                }
                _draftCriteria.update {
                    it.copy(
                        locationFilterMode = LocationFilterMode.NEAR_ME,
                        nearLatitude = coords.first,
                        nearLongitude = coords.second
                    )
                }
                showMessage("Filtering photos within 25 km of your location")
                onReady?.invoke()
            } else {
                showMessage("Location unavailable. Grant Location permission to filter Near Me.")
            }
        }
    }

    // --- Pro Face & Visual Lookup (Strict Precision + Multi-Face Picker + Live Refresh) ---

    private fun applyPersonSearchResult(
        result: VisualSearchResult,
        labelPrefix: String,
        includePhotoId: Long?,
        onComplete: (Boolean) -> Unit
    ) {
        if (result.matchedPhotoIds.isNotEmpty()) {
            val prevPreview = _activePersonSearchPreview.value
            val nextPreview = result.queryFacePreview
            activePersonSearchEmbedding = result.queryEmbedding?.copyOf()
            activePersonSearchLabelPrefix = labelPrefix
            activePersonSearchIncludePhotoId = includePhotoId
            _activePersonSearchStrict.value = result.strictMode
            _isPersonVisualSearchActive.value = result.isPersonSearch
            _activePersonSearchPreview.value = nextPreview
            if (prevPreview != null && prevPreview !== nextPreview) {
                runCatching { if (!prevPreview.isRecycled) prevPreview.recycle() }
            }

            resetGalleryWindow()
            _filterCriteria.value = PhotoFilterCriteria(
                visualMatchedPhotoIds = result.matchedPhotoIds,
                visualMatchLabel = result.summaryLabel,
                sortBy = PhotoSortOption.RELEVANCE
            )
            showMessage("Showing ${result.matchedPhotoIds.size} photo${if (result.matchedPhotoIds.size == 1) "" else "s"} of this person")
            onComplete(true)
        } else {
            result.queryFacePreview?.let { bmp ->
                if (bmp !== _activePersonSearchPreview.value) {
                    runCatching { if (!bmp.isRecycled) bmp.recycle() }
                }
            }
            showMessage(result.summaryLabel)
            onComplete(false)
        }
    }

    private fun handlePersonSearchOutcome(
        outcome: PhotoPersonSearchOutcome,
        labelPrefix: String = "Selected Person",
        includePhotoId: Long? = null,
        onComplete: (Boolean) -> Unit
    ) {
        when (outcome) {
            is PhotoPersonSearchOutcome.Matched -> {
                applyPersonSearchResult(outcome.result, labelPrefix, includePhotoId, onComplete)
            }
            is PhotoPersonSearchOutcome.NeedsFaceSelection -> {
                recyclePendingFacePreviews()
                pendingFacePickIncludePhotoId = includePhotoId
                onPendingFacePickComplete = onComplete
                _pendingFacePickChoices.value = outcome.faces
            }
            is PhotoPersonSearchOutcome.NoFaceFound -> {
                showMessage(outcome.message)
                onComplete(false)
            }
        }
    }

    fun selectFaceChoiceToSearch(choice: DetectedQueryFace) {
        val embeddingCopy = choice.embedding.copyOf()
        val label = choice.matchedClusterName ?: "Selected Person"
        val keptPreview = choice.previewBitmap
        val includeId = pendingFacePickIncludePhotoId
        val callback = onPendingFacePickComplete
        onPendingFacePickComplete = null
        pendingFacePickIncludePhotoId = null
        // Recycle all OTHER face previews, keeping the selected face's preview for the results banner
        recyclePendingFacePreviews(exceptBitmap = keptPreview)
        _pendingFacePickChoices.value = emptyList()

        viewModelScope.launch {
            _visualSearchBusy.value = true
            try {
                val result = repository.searchPhotosByFaceEmbedding(
                    queryEmbedding = embeddingCopy,
                    labelPrefix = label,
                    previewBitmap = keptPreview,
                    includePhotoId = includeId
                )
                applyPersonSearchResult(result, label, includeId) { matched ->
                    callback?.invoke(matched)
                }
            } finally {
                _visualSearchBusy.value = false
            }
        }
    }

    fun dismissFacePickChoices() {
        val callback = onPendingFacePickComplete
        onPendingFacePickComplete = null
        pendingFacePickIncludePhotoId = null
        recyclePendingFacePreviews()
        _pendingFacePickChoices.value = emptyList()
        callback?.invoke(false)
    }

    private fun recyclePendingFacePreviews(exceptBitmap: Bitmap? = null) {
        _pendingFacePickChoices.value.forEach { choice ->
            if (choice.previewBitmap !== exceptBitmap) {
                runCatching {
                    if (!choice.previewBitmap.isRecycled) choice.previewBitmap.recycle()
                }
            }
        }
    }

    fun runCameraFaceSearch(bitmap: Bitmap, onComplete: (Boolean) -> Unit) {
        viewModelScope.launch {
            _visualSearchBusy.value = true
            try {
                val outcome = repository.analyzeBitmapForPersonSearch(bitmap, labelPrefix = "Camera Face")
                handlePersonSearchOutcome(outcome, labelPrefix = "Camera Face", onComplete = onComplete)
            } finally {
                _visualSearchBusy.value = false
            }
        }
    }

    fun runCameraDocumentSearch(bitmap: Bitmap, onComplete: (Boolean) -> Unit) {
        viewModelScope.launch {
            _visualSearchBusy.value = true
            try {
                val result = repository.visualDocumentSearch(bitmap)
                if (result.matchedPhotoIds.isNotEmpty()) {
                    clearActivePersonSearchState()
                    resetGalleryWindow()
                    _filterCriteria.value = PhotoFilterCriteria(
                        visualMatchedPhotoIds = result.matchedPhotoIds,
                        visualMatchLabel = result.summaryLabel,
                        sortBy = PhotoSortOption.RELEVANCE
                    )
                    showMessage("Found ${result.matchedPhotoIds.size} matching document(s)")
                    onComplete(true)
                } else {
                    showMessage(result.summaryLabel)
                    onComplete(false)
                }
            } finally {
                _visualSearchBusy.value = false
            }
        }
    }

    fun runGalleryPhotoFaceSearch(uri: Uri, onComplete: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            _visualSearchBusy.value = true
            try {
                val outcome = repository.analyzePhotoUriForPersonSearch(uri)
                handlePersonSearchOutcome(outcome, labelPrefix = "Selected Person", onComplete = onComplete)
            } finally {
                _visualSearchBusy.value = false
            }
        }
    }

    fun findPersonFromPhotoId(photoId: Long, onComplete: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            _visualSearchBusy.value = true
            try {
                val outcome = repository.analyzePhotoIdForPersonSearch(photoId)
                handlePersonSearchOutcome(
                    outcome = outcome,
                    labelPrefix = "Selected Person",
                    includePhotoId = photoId,
                    onComplete = onComplete
                )
            } finally {
                _visualSearchBusy.value = false
            }
        }
    }

    // --- Multi-Select ---

    fun togglePhotoSelection(photoId: Long) {
        _selectedPhotoIds.update { current ->
            if (photoId in current) current - photoId else current + photoId
        }
    }

    fun clearSelection() {
        _selectedPhotoIds.value = emptySet()
    }

    fun deletePhotosFromIndex(ids: List<Long>) {
        viewModelScope.launch {
            repository.deletePhotosFromIndex(ids)
            _selectedPhotoIds.value = emptySet()
            showMessage("Removed ${ids.size} photo(s) from index")
        }
    }

    // --- Detail & Faces ---

    fun observePhoto(photoId: Long): Flow<IndexedPhotoEntity?> = repository.observePhotoById(photoId)
    fun observeFacesForPhoto(photoId: Long): Flow<List<FaceWithClusterRow>> = repository.observeFacesForPhoto(photoId)

    fun findSimilarToPhoto(photoId: Long, onComplete: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            _visualSearchBusy.value = true
            try {
                val result = repository.findSimilarToPhoto(photoId)
                if (result.matchedPhotoIds.size > 1) {
                    clearActivePersonSearchState()
                    _filterCriteria.value = PhotoFilterCriteria(
                        visualMatchedPhotoIds = result.matchedPhotoIds,
                        visualMatchLabel = result.summaryLabel,
                        sortBy = PhotoSortOption.RELEVANCE
                    )
                    showMessage(result.summaryLabel)
                    onComplete(true)
                } else {
                    showMessage(result.summaryLabel)
                    onComplete(false)
                }
            } finally {
                _visualSearchBusy.value = false
            }
        }
    }

    fun findSimilarToGalleryUri(uri: Uri, onComplete: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            _visualSearchBusy.value = true
            try {
                val result = repository.findSimilarToUri(uri)
                if (result.matchedPhotoIds.isNotEmpty()) {
                    clearActivePersonSearchState()
                    _filterCriteria.value = PhotoFilterCriteria(
                        visualMatchedPhotoIds = result.matchedPhotoIds,
                        visualMatchLabel = result.summaryLabel,
                        sortBy = PhotoSortOption.RELEVANCE
                    )
                    showMessage(result.summaryLabel)
                    onComplete(true)
                } else {
                    showMessage(result.summaryLabel)
                    onComplete(false)
                }
            } finally {
                _visualSearchBusy.value = false
            }
        }
    }

    fun togglePhotoFavorite(photoId: Long, currentlyFavorite: Boolean) {
        viewModelScope.launch {
            val next = !currentlyFavorite
            repository.setPhotoFavorite(photoId, next)
            showMessage(if (next) "Added to Favorites" else "Removed from Favorites")
        }
    }

    fun overridePhotoCategory(photoId: Long, category: PhotoCategory) {
        viewModelScope.launch {
            repository.setUserCategoryOverride(photoId, category)
            showMessage("Category updated to ${category.displayName}")
        }
    }

    fun renameCluster(clusterId: Long, newName: String) {
        viewModelScope.launch {
            val autoMerged = repository.renameCluster(clusterId, newName)
            _borderlineCandidates.value = repository.computeBorderlineMatchCandidates()
            val suffix = if (autoMerged > 0) " · Auto-matched +$autoMerged clear photos" else ""
            showMessage("Saved name: $newName$suffix")
        }
    }

    fun linkClusterToContact(clusterId: Long, contact: DeviceContact) {
        viewModelScope.launch {
            val autoMerged = repository.linkClusterToContact(clusterId, contact)
            _borderlineCandidates.value = repository.computeBorderlineMatchCandidates()
            val suffix = if (autoMerged > 0) " · Auto-matched +$autoMerged photos" else ""
            showMessage("Linked to ${contact.name}$suffix")
        }
    }

    fun mergeClusters(sourceId: Long, targetId: Long) {
        viewModelScope.launch {
            repository.mergeClusters(sourceId, targetId)
            _borderlineCandidates.value = withContext(Dispatchers.IO) {
                repository.computeBorderlineMatchCandidates()
            }
            showMessage("Merged & remembered matching faces permanently")
        }
    }

    fun confirmFaceMatch(candidate: FaceMatchCandidate) {
        if (!inFlightReviewFaceIds.add(candidate.faceId)) return
        // Optimistic instant removal so the review dialog advances in 0ms without repeat flicker
        _answeredReviewFaceIds.update { it + candidate.faceId }
        _borderlineCandidates.update { list ->
            list.filterNot { item ->
                item.faceId == candidate.faceId ||
                    (candidate.currentClusterId != null &&
                        item.currentClusterId == candidate.currentClusterId &&
                        item.targetCluster.id == candidate.targetCluster.id)
            }
        }
        viewModelScope.launch {
            try {
                val added = repository.confirmFaceMatch(candidate.faceId, candidate.targetCluster.id)
                _borderlineCandidates.value = withContext(Dispatchers.IO) {
                    repository.computeBorderlineMatchCandidates()
                }
                if (added > 1) {
                    showMessage("Remembered ${candidate.targetCluster.displayName} · Auto-grouped $added matching photos")
                } else if (added == 1) {
                    showMessage("Remembered as ${candidate.targetCluster.displayName}")
                }
            } finally {
                _answeredReviewFaceIds.update { it - candidate.faceId }
                inFlightReviewFaceIds.remove(candidate.faceId)
            }
        }
    }

    fun rejectFaceMatch(candidate: FaceMatchCandidate) {
        if (!inFlightReviewFaceIds.add(candidate.faceId)) return
        // Optimistic instant removal so the rejected face & same-cluster siblings disappear immediately
        _answeredReviewFaceIds.update { it + candidate.faceId }
        _borderlineCandidates.update { list ->
            list.filterNot { item ->
                item.faceId == candidate.faceId ||
                    (candidate.currentClusterId != null &&
                        item.currentClusterId == candidate.currentClusterId &&
                        item.targetCluster.id == candidate.targetCluster.id)
            }
        }
        viewModelScope.launch {
            try {
                repository.rejectFaceMatch(candidate.faceId, candidate.targetCluster.id)
                _borderlineCandidates.value = withContext(Dispatchers.IO) {
                    repository.computeBorderlineMatchCandidates()
                }
            } finally {
                _answeredReviewFaceIds.update { it - candidate.faceId }
                inFlightReviewFaceIds.remove(candidate.faceId)
            }
        }
    }

    fun skipFaceCandidate(candidate: FaceMatchCandidate) {
        val key = "${candidate.faceId}_${candidate.targetCluster.id}"
        _optimisticSkippedCandidateKeys.update { it + key }
        viewModelScope.launch {
            runCatching { repository.addSkippedFacePair(key) }
        }
    }

    fun refreshBorderlineCandidates() {
        viewModelScope.launch {
            _borderlineCandidates.value = withContext(Dispatchers.IO) {
                repository.computeBorderlineMatchCandidates()
            }
        }
    }

    fun toggleClusterPinned(clusterId: Long, pinned: Boolean) {
        viewModelScope.launch {
            repository.setClusterPinned(clusterId, pinned)
            showMessage(if (pinned) "Pinned to top of People" else "Unpinned person")
        }
    }

    fun toggleClusterHidden(clusterId: Long, hidden: Boolean) {
        viewModelScope.launch {
            repository.setClusterHidden(clusterId, hidden)
            showMessage(if (hidden) "Hidden from People grid" else "Restored to People grid")
        }
    }

    fun toggleShowHiddenClusters() {
        _showHiddenClusters.update { !it }
    }

    fun dismissMergeSuggestion(pairKey: String) {
        _optimisticDismissedMergePairs.update { it + pairKey }
        viewModelScope.launch {
            runCatching { repository.addDismissedMergePair(pairKey) }
        }
    }

    fun reassignFaceToCluster(faceId: Long, targetClusterId: Long, targetName: String) {
        viewModelScope.launch {
            repository.reassignFaceToCluster(faceId, targetClusterId)
            _borderlineCandidates.value = withContext(Dispatchers.IO) {
                repository.computeBorderlineMatchCandidates()
            }
            showMessage("Moved & remembered face as $targetName")
        }
    }

    fun splitFaceToNewCluster(faceId: Long, photoUri: String, newName: String) {
        viewModelScope.launch {
            repository.splitFaceToNewCluster(faceId, photoUri, newName)
            _borderlineCandidates.value = repository.computeBorderlineMatchCandidates()
            showMessage("Separated face into ${newName.ifBlank { "new person" }}")
        }
    }

    fun removeSelectedPhotosFromPerson(photoIds: List<Long>, clusterId: Long) {
        if (photoIds.isEmpty()) return
        viewModelScope.launch {
            val removed = repository.removePhotosFromCluster(photoIds, clusterId)
            _selectedPhotoIds.value = emptySet()
            _borderlineCandidates.value = repository.computeBorderlineMatchCandidates()
            if (removed > 0) {
                showMessage("Removed $removed photo(s) from this person")
            }
        }
    }

    fun reclusterFacesNow() {
        if (_isReclusteringFaces.value) return
        viewModelScope.launch {
            _isReclusteringFaces.value = true
            try {
                val threshold = settings.value.faceMatchThreshold
                val count = repository.reclusterStoredFacesCleanly(thresholdOverride = threshold)
                // Clear any stale selected cluster IDs that may have been regenerated
                if (_filterCriteria.value.selectedClusterIds.isNotEmpty() || _filterCriteria.value.excludedClusterIds.isNotEmpty()) {
                    clearPeopleFilter()
                }
                _borderlineCandidates.value = repository.computeBorderlineMatchCandidates()
                showMessage(
                    if (count > 0) "Grouped faces cleanly into $count people"
                    else "No indexed faces found yet"
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                showMessage("Could not re-group faces right now")
            } finally {
                _isReclusteringFaces.value = false
            }
        }
    }

    fun startDeepFaceRescanOnly() {
        repository.startDeepFaceRescanOnly()
        showMessage("Deep AI Face Re-Scan started (names & OCR preserved)")
    }

    fun getFaceEngineDiagnostics(): String = repository.getFaceEngineDiagnostics()

    fun loadContacts(query: String = "") {
        viewModelScope.launch {
            _deviceContacts.value = repository.loadContacts(query)
        }
    }

    // --- Settings ---

    fun setFaceMatchThreshold(threshold: Float) {
        viewModelScope.launch { repository.setFaceMatchThreshold(threshold) }
    }

    fun setChargingOnlyIndexing(enabled: Boolean) {
        viewModelScope.launch {
            repository.setChargingOnlyIndexing(enabled)
            com.example.data.indexing.BackgroundIndexingScheduler.schedulePeriodicCatchUp(
                context = getApplication(),
                chargingOnly = enabled
            )
            showMessage(
                if (enabled) "Auto-scan scheduled for charging only"
                else "Auto-scan enabled in background"
            )
        }
    }

    fun triggerBackgroundAutoScanNow() {
        val chargingOnly = settings.value.chargingOnlyIndexing
        com.example.data.indexing.BackgroundIndexingScheduler.scheduleContinuation(
            context = getApplication(),
            chargingOnly = chargingOnly,
            initialDelaySeconds = 2L
        )
        showMessage(
            if (chargingOnly) "Background auto-scan queued (will run automatically while charging)"
            else "Background auto-scan queued — runs even if you close the app"
        )
    }

    // --- Private Locked Vault ---

    fun openLockedVault() {
        clearActivePersonSearchState()
        _selectedTimelineYear.value = null
        _selectedTimelineMonth.value = null
        resetGalleryWindow()
        _filterCriteria.value = PhotoFilterCriteria(
            lockedVaultOnly = true,
            sortBy = PhotoSortOption.DATE_DESC
        )
    }

    fun closeLockedVault() {
        if (_filterCriteria.value.lockedVaultOnly) {
            _filterCriteria.value = PhotoFilterCriteria()
            showMessage("Private Vault locked")
        }
    }

    fun setPhotoLocked(photoId: Long, locked: Boolean) {
        viewModelScope.launch {
            repository.setPhotoLocked(photoId, locked)
            showMessage(if (locked) "Moved to Private Vault (hidden from gallery)" else "Restored from Private Vault")
        }
    }

    fun setPhotosLocked(photoIds: List<Long>, locked: Boolean) {
        if (photoIds.isEmpty()) return
        viewModelScope.launch {
            repository.setPhotosLocked(photoIds, locked)
            _selectedPhotoIds.value = emptySet()
            showMessage(
                if (locked) "Locked ${photoIds.size} photo${if (photoIds.size == 1) "" else "s"} in Private Vault"
                else "Unlocked ${photoIds.size} photo${if (photoIds.size == 1) "" else "s"} to gallery"
            )
        }
    }

    fun setVaultPinAndOpen(pin: String) {
        viewModelScope.launch {
            repository.setVaultPin(pin)
            openLockedVault()
            showMessage("Vault PIN created · Private Vault unlocked")
        }
    }

    fun verifyVaultPinAndOpen(pin: String, onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            val ok = repository.verifyVaultPin(pin)
            if (ok) {
                openLockedVault()
            }
            onResult(ok)
        }
    }

    // --- Batch Multi-Photo PDF Export ---

    fun exportPhotosToPdf(
        photosToExport: List<IndexedPhotoEntity>,
        titlePrefix: String = "SmartPhoto"
    ) {
        if (photosToExport.isEmpty() || _isExportingPdf.value) return
        viewModelScope.launch {
            _isExportingPdf.value = true
            try {
                val res = repository.exportPhotosToPdf(photosToExport, titlePrefix)
                res.onSuccess { exported ->
                    _selectedPhotoIds.value = emptySet()
                    com.example.data.export.MultiPhotoPdfExporter.launchSharePdfChooser(
                        context = getApplication(),
                        pdfUri = exported.shareUri,
                        pageCount = exported.pageCount
                    )
                    showMessage("PDF ready (${exported.pageCount} page${if (exported.pageCount == 1) "" else "s"})")
                }.onFailure { err ->
                    showMessage(err.message ?: "Could not export PDF")
                }
            } finally {
                _isExportingPdf.value = false
            }
        }
    }

    // --- Offline Backup & Restore (Face Names, Shortcuts, Favorites, Vault) ---

    fun exportOfflineBackup(destinationUri: Uri) {
        if (_isBackupBusy.value) return
        viewModelScope.launch {
            _isBackupBusy.value = true
            try {
                repository.exportBackupToUri(destinationUri)
                    .onSuccess { summary ->
                        showMessage(
                            "Backup saved: ${summary.clusterCount} people, ${summary.shortcutCount} shortcuts, ${summary.photoStateCount} favorites/vault"
                        )
                    }
                    .onFailure { err ->
                        showMessage("Backup failed: ${err.message ?: "Unable to write file"}")
                    }
            } finally {
                _isBackupBusy.value = false
            }
        }
    }

    fun importOfflineBackup(sourceUri: Uri) {
        if (_isBackupBusy.value) return
        viewModelScope.launch {
            _isBackupBusy.value = true
            try {
                repository.importBackupFromUri(sourceUri)
                    .onSuccess { summary ->
                        showMessage(
                            "Restored ${summary.clustersRestored} people names, ${summary.shortcutsRestored} shortcuts & ${summary.photoStatesRestored} photo states"
                        )
                    }
                    .onFailure { err ->
                        showMessage("Restore failed: ${err.message ?: "Invalid backup file"}")
                    }
            } finally {
                _isBackupBusy.value = false
            }
        }
    }

    // --- Best Shot & Blurry / Closed-Eyes Cleaner ---

    fun runBestShotScan() {
        if (_isScanningBestShots.value) return
        viewModelScope.launch {
            _isScanningBestShots.value = true
            try {
                _bestShotReport.value = repository.analyzeBestShots()
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                showMessage("Could not analyze burst/blurry photos right now")
            } finally {
                _isScanningBestShots.value = false
            }
        }
    }

    fun clearBestShotReport() {
        _bestShotReport.value = null
    }

    fun removeDeletedFromBestShotReport(deletedIds: List<Long>) {
        if (deletedIds.isEmpty()) return
        val delSet = deletedIds.toHashSet()
        _bestShotReport.update { report ->
            report?.copy(
                burstGroups = report.burstGroups.mapNotNull { g ->
                    val remaining = g.photos.filterNot { it.photo.id in delSet }
                    if (remaining.size >= 2) g.copy(photos = remaining) else null
                },
                blurryOrBlinkPhotos = report.blurryOrBlinkPhotos.filterNot { it.photo.id in delSet }
            )
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { repository.setThemeMode(mode) }
    }

    fun clearAiCaches() {
        viewModelScope.launch {
            repository.clearAiCaches()
            showMessage("Cleared OCR, Face, and Location caches")
        }
    }

    // --- GitHub Releases Update Checker ---

    fun checkForUpdatesOnLaunchIfEnabled() {
        val currentSettings = settingsState.value ?: return
        if (hasCheckedUpdatesOnLaunch) return
        if (!currentSettings.autoCheckUpdates || currentSettings.githubRepoSlug.isBlank()) return
        hasCheckedUpdatesOnLaunch = true
        viewModelScope.launch {
            try {
                val result = repository.checkForGitHubUpdate(currentSettings.githubRepoSlug)
                if (result is UpdateCheckState.UpdateAvailable || result is UpdateCheckState.UpToDate) {
                    _updateState.value = result
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                // Silent failure on automatic launch update check
            }
        }
    }

    fun saveGitHubRepoAndCheck(rawInput: String) {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) {
            viewModelScope.launch {
                repository.setGitHubRepoSlug("")
                _updateState.value = UpdateCheckState.NotConfigured
                showMessage("GitHub update repository cleared")
            }
            return
        }
        val normalized = GitHubUpdateChecker.normalizeRepoSlug(trimmed)
        if (normalized == null) {
            _updateState.value = UpdateCheckState.Error(
                "Invalid repo format. Use owner/repo (example: username/smartphoto-finder)."
            )
            return
        }
        viewModelScope.launch {
            repository.setGitHubRepoSlug(normalized)
            _updateState.value = UpdateCheckState.Checking
            val result = repository.checkForGitHubUpdate(normalized)
            _updateState.value = result
            when (result) {
                is UpdateCheckState.UpdateAvailable -> showMessage("Update ${result.release.tagName} is available on GitHub")
                is UpdateCheckState.UpToDate -> showMessage("You are on the latest version (${result.latestVersion})")
                else -> Unit
            }
        }
    }

    fun checkForUpdatesNow() {
        val slug = settings.value.githubRepoSlug
        if (slug.isBlank()) {
            _updateState.value = UpdateCheckState.NotConfigured
            showMessage("Enter your public GitHub owner/repo first")
            return
        }
        viewModelScope.launch {
            _updateState.value = UpdateCheckState.Checking
            val result = repository.checkForGitHubUpdate(slug)
            _updateState.value = result
            when (result) {
                is UpdateCheckState.UpdateAvailable -> showMessage("Update ${result.release.tagName} is available on GitHub")
                is UpdateCheckState.UpToDate -> showMessage("SmartPhoto Finder is up to date")
                else -> Unit
            }
        }
    }

    fun setAutoCheckUpdates(enabled: Boolean) {
        viewModelScope.launch { repository.setAutoCheckUpdates(enabled) }
    }

    fun dismissUpdateBanner(tagName: String) {
        viewModelScope.launch { repository.setDismissedUpdateTag(tagName) }
    }

    fun downloadAndInstallUpdate(release: GitHubReleaseInfo) {
        val existing = _updateDownloadState.value
        if (existing is UpdateDownloadState.Downloading && existing.tagName == release.tagName) {
            return
        }
        if (existing is UpdateDownloadState.ReadyToInstall && existing.tagName == release.tagName) {
            val file = File(existing.apkFilePath)
            if (file.exists() && file.length() > 100_000L) {
                installReadyUpdate()
                return
            }
        }
        if (existing is UpdateDownloadState.PermissionRequired && existing.tagName == release.tagName) {
            val file = File(existing.apkFilePath)
            if (file.exists() && file.length() > 100_000L) {
                installReadyUpdate()
                return
            }
        }

        updateDownloadJob?.cancel()
        updateDownloadJob = viewModelScope.launch {
            _updateDownloadState.value = UpdateDownloadState.Downloading(
                tagName = release.tagName,
                downloadedBytes = 0L,
                totalBytes = release.apkSizeBytes
            )
            val outcome = apkUpdater.downloadReleaseApk(
                context = getApplication(),
                release = release,
                onProgress = { state -> _updateDownloadState.value = state }
            )
            when (outcome) {
                is InAppApkUpdater.DownloadOutcome.Ready -> {
                    val app = getApplication<Application>()
                    if (InAppApkUpdater.canRequestPackageInstalls(app)) {
                        _updateDownloadState.value = UpdateDownloadState.ReadyToInstall(
                            tagName = release.tagName,
                            apkFilePath = outcome.apkFile.absolutePath
                        )
                        val launched = InAppApkUpdater.launchSystemApkInstaller(app, outcome.apkFile)
                        if (!launched) {
                            showMessage("APK downloaded — tap Install Now to start updating")
                        }
                    } else {
                        _updateDownloadState.value = UpdateDownloadState.PermissionRequired(
                            tagName = release.tagName,
                            apkFilePath = outcome.apkFile.absolutePath
                        )
                        showMessage("Enable 'Install unknown apps' once to install ${release.tagName}")
                        InAppApkUpdater.openUnknownSourcesSettings(app)
                    }
                }
                is InAppApkUpdater.DownloadOutcome.Failed -> {
                    _updateDownloadState.value = UpdateDownloadState.Error(
                        tagName = release.tagName,
                        message = outcome.message
                    )
                    showMessage(outcome.message)
                }
            }
        }
    }

    fun cancelUpdateDownload() {
        updateDownloadJob?.cancel()
        updateDownloadJob = null
        _updateDownloadState.value = UpdateDownloadState.Idle
        showMessage("Update download cancelled")
    }

    fun installReadyUpdate() {
        val state = _updateDownloadState.value
        val (tagName, apkPath) = when (state) {
            is UpdateDownloadState.ReadyToInstall -> state.tagName to state.apkFilePath
            is UpdateDownloadState.PermissionRequired -> state.tagName to state.apkFilePath
            else -> return
        }
        val app = getApplication<Application>()
        val apkFile = File(apkPath)
        if (!apkFile.exists()) {
            _updateDownloadState.value = UpdateDownloadState.Idle
            showMessage("Downloaded update file expired — please download again")
            return
        }
        if (!InAppApkUpdater.canRequestPackageInstalls(app)) {
            _updateDownloadState.value = UpdateDownloadState.PermissionRequired(tagName, apkPath)
            showMessage("Enable 'Install unknown apps' for SmartPhoto Finder")
            InAppApkUpdater.openUnknownSourcesSettings(app)
            return
        }
        _updateDownloadState.value = UpdateDownloadState.ReadyToInstall(tagName, apkPath)
        val launched = InAppApkUpdater.launchSystemApkInstaller(app, apkFile)
        if (!launched) {
            showMessage("Unable to open system installer. Try installing from Settings.")
        }
    }

    fun resumePendingUpdateInstallIfPermitted() {
        val state = _updateDownloadState.value
        if (state !is UpdateDownloadState.PermissionRequired) return
        val app = getApplication<Application>()
        if (!InAppApkUpdater.canRequestPackageInstalls(app)) return
        val apkFile = File(state.apkFilePath)
        if (!apkFile.exists()) {
            _updateDownloadState.value = UpdateDownloadState.Idle
            return
        }
        _updateDownloadState.value = UpdateDownloadState.ReadyToInstall(state.tagName, state.apkFilePath)
        InAppApkUpdater.launchSystemApkInstaller(app, apkFile)
    }

    // --- Auto-Albums (Trips, Holidays & Events) + On This Day + People Reels + Cinematic Slideshow ---

    val autoAlbums: StateFlow<List<AutoAlbum>> = repository.savedAutoAlbums
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _onThisDayMemories = MutableStateFlow<List<OnThisDayMemory>>(emptyList())
    val onThisDayMemories: StateFlow<List<OnThisDayMemory>> = _onThisDayMemories.asStateFlow()

    private val _peopleHighlightReels = MutableStateFlow<List<PeopleHighlightReel>>(emptyList())
    val peopleHighlightReels: StateFlow<List<PeopleHighlightReel>> = _peopleHighlightReels.asStateFlow()

    private val _isGeneratingAutoAlbums = MutableStateFlow(false)
    val isGeneratingAutoAlbums: StateFlow<Boolean> = _isGeneratingAutoAlbums.asStateFlow()

    private val _slideshowPhotoUris = MutableStateFlow<List<String>>(emptyList())
    val slideshowPhotoUris: StateFlow<List<String>> = _slideshowPhotoUris.asStateFlow()

    private val _slideshowConfig = MutableStateFlow(SlideshowConfig())
    val slideshowConfig: StateFlow<SlideshowConfig> = _slideshowConfig.asStateFlow()

    private val _slideshowExportState = MutableStateFlow<SlideshowExportState>(SlideshowExportState.Idle)
    val slideshowExportState: StateFlow<SlideshowExportState> = _slideshowExportState.asStateFlow()

    private val _onlineAudioQuery = MutableStateFlow("")
    val onlineAudioQuery: StateFlow<String> = _onlineAudioQuery.asStateFlow()

    private val _onlineAudioResults = MutableStateFlow<List<OnlineAudioTrack>>(emptyList())
    val onlineAudioResults: StateFlow<List<OnlineAudioTrack>> = _onlineAudioResults.asStateFlow()

    private val _isSearchingOnlineAudio = MutableStateFlow(false)
    val isSearchingOnlineAudio: StateFlow<Boolean> = _isSearchingOnlineAudio.asStateFlow()

    private val _onlineAudioError = MutableStateFlow<String?>(null)
    val onlineAudioError: StateFlow<String?> = _onlineAudioError.asStateFlow()

    private val _audioAnalysis = MutableStateFlow<AudioAnalysisResult?>(null)
    val audioAnalysis: StateFlow<AudioAnalysisResult?> = _audioAnalysis.asStateFlow()

    private val _isAnalyzingAudio = MutableStateFlow(false)
    val isAnalyzingAudio: StateFlow<Boolean> = _isAnalyzingAudio.asStateFlow()

    private var autoAlbumsJob: Job? = null
    private var onlineAudioJob: Job? = null
    private var audioAnalysisJob: Job? = null
    private var slideshowExportJob: Job? = null

    fun refreshAutoAlbums(force: Boolean = false) {
        if (_isGeneratingAutoAlbums.value && !force) return
        autoAlbumsJob?.cancel()
        autoAlbumsJob = viewModelScope.launch {
            _isGeneratingAutoAlbums.value = true
            try {
                val (onThisDay, peopleReels) = repository.syncAutoAlbumsCache()
                _onThisDayMemories.value = onThisDay
                _peopleHighlightReels.value = peopleReels
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                // Keep existing Room-cached albums on transient error
            } finally {
                _isGeneratingAutoAlbums.value = false
            }
        }
    }

    fun renameAutoAlbum(albumId: String, newName: String?) {
        viewModelScope.launch {
            repository.renameAutoAlbum(albumId, newName)
            val clean = newName?.trim()
            showMessage(if (clean.isNullOrEmpty()) "Album title reset to default" else "Renamed album to $clean")
        }
    }

    fun toggleAutoAlbumPinned(albumId: String, pinned: Boolean) {
        viewModelScope.launch {
            repository.setAutoAlbumPinned(albumId, pinned)
            showMessage(if (pinned) "Pinned album to top" else "Unpinned album")
        }
    }

    fun hideAutoAlbum(albumId: String, hidden: Boolean = true) {
        viewModelScope.launch {
            repository.setAutoAlbumHidden(albumId, hidden)
            showMessage(if (hidden) "Album hidden" else "Album restored")
        }
    }

    fun unhideAllAutoAlbums() {
        viewModelScope.launch {
            repository.unhideAllAutoAlbums()
            showMessage("Restored all hidden albums")
        }
    }

    fun openAutoAlbumInGallery(album: AutoAlbum) {
        clearActivePersonSearchState()
        _selectedTimelineYear.value = null
        _selectedTimelineMonth.value = null
        resetGalleryWindow()
        _filterCriteria.value = PhotoFilterCriteria(
            visualMatchedPhotoIds = album.photoIds,
            visualMatchLabel = "${album.title} · ${album.dateRangeLabel}",
            sortBy = PhotoSortOption.DATE_ASC
        )
    }

    fun openOnThisDayInGallery(memory: OnThisDayMemory) {
        clearActivePersonSearchState()
        _selectedTimelineYear.value = null
        _selectedTimelineMonth.value = null
        resetGalleryWindow()
        _filterCriteria.value = PhotoFilterCriteria(
            visualMatchedPhotoIds = memory.photoIds,
            visualMatchLabel = "${memory.title} · ${memory.dateLabel}",
            sortBy = PhotoSortOption.DATE_ASC
        )
    }

    fun prepareSlideshowFromOnThisDay(memory: OnThisDayMemory, onReady: () -> Unit = {}) {
        viewModelScope.launch {
            val targetIds = memory.highlightPhotoIds.ifEmpty { memory.photoIds.take(18) }
            val photos = repository.getPhotosByIdsPreservingOrder(targetIds)
            val uris = photos.map { it.contentUri }.ifEmpty { memory.coverUris }
            _slideshowPhotoUris.value = uris
            _slideshowConfig.value = SlideshowConfig(
                title = memory.title,
                subtitle = memory.dateLabel
            )
            _audioAnalysis.value = null
            _slideshowExportState.value = SlideshowExportState.Idle
            if (_onlineAudioResults.value.isEmpty()) {
                searchOnlineAudio("nostalgic memories acoustic")
            }
            onReady()
        }
    }

    fun prepareSlideshowFromPersonReel(reel: PeopleHighlightReel, onReady: () -> Unit = {}) {
        viewModelScope.launch {
            val photos = repository.getPhotosByIdsPreservingOrder(reel.photoIds)
            val uris = photos.map { it.contentUri }.ifEmpty { reel.coverUris }
            _slideshowPhotoUris.value = uris
            _slideshowConfig.value = SlideshowConfig(
                title = "Best of ${reel.personName}",
                subtitle = "${uris.size} highlight moments"
            )
            _audioAnalysis.value = null
            _slideshowExportState.value = SlideshowExportState.Idle
            if (_onlineAudioResults.value.isEmpty()) {
                searchOnlineAudio("happy acoustic guitar upbeat")
            }
            onReady()
        }
    }

    fun prepareSlideshowFromAlbum(album: AutoAlbum, onReady: () -> Unit = {}) {
        viewModelScope.launch {
            val targetIds = album.highlightPhotoIds.ifEmpty { album.photoIds.take(24) }
            val photos = repository.getPhotosByIdsPreservingOrder(targetIds)
            val uris = photos.map { it.contentUri }.ifEmpty { album.coverUris }
            _slideshowPhotoUris.value = uris
            val sub = buildString {
                append(album.dateRangeLabel)
                if (!album.locationLabel.isNullOrBlank()) {
                    append(" · ")
                    append(album.locationLabel)
                }
            }
            _slideshowConfig.value = SlideshowConfig(
                title = album.title,
                subtitle = sub
            )
            _audioAnalysis.value = null
            _slideshowExportState.value = SlideshowExportState.Idle
            val defaultAudioMood = when (album.type) {
                AutoAlbumType.TRIP -> "travel acoustic instrumental"
                AutoAlbumType.HOLIDAY -> "festive celebration upbeat"
                AutoAlbumType.EVENT -> "happy memories acoustic"
            }
            if (_onlineAudioResults.value.isEmpty()) {
                searchOnlineAudio(defaultAudioMood)
            }
            onReady()
        }
    }

    fun prepareSlideshowFromPhotos(
        photos: List<IndexedPhotoEntity>,
        title: String = "My Memories",
        subtitle: String = "${photos.size} photos"
    ) {
        _slideshowPhotoUris.value = photos.take(30).map { it.contentUri }
        _slideshowConfig.value = SlideshowConfig(
            title = title,
            subtitle = subtitle
        )
        _audioAnalysis.value = null
        _slideshowExportState.value = SlideshowExportState.Idle
        if (_onlineAudioResults.value.isEmpty()) {
            searchOnlineAudio("bollywood romantic soft")
        }
    }

    fun prepareSlideshowFromUris(uris: List<Uri>, title: String = "My Slideshow") {
        _slideshowPhotoUris.value = uris.take(30).map { it.toString() }
        _slideshowConfig.value = SlideshowConfig(
            title = title,
            subtitle = "${uris.size} photo${if (uris.size == 1) "" else "s"}"
        )
        _audioAnalysis.value = null
        _slideshowExportState.value = SlideshowExportState.Idle
        if (_onlineAudioResults.value.isEmpty()) {
            searchOnlineAudio("travel acoustic instrumental")
        }
    }

    fun addSlideshowPhotoUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        _slideshowPhotoUris.update { cur ->
            (cur + uris.map { it.toString() }).distinct().take(30)
        }
        _slideshowExportState.value = SlideshowExportState.Idle
    }

    fun removeSlideshowPhotoAt(index: Int) {
        _slideshowPhotoUris.update { cur ->
            if (index in cur.indices) cur.toMutableList().apply { removeAt(index) } else cur
        }
        _slideshowExportState.value = SlideshowExportState.Idle
    }

    fun moveSlideshowPhoto(fromIndex: Int, toIndex: Int) {
        _slideshowPhotoUris.update { cur ->
            if (fromIndex in cur.indices && toIndex in cur.indices && fromIndex != toIndex) {
                cur.toMutableList().apply {
                    val item = removeAt(fromIndex)
                    add(toIndex, item)
                }
            } else {
                cur
            }
        }
    }

    fun setSlideCaption(uri: String, caption: String) {
        val clean = caption.trim().take(72)
        updateSlideshowConfig { cur ->
            val updated = cur.slideCaptions.toMutableMap()
            if (clean.isEmpty()) {
                updated.remove(uri)
            } else {
                updated[uri] = clean
            }
            cur.copy(slideCaptions = updated)
        }
    }

    fun updateSlideshowConfig(transform: (SlideshowConfig) -> SlideshowConfig) {
        _slideshowConfig.update(transform)
        if (_slideshowExportState.value is SlideshowExportState.Completed ||
            _slideshowExportState.value is SlideshowExportState.Error
        ) {
            _slideshowExportState.value = SlideshowExportState.Idle
        }
    }

    fun searchOnlineAudio(query: String) {
        val clean = query.trim()
        _onlineAudioQuery.value = clean
        if (clean.isEmpty()) {
            _onlineAudioError.value = null
            return
        }
        onlineAudioJob?.cancel()
        onlineAudioJob = viewModelScope.launch {
            _isSearchingOnlineAudio.value = true
            _onlineAudioError.value = null
            val res = OnlineAudioSearchService.searchAudioTracks(clean)
            res.onSuccess { tracks ->
                _onlineAudioResults.value = tracks
                if (tracks.isEmpty()) {
                    _onlineAudioError.value = "No songs found for \"$clean\". Try another title or mood."
                }
            }.onFailure {
                _onlineAudioError.value = "Could not connect to online audio search. Check internet and retry."
            }
            _isSearchingOnlineAudio.value = false
        }
    }

    fun selectSlideshowAudio(track: OnlineAudioTrack?) {
        audioAnalysisJob?.cancel()
        _audioAnalysis.value = null
        _isAnalyzingAudio.value = false
        _slideshowConfig.update {
            it.copy(
                selectedAudio = track,
                audioTrimStartMs = 0L,
                beatSyncEnabled = if (track == null) false else it.beatSyncEnabled
            )
        }
        if (track != null) {
            showMessage("Selected audio: ${track.title}")
            audioAnalysisJob = viewModelScope.launch {
                _isAnalyzingAudio.value = true
                try {
                    val file = OnlineAudioSearchService.resolveAudioFile(getApplication(), track)
                    if (file != null) {
                        val analysis = AudioBeatAndTrimProcessor.analyzeAudioFile(
                            trackId = track.id,
                            audioFile = file,
                            fallbackDurationMs = track.durationMillis
                        )
                        if (_slideshowConfig.value.selectedAudio?.id == track.id) {
                            _audioAnalysis.value = analysis
                        }
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    // Graceful fallback: trim slider still works using track.durationMillis
                } finally {
                    _isAnalyzingAudio.value = false
                }
            }
        }
    }

    fun exportSlideshowVideo() {
        val uris = _slideshowPhotoUris.value
        if (uris.isEmpty()) {
            showMessage("Add at least 1 photo first")
            return
        }
        if (_slideshowExportState.value is SlideshowExportState.Exporting) return

        slideshowExportJob?.cancel()
        slideshowExportJob = viewModelScope.launch {
            _slideshowExportState.value = SlideshowExportState.Exporting(0.02f, "Starting video render…")
            val result = SlideshowVideoExporter.exportSlideshow(
                context = getApplication(),
                photoUris = uris,
                config = _slideshowConfig.value,
                audioAnalysis = _audioAnalysis.value,
                onProgress = { progress, status ->
                    _slideshowExportState.value = SlideshowExportState.Exporting(progress, status)
                }
            )
            _slideshowExportState.value = result
            when (result) {
                is SlideshowExportState.Completed -> showMessage("HD Video saved to Movies/SmartPhoto Movies")
                is SlideshowExportState.Error -> showMessage(result.message)
                else -> Unit
            }
        }
    }

    fun cancelSlideshowExport() {
        slideshowExportJob?.cancel()
        slideshowExportJob = null
        _slideshowExportState.value = SlideshowExportState.Idle
        showMessage("Video export cancelled")
    }

    fun resetSlideshowExportState() {
        _slideshowExportState.value = SlideshowExportState.Idle
    }

    // ─── Interactive Offline Photo Map ───
    private val _mapPhotoClusters = MutableStateFlow<List<MapPhotoCluster>>(emptyList())
    val mapPhotoClusters: StateFlow<List<MapPhotoCluster>> = _mapPhotoClusters.asStateFlow()

    fun refreshMapPhotoClusters() {
        viewModelScope.launch {
            _mapPhotoClusters.value = repository.computeMapPhotoClusters()
        }
    }

    fun openMapClusterInGallery(cluster: MapPhotoCluster) {
        clearActivePersonSearchState()
        _selectedTimelineYear.value = null
        _selectedTimelineMonth.value = null
        resetGalleryWindow()
        _filterCriteria.value = PhotoFilterCriteria(
            visualMatchedPhotoIds = cluster.photoIds,
            visualMatchLabel = "${cluster.label} · ${cluster.country}",
            sortBy = PhotoSortOption.DATE_DESC
        )
    }

    fun prepareSlideshowFromMapCluster(cluster: MapPhotoCluster, onReady: () -> Unit = {}) {
        viewModelScope.launch {
            val photos = repository.getPhotosByIdsPreservingOrder(cluster.photoIds.take(24))
            val uris = photos.map { it.contentUri }
            if (uris.isEmpty()) {
                showMessage("No photos available for this location")
                return@launch
            }
            _slideshowPhotoUris.value = uris
            _slideshowConfig.value = SlideshowConfig(
                title = "${cluster.label} Trip",
                subtitle = "${cluster.country} · ${uris.size} moments"
            )
            _audioAnalysis.value = null
            _slideshowExportState.value = SlideshowExportState.Idle
            if (_onlineAudioResults.value.isEmpty()) {
                searchOnlineAudio("travel acoustic instrumental")
            }
            onReady()
        }
    }

    // ─── HD Collage Maker Studio ───
    private val _collagePhotoUris = MutableStateFlow<List<String>>(emptyList())
    val collagePhotoUris: StateFlow<List<String>> = _collagePhotoUris.asStateFlow()

    private val _collageConfig = MutableStateFlow(CollageConfig())
    val collageConfig: StateFlow<CollageConfig> = _collageConfig.asStateFlow()

    private val _collageExportState = MutableStateFlow<CollageExportState>(CollageExportState.Idle)
    val collageExportState: StateFlow<CollageExportState> = _collageExportState.asStateFlow()

    private fun defaultLayoutForCount(count: Int): CollageLayout = when {
        count <= 2 -> CollageLayout.SPLIT_VERTICAL
        count == 3 -> CollageLayout.HERO_THREE
        count <= 5 -> CollageLayout.GRID_FOUR
        else -> CollageLayout.BENTO_SIX
    }

    fun prepareCollageFromPhotos(photos: List<IndexedPhotoEntity>) {
        val uris = photos.take(6).map { it.contentUri }
        _collagePhotoUris.value = uris
        _collageConfig.value = CollageConfig(layout = defaultLayoutForCount(uris.size))
        _collageExportState.value = CollageExportState.Idle
    }

    fun prepareCollageFromUris(uris: List<Uri>) {
        val strings = uris.take(6).map { it.toString() }
        _collagePhotoUris.value = strings
        _collageConfig.value = CollageConfig(layout = defaultLayoutForCount(strings.size))
        _collageExportState.value = CollageExportState.Idle
    }

    fun replaceCollagePhotoUris(uris: List<String>) {
        val clipped = uris.take(6)
        _collagePhotoUris.value = clipped
        _collageConfig.update { it.copy(layout = defaultLayoutForCount(clipped.size)) }
        _collageExportState.value = CollageExportState.Idle
    }

    fun swapCollagePhotos(slotA: Int, slotB: Int) {
        _collagePhotoUris.update { cur ->
            if (cur.isEmpty()) return@update cur
            val idxA = slotA % cur.size
            val idxB = slotB % cur.size
            if (idxA == idxB) return@update cur
            cur.toMutableList().apply {
                val tmp = this[idxA]
                this[idxA] = this[idxB]
                this[idxB] = tmp
            }
        }
        _collageExportState.value = CollageExportState.Idle
    }

    fun updateCollageConfig(config: CollageConfig) {
        _collageConfig.value = config
        if (_collageExportState.value is CollageExportState.Completed) {
            _collageExportState.value = CollageExportState.Idle
        }
    }

    fun resetCollageExportState() {
        _collageExportState.value = CollageExportState.Idle
    }

    fun exportCollageImage() {
        val uris = _collagePhotoUris.value
        if (uris.size < 2) {
            showMessage("Select at least 2 photos to export a collage")
            return
        }
        if (_collageExportState.value is CollageExportState.Exporting) return
        viewModelScope.launch {
            _collageExportState.value = CollageExportState.Exporting
            val result = CollageBitmapRenderer.renderAndSaveCollage(
                context = getApplication(),
                photoUris = uris,
                config = _collageConfig.value
            )
            _collageExportState.value = result
            when (result) {
                is CollageExportState.Completed -> showMessage("HD Collage saved to Pictures/SmartPhoto Collages")
                is CollageExportState.Error -> showMessage(result.message)
                else -> Unit
            }
        }
    }

    fun showMessage(msg: String) {
        _snackbarMessage.value = msg
    }

    fun consumeMessage() {
        _snackbarMessage.value = null
    }

    override fun onCleared() {
        clearActivePersonSearchState()
        recyclePendingFacePreviews()
        mediaStoreObserver.unregister()
        super.onCleared()
    }

    companion object {
        private const val INITIAL_GALLERY_PAGE_SIZE = 300
        private const val FILTERED_MIN_PAGE_SIZE = 300
        private const val GALLERY_PAGE_STEP = 400
        private const val MAX_GALLERY_PAGE_SIZE = 50_000
    }
}

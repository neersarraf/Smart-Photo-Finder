package com.example.presentation.screens

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.data.local.IndexedPhotoEntity
import com.example.data.permissions.PermissionManager
import com.example.data.permissions.PermissionSnapshot
import com.example.data.permissions.PhotoAccessLevel
import com.example.data.repository.FaceMatchCandidate
import com.example.domain.model.FaceFilterMode
import com.example.domain.model.GitHubReleaseInfo
import com.example.domain.model.IndexingProgress
import com.example.domain.model.LocationFilterMode
import com.example.domain.model.PhotoCategory
import com.example.domain.model.PhotoFilterCriteria
import com.example.domain.model.PhotoSortOption
import com.example.presentation.components.FaceMatchReviewDialog
import com.example.presentation.components.IndexingProgressBanner
import com.example.presentation.components.MediaActionHelper
import com.example.presentation.components.NamePersonDialog
import com.example.presentation.components.PartialAccessBanner
import com.example.presentation.components.PeopleSearchStrip
import com.example.presentation.components.PersonFaceAvatar
import com.example.presentation.components.UpdateAvailableBanner
import com.example.presentation.components.categoryAccentColor
import com.example.presentation.components.categoryIcon
import com.example.presentation.components.isUnnamedPerson
import com.example.presentation.util.FormatUtils
import com.example.ui.theme.MonoMetricStyle

import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FilterNone
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PersonRemove
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.CircularProgressIndicator
import com.example.data.ai.BestShotScanReport
import com.example.data.local.FolderCountRow
import com.example.data.local.PlaceCountRow
import com.example.data.local.SavedSearchShortcutEntity
import com.example.domain.model.TimelineYearSummary
import com.example.presentation.components.BestShotCleanerOverlay
import com.example.presentation.components.SaveSearchShortcutDialog
import com.example.presentation.components.SmartSearchHubOverlay
import com.example.presentation.components.TimelineJumpBar
import com.example.presentation.components.VaultPinDialog
import com.example.presentation.components.createDeviceVaultUnlockIntent
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import com.example.domain.model.CleanupSummary
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private data class QuickChipItem(
    val key: String,
    val label: String
)

private val QuickChips = listOf(
    QuickChipItem("ALL", "All"),
    QuickChipItem("FAVORITES", "Favorites"),
    QuickChipItem("SCREENSHOTS", "Screenshots"),
    QuickChipItem("FACES", "People"),
    QuickChipItem("HANDWRITTEN", "Notes"),
    QuickChipItem("TYPED", "Documents"),
    QuickChipItem("PLACES", "Places"),
    QuickChipItem("WHATSAPP", "WhatsApp"),
    QuickChipItem("LARGE", "Large")
)

private data class TimelineSection(
    val key: String,
    val label: String,
    val photos: List<IndexedPhotoEntity>
)

private fun groupPhotosByTimeline(photos: List<IndexedPhotoEntity>): List<TimelineSection> {
    if (photos.isEmpty()) return emptyList()
    val nowCal = Calendar.getInstance()
    val todayYear = nowCal.get(Calendar.YEAR)
    val todayDay = nowCal.get(Calendar.DAY_OF_YEAR)

    val yesterdayCal = (nowCal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -1) }
    val yestYear = yesterdayCal.get(Calendar.YEAR)
    val yestDay = yesterdayCal.get(Calendar.DAY_OF_YEAR)

    val weekAgoMs = System.currentTimeMillis() - 7L * 24L * 3600L * 1000L
    val monthYearFmt = SimpleDateFormat("MMMM yyyy", Locale.getDefault())
    val dayCal = Calendar.getInstance()

    val grouped = LinkedHashMap<String, MutableList<IndexedPhotoEntity>>()
    for (p in photos) {
        val ts = if (p.createdAt > 0L) p.createdAt else p.modifiedAt
        dayCal.timeInMillis = ts
        val pYear = dayCal.get(Calendar.YEAR)
        val pDay = dayCal.get(Calendar.DAY_OF_YEAR)

        val label = when {
            pYear == todayYear && pDay == todayDay -> "Today"
            pYear == yestYear && pDay == yestDay -> "Yesterday"
            ts >= weekAgoMs -> "This Week"
            else -> monthYearFmt.format(Date(ts))
        }
        grouped.getOrPut(label) { mutableListOf() }.add(p)
    }
    return grouped.entries.map { (label, list) ->
        TimelineSection(key = "section_$label", label = label, photos = list)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeSearchScreen(
    photos: List<IndexedPhotoEntity>,
    totalPhotoCount: Int,
    faceClusters: List<com.example.data.local.FaceClusterEntity>,
    borderlineCandidates: List<FaceMatchCandidate> = emptyList(),
    criteria: PhotoFilterCriteria,
    indexingProgress: IndexingProgress,
    permissions: PermissionSnapshot,
    selectedIds: Set<Long>,
    onSearchQueryChange: (String) -> Unit,
    onSubmitSearchQuery: (String) -> Unit = onSearchQueryChange,
    onToggleQuickFilter: (String) -> Unit,
    onSortChange: (PhotoSortOption) -> Unit,
    onTogglePeopleMatchMode: () -> Unit,
    onToggleSmilingFilter: () -> Unit = {},
    onToggleEyesOpenFilter: () -> Unit = {},
    onToggleCloseUpFilter: () -> Unit = {},
    onClearPeopleFilter: () -> Unit,
    onClearAllFilters: () -> Unit,
    onClearVisualSearch: () -> Unit,
    onOpenFilterSheet: () -> Unit,
    onOpenCameraSearch: () -> Unit,
    onOpenSettings: () -> Unit,
    onPhotoClick: (Long) -> Unit,
    onToggleSelect: (Long) -> Unit,
    onClearSelection: () -> Unit,
    onDeleteSelectedFromIndex: (List<Long>) -> Unit,
    onPauseIndexing: () -> Unit,
    onResumeIndexing: () -> Unit,
    onStartSync: () -> Unit,
    onRefreshPermissions: () -> Unit,
    onImportPickedPhotos: (List<Uri>) -> Unit,
    onAddCustomFolder: (Uri) -> Unit,
    onSelectPersonCluster: (Long) -> Unit = {},
    onSelectPeopleTogether: (Set<Long>, String) -> Unit = { _, _ -> },
    onOpenPeopleTab: () -> Unit = {},
    onRenameCluster: (Long, String) -> Unit = { _, _ -> },
    onMergeClusters: (Long, Long) -> Unit = { _, _ -> },
    onConfirmFaceMatch: (FaceMatchCandidate) -> Unit = {},
    onRejectFaceMatch: (FaceMatchCandidate) -> Unit = {},
    onSkipFaceCandidate: (FaceMatchCandidate) -> Unit = {},
    availableUpdate: GitHubReleaseInfo? = null,
    updateDownloadState: com.example.domain.model.UpdateDownloadState = com.example.domain.model.UpdateDownloadState.Idle,
    onDownloadAndInstallUpdate: (GitHubReleaseInfo) -> Unit = {},
    onCancelUpdateDownload: () -> Unit = {},
    onInstallReadyUpdate: () -> Unit = {},
    onDismissUpdateBanner: (String) -> Unit = {},
    recentSearches: List<String> = emptyList(),
    cleanupSummary: CleanupSummary = CleanupSummary(),
    visualSearchBusy: Boolean = false,
    onCommitSearchHistory: (String) -> Unit = {},
    onRemoveRecentSearch: (String) -> Unit = {},
    onClearRecentSearches: () -> Unit = {},
    onFindSimilarByUri: (Uri) -> Unit = {},
    onFindSimilarByPhotoId: (Long) -> Unit = {},
    onFindPersonByUri: (Uri) -> Unit = {},
    onFindPersonByPhotoId: (Long) -> Unit = {},
    isPersonVisualSearchActive: Boolean = false,
    activePersonSearchPreview: Bitmap? = null,
    activePersonSearchStrict: Boolean = false,
    faceIndexedPhotoCount: Int = 0,
    onTogglePersonStrictMode: () -> Unit = {},
    onToggleSoloPersonOnly: () -> Unit = {},
    savedSearchShortcuts: List<SavedSearchShortcutEntity> = emptyList(),
    timelineYears: List<TimelineYearSummary> = emptyList(),
    selectedTimelineYear: Int? = null,
    selectedTimelineMonth: Int? = null,
    places: List<PlaceCountRow> = emptyList(),
    folders: List<FolderCountRow> = emptyList(),
    defaultShortcutTitle: String = "My Search",
    onVoiceSearchTranscript: (String) -> Unit = {},
    onSelectTimelineYear: (Int?) -> Unit = {},
    onSelectTimelineMonth: (Int, Int?) -> Unit = { _, _ -> },
    onSaveSearchShortcut: (String) -> Unit = {},
    onApplySearchShortcut: (SavedSearchShortcutEntity) -> Unit = {},
    onDeleteSearchShortcut: (SavedSearchShortcutEntity) -> Unit = {},
    onSelectCityFromSearch: (String) -> Unit = {},
    onSelectFolderFromSearch: (String) -> Unit = {},
    onSelectCategoryFromSearch: (PhotoCategory) -> Unit = {},
    topSceneTags: List<String> = emptyList(),
    onRemovePhotosFromPerson: (List<Long>, Long) -> Unit = { _, _ -> },
    onOpenCleanupMode: (String) -> Unit = {},
    onAutoSelectRedundantDuplicates: () -> Unit = {},
    lockedPhotoCount: Int = 0,
    hasVaultPin: Boolean = false,
    onOpenLockedVault: () -> Unit = {},
    onCloseLockedVault: () -> Unit = {},
    onSetPhotosLocked: (List<Long>, Boolean) -> Unit = { _, _ -> },
    onSetVaultPinAndOpen: (String) -> Unit = {},
    onVerifyVaultPinAndOpen: (String, (Boolean) -> Unit) -> Unit = { _, cb -> cb(false) },
    isExportingPdf: Boolean = false,
    onExportSelectedToPdf: (List<IndexedPhotoEntity>) -> Unit = {},
    onCreateSlideshowFromSelected: (List<IndexedPhotoEntity>) -> Unit = {},
    onCreateCollageFromSelected: (List<IndexedPhotoEntity>) -> Unit = {},
    isScanningBestShots: Boolean = false,
    bestShotReport: BestShotScanReport? = null,
    onRunBestShotScan: () -> Unit = {},
    onClearBestShotReport: () -> Unit = {},
    onRemoveFromBestShotReport: (List<Long>) -> Unit = {},
    onShowMessage: (String) -> Unit = {},
    totalFilteredCount: Int = photos.size,
    onLoadMorePhotos: () -> Unit = {}
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val focusManager = LocalFocusManager.current
    val coroutineScope = rememberCoroutineScope()
    var sortMenuExpanded by remember { mutableStateOf(false) }
    var searchFocused by remember { mutableStateOf(false) }
    var isSearchHubOpen by remember { mutableStateOf(false) }
    var showSaveShortcutDialog by remember { mutableStateOf(false) }
    var showCleanupSheet by remember { mutableStateOf(false) }
    var showBestShotCleaner by remember { mutableStateOf(false) }
    var showVaultPinDialog by remember { mutableStateOf(false) }
    var vaultPinError by remember { mutableStateOf<String?>(null) }
    var renameTarget by remember { mutableStateOf<com.example.data.local.FaceClusterEntity?>(null) }
    var reviewClusterId by remember { mutableStateOf<Long?>(null) }

    BackHandler(enabled = criteria.lockedVaultOnly) {
        onCloseLockedVault()
    }

    val activeVisibleClusters = remember(faceClusters) {
        faceClusters.filter { !it.isHidden }
    }
    val homeStripClusters = remember(activeVisibleClusters) {
        val recurring = activeVisibleClusters.filter {
            it.photoCount >= 2 || !it.isUnnamedPerson() || it.isPinned
        }
        if (recurring.isNotEmpty()) recurring else activeVisibleClusters
    }
    val matchingPeopleSuggestions = remember(activeVisibleClusters, criteria.searchQuery) {
        val q = criteria.searchQuery.trim().lowercase()
        if (q.isEmpty()) {
            emptyList()
        } else {
            val tokens = q.split(Regex("\\s+")).filter { it.isNotEmpty() }
            activeVisibleClusters.filter { cluster ->
                val name = cluster.displayName.lowercase()
                val contact = cluster.contactName?.lowercase().orEmpty()
                name.contains(q) || contact.contains(q) || tokens.any { token ->
                    token.length >= 2 && (name.contains(token) || contact.contains(token))
                }
            }.take(12)
        }
    }

    renameTarget?.let { target ->
        NamePersonDialog(
            cluster = target,
            allClusters = faceClusters,
            onSaveName = { newName -> onRenameCluster(target.id, newName) },
            onMergeIntoExisting = { targetId -> onMergeClusters(target.id, targetId) },
            onDismiss = { renameTarget = null }
        )
    }

    reviewClusterId?.let { targetClusterId ->
        val scopedCandidates = remember(borderlineCandidates, targetClusterId) {
            borderlineCandidates.filter { it.targetCluster.id == targetClusterId }
        }
        FaceMatchReviewDialog(
            candidates = scopedCandidates,
            onConfirmYes = onConfirmFaceMatch,
            onRejectNo = onRejectFaceMatch,
            onSkip = onSkipFaceCandidate,
            onDismiss = { reviewClusterId = null }
        )
    }

    val expandAccessLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        onRefreshPermissions()
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        onRefreshPermissions()
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 50)
    ) { uris ->
        if (uris.isNotEmpty()) onImportPickedPhotos(uris)
    }

    val similarReferencePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) onFindSimilarByUri(uri)
    }

    val personReferencePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) onFindPersonByUri(uri)
    }

    if (showCleanupSheet) {
        StorageCleanupBottomSheet(
            summary = cleanupSummary,
            onReviewDuplicates = { onOpenCleanupMode("DUPLICATES") },
            onAutoSelectRedundantDuplicates = onAutoSelectRedundantDuplicates,
            onReviewLargeFiles = { onOpenCleanupMode("LARGE") },
            onReviewScreenshots = { onOpenCleanupMode("SCREENSHOTS") },
            onReviewOldScreenshots = { onOpenCleanupMode("OLD_SCREENSHOTS") },
            onReviewWhatsappMedia = { onOpenCleanupMode("WHATSAPP") },
            onOpenBestShotCleaner = {
                showBestShotCleaner = true
                onRunBestShotScan()
            },
            onDismiss = { showCleanupSheet = false }
        )
    }

    val deviceVaultUnlockLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            onOpenLockedVault()
        } else {
            onShowMessage("Unlock cancelled")
        }
    }

    fun requestUnlockPrivateVault() {
        if (criteria.lockedVaultOnly) {
            onCloseLockedVault()
            return
        }
        val sysIntent = createDeviceVaultUnlockIntent(context)
        if (sysIntent != null) {
            try {
                deviceVaultUnlockLauncher.launch(sysIntent)
            } catch (_: Throwable) {
                vaultPinError = null
                showVaultPinDialog = true
            }
        } else {
            vaultPinError = null
            showVaultPinDialog = true
        }
    }

    if (showVaultPinDialog) {
        VaultPinDialog(
            hasExistingPin = hasVaultPin,
            errorText = vaultPinError,
            onDismiss = {
                showVaultPinDialog = false
                vaultPinError = null
            },
            onSubmitPin = { entered ->
                if (!hasVaultPin) {
                    onSetVaultPinAndOpen(entered)
                    showVaultPinDialog = false
                    vaultPinError = null
                } else {
                    onVerifyVaultPinAndOpen(entered) { ok ->
                        if (ok) {
                            showVaultPinDialog = false
                            vaultPinError = null
                        } else {
                            vaultPinError = "Incorrect PIN. Try again."
                        }
                    }
                }
            }
        )
    }

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Throwable) {
            }
            onAddCustomFolder(uri)
        }
    }

    var pendingDeleteIds by remember { mutableStateOf<List<Long>>(emptyList()) }
    val deleteRequestLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && pendingDeleteIds.isNotEmpty()) {
            onDeleteSelectedFromIndex(pendingDeleteIds)
            onRemoveFromBestShotReport(pendingDeleteIds)
        }
        pendingDeleteIds = emptyList()
    }

    val voiceSearchLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val matches = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            val spoken = matches?.firstOrNull()?.trim()
            if (!spoken.isNullOrBlank()) {
                isSearchHubOpen = false
                onVoiceSearchTranscript(spoken)
            }
        }
    }

    fun launchOfflineFriendlyVoiceSearch() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "hi-IN")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Bol kar khojein (e.g. 'A and B', '2024 bills')…")
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }
        try {
            voiceSearchLauncher.launch(intent)
        } catch (_: Throwable) {
            onShowMessage("Voice input service not available on this device")
        }
    }

    if (showSaveShortcutDialog) {
        SaveSearchShortcutDialog(
            defaultTitle = defaultShortcutTitle,
            onConfirmSave = onSaveSearchShortcut,
            onDismiss = { showSaveShortcutDialog = false }
        )
    }

    Box(modifier = Modifier.fillMaxSize()) {
    Column(modifier = Modifier.fillMaxSize()) {
        // Multi-Select Contextual Top Bar OR Sticky Search Bar
        if (selectedIds.isNotEmpty()) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onClearSelection) {
                        Icon(Icons.Filled.Close, contentDescription = "Cancel selection")
                    }
                    Text(
                        text = "${selectedIds.size} selected",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f)
                    )
                    if (criteria.selectedClusterIds.size == 1 && criteria.excludedClusterIds.isEmpty()) {
                        val activeClusterId = criteria.selectedClusterIds.first()
                        IconButton(
                            onClick = {
                                onRemovePhotosFromPerson(selectedIds.toList(), activeClusterId)
                            },
                            modifier = Modifier.testTag("batch_not_this_person_button")
                        ) {
                            Icon(Icons.Filled.PersonRemove, contentDescription = "Not this person")
                        }
                    }
                    if (selectedIds.size == 1) {
                        val singleId = selectedIds.first()
                        IconButton(
                            onClick = {
                                onClearSelection()
                                onFindPersonByPhotoId(singleId)
                            },
                            modifier = Modifier.testTag("batch_find_person_button")
                        ) {
                            Icon(Icons.Filled.Face, contentDescription = "Find all photos of this person")
                        }
                        IconButton(
                            onClick = {
                                onClearSelection()
                                onFindSimilarByPhotoId(singleId)
                            },
                            modifier = Modifier.testTag("batch_find_similar_button")
                        ) {
                            Icon(Icons.Filled.FilterNone, contentDescription = "Find similar photos")
                        }
                    }
                    if (selectedIds.size >= 2) {
                        IconButton(
                            onClick = {
                                val selectedList = photos.filter { it.id in selectedIds }
                                if (selectedList.size >= 2) {
                                    onCreateCollageFromSelected(selectedList)
                                }
                            },
                            modifier = Modifier.testTag("batch_make_collage_button")
                        ) {
                            Icon(Icons.Filled.GridView, contentDescription = "Create HD collage from selected photos")
                        }
                    }
                    IconButton(
                        onClick = {
                            val selectedList = photos.filter { it.id in selectedIds }
                            if (selectedList.isNotEmpty()) {
                                onCreateSlideshowFromSelected(selectedList)
                            }
                        },
                        modifier = Modifier.testTag("batch_make_slideshow_button")
                    ) {
                        Icon(Icons.Filled.MovieCreation, contentDescription = "Make slideshow video from selected photos")
                    }
                    IconButton(
                        onClick = {
                            val selectedList = photos.filter { it.id in selectedIds }
                            if (selectedList.isNotEmpty()) {
                                onExportSelectedToPdf(selectedList)
                            }
                        },
                        enabled = !isExportingPdf,
                        modifier = Modifier.testTag("batch_export_pdf_button")
                    ) {
                        if (isExportingPdf) {
                            CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                        } else {
                            Icon(Icons.Filled.PictureAsPdf, contentDescription = "Export selected photos as PDF")
                        }
                    }
                    IconButton(
                        onClick = {
                            onSetPhotosLocked(selectedIds.toList(), !criteria.lockedVaultOnly)
                        },
                        modifier = Modifier.testTag("batch_lock_vault_button")
                    ) {
                        Icon(
                            imageVector = if (criteria.lockedVaultOnly) Icons.Filled.LockOpen else Icons.Filled.Lock,
                            contentDescription = if (criteria.lockedVaultOnly) "Unlock from Private Vault" else "Lock in Private Vault"
                        )
                    }
                    IconButton(
                        onClick = {
                            val uris = photos.filter { it.id in selectedIds }.map { Uri.parse(it.contentUri) }
                            MediaActionHelper.shareMultiplePhotos(context, uris)
                        },
                        modifier = Modifier.testTag("batch_share_button")
                    ) {
                        Icon(Icons.Filled.Share, contentDescription = stringResource(R.string.cd_share))
                    }
                    IconButton(
                        onClick = {
                            val targets = photos.filter { it.id in selectedIds }
                            val ids = targets.map { it.id }
                            val uris = targets.map { Uri.parse(it.contentUri) }
                            val pending = MediaActionHelper.tryDeleteMediaStoreUris(context, uris)
                            if (pending != null) {
                                pendingDeleteIds = ids
                                deleteRequestLauncher.launch(IntentSenderRequest.Builder(pending.intentSender).build())
                            } else {
                                onDeleteSelectedFromIndex(ids)
                            }
                        },
                        modifier = Modifier.testTag("batch_delete_button")
                    ) {
                        Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.cd_delete))
                    }
                }
            }
        } else {
            // Compact Flagship Pill Search Bar + Filter Pills (only these stay pinned)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp, bottom = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp)
                ) {
                    // Clean borderless pill search bar — tap opens Smart Search Hub + 1-tap Voice & Camera
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .clickable { isSearchHubOpen = true }
                            .testTag("home_search_pill")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(start = 14.dp, end = 2.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Search,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                            Box(
                                modifier = Modifier.weight(1f),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                Text(
                                    text = criteria.searchQuery.ifEmpty { stringResource(R.string.search_placeholder) },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (criteria.searchQuery.isEmpty()) {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.testTag("home_search_input")
                                )
                            }
                            if (criteria.searchQuery.isNotEmpty()) {
                                IconButton(
                                    onClick = { onSearchQueryChange("") },
                                    modifier = Modifier
                                        .size(40.dp)
                                        .testTag("clear_search_button")
                                ) {
                                    Icon(
                                        Icons.Filled.Close,
                                        contentDescription = stringResource(R.string.cd_clear_search),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            IconButton(
                                onClick = { launchOfflineFriendlyVoiceSearch() },
                                modifier = Modifier
                                    .size(42.dp)
                                    .testTag("home_voice_search_button")
                            ) {
                                Icon(
                                    Icons.Filled.Mic,
                                    contentDescription = "Voice search in Hindi or English",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            IconButton(
                                onClick = onOpenCameraSearch,
                                modifier = Modifier
                                    .size(42.dp)
                                    .testTag("camera_search_button")
                            ) {
                                Icon(
                                    Icons.Filled.CameraAlt,
                                    contentDescription = stringResource(R.string.cd_camera_search),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }

                    val activeFilterCount = criteria.activeFilterCount()
                    Surface(
                        shape = CircleShape,
                        color = if (activeFilterCount > 0) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        }
                    ) {
                        IconButton(
                            onClick = onOpenFilterSheet,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("open_filters_button")
                        ) {
                            BadgedBox(
                                badge = {
                                    if (activeFilterCount > 0) {
                                        Badge(containerColor = MaterialTheme.colorScheme.primary) {
                                            Text(activeFilterCount.toString())
                                        }
                                    }
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Tune,
                                    contentDescription = stringResource(R.string.cd_advanced_filters),
                                    tint = if (activeFilterCount > 0) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }

                    IconButton(
                        onClick = onOpenSettings,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("home_settings_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Settings,
                            contentDescription = stringResource(R.string.cd_settings),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                // Clean borderless horizontal filter pills + Find Person, Find Similar & Cleanup tools
                // Hidden during focused Person-by-Photo search so ONLY that person's photos dominate the screen
                val showFocusedPersonResult = isPersonVisualSearchActive && criteria.visualMatchedPhotoIds != null
                if (!showFocusedPersonResult) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    item(key = "find_person_by_photo_action") {
                        FilterChip(
                            selected = isPersonVisualSearchActive,
                            onClick = {
                                if (!visualSearchBusy) {
                                    personReferencePicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                }
                            },
                            leadingIcon = {
                                if (visualSearchBusy) {
                                    CircularProgressIndicator(
                                        strokeWidth = 1.8.dp,
                                        modifier = Modifier.size(14.dp)
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Filled.Face,
                                        contentDescription = null,
                                        modifier = Modifier.size(15.dp)
                                    )
                                }
                            },
                            label = {
                                Text(
                                    text = if (visualSearchBusy) "Finding…" else "Find Person",
                                    style = MaterialTheme.typography.labelMedium
                                )
                            },
                            shape = RoundedCornerShape(999.dp),
                            border = null,
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.78f),
                                labelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                iconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                selectedContainerColor = MaterialTheme.colorScheme.primary,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            modifier = Modifier.testTag("quick_chip_find_person")
                        )
                    }

                    item(key = "find_similar_action") {
                        FilterChip(
                            selected = criteria.visualMatchedPhotoIds != null && !isPersonVisualSearchActive,
                            onClick = {
                                if (!visualSearchBusy) {
                                    similarReferencePicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                }
                            },
                            leadingIcon = {
                                if (visualSearchBusy) {
                                    CircularProgressIndicator(
                                        strokeWidth = 1.8.dp,
                                        modifier = Modifier.size(14.dp)
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Filled.FilterNone,
                                        contentDescription = null,
                                        modifier = Modifier.size(15.dp)
                                    )
                                }
                            },
                            label = {
                                Text(
                                    text = if (visualSearchBusy) "Matching…" else "Find Similar",
                                    style = MaterialTheme.typography.labelMedium
                                )
                            },
                            shape = RoundedCornerShape(999.dp),
                            border = null,
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                                labelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                iconColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                            ),
                            modifier = Modifier.testTag("quick_chip_find_similar")
                        )
                    }

                    items(QuickChips, key = { it.key }) { chip ->
                        val isSelected = when (chip.key) {
                            "ALL" -> criteria.activeFilterCount() == 0
                            "FAVORITES" -> criteria.favoritesOnly
                            "FACES" -> criteria.faceFilterMode == FaceFilterMode.ANY_FACE
                            "HANDWRITTEN" -> PhotoCategory.HANDWRITTEN_PAPER in criteria.categories
                            "TYPED" -> PhotoCategory.TYPED_DOCUMENT in criteria.categories
                            "SCREENSHOTS" -> PhotoCategory.SCREENSHOT in criteria.categories
                            "PLACES" -> criteria.locationFilterMode == LocationFilterMode.HAS_LOCATION
                            "LARGE" -> criteria.onlyLargeOrDuplicates || criteria.onlyExactDuplicates
                            "WHATSAPP" -> criteria.folders.any { it.equals("WhatsApp", ignoreCase = true) }
                            else -> false
                        }
                        FilterChip(
                            selected = isSelected,
                            onClick = { onToggleQuickFilter(chip.key) },
                            leadingIcon = if (chip.key == "FAVORITES") {
                                {
                                    Icon(
                                        imageVector = Icons.Filled.Favorite,
                                        contentDescription = null,
                                        tint = if (isSelected) Color(0xFFFF5A79) else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            } else null,
                            label = {
                                Text(
                                    text = chip.label,
                                    style = MaterialTheme.typography.labelMedium
                                )
                            },
                            shape = RoundedCornerShape(999.dp),
                            border = null,
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
                                labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                            ),
                            modifier = Modifier.testTag("quick_chip_${chip.key.lowercase()}")
                        )
                    }

                    item(key = "vault_action") {
                        FilterChip(
                            selected = criteria.lockedVaultOnly,
                            onClick = { requestUnlockPrivateVault() },
                            leadingIcon = {
                                Icon(
                                    imageVector = if (criteria.lockedVaultOnly) Icons.Filled.LockOpen else Icons.Filled.Lock,
                                    contentDescription = null,
                                    modifier = Modifier.size(15.dp)
                                )
                            },
                            label = {
                                Text(
                                    text = if (lockedPhotoCount > 0) "Vault ($lockedPhotoCount)" else "Vault",
                                    style = MaterialTheme.typography.labelMedium
                                )
                            },
                            shape = RoundedCornerShape(999.dp),
                            border = null,
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
                                labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                            ),
                            modifier = Modifier.testTag("quick_chip_vault")
                        )
                    }

                    item(key = "cleanup_action") {
                        FilterChip(
                            selected = criteria.onlyExactDuplicates,
                            onClick = { showCleanupSheet = true },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Filled.CleaningServices,
                                    contentDescription = null,
                                    modifier = Modifier.size(15.dp)
                                )
                            },
                            label = {
                                Text(
                                    text = "Clean Up",
                                    style = MaterialTheme.typography.labelMedium
                                )
                            },
                            shape = RoundedCornerShape(999.dp),
                            border = null,
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
                                labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                            ),
                            modifier = Modifier.testTag("quick_chip_cleanup")
                        )
                    }
                }
                }

                // Active Private Locked Vault Header Banner
                if (criteria.lockedVaultOnly) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.85f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp)
                            .testTag("private_vault_banner")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.LockOpen,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.size(20.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Private Vault Unlocked",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer
                                )
                                Text(
                                    text = "Long-press photos to unlock or export PDF · Hidden from gallery & search",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f)
                                )
                            }
                            FilledTonalButton(
                                onClick = onCloseLockedVault,
                                shape = RoundedCornerShape(999.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                modifier = Modifier.testTag("lock_vault_exit_button")
                            ) {
                                Icon(Icons.Filled.Lock, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Lock", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }

                // Recent Searches Row (shown smoothly when search field is focused and empty)
                if (searchFocused && criteria.searchQuery.isBlank() && recentSearches.isNotEmpty()) {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        items(recentSearches, key = { "recent_$it" }) { recent ->
                            InputChip(
                                selected = false,
                                onClick = {
                                    onSearchQueryChange(recent)
                                    onCommitSearchHistory(recent)
                                    focusManager.clearFocus()
                                },
                                shape = RoundedCornerShape(999.dp),
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Filled.History,
                                        contentDescription = null,
                                        modifier = Modifier.size(15.dp)
                                    )
                                },
                                label = { Text(recent, style = MaterialTheme.typography.labelMedium) },
                                trailingIcon = {
                                    Icon(
                                        imageVector = Icons.Filled.Close,
                                        contentDescription = "Remove recent search",
                                        modifier = Modifier
                                            .size(14.dp)
                                            .combinedClickable(onClick = { onRemoveRecentSearch(recent) })
                                    )
                                }
                            )
                        }
                        item(key = "clear_recent_searches") {
                            androidx.compose.material3.TextButton(
                                onClick = onClearRecentSearches,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                            ) {
                                Text("Clear", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }

                // Auto-Recognized Offline AI Scene Chips (shown when search field is focused and empty)
                if (searchFocused && criteria.searchQuery.isBlank() && topSceneTags.isNotEmpty()) {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.testTag("home_ai_scene_suggestions_row")
                    ) {
                        items(topSceneTags, key = { "scene_$it" }) { tag ->
                            InputChip(
                                selected = false,
                                onClick = {
                                    onSearchQueryChange(tag)
                                    onCommitSearchHistory(tag)
                                    focusManager.clearFocus()
                                },
                                shape = RoundedCornerShape(999.dp),
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Filled.AutoAwesome,
                                        contentDescription = null,
                                        modifier = Modifier.size(14.dp)
                                    )
                                },
                                label = { Text(tag, style = MaterialTheme.typography.labelMedium) },
                                modifier = Modifier.testTag("scene_chip_${tag.lowercase().replace(' ', '_')}")
                            )
                        }
                    }
                }

                // Focused Selected-Person Search Result Card OR Generic Visual Search Pill
                if (showFocusedPersonResult) {
                    val displayedMatchCount = maxOf(photos.size, totalFilteredCount)
                    val stillScanning = indexingProgress.isRunning && faceIndexedPhotoCount < totalPhotoCount
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 2.dp,
                        border = BorderStroke(
                            1.dp,
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp)
                            .testTag("selected_person_search_banner")
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                val safeBitmap = activePersonSearchPreview?.takeIf { !it.isRecycled }
                                if (safeBitmap != null) {
                                    Image(
                                        bitmap = safeBitmap.asImageBitmap(),
                                        contentDescription = "Selected person face",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(48.dp)
                                            .clip(CircleShape)
                                            .border(2.dp, MaterialTheme.colorScheme.primary, CircleShape)
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .size(48.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.primaryContainer),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Face,
                                            contentDescription = "Selected person",
                                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                            modifier = Modifier.size(26.dp)
                                        )
                                    }
                                }

                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = criteria.visualMatchLabel ?: "Selected Person · $displayedMatchCount",
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val subText = buildString {
                                        if (criteria.onlySingleFace) {
                                            append("Solo photos only · $displayedMatchCount shown")
                                        } else {
                                            append("Showing only this person's photos")
                                        }
                                        if (stillScanning) {
                                            append(" · Scanning $faceIndexedPhotoCount/$totalPhotoCount…")
                                        }
                                    }
                                    Text(
                                        text = subText,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (stillScanning) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                IconButton(
                                    onClick = onClearVisualSearch,
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("clear_person_search_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Close,
                                        contentDescription = "Exit person search",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                item(key = "strict_mode_toggle") {
                                    FilterChip(
                                        selected = activePersonSearchStrict,
                                        onClick = onTogglePersonStrictMode,
                                        shape = RoundedCornerShape(999.dp),
                                        leadingIcon = {
                                            Icon(
                                                imageVector = Icons.Filled.VerifiedUser,
                                                contentDescription = null,
                                                modifier = Modifier.size(15.dp)
                                            )
                                        },
                                        label = {
                                            Text(
                                                text = if (activePersonSearchStrict) "Strict Match On" else "Strict Match",
                                                style = MaterialTheme.typography.labelMedium
                                            )
                                        },
                                        modifier = Modifier.testTag("person_search_strict_chip")
                                    )
                                }
                                item(key = "solo_only_toggle") {
                                    FilterChip(
                                        selected = criteria.onlySingleFace,
                                        onClick = onToggleSoloPersonOnly,
                                        shape = RoundedCornerShape(999.dp),
                                        leadingIcon = {
                                            Icon(
                                                imageVector = Icons.Filled.Person,
                                                contentDescription = null,
                                                modifier = Modifier.size(15.dp)
                                            )
                                        },
                                        label = {
                                            Text(
                                                text = "Solo Only",
                                                style = MaterialTheme.typography.labelMedium
                                            )
                                        },
                                        modifier = Modifier.testTag("person_search_solo_chip")
                                    )
                                }
                                item(key = "pick_another_person") {
                                    FilterChip(
                                        selected = false,
                                        onClick = {
                                            if (!visualSearchBusy) {
                                                personReferencePicker.launch(
                                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                                )
                                            }
                                        },
                                        shape = RoundedCornerShape(999.dp),
                                        leadingIcon = {
                                            Icon(
                                                imageVector = Icons.Filled.PhotoLibrary,
                                                contentDescription = null,
                                                modifier = Modifier.size(15.dp)
                                            )
                                        },
                                        label = {
                                            Text(
                                                text = "Pick Another",
                                                style = MaterialTheme.typography.labelMedium
                                            )
                                        },
                                        modifier = Modifier.testTag("person_search_pick_another_chip")
                                    )
                                }
                            }
                        }
                    }
                } else if (criteria.visualMatchLabel != null) {
                    Box(modifier = Modifier.padding(horizontal = 14.dp)) {
                        InputChip(
                            selected = true,
                            onClick = onClearVisualSearch,
                            shape = RoundedCornerShape(999.dp),
                            label = { Text(criteria.visualMatchLabel) },
                            trailingIcon = {
                                Icon(Icons.Filled.Close, contentDescription = "Clear visual search", modifier = Modifier.size(16.dp))
                            }
                        )
                    }
                }
            }
        }

        // Active Recognized People Filter Banner (when filtering by specific people via People tab)
        val hasActiveFaceBanner = !isPersonVisualSearchActive && (
            criteria.selectedClusterIds.isNotEmpty() ||
                criteria.excludedClusterIds.isNotEmpty() ||
                criteria.hasFaceQualityFilters()
            )

        if (hasActiveFaceBanner && selectedIds.isEmpty()) {
            val activePeople = faceClusters.filter { it.id in criteria.selectedClusterIds }
            val excludedPeople = faceClusters.filter { it.id in criteria.excludedClusterIds }
            val singlePerson = if (activePeople.size == 1 && excludedPeople.isEmpty()) activePeople.first() else null
            val singlePersonCandidates = remember(borderlineCandidates, singlePerson?.id) {
                if (singlePerson == null) emptyList()
                else borderlineCandidates.filter { it.targetCluster.id == singlePerson.id }
            }
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 4.dp)
                    .testTag("active_people_filter_banner")
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (activePeople.isNotEmpty()) {
                            Row(horizontalArrangement = Arrangement.spacedBy((-8).dp)) {
                                activePeople.take(3).forEach { person ->
                                    PersonFaceAvatar(
                                        cluster = person,
                                        size = 34.dp,
                                        borderColor = MaterialTheme.colorScheme.background,
                                        borderWidth = 1.5.dp
                                    )
                                }
                            }
                        } else {
                            Icon(
                                imageVector = Icons.Filled.Face,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            val titleParts = buildList {
                                if (activePeople.isNotEmpty()) {
                                    add(activePeople.joinToString(" & ") { it.displayName })
                                }
                                if (excludedPeople.isNotEmpty()) {
                                    add("Without ${excludedPeople.joinToString(", ") { it.displayName }}")
                                }
                                if (isEmpty() && criteria.faceFilterMode != null) {
                                    add(criteria.faceFilterMode.label)
                                } else if (isEmpty()) {
                                    add("People filter")
                                }
                            }
                            Text(
                                text = titleParts.joinToString(" · "),
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val subParts = buildList {
                                val displayedCount = maxOf(photos.size, totalFilteredCount)
                                add("$displayedCount photo${if (displayedCount == 1) "" else "s"}")
                                if (criteria.selectedClusterIds.size > 1) {
                                    add(if (criteria.peopleMatchAll) "Together" else "Any")
                                }
                                if (criteria.smilingOnly) add("Smiling")
                                if (criteria.eyesOpenOnly) add("Eyes open")
                                if (criteria.frontFacingOnly) add("Front-facing")
                                if (criteria.closeUpOnly) add("Close-up")
                            }
                            if (subParts.isNotEmpty()) {
                                Text(
                                    text = subParts.joinToString(" · "),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        if (singlePerson != null) {
                            if (singlePerson.isUnnamedPerson()) {
                                FilledTonalButton(
                                    onClick = { renameTarget = singlePerson },
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                    modifier = Modifier.testTag("active_person_add_name_button")
                                ) {
                                    Text("Add name", style = MaterialTheme.typography.labelMedium)
                                }
                            } else {
                                IconButton(
                                    onClick = { renameTarget = singlePerson },
                                    modifier = Modifier
                                        .size(36.dp)
                                        .testTag("active_person_edit_name_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Edit,
                                        contentDescription = "Edit person name",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                        IconButton(
                            onClick = onClearPeopleFilter,
                            modifier = Modifier
                                .size(36.dp)
                                .testTag("clear_people_filter_button")
                        ) {
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = "Clear face filter",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (criteria.selectedClusterIds.size > 1) {
                            item {
                                FilterChip(
                                    selected = criteria.peopleMatchAll,
                                    onClick = onTogglePeopleMatchMode,
                                    shape = RoundedCornerShape(999.dp),
                                    label = { Text(if (criteria.peopleMatchAll) "Together" else "Any") }
                                )
                            }
                        } else if (singlePerson != null && singlePersonCandidates.isNotEmpty()) {
                            item {
                                FilterChip(
                                    selected = false,
                                    onClick = { reviewClusterId = singlePerson.id },
                                    shape = RoundedCornerShape(999.dp),
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Filled.AutoAwesome,
                                            contentDescription = null,
                                            modifier = Modifier.size(15.dp)
                                        )
                                    },
                                    label = { Text("Check ${singlePersonCandidates.size} uncertain") },
                                    modifier = Modifier.testTag("active_person_confirm_matches_chip")
                                )
                            }
                        }
                        item {
                            FilterChip(
                                selected = criteria.onlySingleFace,
                                onClick = onToggleSoloPersonOnly,
                                shape = RoundedCornerShape(999.dp),
                                label = { Text("Solo only") },
                                modifier = Modifier.testTag("active_person_solo_only_chip")
                            )
                        }
                        item {
                            FilterChip(
                                selected = criteria.smilingOnly,
                                onClick = onToggleSmilingFilter,
                                shape = RoundedCornerShape(999.dp),
                                label = { Text("Smiling") }
                            )
                        }
                        item {
                            FilterChip(
                                selected = criteria.eyesOpenOnly,
                                onClick = onToggleEyesOpenFilter,
                                shape = RoundedCornerShape(999.dp),
                                label = { Text("Eyes open") }
                            )
                        }
                        item {
                            FilterChip(
                                selected = criteria.closeUpOnly,
                                onClick = onToggleCloseUpFilter,
                                shape = RoundedCornerShape(999.dp),
                                label = { Text("Close-up") }
                            )
                        }
                    }
                }
            }
        }

        // Banners (slim & unobtrusive)
        if (availableUpdate != null) {
            UpdateAvailableBanner(
                release = availableUpdate,
                downloadState = updateDownloadState,
                onDownloadClick = { onDownloadAndInstallUpdate(availableUpdate) },
                onCancelDownloadClick = onCancelUpdateDownload,
                onInstallReadyClick = onInstallReadyUpdate,
                onDismissClick = { onDismissUpdateBanner(availableUpdate.tagName) },
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)
            )
        }

        if (permissions.photoAccess == PhotoAccessLevel.LIMITED) {
            PartialAccessBanner(
                onExpandAccess = { expandAccessLauncher.launch(PermissionManager.photoPermissionsForCurrentApi()) },
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)
            )
        }

        IndexingProgressBanner(
            progress = indexingProgress,
            onPause = onPauseIndexing,
            onResume = onResumeIndexing,
            hasNotificationPermission = permissions.hasNotifications,
            onRequestNotificationPermission = PermissionManager.notificationPermissionIfNeeded()?.let { perm ->
                { notificationPermissionLauncher.launch(perm) }
            },
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)
        )

        // Saved 1-Tap Shortcuts compact pinned strip (visible when user has saved shortcuts)
        val isFocusedPersonMode = isPersonVisualSearchActive && criteria.visualMatchedPhotoIds != null
        if (savedSearchShortcuts.isNotEmpty() && !isFocusedPersonMode && selectedIds.isEmpty() && !criteria.hasAnyActiveFilters()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.testTag("home_saved_shortcuts_strip")
            ) {
                items(savedSearchShortcuts, key = { "home_sc_${it.id}" }) { sc ->
                    InputChip(
                        selected = false,
                        onClick = { onApplySearchShortcut(sc) },
                        shape = RoundedCornerShape(999.dp),
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Filled.Bookmark,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(15.dp)
                            )
                        },
                        label = { Text(sc.title, style = MaterialTheme.typography.labelMedium) },
                        modifier = Modifier.testTag("home_shortcut_chip_${sc.id}")
                    )
                }
            }
        }

        // Fast 2-tap Year -> Month Timeline Jump Bar (instant navigation across 35,000+ photos)
        if (timelineYears.isNotEmpty() && !isFocusedPersonMode && selectedIds.isEmpty()) {
            TimelineJumpBar(
                years = timelineYears,
                selectedYear = selectedTimelineYear,
                selectedMonth = selectedTimelineMonth,
                onSelectYear = onSelectTimelineYear,
                onSelectMonth = onSelectTimelineMonth,
                modifier = Modifier.padding(vertical = 2.dp)
            )
        }

        // Photo Grid (with naturally scrolling People strip & clean count/sort bar) or Empty State
        if (photos.isEmpty()) {
            if (matchingPeopleSuggestions.isNotEmpty()) {
                PeopleSearchStrip(
                    clusters = matchingPeopleSuggestions,
                    totalDistinctPeople = activeVisibleClusters.size,
                    isSearchSuggestionMode = true,
                    selectedClusterIds = criteria.selectedClusterIds,
                    onSelectPerson = { onSelectPersonCluster(it.id) },
                    onNamePerson = { renameTarget = it },
                    onOpenPeopleHub = onOpenPeopleTab,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                )
            }
            EmptyGalleryState(
                hasActiveFilters = criteria.hasAnyActiveFilters(),
                canScanGallery = permissions.canScanGallery,
                totalPhotoCount = totalPhotoCount,
                onClearFilters = onClearAllFilters,
                onGrantGallery = { expandAccessLauncher.launch(PermissionManager.photoPermissionsForCurrentApi()) },
                onStartSync = onStartSync,
                onPickPhotos = {
                    photoPickerLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                },
                onAddFolder = { folderPickerLauncher.launch(null) }
            )
        } else {
            val showPeopleStripInGrid = matchingPeopleSuggestions.isNotEmpty() || (
                criteria.searchQuery.isBlank() &&
                    activeVisibleClusters.isNotEmpty() &&
                    criteria.selectedClusterIds.isEmpty() &&
                    criteria.excludedClusterIds.isEmpty() &&
                    criteria.visualMatchedPhotoIds == null
                )

            val useDateTimeline = (criteria.sortBy == PhotoSortOption.DATE_DESC || criteria.sortBy == PhotoSortOption.DATE_ASC) &&
                criteria.visualMatchedPhotoIds == null
            val timelineSections = remember(photos, useDateTimeline) {
                if (useDateTimeline) groupPhotosByTimeline(photos) else emptyList()
            }
            val gridState = rememberLazyGridState()
            LaunchedEffect(
                criteria.selectedClusterIds,
                criteria.excludedClusterIds,
                criteria.categories,
                criteria.visualMatchedPhotoIds
            ) {
                gridState.scrollToItem(0)
            }
            var isFastScrubbing by remember { mutableStateOf(false) }
            var scrubTrackHeightPx by remember { mutableStateOf(1f) }
            val monthShortFmt = remember { SimpleDateFormat("MMM yyyy", Locale.getDefault()) }

            val currentScrollBubbleLabel by remember(photos, gridState) {
                derivedStateOf {
                    if (photos.isEmpty()) "" else {
                        val approxIdx = gridState.firstVisibleItemIndex.coerceIn(0, photos.lastIndex)
                        val p = photos[approxIdx]
                        val ts = if (p.createdAt > 0L) p.createdAt else p.modifiedAt
                        monthShortFmt.format(Date(ts))
                    }
                }
            }
            val scrollProgress by remember(photos, timelineSections, gridState) {
                derivedStateOf {
                    val totalItems = (photos.size + timelineSections.size + 2).coerceAtLeast(1)
                    (gridState.firstVisibleItemIndex.toFloat() / totalItems.toFloat()).coerceIn(0f, 1f)
                }
            }

            // Smooth windowed pagination: automatically loads next 600 photos as user approaches end
            val shouldLoadMore by remember(gridState, photos.size, totalFilteredCount) {
                derivedStateOf {
                    val layoutInfo = gridState.layoutInfo
                    val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                    val totalGridItems = layoutInfo.totalItemsCount
                    totalGridItems > 0 &&
                        lastVisible >= totalGridItems - 36 &&
                        photos.size < totalFilteredCount
                }
            }
            LaunchedEffect(shouldLoadMore) {
                if (shouldLoadMore) {
                    onLoadMorePhotos()
                }
            }

            BoxWithConstraints(modifier = Modifier.weight(1f)) {
                val columns = when {
                    maxWidth >= 840.dp -> 5
                    maxWidth >= 600.dp -> 4
                    else -> 3
                }
                val showSizeBadge = criteria.sortBy == PhotoSortOption.SIZE_DESC ||
                    criteria.sortBy == PhotoSortOption.SIZE_ASC ||
                    criteria.onlyLargeOrDuplicates ||
                    criteria.onlyExactDuplicates

                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Fixed(columns),
                    contentPadding = PaddingValues(horizontal = 2.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("photo_gallery_grid")
                ) {
                    // People face strip scrolls naturally with the gallery so photos dominate the screen
                    if (showPeopleStripInGrid && selectedIds.isEmpty()) {
                        item(key = "people_strip_header", span = { GridItemSpan(maxLineSpan) }) {
                            PeopleSearchStrip(
                                clusters = if (matchingPeopleSuggestions.isNotEmpty()) {
                                    matchingPeopleSuggestions
                                } else {
                                    homeStripClusters.take(16)
                                },
                                totalDistinctPeople = homeStripClusters.size,
                                isSearchSuggestionMode = matchingPeopleSuggestions.isNotEmpty(),
                                selectedClusterIds = criteria.selectedClusterIds,
                                onSelectPerson = { onSelectPersonCluster(it.id) },
                                onNamePerson = { renameTarget = it },
                                onOpenPeopleHub = onOpenPeopleTab,
                                modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 8.dp)
                            )
                        }
                    }

                    // Quiet single-line library count & sort control
                    item(key = "status_sort_header", span = { GridItemSpan(maxLineSpan) }) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            val countText = if (criteria.hasAnyActiveFilters()) {
                                "${maxOf(photos.size, totalFilteredCount)} matching"
                            } else {
                                "$totalPhotoCount photos"
                            }
                            Text(
                                text = countText,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (criteria.hasAnyActiveFilters() && criteria.visualMatchedPhotoIds == null) {
                                    androidx.compose.material3.TextButton(
                                        onClick = { showSaveShortcutDialog = true },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                        modifier = Modifier.testTag("save_search_shortcut_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.BookmarkAdd,
                                            contentDescription = "Save search shortcut",
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text("Save", style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                                if (criteria.hasAnyActiveFilters()) {
                                    androidx.compose.material3.TextButton(
                                        onClick = onClearAllFilters,
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                                    ) {
                                        Text("Reset", style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                                Box {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .combinedClickable(onClick = { sortMenuExpanded = true })
                                            .padding(horizontal = 8.dp, vertical = 6.dp)
                                            .testTag("sort_dropdown_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.Sort,
                                            contentDescription = "Sort order",
                                            modifier = Modifier.size(15.dp),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            text = criteria.sortBy.label,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    DropdownMenu(
                                        expanded = sortMenuExpanded,
                                        onDismissRequest = { sortMenuExpanded = false }
                                    ) {
                                        PhotoSortOption.entries.forEach { opt ->
                                            DropdownMenuItem(
                                                text = { Text(opt.label) },
                                                onClick = {
                                                    onSortChange(opt)
                                                    sortMenuExpanded = false
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (useDateTimeline && timelineSections.isNotEmpty()) {
                        timelineSections.forEach { section ->
                            item(key = section.key, span = { GridItemSpan(maxLineSpan) }) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = section.label,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "${section.photos.size}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            items(section.photos, key = { it.id }) { photo ->
                                val isSelected = photo.id in selectedIds
                                PhotoGridCell(
                                    photo = photo,
                                    isSelected = isSelected,
                                    showSizeBadge = showSizeBadge,
                                    onClick = {
                                        if (selectedIds.isNotEmpty()) {
                                            onToggleSelect(photo.id)
                                        } else {
                                            onPhotoClick(photo.id)
                                        }
                                    },
                                    onLongClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        onToggleSelect(photo.id)
                                    }
                                )
                            }
                        }
                    } else {
                        items(photos, key = { it.id }) { photo ->
                            val isSelected = photo.id in selectedIds
                            PhotoGridCell(
                                photo = photo,
                                isSelected = isSelected,
                                showSizeBadge = showSizeBadge,
                                onClick = {
                                    if (selectedIds.isNotEmpty()) {
                                        onToggleSelect(photo.id)
                                    } else {
                                        onPhotoClick(photo.id)
                                    }
                                },
                                onLongClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onToggleSelect(photo.id)
                                }
                            )
                        }
                    }
                }

                // Fast-Scroll Timeline Scrubber (appears cleanly on the right edge for galleries >= 36 photos)
                if (photos.size >= 36) {
                    val viewportHeight = maxHeight
                    val showIndicator = gridState.isScrollInProgress || isFastScrubbing
                    val totalGridCount = (photos.size + timelineSections.size + 2).coerceAtLeast(1)
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterEnd)
                            .fillMaxSize(fraction = 1f)
                    ) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .width(28.dp)
                                .height(viewportHeight * 0.78f)
                                .onSizeChanged { scrubTrackHeightPx = it.height.toFloat().coerceAtLeast(1f) }
                                .pointerInput(totalGridCount) {
                                    detectVerticalDragGestures(
                                        onDragStart = { isFastScrubbing = true },
                                        onDragEnd = { isFastScrubbing = false },
                                        onDragCancel = { isFastScrubbing = false },
                                        onVerticalDrag = { change, _ ->
                                            change.consume()
                                            val frac = (change.position.y / scrubTrackHeightPx).coerceIn(0f, 1f)
                                            val targetIdx = (frac * (totalGridCount - 1)).toInt()
                                            coroutineScope.launch {
                                                gridState.scrollToItem(targetIdx)
                                            }
                                        }
                                    )
                                }
                        ) {
                            if (showIndicator) {
                                val thumbOffsetDp = (viewportHeight * 0.70f) * scrollProgress
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(top = thumbOffsetDp, end = 4.dp)
                                        .width(5.dp)
                                        .height(38.dp)
                                ) {}
                            }
                        }

                        if (showIndicator && currentScrollBubbleLabel.isNotEmpty()) {
                            val bubbleOffsetDp = (viewportHeight * 0.70f) * scrollProgress + (viewportHeight * 0.11f)
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                                shadowElevation = 4.dp,
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(top = bubbleOffsetDp, end = 22.dp)
                            ) {
                                Text(
                                    text = currentScrollBubbleLabel,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (isSearchHubOpen) {
        SmartSearchHubOverlay(
            initialQuery = criteria.searchQuery,
            onSubmitQuery = onSubmitSearchQuery,
            onClose = { isSearchHubOpen = false },
            onLaunchVoiceSearch = { launchOfflineFriendlyVoiceSearch() },
            onOpenCameraSearch = onOpenCameraSearch,
            onPickPersonPhoto = {
                if (!visualSearchBusy) {
                    personReferencePicker.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                }
            },
            onPickSimilarPhoto = {
                if (!visualSearchBusy) {
                    similarReferencePicker.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                }
            },
            faceClusters = faceClusters,
            savedShortcuts = savedSearchShortcuts,
            timelineYears = timelineYears,
            places = places,
            folders = folders,
            recentSearches = recentSearches,
            topSceneTags = topSceneTags,
            onSelectPerson = onSelectPersonCluster,
            onSelectPeopleTogether = onSelectPeopleTogether,
            onApplyShortcut = onApplySearchShortcut,
            onDeleteShortcut = onDeleteSearchShortcut,
            onSelectYear = { yr -> onSelectTimelineYear(yr) },
            onSelectMonth = { yr, mo -> onSelectTimelineMonth(yr, mo) },
            onSelectCity = onSelectCityFromSearch,
            onSelectFolder = onSelectFolderFromSearch,
            onSelectCategory = onSelectCategoryFromSearch,
            onRemoveRecentSearch = onRemoveRecentSearch,
            onClearRecentSearches = onClearRecentSearches
        )
    }

    if (showBestShotCleaner) {
        BestShotCleanerOverlay(
            isScanning = isScanningBestShots,
            report = bestShotReport,
            onClose = {
                showBestShotCleaner = false
                onClearBestShotReport()
            },
            onDeletePhotos = { targets ->
                val ids = targets.map { it.id }
                val uris = targets.map { Uri.parse(it.contentUri) }
                val pending = MediaActionHelper.tryDeleteMediaStoreUris(context, uris)
                if (pending != null) {
                    pendingDeleteIds = ids
                    deleteRequestLauncher.launch(IntentSenderRequest.Builder(pending.intentSender).build())
                } else {
                    onDeleteSelectedFromIndex(ids)
                    onRemoveFromBestShotReport(ids)
                }
            },
            onPhotoClick = { id ->
                showBestShotCleaner = false
                onPhotoClick(id)
            }
        )
    }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PhotoGridCell(
    photo: IndexedPhotoEntity,
    isSelected: Boolean,
    showSizeBadge: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val context = LocalContext.current
    val category = photo.effectiveCategory
    val imageRequest = remember(photo.contentUri) {
        ImageRequest.Builder(context)
            .data(Uri.parse(photo.contentUri))
            .size(240)
            .bitmapConfig(android.graphics.Bitmap.Config.RGB_565)
            .allowHardware(true)
            .crossfade(false)
            .build()
    }

    val hasCornerBadge = category.isDocumentType || (showSizeBadge && photo.fileSizeBytes > 0L)

    Box(
        modifier = Modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(3.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .then(
                if (isSelected) {
                    Modifier.border(2.5.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(3.dp))
                } else {
                    Modifier
                }
            )
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .testTag("photo_grid_item_${photo.id}")
    ) {
        AsyncImage(
            model = imageRequest,
            contentDescription = photo.fileName,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )

        // Subtle top-left favorite heart on favorited photos
        if (photo.isFavorite && !isSelected) {
            Icon(
                imageVector = Icons.Filled.Favorite,
                contentDescription = "Favorite",
                tint = Color.White,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
                    .size(15.dp)
            )
        }

        // Selection check overlay
        if (isSelected) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.22f))
            )
            Icon(
                imageVector = Icons.Filled.CheckCircle,
                contentDescription = "Selected",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .size(22.dp)
                    .background(Color.White, CircleShape)
            )
        }

        // Only draw a subtle corner pill when this photo actually has a document or size indicator.
        // Regular photos stay 100% clean and unobscured.
        if (hasCornerBadge) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.52f))
                        )
                    )
                    .padding(horizontal = 5.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                if (category.isDocumentType) {
                    Icon(
                        imageVector = categoryIcon(category),
                        contentDescription = category.displayName,
                        tint = Color.White.copy(alpha = 0.92f),
                        modifier = Modifier.size(13.dp)
                    )
                } else {
                    Spacer(Modifier.width(1.dp))
                }
                if (showSizeBadge && photo.fileSizeBytes > 0L) {
                    Text(
                        text = FormatUtils.formatBytes(photo.fileSizeBytes),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyGalleryState(
    hasActiveFilters: Boolean,
    canScanGallery: Boolean,
    totalPhotoCount: Int,
    onClearFilters: () -> Unit,
    onGrantGallery: () -> Unit,
    onStartSync: () -> Unit,
    onPickPhotos: () -> Unit,
    onAddFolder: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.size(72.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = if (hasActiveFilters) Icons.Filled.Search else Icons.Filled.PhotoLibrary,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(32.dp)
                )
            }
        }
        Spacer(Modifier.height(18.dp))
        Text(
            text = when {
                hasActiveFilters -> "No matching photos"
                !canScanGallery && totalPhotoCount == 0 -> "Allow access to see your photos"
                else -> "Your gallery is empty"
            },
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = when {
                hasActiveFilters -> "Try a different search word or clear your filters."
                !canScanGallery -> "Allow photo access to browse and search your library offline, or pick specific photos."
                else -> "Scan your library to find photos, or add a folder like WhatsApp Images."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(22.dp))

        if (hasActiveFilters) {
            Button(
                onClick = onClearFilters,
                shape = RoundedCornerShape(999.dp),
                modifier = Modifier.testTag("empty_clear_filters_button")
            ) {
                Text("Clear filters")
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!canScanGallery) {
                    Button(
                        onClick = onGrantGallery,
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.testTag("empty_grant_gallery_button")
                    ) {
                        Text("Allow Photos")
                    }
                } else {
                    Button(
                        onClick = onStartSync,
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.testTag("empty_sync_now_button")
                    ) {
                        Text("Scan Photos")
                    }
                }
                FilledTonalButton(
                    onClick = onPickPhotos,
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier.testTag("empty_pick_photos_button")
                ) {
                    Text("Pick Photos")
                }
            }
            Spacer(Modifier.height(10.dp))
            androidx.compose.material3.TextButton(
                onClick = onAddFolder,
                modifier = Modifier.testTag("empty_add_folder_button")
            ) {
                Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Add another folder")
            }
        }
    }
}

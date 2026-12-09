package com.example.presentation.screens

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import com.example.presentation.components.UpdateAvailableBanner
import com.example.presentation.components.categoryAccentColor
import com.example.presentation.components.categoryIcon
import com.example.presentation.components.isUnnamedPerson
import com.example.presentation.util.FormatUtils
import com.example.ui.theme.MonoMetricStyle

private data class QuickChipItem(
    val key: String,
    val label: String
)

private val QuickChips = listOf(
    QuickChipItem("ALL", "All"),
    QuickChipItem("FACES", "People"),
    QuickChipItem("HANDWRITTEN", "Handwritten"),
    QuickChipItem("TYPED", "Typed Docs"),
    QuickChipItem("SCREENSHOTS", "Screenshots"),
    QuickChipItem("PLACES", "Places"),
    QuickChipItem("LARGE", "Large (>5MB)"),
    QuickChipItem("WHATSAPP", "WhatsApp")
)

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
    onShowMessage: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    var sortMenuExpanded by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<com.example.data.local.FaceClusterEntity?>(null) }
    var reviewClusterId by remember { mutableStateOf<Long?>(null) }

    val activeVisibleClusters = remember(faceClusters) {
        faceClusters.filter { !it.isHidden }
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

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 50)
    ) { uris ->
        if (uris.isNotEmpty()) onImportPickedPhotos(uris)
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
        }
        pendingDeleteIds = emptyList()
    }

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
            // Sticky Darkroom Search Header
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedTextField(
                        value = criteria.searchQuery,
                        onValueChange = onSearchQueryChange,
                        placeholder = {
                            Text(
                                text = stringResource(R.string.search_placeholder),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Filled.Search,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        },
                        trailingIcon = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (criteria.searchQuery.isNotEmpty()) {
                                    IconButton(
                                        onClick = { onSearchQueryChange("") },
                                        modifier = Modifier.testTag("clear_search_button")
                                    ) {
                                        Icon(
                                            Icons.Filled.Close,
                                            contentDescription = stringResource(R.string.cd_clear_search)
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = onOpenCameraSearch,
                                    modifier = Modifier.testTag("camera_search_button")
                                ) {
                                    Icon(
                                        Icons.Filled.CameraAlt,
                                        contentDescription = stringResource(R.string.cd_camera_search),
                                        tint = MaterialTheme.colorScheme.secondary
                                    )
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = MaterialTheme.colorScheme.surface,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outline
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("home_search_input")
                    )

                    val activeFilterCount = criteria.activeFilterCount()
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (activeFilterCount > 0) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                        border = BorderStroke(
                            1.dp,
                            if (activeFilterCount > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                        )
                    ) {
                        IconButton(
                            onClick = onOpenFilterSheet,
                            modifier = Modifier
                                .size(50.dp)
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
                                    tint = if (activeFilterCount > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }

                    IconButton(
                        onClick = onOpenSettings,
                        modifier = Modifier.testTag("home_settings_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Settings,
                            contentDescription = stringResource(R.string.cd_settings),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Active Recognized People Filter Banner
                val hasActiveFaceBanner = criteria.selectedClusterIds.isNotEmpty() ||
                    criteria.excludedClusterIds.isNotEmpty() ||
                    criteria.hasFaceQualityFilters()

                if (hasActiveFaceBanner) {
                    val activePeople = faceClusters.filter { it.id in criteria.selectedClusterIds }
                    val excludedPeople = faceClusters.filter { it.id in criteria.excludedClusterIds }
                    val singlePerson = if (activePeople.size == 1 && excludedPeople.isEmpty()) activePeople.first() else null
                    val singlePersonCandidates = remember(borderlineCandidates, singlePerson?.id) {
                        if (singlePerson == null) emptyList()
                        else borderlineCandidates.filter { it.targetCluster.id == singlePerson.id }
                    }
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("active_people_filter_banner")
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (activePeople.isNotEmpty()) {
                                    Row(horizontalArrangement = Arrangement.spacedBy((-8).dp)) {
                                        activePeople.take(3).forEach { person ->
                                            val thumb = person.representativeThumbPath?.let { java.io.File(it) }?.takeIf { it.exists() }
                                            val model: Any? = thumb ?: person.representativePhotoUri?.let { Uri.parse(it) }
                                            AsyncImage(
                                                model = ImageRequest.Builder(context)
                                                    .data(model)
                                                    .size(96)
                                                    .bitmapConfig(android.graphics.Bitmap.Config.RGB_565)
                                                    .build(),
                                                contentDescription = person.displayName,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier
                                                    .size(32.dp)
                                                    .clip(CircleShape)
                                                    .border(1.5.dp, MaterialTheme.colorScheme.primary, CircleShape)
                                            )
                                        }
                                    }
                                } else {
                                    Icon(
                                        imageVector = Icons.Filled.Face,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    val titleParts = buildList {
                                        if (activePeople.isNotEmpty()) {
                                            add(activePeople.joinToString(" + ") { it.displayName })
                                        }
                                        if (excludedPeople.isNotEmpty()) {
                                            add("Without ${excludedPeople.joinToString(", ") { it.displayName }}")
                                        }
                                        if (isEmpty() && criteria.faceFilterMode != null) {
                                            add(criteria.faceFilterMode.label)
                                        } else if (isEmpty()) {
                                            add("Face Quality Filter")
                                        }
                                    }
                                    Text(
                                        text = titleParts.joinToString(" · "),
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val subParts = buildList {
                                        if (criteria.selectedClusterIds.size > 1) {
                                            add(if (criteria.peopleMatchAll) "Together in frame" else "Any selected")
                                        }
                                        if (criteria.smilingOnly) add("Smiling")
                                        if (criteria.eyesOpenOnly) add("Eyes Open")
                                        if (criteria.frontFacingOnly) add("Front-Facing")
                                        if (criteria.closeUpOnly) add("Close-Up")
                                    }
                                    Text(
                                        text = subParts.joinToString(" • ").ifEmpty { "Matching face photos" },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (activePeople.size == 1 && excludedPeople.isEmpty()) {
                                    val singlePerson = activePeople.first()
                                    if (singlePerson.isUnnamedPerson()) {
                                        FilledTonalButton(
                                            onClick = { renameTarget = singlePerson },
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                            modifier = Modifier.testTag("active_person_add_name_button")
                                        ) {
                                            Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(14.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Add Name", style = MaterialTheme.typography.labelMedium)
                                        }
                                    } else {
                                        IconButton(
                                            onClick = { renameTarget = singlePerson },
                                            modifier = Modifier
                                                .size(34.dp)
                                                .testTag("active_person_edit_name_button")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.Edit,
                                                contentDescription = "Edit person name",
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }
                                IconButton(
                                    onClick = onClearPeopleFilter,
                                    modifier = Modifier
                                        .size(32.dp)
                                        .testTag("clear_people_filter_button")
                                ) {
                                    Icon(Icons.Filled.Close, contentDescription = "Clear face filter", modifier = Modifier.size(18.dp))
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
                                            label = { Text(if (criteria.peopleMatchAll) "Together" else "Any") }
                                        )
                                    }
                                } else if (singlePerson != null && singlePersonCandidates.isNotEmpty()) {
                                    item {
                                        FilterChip(
                                            selected = true,
                                            onClick = { reviewClusterId = singlePerson.id },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = Icons.Filled.AutoAwesome,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            },
                                            label = { Text("Confirm +${singlePersonCandidates.size} more") },
                                            modifier = Modifier.testTag("active_person_confirm_matches_chip")
                                        )
                                    }
                                }
                                item {
                                    FilterChip(
                                        selected = criteria.smilingOnly,
                                        onClick = onToggleSmilingFilter,
                                        label = { Text("Smiling") }
                                    )
                                }
                                item {
                                    FilterChip(
                                        selected = criteria.eyesOpenOnly,
                                        onClick = onToggleEyesOpenFilter,
                                        label = { Text("Eyes Open") }
                                    )
                                }
                                item {
                                    FilterChip(
                                        selected = criteria.closeUpOnly,
                                        onClick = onToggleCloseUpFilter,
                                        label = { Text("Close-Up") }
                                    )
                                }
                            }
                        }
                    }
                }

                // Active Visual Search Pill
                if (criteria.visualMatchLabel != null) {
                    InputChip(
                        selected = true,
                        onClick = onClearVisualSearch,
                        label = { Text(criteria.visualMatchLabel) },
                        trailingIcon = {
                            Icon(Icons.Filled.Close, contentDescription = "Clear visual search", modifier = Modifier.size(16.dp))
                        }
                    )
                }

                // Horizontal Quick Filter Chips
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    items(QuickChips, key = { it.key }) { chip ->
                        val isSelected = when (chip.key) {
                            "ALL" -> criteria.activeFilterCount() == 0
                            "FACES" -> criteria.faceFilterMode == FaceFilterMode.ANY_FACE
                            "HANDWRITTEN" -> PhotoCategory.HANDWRITTEN_PAPER in criteria.categories
                            "TYPED" -> PhotoCategory.TYPED_DOCUMENT in criteria.categories
                            "SCREENSHOTS" -> PhotoCategory.SCREENSHOT in criteria.categories
                            "PLACES" -> criteria.locationFilterMode == LocationFilterMode.HAS_LOCATION
                            "LARGE" -> criteria.onlyLargeOrDuplicates
                            "WHATSAPP" -> criteria.folders.any { it.equals("WhatsApp", ignoreCase = true) }
                            else -> false
                        }
                        FilterChip(
                            selected = isSelected,
                            onClick = { onToggleQuickFilter(chip.key) },
                            label = { Text(chip.label) },
                            modifier = Modifier.testTag("quick_chip_${chip.key.lowercase()}")
                        )
                    }
                }

                // Google Photos-Style People Face Strip:
                // 1) Instant matching people suggestions while typing a name in the search bar
                // 2) Horizontal distinct People faces strip when browsing all photos or Faces filter
                if (matchingPeopleSuggestions.isNotEmpty()) {
                    PeopleSearchStrip(
                        clusters = matchingPeopleSuggestions,
                        totalDistinctPeople = activeVisibleClusters.size,
                        isSearchSuggestionMode = true,
                        selectedClusterIds = criteria.selectedClusterIds,
                        onSelectPerson = { onSelectPersonCluster(it.id) },
                        onNamePerson = { renameTarget = it },
                        onOpenPeopleHub = onOpenPeopleTab
                    )
                } else if (criteria.searchQuery.isBlank() &&
                    activeVisibleClusters.isNotEmpty() &&
                    criteria.selectedClusterIds.isEmpty() &&
                    criteria.excludedClusterIds.isEmpty() &&
                    criteria.visualMatchedPhotoIds == null
                ) {
                    PeopleSearchStrip(
                        clusters = activeVisibleClusters.take(16),
                        totalDistinctPeople = activeVisibleClusters.size,
                        isSearchSuggestionMode = false,
                        selectedClusterIds = criteria.selectedClusterIds,
                        onSelectPerson = { onSelectPersonCluster(it.id) },
                        onNamePerson = { renameTarget = it },
                        onOpenPeopleHub = onOpenPeopleTab
                    )
                }

                // Status Row: Match count + Sort dropdown + Quick sync
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "${photos.size} of $totalPhotoCount photos",
                        style = MonoMetricStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (criteria.hasAnyActiveFilters()) {
                            androidx.compose.material3.TextButton(onClick = onClearAllFilters) {
                                Text("Clear")
                            }
                        }
                        Box {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                onClick = { sortMenuExpanded = true },
                                modifier = Modifier.testTag("sort_dropdown_button")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.Sort,
                                        contentDescription = "Sort order",
                                        modifier = Modifier.size(16.dp),
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = criteria.sortBy.label,
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                }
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
        }

        // Optional GitHub Release Update Banner (In-App Download & Install)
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

        // Android 14+ Partial Access Banner
        if (permissions.photoAccess == PhotoAccessLevel.LIMITED) {
            PartialAccessBanner(
                onExpandAccess = { expandAccessLauncher.launch(PermissionManager.photoPermissionsForCurrentApi()) },
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)
            )
        }

        // Collapsible Indexing Progress Banner
        IndexingProgressBanner(
            progress = indexingProgress,
            onPause = onPauseIndexing,
            onResume = onResumeIndexing,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)
        )

        // Photo Grid or Empty State
        if (photos.isEmpty()) {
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
            BoxWithConstraints(modifier = Modifier.weight(1f)) {
                val columns = when {
                    maxWidth >= 840.dp -> 5
                    maxWidth >= 600.dp -> 4
                    else -> 3
                }
                val showSizeBadge = criteria.sortBy == PhotoSortOption.SIZE_DESC ||
                    criteria.sortBy == PhotoSortOption.SIZE_ASC ||
                    criteria.onlyLargeOrDuplicates

                LazyVerticalGrid(
                    columns = GridCells.Fixed(columns),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("photo_gallery_grid")
                ) {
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

    Box(
        modifier = Modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .then(
                if (isSelected) {
                    Modifier.border(3.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(8.dp))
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

        // Subtle dark gradient scrim at bottom for readable micro-badges
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(34.dp)
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f))
                    )
                )
        )

        // Selection check overlay
        if (isSelected) {
            Icon(
                imageVector = Icons.Filled.CheckCircle,
                contentDescription = "Selected",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .size(22.dp)
                    .background(Color.Black.copy(alpha = 0.6f), CircleShape)
            )
        }

        // Bottom Micro-Badges
        Row(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(horizontal = 5.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (category.isDocumentType) {
                    Icon(
                        imageVector = categoryIcon(category),
                        contentDescription = category.displayName,
                        tint = categoryAccentColor(category),
                        modifier = Modifier.size(14.dp)
                    )
                }
                if (photo.faceCount > 0) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Filled.Face,
                            contentDescription = "${photo.faceCount} faces",
                            tint = Color.White,
                            modifier = Modifier.size(12.dp)
                        )
                        if (photo.faceCount > 1) {
                            Text(
                                text = "${photo.faceCount}",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White
                            )
                        }
                    }
                }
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
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Image(
            painter = painterResource(id = R.drawable.img_empty_vault_1796656265303),
            contentDescription = "Empty darkroom vault illustration",
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(190.dp, 142.dp)
                .clip(RoundedCornerShape(18.dp))
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = when {
                hasActiveFilters -> "No Photos Match Your Filters"
                !canScanGallery && totalPhotoCount == 0 -> "Ready to Index Your Photos"
                else -> "No Photos Found on Device"
            },
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = when {
                hasActiveFilters -> "Try relaxing one of your active filters or clearing your search query."
                !canScanGallery -> "Grant gallery access for automatic offline scanning, or pick specific photos with zero permissions."
                else -> "Tap Sync to scan MediaStore photos, import specific images via Photo Picker, or link a custom folder."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(18.dp))

        if (hasActiveFilters) {
            Button(
                onClick = onClearFilters,
                modifier = Modifier.testTag("empty_clear_filters_button")
            ) {
                Text("Reset All Filters")
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!canScanGallery) {
                    Button(
                        onClick = onGrantGallery,
                        modifier = Modifier.testTag("empty_grant_gallery_button")
                    ) {
                        Icon(Icons.Filled.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Grant Photos")
                    }
                } else {
                    Button(
                        onClick = onStartSync,
                        modifier = Modifier.testTag("empty_sync_now_button")
                    ) {
                        Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Scan Library")
                    }
                }
                FilledTonalButton(
                    onClick = onPickPhotos,
                    modifier = Modifier.testTag("empty_pick_photos_button")
                ) {
                    Text("Pick Photos")
                }
            }
            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = onAddFolder,
                modifier = Modifier.testTag("empty_add_folder_button")
            ) {
                Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Add Custom Folder (SAF)")
            }
        }
    }
}

package com.example.presentation.screens

import android.Manifest
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.ImageSearch
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MergeType
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.RemoveCircle
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import com.example.data.local.FaceClusterEntity
import com.example.data.local.PlaceCountRow
import com.example.data.permissions.PermissionManager
import com.example.domain.model.MapPhotoCluster
import com.example.ui.theme.CinemaGlowBlue
import com.example.ui.theme.CinemaGlowGold
import com.example.ui.theme.GlassBorderDark
import com.example.ui.theme.GlassSurfaceDark
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import com.example.data.permissions.PermissionSnapshot
import com.example.data.repository.FaceMatchCandidate
import com.example.data.repository.SimilarClusterSuggestion
import com.example.domain.model.DeviceContact
import com.example.domain.model.PhotoCategory
import com.example.presentation.components.ConfirmFaceMatchBanner
import com.example.presentation.components.ContactPickerDialog
import com.example.presentation.components.FaceMatchReviewDialog
import com.example.presentation.components.NamePersonDialog
import com.example.presentation.components.PersonFaceAvatar
import com.example.presentation.components.isUnnamedPerson
import com.example.presentation.components.categoryAccentColor
import com.example.presentation.components.categoryIcon
import com.example.ui.theme.MonoMetricStyle
import java.io.File
import kotlin.math.roundToInt

private enum class PeopleTabFilter { ALL, NAMED, UNNAMED }

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PeopleScreen(
    clusters: List<FaceClusterEntity>,
    totalPhotoCount: Int = 0,
    faceIndexedCount: Int = 0,
    isScanningFaces: Boolean = false,
    isUsingNeuralFaceAi: Boolean = true,
    borderlineCandidates: List<FaceMatchCandidate> = emptyList(),
    similarSuggestions: List<SimilarClusterSuggestion> = emptyList(),
    showHiddenClusters: Boolean = false,
    visualSearchBusy: Boolean = false,
    isReclusteringFaces: Boolean = false,
    contacts: List<DeviceContact>,
    permissions: PermissionSnapshot,
    onClusterClick: (Long) -> Unit,
    onFilterMultiplePeople: (includedIds: Set<Long>, excludedIds: Set<Long>, matchAllTogether: Boolean, smilingOnly: Boolean) -> Unit,
    onFindByGalleryPhoto: (Uri) -> Unit = {},
    onOpenCameraSearch: () -> Unit = {},
    onScanFacesNow: () -> Unit = {},
    onReclusterFaces: () -> Unit = {},
    onDeepRescanFaces: () -> Unit = {},
    onRenameCluster: (Long, String) -> Unit,
    onLinkClusterToContact: (Long, DeviceContact) -> Unit,
    onMergeClusters: (Long, Long) -> Unit,
    onDismissMergeSuggestion: (String) -> Unit = {},
    onConfirmFaceMatch: (FaceMatchCandidate) -> Unit = {},
    onRejectFaceMatch: (FaceMatchCandidate) -> Unit = {},
    onSkipFaceCandidate: (FaceMatchCandidate) -> Unit = {},
    onTogglePinned: (Long, Boolean) -> Unit = { _, _ -> },
    onToggleHidden: (Long, Boolean) -> Unit = { _, _ -> },
    onToggleShowHidden: () -> Unit = {},
    onLoadContacts: (String) -> Unit,
    onRefreshPermissions: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    var searchPeopleQuery by remember { mutableStateOf("") }
    var peopleTabFilter by remember { mutableStateOf(PeopleTabFilter.ALL) }
    var showSinglePhotoFaces by remember { mutableStateOf(false) }
    var multiSelectMode by remember { mutableStateOf(false) }
    var pickExcludeMode by remember { mutableStateOf(false) }
    var includedClusterIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var excludedClusterIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var matchAllTogether by remember { mutableStateOf(true) }
    var smilingOnly by remember { mutableStateOf(false) }

    var renameTarget by remember { mutableStateOf<FaceClusterEntity?>(null) }
    var linkTarget by remember { mutableStateOf<FaceClusterEntity?>(null) }
    var mergeSource by remember { mutableStateOf<FaceClusterEntity?>(null) }
    var showMatchReviewDialog by remember { mutableStateOf(false) }

    val contactsPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        onRefreshPermissions()
        if (granted) onLoadContacts("")
    }

    val referencePhotoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onFindByGalleryPhoto(uri)
        }
    }

    val allActiveClusters = remember(clusters) { clusters.filter { !it.isHidden } }
    val recurringActiveClusters = remember(allActiveClusters) {
        allActiveClusters.filter { it.photoCount >= 2 || !it.isUnnamedPerson() || it.isPinned }
    }
    val singlePhotoNoiseCount = remember(allActiveClusters, recurringActiveClusters) {
        (allActiveClusters.size - recurringActiveClusters.size).coerceAtLeast(0)
    }
    // Always fall back to showing all faces if the gallery only has 1-photo detections so far
    val effectiveShowSingle = showSinglePhotoFaces || recurringActiveClusters.isEmpty()
    val activeClusters = if (effectiveShowSingle) allActiveClusters else recurringActiveClusters
    val hiddenCount = remember(clusters) { clusters.count { it.isHidden } }
    val namedCount = remember(activeClusters) { activeClusters.count { !it.isUnnamedPerson() } }
    val unnamedCount = remember(activeClusters) { activeClusters.count { it.isUnnamedPerson() } }

    val visibleClusters = remember(
        clusters,
        searchPeopleQuery,
        showHiddenClusters,
        peopleTabFilter,
        effectiveShowSingle
    ) {
        val q = searchPeopleQuery.trim().lowercase()
        clusters.filter { cluster ->
            val hiddenOk = if (showHiddenClusters) cluster.isHidden else !cluster.isHidden
            val noiseOk = showHiddenClusters ||
                effectiveShowSingle ||
                q.isNotEmpty() ||
                cluster.photoCount >= 2 ||
                !cluster.isUnnamedPerson() ||
                cluster.isPinned
            val tabOk = if (showHiddenClusters) {
                true
            } else {
                when (peopleTabFilter) {
                    PeopleTabFilter.ALL -> true
                    PeopleTabFilter.NAMED -> !cluster.isUnnamedPerson()
                    PeopleTabFilter.UNNAMED -> cluster.isUnnamedPerson()
                }
            }
            val queryOk = q.isEmpty() ||
                cluster.displayName.lowercase().contains(q) ||
                cluster.contactName?.lowercase()?.contains(q) == true
            hiddenOk && noiseOk && tabOk && queryOk
        }
    }
    val hasSelection = includedClusterIds.isNotEmpty() || excludedClusterIds.isNotEmpty()

    renameTarget?.let { cluster ->
        NamePersonDialog(
            cluster = cluster,
            allClusters = clusters,
            onSaveName = { newName -> onRenameCluster(cluster.id, newName) },
            onMergeIntoExisting = { targetId -> onMergeClusters(cluster.id, targetId) },
            onPickContact = {
                if (permissions.hasContacts) onLoadContacts("")
                linkTarget = cluster
            },
            onDismiss = { renameTarget = null }
        )
    }

    if (showMatchReviewDialog) {
        FaceMatchReviewDialog(
            candidates = borderlineCandidates,
            onConfirmYes = onConfirmFaceMatch,
            onRejectNo = onRejectFaceMatch,
            onSkip = onSkipFaceCandidate,
            onDismiss = { showMatchReviewDialog = false }
        )
    }

    linkTarget?.let { cluster ->
        ContactPickerDialog(
            contacts = contacts,
            hasContactsPermission = permissions.hasContacts,
            onRequestContactsPermission = { contactsPermLauncher.launch(Manifest.permission.READ_CONTACTS) },
            onSearchQueryChanged = onLoadContacts,
            onSelectContact = { contact ->
                onLinkClusterToContact(cluster.id, contact)
                linkTarget = null
            },
            onDismiss = { linkTarget = null }
        )
    }

    mergeSource?.let { source ->
        val candidates = clusters.filter { it.id != source.id && !it.isHidden }
        AlertDialog(
            onDismissRequest = { mergeSource = null },
            title = { Text("Merge \"${source.displayName}\" into…") },
            text = {
                if (candidates.isEmpty()) {
                    Text("No other face clusters available to merge.")
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(candidates, key = { it.id }) { target ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        onMergeClusters(source.id, target.id)
                                        mergeSource = null
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    PersonFaceAvatar(cluster = target, size = 36.dp)
                                    Text(
                                        target.displayName,
                                        style = MaterialTheme.typography.titleMedium,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        "${target.photoCount} photos",
                                        style = MonoMetricStyle,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { mergeSource = null }) { Text("Cancel") }
            }
        )
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Clean Editorial People Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 18.dp, end = 14.dp, top = 14.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (showHiddenClusters) "Hidden People" else "People",
                        style = MaterialTheme.typography.headlineMedium
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = when {
                            multiSelectMode || hasSelection -> if (pickExcludeMode) {
                                "Tap people to exclude from results"
                            } else {
                                "Tap people to find photos together"
                            }
                            showHiddenClusters -> "Tap the menu on any person to unhide"
                            isScanningFaces -> "Finding faces (MobileFaceNet AI) · ${activeClusters.size} people so far"
                            activeClusters.isNotEmpty() -> buildString {
                                append("${activeClusters.size} people · $namedCount named")
                                if (isUsingNeuralFaceAi) append(" · 192-D AI")
                            }
                            else -> "People in your photos appear here automatically"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (pickExcludeMode && (multiSelectMode || hasSelection)) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
                if (visualSearchBusy || isScanningFaces || isReclusteringFaces) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        strokeWidth = 2.dp
                    )
                } else if (!showHiddenClusters && (totalPhotoCount == 0 || faceIndexedCount < totalPhotoCount)) {
                    FilledTonalButton(
                        onClick = onScanFacesNow,
                        shape = RoundedCornerShape(999.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.testTag("people_scan_faces_button")
                    ) {
                        Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Scan", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }

            val subtleChipColors = FilterChipDefaults.filterChipColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
                labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                iconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                selectedLeadingIconColor = MaterialTheme.colorScheme.primary
            )

            // Clean Action Pills Row
            LazyRow(
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                item {
                    FilterChip(
                        selected = false,
                        onClick = {
                            referencePhotoPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        shape = RoundedCornerShape(999.dp),
                        border = null,
                        colors = subtleChipColors,
                        leadingIcon = {
                            Icon(Icons.Filled.ImageSearch, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                        label = { Text("Find by photo") },
                        modifier = Modifier.testTag("people_find_by_photo_chip")
                    )
                }
                item {
                    FilterChip(
                        selected = false,
                        onClick = onOpenCameraSearch,
                        shape = RoundedCornerShape(999.dp),
                        border = null,
                        colors = subtleChipColors,
                        leadingIcon = {
                            Icon(Icons.Filled.CameraAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                        label = { Text("Camera") },
                        modifier = Modifier.testTag("people_camera_search_chip")
                    )
                }
                if (clusters.isNotEmpty() && !showHiddenClusters) {
                    item {
                        FilterChip(
                            selected = multiSelectMode || hasSelection,
                            onClick = {
                                if (multiSelectMode || hasSelection) {
                                    multiSelectMode = false
                                    pickExcludeMode = false
                                    includedClusterIds = emptySet()
                                    excludedClusterIds = emptySet()
                                    smilingOnly = false
                                } else {
                                    multiSelectMode = true
                                    pickExcludeMode = false
                                }
                            },
                            shape = RoundedCornerShape(999.dp),
                            border = null,
                            colors = subtleChipColors,
                            leadingIcon = {
                                Icon(
                                    imageVector = if (multiSelectMode || hasSelection) Icons.Filled.Close else Icons.Filled.Group,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            label = {
                                Text(if (multiSelectMode || hasSelection) "Done" else "Select")
                            },
                            modifier = Modifier.testTag("people_multi_select_toggle")
                        )
                    }
                    item {
                        FilterChip(
                            selected = false,
                            enabled = !isReclusteringFaces && !isScanningFaces,
                            onClick = onReclusterFaces,
                            shape = RoundedCornerShape(999.dp),
                            border = null,
                            colors = subtleChipColors,
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Filled.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            label = { Text(if (isReclusteringFaces) "Re-grouping…" else "Re-group") },
                            modifier = Modifier.testTag("people_regroup_faces_chip")
                        )
                    }
                    item {
                        FilterChip(
                            selected = false,
                            enabled = !isReclusteringFaces && !isScanningFaces,
                            onClick = onDeepRescanFaces,
                            shape = RoundedCornerShape(999.dp),
                            border = null,
                            colors = subtleChipColors,
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Filled.AutoAwesome,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            label = { Text("AI Re-Scan") },
                            modifier = Modifier.testTag("people_deep_rescan_chip")
                        )
                    }
                }
                if (hiddenCount > 0 || showHiddenClusters) {
                    item {
                        FilterChip(
                            selected = showHiddenClusters,
                            onClick = onToggleShowHidden,
                            shape = RoundedCornerShape(999.dp),
                            border = null,
                            colors = subtleChipColors,
                            leadingIcon = {
                                Icon(
                                    imageVector = if (showHiddenClusters) Icons.Filled.Visibility else Icons.Filled.VisibilityOff,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            label = { Text(if (showHiddenClusters) "All People" else "Hidden ($hiddenCount)") },
                            modifier = Modifier.testTag("people_toggle_hidden_chip")
                        )
                    }
                }
            }

            // Pill Search by Name + All / Named / Unnamed Filter
            if (clusters.isNotEmpty()) {
                OutlinedTextField(
                    value = searchPeopleQuery,
                    onValueChange = { searchPeopleQuery = it },
                    placeholder = { Text("Search people…", style = MaterialTheme.typography.bodyMedium) },
                    leadingIcon = {
                        Icon(
                            Icons.Filled.Search,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    },
                    trailingIcon = {
                        if (searchPeopleQuery.isNotEmpty()) {
                            IconButton(onClick = { searchPeopleQuery = "" }) {
                                Icon(Icons.Filled.Close, contentDescription = "Clear search")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(999.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                        focusedBorderColor = Color.Transparent,
                        unfocusedBorderColor = Color.Transparent
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 4.dp)
                        .testTag("people_search_input")
                )

                if (!showHiddenClusters) {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        item {
                            FilterChip(
                                selected = peopleTabFilter == PeopleTabFilter.ALL,
                                onClick = { peopleTabFilter = PeopleTabFilter.ALL },
                                shape = RoundedCornerShape(999.dp),
                                border = null,
                                colors = subtleChipColors,
                                label = { Text("All (${activeClusters.size})") },
                                modifier = Modifier.testTag("people_tab_all")
                            )
                        }
                        item {
                            FilterChip(
                                selected = peopleTabFilter == PeopleTabFilter.NAMED,
                                onClick = { peopleTabFilter = PeopleTabFilter.NAMED },
                                shape = RoundedCornerShape(999.dp),
                                border = null,
                                colors = subtleChipColors,
                                label = { Text("Named ($namedCount)") },
                                modifier = Modifier.testTag("people_tab_named")
                            )
                        }
                        item {
                            FilterChip(
                                selected = peopleTabFilter == PeopleTabFilter.UNNAMED,
                                onClick = { peopleTabFilter = PeopleTabFilter.UNNAMED },
                                shape = RoundedCornerShape(999.dp),
                                border = null,
                                colors = subtleChipColors,
                                label = { Text("Unnamed ($unnamedCount)") },
                                modifier = Modifier.testTag("people_tab_unnamed")
                            )
                        }
                        if (singlePhotoNoiseCount > 0 && recurringActiveClusters.isNotEmpty()) {
                            item {
                                FilterChip(
                                    selected = showSinglePhotoFaces,
                                    onClick = { showSinglePhotoFaces = !showSinglePhotoFaces },
                                    shape = RoundedCornerShape(999.dp),
                                    border = null,
                                    colors = subtleChipColors,
                                    label = {
                                        Text(
                                            if (showSinglePhotoFaces) "Showing 1-photo ($singlePhotoNoiseCount)"
                                            else "+$singlePhotoNoiseCount 1-photo"
                                        )
                                    },
                                    modifier = Modifier.testTag("people_toggle_single_photo_chip")
                                )
                            }
                        }
                    }
                }
            }

            if (!showHiddenClusters && borderlineCandidates.isNotEmpty() && !hasSelection) {
                ConfirmFaceMatchBanner(
                    candidates = borderlineCandidates,
                    onStartReview = { showMatchReviewDialog = true },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                )
            }

            val topSuggestion = similarSuggestions.firstOrNull()
            if (!showHiddenClusters && topSuggestion != null && !hasSelection) {
                SimilarPersonSuggestionCard(
                    suggestion = topSuggestion,
                    onMerge = { onMergeClusters(topSuggestion.source.id, topSuggestion.target.id) },
                    onDismiss = { onDismissMergeSuggestion(topSuggestion.pairKey) },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                )
            }

            if (visibleClusters.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.size(68.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Filled.Face,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(30.dp)
                                )
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                        Text(
                            text = when {
                                showHiddenClusters -> "No hidden people"
                                clusters.isEmpty() -> "No people found yet"
                                else -> "No one named \"$searchPeopleQuery\""
                            },
                            style = MaterialTheme.typography.titleLarge
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = when {
                                showHiddenClusters -> "People you hide will appear here so you can restore them anytime."
                                clusters.isEmpty() -> "Faces from your gallery will be grouped here automatically."
                                else -> "Try another name or tap Add name under any face."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            } else {
                BoxWithConstraints(modifier = Modifier.weight(1f)) {
                    val cols = when {
                        maxWidth >= 840.dp -> 5
                        maxWidth >= 600.dp -> 4
                        else -> 3
                    }
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(cols),
                        contentPadding = PaddingValues(
                            start = 14.dp,
                            end = 14.dp,
                            top = 10.dp,
                            bottom = if (hasSelection) 185.dp else 20.dp
                        ),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("people_cluster_grid")
                    ) {
                        items(visibleClusters, key = { it.id }) { cluster ->
                            val isIncluded = cluster.id in includedClusterIds
                            val isExcluded = cluster.id in excludedClusterIds
                            PersonCircleItem(
                                cluster = cluster,
                                isIncluded = isIncluded,
                                isExcluded = isExcluded,
                                multiSelectActive = multiSelectMode || hasSelection,
                                onClick = {
                                    if (multiSelectMode || hasSelection) {
                                        if (pickExcludeMode) {
                                            if (isExcluded) {
                                                excludedClusterIds = excludedClusterIds - cluster.id
                                            } else {
                                                excludedClusterIds = excludedClusterIds + cluster.id
                                                includedClusterIds = includedClusterIds - cluster.id
                                            }
                                        } else {
                                            if (isIncluded) {
                                                includedClusterIds = includedClusterIds - cluster.id
                                            } else {
                                                includedClusterIds = includedClusterIds + cluster.id
                                                excludedClusterIds = excludedClusterIds - cluster.id
                                            }
                                        }
                                    } else {
                                        onClusterClick(cluster.id)
                                    }
                                },
                                onLongClick = {
                                    if (!showHiddenClusters) {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        multiSelectMode = true
                                        if (isIncluded) {
                                            includedClusterIds = includedClusterIds - cluster.id
                                        } else {
                                            includedClusterIds = includedClusterIds + cluster.id
                                            excludedClusterIds = excludedClusterIds - cluster.id
                                        }
                                    }
                                },
                                onRename = { renameTarget = cluster },
                                onLinkContact = {
                                    if (permissions.hasContacts) onLoadContacts("")
                                    linkTarget = cluster
                                },
                                onMerge = { mergeSource = cluster },
                                onTogglePin = { onTogglePinned(cluster.id, !cluster.isPinned) },
                                onToggleHide = { onToggleHidden(cluster.id, !cluster.isHidden) }
                            )
                        }
                    }
                }
            }
        }

        // Floating Include + Exclude Multi-Person Action Bar
        AnimatedVisibility(
            visible = hasSelection,
            enter = slideInVertically(initialOffsetY = { it }),
            exit = slideOutVertically(targetOffsetY = { it }),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(14.dp)
        ) {
            val includedList = clusters.filter { it.id in includedClusterIds }
            val excludedList = clusters.filter { it.id in excludedClusterIds }
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)),
                shadowElevation = 10.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("people_multi_filter_bar")
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            val titleSummary = buildString {
                                if (includedList.isNotEmpty()) {
                                    append(includedList.joinToString(" + ") { it.displayName })
                                }
                                if (excludedList.isNotEmpty()) {
                                    if (isNotEmpty()) append(" · ")
                                    append("Without ${excludedList.joinToString(", ") { it.displayName }}")
                                }
                            }
                            Text(
                                text = titleSummary,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (includedClusterIds.size > 1) {
                                    if (matchAllTogether) "Photos containing ALL included people together" else "Photos containing ANY included person"
                                } else {
                                    "Switch to − Exclude to remove someone from results"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (includedClusterIds.size == 2 && excludedClusterIds.isEmpty()) {
                            val pair = includedClusterIds.toList()
                            TextButton(
                                onClick = {
                                    onMergeClusters(pair[0], pair[1])
                                    includedClusterIds = emptySet()
                                    multiSelectMode = false
                                }
                            ) {
                                Text("Merge Same")
                            }
                        }
                    }

                    // Mode & Expression Quick Chips
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item {
                            FilterChip(
                                selected = !pickExcludeMode,
                                onClick = { pickExcludeMode = false },
                                label = { Text("+ Include") }
                            )
                        }
                        item {
                            FilterChip(
                                selected = pickExcludeMode,
                                onClick = { pickExcludeMode = true },
                                label = { Text("− Exclude") },
                                modifier = Modifier.testTag("people_pick_exclude_mode_chip")
                            )
                        }
                        if (includedClusterIds.size > 1) {
                            item {
                                FilterChip(
                                    selected = matchAllTogether,
                                    onClick = { matchAllTogether = !matchAllTogether },
                                    label = { Text(if (matchAllTogether) "Together" else "Any") },
                                    modifier = Modifier.testTag("people_mode_together_chip")
                                )
                            }
                        }
                        item {
                            FilterChip(
                                selected = smilingOnly,
                                onClick = { smilingOnly = !smilingOnly },
                                label = { Text("Smiling") }
                            )
                        }
                    }

                    Button(
                        onClick = {
                            onFilterMultiplePeople(includedClusterIds, excludedClusterIds, matchAllTogether, smilingOnly)
                            includedClusterIds = emptySet()
                            excludedClusterIds = emptySet()
                            pickExcludeMode = false
                            smilingOnly = false
                            multiSelectMode = false
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("filter_selected_people_button"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text(
                            text = when {
                                excludedClusterIds.isNotEmpty() && includedClusterIds.isNotEmpty() ->
                                    "Find ${includedClusterIds.size} Included Without ${excludedClusterIds.size}"
                                excludedClusterIds.isNotEmpty() ->
                                    "Hide Photos With ${excludedClusterIds.size} Selected"
                                includedClusterIds.size == 1 ->
                                    "Show ${includedList.firstOrNull()?.displayName}'s Photos"
                                matchAllTogether -> "Find ${includedClusterIds.size} People Together"
                                else -> "Show Photos of Any (${includedClusterIds.size})"
                            },
                            style = MaterialTheme.typography.titleSmall
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SimilarPersonSuggestionCard(
    suggestion: SimilarClusterSuggestion,
    onMerge: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val pct = (suggestion.similarity * 100f).roundToInt().coerceIn(70, 99)

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("similar_person_merge_card"),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy((-10).dp)) {
                listOf(suggestion.target, suggestion.source).forEach { c ->
                    PersonFaceAvatar(
                        cluster = c,
                        size = 40.dp,
                        borderColor = MaterialTheme.colorScheme.secondary,
                        borderWidth = 2.dp
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Same person? ($pct% match)",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
                Text(
                    text = "${suggestion.target.displayName} & ${suggestion.source.displayName}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            TextButton(onClick = onDismiss) {
                Text("Skip")
            }
            FilledTonalButton(
                onClick = onMerge,
                modifier = Modifier.testTag("merge_suggestion_confirm_button")
            ) {
                Text("Merge")
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PersonCircleItem(
    cluster: FaceClusterEntity,
    isIncluded: Boolean,
    isExcluded: Boolean,
    multiSelectActive: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onRename: () -> Unit,
    onLinkContact: () -> Unit,
    onMerge: () -> Unit,
    onTogglePin: () -> Unit,
    onToggleHide: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }
    val isUnnamed = cluster.displayName.startsWith("Person ") && cluster.contactId == null

    val borderColor = when {
        isIncluded -> MaterialTheme.colorScheme.primary
        isExcluded -> MaterialTheme.colorScheme.error
        cluster.isPinned -> MaterialTheme.colorScheme.secondary
        else -> Color.Transparent
    }
    val borderWidth = if (isIncluded || isExcluded || cluster.isPinned) 2.5.dp else 0.dp

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .testTag("person_cluster_card_${cluster.id}")
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
        ) {
            PersonFaceAvatar(
                cluster = cluster,
                size = 96.dp,
                borderColor = borderColor,
                borderWidth = borderWidth,
                fillMaxSize = true
            )

            if (cluster.isPinned) {
                Icon(
                    imageVector = Icons.Filled.Star,
                    contentDescription = "Pinned favorite",
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .size(22.dp)
                        .background(MaterialTheme.colorScheme.background, CircleShape)
                        .padding(2.dp)
                )
            }

            when {
                isIncluded -> {
                    Icon(
                        imageVector = Icons.Filled.CheckCircle,
                        contentDescription = "Included person",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .size(26.dp)
                            .background(MaterialTheme.colorScheme.background, CircleShape)
                    )
                }
                isExcluded -> {
                    Icon(
                        imageVector = Icons.Filled.RemoveCircle,
                        contentDescription = "Excluded person",
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .size(26.dp)
                            .background(MaterialTheme.colorScheme.background, CircleShape)
                    )
                }
                !multiSelectActive -> {
                    Box(modifier = Modifier.align(Alignment.TopEnd)) {
                        IconButton(
                            onClick = { menuOpen = true },
                            modifier = Modifier.size(30.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.MoreVert,
                                contentDescription = "Person options",
                                tint = Color.White,
                                modifier = Modifier
                                    .size(22.dp)
                                    .background(Color.Black.copy(alpha = 0.55f), CircleShape)
                                    .padding(2.dp)
                            )
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text(if (cluster.isPinned) "Unpin" else "Pin to top") },
                                leadingIcon = { Icon(Icons.Filled.PushPin, contentDescription = null) },
                                onClick = {
                                    menuOpen = false
                                    onTogglePin()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Edit name") },
                                leadingIcon = { Icon(Icons.Filled.Edit, contentDescription = null) },
                                onClick = {
                                    menuOpen = false
                                    onRename()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Link contact") },
                                leadingIcon = { Icon(Icons.Filled.Contacts, contentDescription = null) },
                                onClick = {
                                    menuOpen = false
                                    onLinkContact()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Combine with…") },
                                leadingIcon = { Icon(Icons.Filled.MergeType, contentDescription = null) },
                                onClick = {
                                    menuOpen = false
                                    onMerge()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(if (cluster.isHidden) "Show person" else "Hide person") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = if (cluster.isHidden) Icons.Filled.Visibility else Icons.Filled.VisibilityOff,
                                        contentDescription = null
                                    )
                                },
                                onClick = {
                                    menuOpen = false
                                    onToggleHide()
                                }
                            )
                        }
                    }
                }
            }

            // Clean photo count badge at bottom-right
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = MaterialTheme.colorScheme.background.copy(alpha = 0.88f),
                modifier = Modifier.align(Alignment.BottomEnd)
            ) {
                Text(
                    text = "${cluster.photoCount}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                )
            }
        }

        Spacer(Modifier.height(6.dp))

        if (isUnnamed) {
            Text(
                text = "Add name",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onRename)
                    .padding(horizontal = 8.dp, vertical = 3.dp)
                    .testTag("person_add_name_pill_${cluster.id}")
            )
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onRename)
                    .padding(horizontal = 4.dp, vertical = 2.dp)
            ) {
                Text(
                    text = cluster.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
                if (cluster.contactId != null) {
                    Icon(
                        imageVector = Icons.Filled.Contacts,
                        contentDescription = "Linked contact",
                        tint = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.size(13.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun DocumentsHubScreen(
    categoryCounts: Map<PhotoCategory, Int>,
    onCategoryClick: (PhotoCategory) -> Unit
) {
    val hubs = listOf(
        Triple(PhotoCategory.HANDWRITTEN_PAPER, "Handwritten Notes", "Notebooks, letters, and handwritten pages"),
        Triple(PhotoCategory.TYPED_DOCUMENT, "Documents", "Printed pages, forms, and books"),
        Triple(PhotoCategory.SCREENSHOT, "Screenshots", "Saved screens, chats, and app captures"),
        Triple(PhotoCategory.RECEIPT_BILL, "Bills & Receipts", "Invoices, shopping slips, and payment records"),
        Triple(PhotoCategory.ID_CARD, "ID Cards", "Cards, licenses, and official passes"),
        Triple(PhotoCategory.WHITEBOARD, "Whiteboards & Slides", "Class notes, boards, and presentations")
    )

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("documents_hub_list"),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Text("Documents", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(2.dp))
            Text(
                text = "Notes, bills, screenshots, and IDs organized automatically.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(6.dp))
        }

        items(hubs, key = { it.first.dbValue }) { (category, title, subtitle) ->
            val count = categoryCounts[category] ?: 0
            val accent = categoryAccentColor(category)

            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .clickable { onCategoryClick(category) }
                    .testTag("doc_hub_card_${category.dbValue.lowercase()}")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = accent.copy(alpha = 0.14f),
                        modifier = Modifier.size(46.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = categoryIcon(category),
                                contentDescription = null,
                                tint = accent,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(text = title, style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = count.toString(),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.width(2.dp))
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = "Open $title",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun PlacesHubScreen(
    placesByCountry: Map<String, List<PlaceCountRow>>,
    permissions: PermissionSnapshot,
    onCityClick: (String) -> Unit,
    onCountryClick: (String) -> Unit,
    onNearMeClick: () -> Unit,
    onRefreshPermissions: () -> Unit,
    mapClusters: List<MapPhotoCluster> = emptyList(),
    onOpenMapClusterPhotos: (MapPhotoCluster) -> Unit = { cluster -> onCityClick(cluster.label) },
    onMakeMapClusterVideo: (MapPhotoCluster) -> Unit = {}
) {
    val context = LocalContext.current
    val locPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        onRefreshPermissions()
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("places_hub_list"),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Text("Places & Photo Map", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(2.dp))
            Text(
                text = "Explore your memories on an offline GPS map or browse by city.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(12.dp))

            if (mapClusters.isNotEmpty()) {
                InteractiveOfflinePhotoMapCard(
                    clusters = mapClusters,
                    onOpenPhotos = onOpenMapClusterPhotos,
                    onMakeTripVideo = onMakeMapClusterVideo
                )
                Spacer(Modifier.height(12.dp))
            }

            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.75f),
                        modifier = Modifier.size(42.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Filled.MyLocation,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Photos near you", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = if (permissions.hasCoarseLocation) {
                                "Taken within 25 km of here"
                            } else {
                                "Allow location to find nearby photos"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    FilledTonalButton(
                        onClick = {
                            if (permissions.hasCoarseLocation) {
                                onNearMeClick()
                            } else {
                                locPermLauncher.launch(PermissionManager.locationPermissionsForCurrentApi())
                            }
                        },
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.testTag("places_near_me_button")
                    ) {
                        Text(if (permissions.hasCoarseLocation) "Show" else "Allow")
                    }
                }
            }
        }

        if (placesByCountry.isEmpty()) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 48.dp, horizontal = 16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.size(64.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Filled.Public,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                        Text("No places yet", style = MaterialTheme.typography.titleLarge)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Photos with saved location tags will be grouped by city automatically.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        } else {
            placesByCountry.forEach { (country, cities) ->
                val countryTotal = cities.sumOf { it.totalCount }
                item(key = "country_$country") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onCountryClick(country) }
                            .padding(top = 10.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(country, style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "$countryTotal photos",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                items(cities, key = { "${it.country}_${it.city}" }) { place ->
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .clickable { onCityClick(place.city) }
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(52.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                            ) {
                                if (place.samplePhotoUri != null) {
                                    AsyncImage(
                                        model = ImageRequest.Builder(context)
                                            .data(Uri.parse(place.samplePhotoUri))
                                            .size(160)
                                            .bitmapConfig(Bitmap.Config.RGB_565)
                                            .build(),
                                        contentDescription = place.city,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else {
                                    Icon(
                                        Icons.Filled.LocationOn,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.align(Alignment.Center)
                                    )
                                }
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(place.city, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = "${place.totalCount} photo${if (place.totalCount == 1) "" else "s"}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = "View photos from ${place.city}",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InteractiveOfflinePhotoMapCard(
    clusters: List<MapPhotoCluster>,
    onOpenPhotos: (MapPhotoCluster) -> Unit,
    onMakeTripVideo: (MapPhotoCluster) -> Unit
) {
    val context = LocalContext.current
    var zoom by remember { mutableFloatStateOf(1f) }
    var panOffset by remember { mutableStateOf(Offset.Zero) }
    var selectedClusterId by remember(clusters) { mutableStateOf(clusters.firstOrNull()?.id) }
    val selectedCluster = remember(clusters, selectedClusterId) {
        clusters.firstOrNull { it.id == selectedClusterId }
    }

    // Compute geographic bounds with breathing padding so pins fill the viewport naturally
    val bounds = remember(clusters) {
        var minLat = Double.MAX_VALUE
        var maxLat = -Double.MAX_VALUE
        var minLng = Double.MAX_VALUE
        var maxLng = -Double.MAX_VALUE
        for (c in clusters) {
            minLat = min(minLat, c.latitude)
            maxLat = max(maxLat, c.latitude)
            minLng = min(minLng, c.longitude)
            maxLng = max(maxLng, c.longitude)
        }
        val latSpan = (maxLat - minLat).coerceAtLeast(0.6)
        val lngSpan = (maxLng - minLng).coerceAtLeast(0.8)
        val padLat = latSpan * 0.24
        val padLng = lngSpan * 0.22
        doubleArrayOf(minLat - padLat, maxLat + padLat, minLng - padLng, maxLng + padLng)
    }

    val pinLabelPaint = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textAlign = android.graphics.Paint.Align.CENTER
            isFakeBoldText = true
            textSize = 28f
        }
    }
    val gridCoordPaint = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.argb(95, 165, 185, 225)
            textSize = 22f
        }
    }

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = Color(0xFF0A0E1A),
        border = BorderStroke(1.dp, GlassBorderDark),
        shadowElevation = 6.dp,
        modifier = Modifier
            .fillMaxWidth()
            .height(312.dp)
            .testTag("interactive_photo_map_card")
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            // Interactive darkroom vector atlas canvas
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(clusters, bounds) {
                        detectTransformGestures { _, pan, gestureZoom, _ ->
                            val newZoom = (zoom * gestureZoom).coerceIn(1f, 5f)
                            zoom = newZoom
                            val maxPanX = size.width * (newZoom - 1f) * 0.55f
                            val maxPanY = size.height * (newZoom - 1f) * 0.55f
                            panOffset = Offset(
                                x = (panOffset.x + pan.x).coerceIn(-maxPanX, maxPanX),
                                y = (panOffset.y + pan.y).coerceIn(-maxPanY, maxPanY)
                            )
                        }
                    }
                    .pointerInput(clusters, bounds, zoom, panOffset) {
                        detectTapGestures { tap ->
                            val w = size.width.toFloat()
                            val h = size.height.toFloat()
                            val cx = w / 2f
                            val cy = h / 2f
                            val minLat = bounds[0]
                            val maxLat = bounds[1]
                            val minLng = bounds[2]
                            val maxLng = bounds[3]
                            var bestId: String? = null
                            var bestDist = 72f
                            for (c in clusters) {
                                val nx = ((c.longitude - minLng) / (maxLng - minLng)).toFloat()
                                val ny = (1.0 - (c.latitude - minLat) / (maxLat - minLat)).toFloat()
                                val px = cx + (nx * w - cx) * zoom + panOffset.x
                                val py = cy + (ny * h - cy) * zoom + panOffset.y
                                val dist = hypot(tap.x - px, tap.y - py)
                                if (dist < bestDist) {
                                    bestDist = dist
                                    bestId = c.id
                                }
                            }
                            if (bestId != null) {
                                selectedClusterId = bestId
                            }
                        }
                    }
            ) {
                val w = size.width
                val h = size.height
                val cx = w / 2f
                val cy = h / 2f

                // Deep Cinema Darkroom ocean/atlas background
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0xFF142038), Color(0xFF0A0F1D), Color(0xFF06080F)),
                        center = Offset(cx, cy * 0.8f),
                        radius = max(w, h) * 0.9f
                    )
                )

                // Subtle lat/lng graticule lines
                val gridLines = 5
                for (i in 1 until gridLines) {
                    val gx = w * i / gridLines
                    val gy = h * i / gridLines
                    drawLine(
                        color = Color.White.copy(alpha = 0.06f),
                        start = Offset(gx, 0f),
                        end = Offset(gx, h),
                        strokeWidth = 1f
                    )
                    drawLine(
                        color = Color.White.copy(alpha = 0.06f),
                        start = Offset(0f, gy),
                        end = Offset(w, gy),
                        strokeWidth = 1f
                    )
                }

                // Subtle coordinate caption in top-left
                val minLat = bounds[0]
                val maxLat = bounds[1]
                val minLng = bounds[2]
                val maxLng = bounds[3]
                drawContext.canvas.nativeCanvas.drawText(
                    "${clusters.size} GPS clusters · Pinch to zoom",
                    28f,
                    44f,
                    gridCoordPaint
                )

                // Connecting faint travel arc between top 8 clusters chronologically/by density
                val projected = clusters.map { c ->
                    val nx = ((c.longitude - minLng) / (maxLng - minLng)).toFloat()
                    val ny = (1.0 - (c.latitude - minLat) / (maxLat - minLat)).toFloat()
                    val px = cx + (nx * w - cx) * zoom + panOffset.x
                    val py = cy + (ny * h - cy) * zoom + panOffset.y
                    c to Offset(px, py)
                }

                if (projected.size >= 2) {
                    val arcCount = min(projected.size - 1, 10)
                    for (i in 0 until arcCount) {
                        val a = projected[i].second
                        val b = projected[i + 1].second
                        drawLine(
                            color = CinemaGlowBlue.copy(alpha = 0.22f),
                            start = a,
                            end = b,
                            strokeWidth = 2f
                        )
                    }
                }

                // Draw glowing pins (unselected first, selected last on top)
                val ordered = projected.sortedBy { it.first.id == selectedClusterId }
                for ((cluster, pt) in ordered) {
                    if (pt.x < -60f || pt.x > w + 60f || pt.y < -60f || pt.y > h + 60f) continue
                    val isSelected = cluster.id == selectedClusterId
                    val baseRadius = (16f + ln(cluster.photoCount.toFloat() + 1f) * 5.5f).coerceIn(16f, 34f)
                    val pinColor = if (isSelected) CinemaGlowGold else CinemaGlowBlue

                    // Outer ambient glow
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(pinColor.copy(alpha = if (isSelected) 0.55f else 0.32f), Color.Transparent),
                            center = pt,
                            radius = baseRadius * if (isSelected) 2.5f else 1.9f
                        ),
                        radius = baseRadius * if (isSelected) 2.5f else 1.9f,
                        center = pt
                    )

                    // Solid glossy pin badge
                    drawCircle(
                        color = pinColor,
                        radius = baseRadius,
                        center = pt
                    )
                    drawCircle(
                        color = Color.White.copy(alpha = if (isSelected) 0.92f else 0.45f),
                        radius = baseRadius,
                        center = pt,
                        style = androidx.compose.ui.graphics.drawscope.Stroke(width = if (isSelected) 3.5f else 1.8f)
                    )

                    // Photo count inside pin
                    val countText = if (cluster.photoCount >= 1000) "${cluster.photoCount / 1000}k" else "${cluster.photoCount}"
                    pinLabelPaint.textSize = (baseRadius * 0.92f).coerceIn(20f, 30f)
                    pinLabelPaint.color = if (isSelected) android.graphics.Color.BLACK else android.graphics.Color.WHITE
                    drawContext.canvas.nativeCanvas.drawText(
                        countText,
                        pt.x,
                        pt.y + pinLabelPaint.textSize * 0.34f,
                        pinLabelPaint
                    )
                }
            }

            // Zoom controls in top-right (accessible 48.dp touch targets)
            Column(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = GlassSurfaceDark,
                    border = BorderStroke(1.dp, GlassBorderDark)
                ) {
                    IconButton(
                        onClick = { zoom = (zoom * 1.4f).coerceAtMost(5f) },
                        modifier = Modifier.testTag("map_zoom_in_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Add,
                            contentDescription = "Zoom in photo map",
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                Surface(
                    shape = CircleShape,
                    color = GlassSurfaceDark,
                    border = BorderStroke(1.dp, GlassBorderDark)
                ) {
                    IconButton(
                        onClick = {
                            val next = (zoom / 1.4f).coerceAtLeast(1f)
                            zoom = next
                            if (next <= 1.01f) panOffset = Offset.Zero
                        },
                        modifier = Modifier.testTag("map_zoom_out_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Remove,
                            contentDescription = "Zoom out photo map",
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            // Frosted Glass Callout Card at bottom of map
            AnimatedVisibility(
                visible = selectedCluster != null,
                enter = fadeIn() + slideInVertically { it / 2 },
                exit = fadeOut() + slideOutVertically { it / 2 },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(12.dp)
            ) {
                selectedCluster?.let { cluster ->
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = GlassSurfaceDark,
                        border = BorderStroke(1.dp, GlassBorderDark),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("map_callout_card")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(50.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color.White.copy(alpha = 0.08f))
                            ) {
                                if (cluster.samplePhotoUri != null) {
                                    AsyncImage(
                                        model = ImageRequest.Builder(context)
                                            .data(Uri.parse(cluster.samplePhotoUri))
                                            .size(160)
                                            .bitmapConfig(Bitmap.Config.RGB_565)
                                            .build(),
                                        contentDescription = cluster.label,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = cluster.label,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${cluster.photoCount} photos · ${cluster.country}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White.copy(alpha = 0.72f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            FilledTonalButton(
                                onClick = { onOpenPhotos(cluster) },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.testTag("map_callout_view_photos_btn")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.PhotoLibrary,
                                    contentDescription = null,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text("Photos", style = MaterialTheme.typography.labelMedium)
                            }
                            if (cluster.photoCount >= 2) {
                                IconButton(
                                    onClick = { onMakeTripVideo(cluster) },
                                    modifier = Modifier.testTag("map_callout_trip_video_btn")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Movie,
                                        contentDescription = "Make trip slideshow video",
                                        tint = CinemaGlowGold,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}


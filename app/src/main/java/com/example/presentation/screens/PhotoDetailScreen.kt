package com.example.presentation.screens

import android.Manifest
import android.app.Activity
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FilterNone
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.data.ai.PhotoSceneTagService
import com.example.data.local.FaceClusterEntity
import com.example.data.local.FaceWithClusterRow
import com.example.data.local.IndexedPhotoEntity
import com.example.data.permissions.PermissionSnapshot
import com.example.domain.model.DeviceContact
import com.example.domain.model.PhotoCategory
import com.example.presentation.components.CategoryBadgePill
import com.example.presentation.components.ContactPickerDialog
import com.example.presentation.components.MediaActionHelper
import com.example.presentation.components.NamePersonDialog
import com.example.presentation.components.PersonFaceAvatar
import com.example.presentation.util.FormatUtils
import com.example.ui.theme.MonoMetricStyle
import kotlinx.coroutines.flow.Flow
import kotlin.math.abs

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PhotoDetailScreen(
    initialPhotoId: Long,
    galleryPhotos: List<IndexedPhotoEntity>,
    fallbackPhoto: IndexedPhotoEntity?,
    observeFaces: (Long) -> Flow<List<FaceWithClusterRow>>,
    allClusters: List<FaceClusterEntity> = emptyList(),
    contacts: List<DeviceContact>,
    permissions: PermissionSnapshot,
    isFindingSimilar: Boolean = false,
    onBack: () -> Unit,
    onToggleFavorite: (Long, Boolean) -> Unit,
    onFindSimilar: (Long) -> Unit,
    onFindPersonInPhoto: (Long) -> Unit = {},
    onEnsurePhotoAnalyzed: (Long) -> Unit = {},
    onSearchByTag: (String) -> Unit = {},
    onOverrideCategory: (Long, PhotoCategory) -> Unit,
    onFilterByCluster: (Long) -> Unit,
    onRenameCluster: (Long, String) -> Unit = { _, _ -> },
    onMergeClusters: (Long, Long) -> Unit = { _, _ -> },
    onLinkClusterToContact: (Long, DeviceContact) -> Unit,
    onReassignFaceToCluster: (Long, Long, String) -> Unit = { _, _, _ -> },
    onSplitFaceToNewCluster: (Long, String, String) -> Unit = { _, _, _ -> },
    onLoadContacts: (String) -> Unit,
    onRefreshPermissions: () -> Unit,
    onOpenPhotoStudio: (Long) -> Unit = {},
    onToggleLocked: (Long, Boolean) -> Unit = { _, _ -> },
    onExportPdf: (IndexedPhotoEntity) -> Unit = {},
    onDeletePhoto: (Long) -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current

    // Build stable pager photo list containing the tapped photo (updates reactively on favorite/category/delete)
    val pagerPhotos = remember(galleryPhotos, fallbackPhoto, initialPhotoId) {
        when {
            galleryPhotos.any { it.id == initialPhotoId } -> galleryPhotos
            fallbackPhoto != null -> listOf(fallbackPhoto)
            galleryPhotos.isNotEmpty() -> galleryPhotos
            else -> emptyList()
        }
    }

    if (pagerPhotos.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
            Text("Photo not found", color = Color.White)
        }
        return
    }

    val initialPage = remember(initialPhotoId) {
        pagerPhotos.indexOfFirst { it.id == initialPhotoId }.coerceAtLeast(0)
    }
    val pagerState = rememberPagerState(
        initialPage = initialPage.coerceIn(0, (pagerPhotos.size - 1).coerceAtLeast(0)),
        pageCount = { pagerPhotos.size }
    )

    val safePage = pagerState.currentPage.coerceIn(0, pagerPhotos.lastIndex)
    val photo = pagerPhotos[safePage]
    val faces by remember(photo.id) { observeFaces(photo.id) }
        .collectAsStateWithLifecycle(initialValue = emptyList())

    var isCurrentPageZoomed by remember { mutableStateOf(false) }
    var chromeVisible by remember { mutableStateOf(true) }
    var detailsExpanded by remember { mutableStateOf(false) }
    var showCategoryDialog by remember { mutableStateOf(false) }
    var linkClusterId by remember { mutableStateOf<Long?>(null) }
    var renameClusterTarget by remember { mutableStateOf<FaceClusterEntity?>(null) }
    var reassignFaceTarget by remember { mutableStateOf<FaceWithClusterRow?>(null) }

    LaunchedEffect(pagerState.currentPage) {
        isCurrentPageZoomed = false
    }

    // Trigger fast on-demand offline AI face + scene recognition when opening an unanalyzed photo
    LaunchedEffect(photo.id) {
        if (!photo.faceIndexed || photo.aiTags.isBlank()) {
            onEnsurePhotoAnalyzed(photo.id)
        }
    }

    val contactsPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        onRefreshPermissions()
        if (granted) onLoadContacts("")
    }

    val deleteRequestLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val wasLast = pagerPhotos.size <= 1
            onDeletePhoto(photo.id)
            if (wasLast) onBack()
        }
    }

    if (showCategoryDialog) {
        AlertDialog(
            onDismissRequest = { showCategoryDialog = false },
            title = { Text("Change Category") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    PhotoCategory.entries.forEach { cat ->
                        val selected = cat == photo.effectiveCategory
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onOverrideCategory(photo.id, cat)
                                    showCategoryDialog = false
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(cat.displayName, style = MaterialTheme.typography.titleMedium)
                                if (selected) {
                                    Text(
                                        "Current",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showCategoryDialog = false }) { Text("Cancel") }
            }
        )
    }

    linkClusterId?.let { clusterId ->
        ContactPickerDialog(
            contacts = contacts,
            hasContactsPermission = permissions.hasContacts,
            onRequestContactsPermission = { contactsPermLauncher.launch(Manifest.permission.READ_CONTACTS) },
            onSearchQueryChanged = onLoadContacts,
            onSelectContact = { contact ->
                onLinkClusterToContact(clusterId, contact)
                linkClusterId = null
            },
            onDismiss = { linkClusterId = null }
        )
    }

    renameClusterTarget?.let { targetCluster ->
        NamePersonDialog(
            cluster = targetCluster,
            allClusters = allClusters,
            onSaveName = { newName -> onRenameCluster(targetCluster.id, newName) },
            onMergeIntoExisting = { targetId -> onMergeClusters(targetCluster.id, targetId) },
            onPickContact = {
                if (permissions.hasContacts) onLoadContacts("")
                linkClusterId = targetCluster.id
            },
            onDismiss = { renameClusterTarget = null }
        )
    }

    reassignFaceTarget?.let { targetFace ->
        var newPersonName by remember(targetFace.faceId) { mutableStateOf("") }
        val otherClusters = remember(allClusters, targetFace.clusterId) {
            allClusters.filter { it.id != targetFace.clusterId && !it.isHidden }
        }
        AlertDialog(
            onDismissRequest = { reassignFaceTarget = null },
            title = { Text("Move or Split Face") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Fix a misgrouped face by splitting it into a new person or moving it to an existing person.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = newPersonName,
                        onValueChange = { newPersonName = it },
                        label = { Text("Split as new person name (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    FilledTonalButton(
                        onClick = {
                            onSplitFaceToNewCluster(targetFace.faceId, photo.contentUri, newPersonName)
                            reassignFaceTarget = null
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Split Into New Person")
                    }
                    if (otherClusters.isNotEmpty()) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                        Text(
                            text = "Or move to existing person:",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 200.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            items(otherClusters, key = { it.id }) { candidate ->
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            onReassignFaceToCluster(targetFace.faceId, candidate.id, candidate.displayName)
                                            reassignFaceTarget = null
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(candidate.displayName, style = MaterialTheme.typography.titleSmall)
                                        Text(
                                            "${candidate.photoCount} photos",
                                            style = MonoMetricStyle,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { reassignFaceTarget = null }) { Text("Cancel") }
            }
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        // Swipeable Full-Screen Lightbox Pager (zoom-safe: horizontal swipe works smoothly at 1x)
        HorizontalPager(
            state = pagerState,
            key = { index -> pagerPhotos.getOrNull(index)?.id ?: index.toLong() },
            userScrollEnabled = !isCurrentPageZoomed,
            beyondViewportPageCount = 1,
            modifier = Modifier.fillMaxSize()
        ) { pageIndex ->
            val pagePhoto = pagerPhotos[pageIndex]
            ZoomablePhotoPage(
                photo = pagePhoto,
                isCurrentPage = pageIndex == safePage,
                onZoomChanged = { zoomed ->
                    if (pageIndex == safePage) isCurrentPageZoomed = zoomed
                },
                onSingleTap = {
                    if (detailsExpanded) {
                        detailsExpanded = false
                    } else {
                        chromeVisible = !chromeVisible
                    }
                }
            )
        }

        // Top Chrome (Date, Location, Counter, Favorite Heart, Open External)
        val placeTitle = listOfNotNull(photo.city, photo.country)
            .filter { it.isNotBlank() }
            .joinToString(", ")

        AnimatedVisibility(
            visible = chromeVisible || detailsExpanded,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Black.copy(alpha = 0.70f), Color.Transparent)
                        )
                    )
                    .statusBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("detail_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back),
                        tint = Color.White
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = FormatUtils.formatDateTime(photo.createdAt),
                        style = MaterialTheme.typography.titleSmall,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val subtitle = buildString {
                        if (placeTitle.isNotEmpty()) append(placeTitle)
                        if (pagerPhotos.size > 1) {
                            if (isNotEmpty()) append(" · ")
                            append("${safePage + 1} of ${pagerPhotos.size}")
                        }
                    }
                    if (subtitle.isNotEmpty()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.78f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                IconButton(
                    onClick = { onToggleFavorite(photo.id, photo.isFavorite) },
                    modifier = Modifier.testTag("detail_favorite_button")
                ) {
                    Icon(
                        imageVector = if (photo.isFavorite) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                        contentDescription = if (photo.isFavorite) "Remove from favorites" else "Add to favorites",
                        tint = if (photo.isFavorite) Color(0xFFFF5A79) else Color.White
                    )
                }
                IconButton(
                    onClick = {
                        val willLock = !photo.isLocked
                        onToggleLocked(photo.id, willLock)
                        if (willLock && pagerPhotos.size <= 1) onBack()
                    },
                    modifier = Modifier.testTag("detail_lock_vault_button")
                ) {
                    Icon(
                        imageVector = if (photo.isLocked) Icons.Filled.LockOpen else Icons.Filled.Lock,
                        contentDescription = if (photo.isLocked) "Unlock from Private Vault" else "Lock in Private Vault",
                        tint = if (photo.isLocked) Color(0xFFFBBF24) else Color.White
                    )
                }
                IconButton(
                    onClick = { onExportPdf(photo) },
                    modifier = Modifier.testTag("detail_export_pdf_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.PictureAsPdf,
                        contentDescription = "Export photo as PDF",
                        tint = Color.White
                    )
                }
                IconButton(
                    onClick = { MediaActionHelper.openInExternalGallery(context, Uri.parse(photo.contentUri)) },
                    modifier = Modifier.testTag("detail_open_gallery_button")
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.OpenInNew,
                        contentDescription = stringResource(R.string.cd_open_gallery),
                        tint = Color.White
                    )
                }
            }
        }

        // Bottom Controls: Clean Flagship Action Bar (Edit · Similar · Share · Info · Delete) + Expandable Info Sheet
        AnimatedVisibility(
            visible = chromeVisible || detailsExpanded,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                AnimatedVisibility(visible = detailsExpanded) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.98f)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 14.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text("Details", style = MaterialTheme.typography.titleLarge)
                                    CategoryBadgePill(category = photo.effectiveCategory, compact = true)
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    TextButton(
                                        onClick = { showCategoryDialog = true },
                                        modifier = Modifier.testTag("change_category_button")
                                    ) {
                                        Text("Category")
                                    }
                                    IconButton(onClick = { detailsExpanded = false }) {
                                        Icon(Icons.Filled.Close, contentDescription = "Close details")
                                    }
                                }
                            }

                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 310.dp)
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                if (faces.isNotEmpty()) {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text("People · Tap to see all photos", style = MaterialTheme.typography.titleSmall)
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            faces.forEach { face ->
                                                val label = face.contactName ?: face.displayName ?: "Person"
                                                Surface(
                                                    shape = RoundedCornerShape(999.dp),
                                                    color = MaterialTheme.colorScheme.surfaceVariant
                                                ) {
                                                    Row(
                                                        modifier = Modifier.padding(start = 4.dp, end = 10.dp, top = 4.dp, bottom = 4.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                                                    ) {
                                                        PersonFaceAvatar(
                                                            thumbPath = face.faceThumbPath,
                                                            fallbackPhotoUri = photo.contentUri,
                                                            contentDescription = label,
                                                            size = 30.dp,
                                                            boxLeft = face.boxLeft,
                                                            boxTop = face.boxTop,
                                                            boxWidth = face.boxWidth,
                                                            boxHeight = face.boxHeight,
                                                            cacheKey = "df_${face.faceId}_${photo.id}",
                                                            modifier = Modifier.clickable {
                                                                face.clusterId?.let(onFilterByCluster)
                                                            }
                                                        )
                                                        Text(
                                                            text = label,
                                                            style = MaterialTheme.typography.labelLarge,
                                                            modifier = Modifier
                                                                .clickable {
                                                                    face.clusterId?.let(onFilterByCluster)
                                                                }
                                                                .testTag("detail_person_pill_${face.faceId}")
                                                        )
                                                        if (face.clusterId != null) {
                                                            val clusterObj = allClusters.firstOrNull { it.id == face.clusterId }
                                                            Text(
                                                                text = if (label.startsWith("Person ")) "· Name" else "· Edit",
                                                                style = MaterialTheme.typography.labelSmall,
                                                                color = MaterialTheme.colorScheme.primary,
                                                                modifier = Modifier.clickable {
                                                                    if (clusterObj != null) {
                                                                        renameClusterTarget = clusterObj
                                                                    } else {
                                                                        if (permissions.hasContacts) onLoadContacts("")
                                                                        linkClusterId = face.clusterId
                                                                    }
                                                                }
                                                            )
                                                        }
                                                        Text(
                                                            text = "· Fix",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                            modifier = Modifier.clickable {
                                                                reassignFaceTarget = face
                                                            }
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                val aiTagList = remember(photo.aiTags) {
                                    PhotoSceneTagService.parseTags(photo.aiTags)
                                }
                                if (aiTagList.isNotEmpty()) {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text("AI Recognized · Tap to search", style = MaterialTheme.typography.titleSmall)
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            aiTagList.forEach { tag ->
                                                Surface(
                                                    shape = RoundedCornerShape(999.dp),
                                                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f),
                                                    modifier = Modifier
                                                        .clip(RoundedCornerShape(999.dp))
                                                        .clickable { onSearchByTag(tag) }
                                                        .testTag("detail_ai_tag_${tag.lowercase().replace(' ', '_')}")
                                                ) {
                                                    Row(
                                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Filled.AutoAwesome,
                                                            contentDescription = null,
                                                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                                            modifier = Modifier.size(12.dp)
                                                        )
                                                        Text(
                                                            text = tag,
                                                            style = MaterialTheme.typography.labelMedium,
                                                            color = MaterialTheme.colorScheme.onSecondaryContainer
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                if (photo.ocrText.isNotBlank()) {
                                    Surface(
                                        shape = RoundedCornerShape(16.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(modifier = Modifier.padding(12.dp)) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Text("Text in photo", style = MaterialTheme.typography.titleSmall)
                                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                    FilledTonalButton(
                                                        onClick = {
                                                            MediaActionHelper.copyTextToClipboard(context, photo.fileName, photo.ocrText)
                                                            onShowMessage("Text copied")
                                                        },
                                                        shape = RoundedCornerShape(999.dp),
                                                        modifier = Modifier.testTag("copy_ocr_text_button")
                                                    ) {
                                                        Icon(Icons.Filled.ContentCopy, contentDescription = stringResource(R.string.cd_copy_ocr), modifier = Modifier.size(14.dp))
                                                        Spacer(Modifier.width(4.dp))
                                                        Text("Copy")
                                                    }
                                                    OutlinedButton(
                                                        onClick = { MediaActionHelper.sharePlainText(context, photo.ocrText) },
                                                        shape = RoundedCornerShape(999.dp),
                                                        modifier = Modifier.testTag("share_ocr_text_button")
                                                    ) {
                                                        Icon(Icons.Filled.Share, contentDescription = stringResource(R.string.cd_share_ocr), modifier = Modifier.size(14.dp))
                                                        Spacer(Modifier.width(4.dp))
                                                        Text("Share")
                                                    }
                                                }
                                            }
                                            Spacer(Modifier.height(8.dp))
                                            Text(
                                                text = photo.ocrText,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                        }
                                    }
                                }

                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    DetailRow("Name", photo.fileName)
                                    DetailRow("Folder", photo.folderName.ifBlank { photo.filePath })
                                    DetailRow("Size", "${FormatUtils.formatBytes(photo.fileSizeBytes)} · ${FormatUtils.formatResolution(photo.width, photo.height)}")
                                    photo.cameraMakeModel?.let { DetailRow("Camera", it) }
                                    val placeStr = listOfNotNull(photo.city, photo.state, photo.country)
                                        .filter { it.isNotBlank() }
                                        .joinToString(", ")
                                    if (placeStr.isNotEmpty() || photo.latitude != null) {
                                        DetailRow(
                                            "Location",
                                            placeStr.ifEmpty { FormatUtils.formatCoordinates(photo.latitude, photo.longitude) }
                                        )
                                    }
                                }
                                Spacer(Modifier.height(4.dp))
                            }
                        }
                    }
                }

                // Flagship Bottom Action Bar (Person · Similar · Edit · Share · Info · Delete)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            if (detailsExpanded) {
                                MaterialTheme.colorScheme.surface
                            } else {
                                Color.Black.copy(alpha = 0.72f)
                            }
                        )
                        .navigationBarsPadding()
                        .padding(horizontal = 4.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val barTint = if (detailsExpanded) MaterialTheme.colorScheme.onSurface else Color.White
                    LightboxActionItem(
                        icon = Icons.Filled.Face,
                        label = "Person",
                        tint = barTint,
                        isBusy = isFindingSimilar,
                        testTag = "detail_find_person_button",
                        onClick = {
                            if (!isFindingSimilar) onFindPersonInPhoto(photo.id)
                        }
                    )
                    LightboxActionItem(
                        icon = Icons.Filled.FilterNone,
                        label = if (isFindingSimilar) "Finding…" else "Similar",
                        tint = barTint,
                        isBusy = isFindingSimilar,
                        testTag = "detail_find_similar_button",
                        onClick = {
                            if (!isFindingSimilar) onFindSimilar(photo.id)
                        }
                    )
                    LightboxActionItem(
                        icon = Icons.Filled.AutoAwesome,
                        label = "Edit",
                        tint = barTint,
                        testTag = "detail_open_studio_button",
                        onClick = { onOpenPhotoStudio(photo.id) }
                    )
                    LightboxActionItem(
                        icon = Icons.Filled.Share,
                        label = "Share",
                        tint = barTint,
                        testTag = "detail_share_button",
                        onClick = { MediaActionHelper.sharePhoto(context, Uri.parse(photo.contentUri)) }
                    )
                    LightboxActionItem(
                        icon = Icons.Filled.Info,
                        label = "Info",
                        tint = if (detailsExpanded) MaterialTheme.colorScheme.primary else barTint,
                        testTag = "detail_info_button",
                        onClick = { detailsExpanded = !detailsExpanded }
                    )
                    LightboxActionItem(
                        icon = Icons.Filled.Delete,
                        label = "Delete",
                        tint = barTint,
                        testTag = "detail_delete_button",
                        onClick = {
                            val pending = MediaActionHelper.tryDeleteMediaStoreUris(context, listOf(Uri.parse(photo.contentUri)))
                            if (pending != null) {
                                deleteRequestLauncher.launch(IntentSenderRequest.Builder(pending.intentSender).build())
                            } else {
                                val wasLast = pagerPhotos.size <= 1
                                onDeletePhoto(photo.id)
                                if (wasLast) onBack()
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun ZoomablePhotoPage(
    photo: IndexedPhotoEntity,
    isCurrentPage: Boolean,
    onZoomChanged: (Boolean) -> Unit,
    onSingleTap: () -> Unit
) {
    val context = LocalContext.current
    var scale by remember(photo.id) { mutableFloatStateOf(1f) }
    var offset by remember(photo.id) { mutableStateOf(Offset.Zero) }

    LaunchedEffect(isCurrentPage) {
        if (!isCurrentPage && scale != 1f) {
            scale = 1f
            offset = Offset.Zero
        }
    }

    LaunchedEffect(scale) {
        onZoomChanged(scale > 1.04f)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(photo.id) {
                detectTapGestures(
                    onTap = { onSingleTap() },
                    onDoubleTap = {
                        if (scale > 1.15f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            scale = 2.5f
                        }
                    }
                )
            }
            .pointerInput(photo.id) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val pointerCount = event.changes.count { it.pressed }
                        val zoomChange = event.calculateZoom()
                        val panChange = event.calculatePan()

                        // Only consume when pinching (2+ fingers) OR already zoomed in,
                        // so 1-finger horizontal swipes pass cleanly to HorizontalPager!
                        if (pointerCount >= 2 || scale > 1.04f) {
                            val nextScale = (scale * zoomChange).coerceIn(1f, 5f)
                            scale = nextScale
                            if (nextScale > 1.04f) {
                                val maxX = (size.width * (nextScale - 1f)) * 0.5f
                                val maxY = (size.height * (nextScale - 1f)) * 0.5f
                                offset = Offset(
                                    x = (offset.x + panChange.x).coerceIn(-maxX, maxX),
                                    y = (offset.y + panChange.y).coerceIn(-maxY, maxY)
                                )
                            } else {
                                offset = Offset.Zero
                            }
                            if (pointerCount >= 2 || abs(panChange.x) > 1f || abs(panChange.y) > 1f) {
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                            }
                        }
                    } while (event.changes.any { it.pressed })
                }
            },
        contentAlignment = Alignment.Center
    ) {
        AsyncImage(
            model = ImageRequest.Builder(context)
                .data(Uri.parse(photo.contentUri))
                .crossfade(true)
                .build(),
            contentDescription = photo.fileName,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(
                    scaleX = scale,
                    scaleY = scale,
                    translationX = offset.x,
                    translationY = offset.y
                )
        )
    }
}

@Composable
private fun LightboxActionItem(
    icon: ImageVector,
    label: String,
    tint: Color,
    testTag: String,
    isBusy: Boolean = false,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .testTag(testTag)
    ) {
        if (isBusy) {
            CircularProgressIndicator(
                color = tint,
                strokeWidth = 2.dp,
                modifier = Modifier.size(20.dp)
            )
        } else {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = tint,
                modifier = Modifier.size(21.dp)
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = tint
        )
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(86.dp)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
    }
}

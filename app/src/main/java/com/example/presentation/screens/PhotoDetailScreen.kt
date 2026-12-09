package com.example.presentation.screens

import android.Manifest
import android.app.Activity
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.OutlinedTextField
import com.example.R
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
import com.example.presentation.util.FormatUtils
import com.example.ui.theme.MonoMetricStyle

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PhotoDetailScreen(
    photo: IndexedPhotoEntity?,
    faces: List<FaceWithClusterRow>,
    allClusters: List<FaceClusterEntity> = emptyList(),
    contacts: List<DeviceContact>,
    permissions: PermissionSnapshot,
    onBack: () -> Unit,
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
    onDeletePhoto: (Long) -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var detailsExpanded by remember { mutableStateOf(true) }
    var showCategoryDialog by remember { mutableStateOf(false) }
    var linkClusterId by remember { mutableStateOf<Long?>(null) }
    var renameClusterTarget by remember { mutableStateOf<FaceClusterEntity?>(null) }
    var reassignFaceTarget by remember { mutableStateOf<FaceWithClusterRow?>(null) }

    val contactsPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        onRefreshPermissions()
        if (granted) onLoadContacts("")
    }

    val deleteRequestLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && photo != null) {
            onDeletePhoto(photo.id)
            onBack()
        }
    }

    if (photo == null) {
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

    if (showCategoryDialog) {
        AlertDialog(
            onDismissRequest = { showCategoryDialog = false },
            title = { Text("Change Category Override") },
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
                                    Text("Current", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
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
        // Pinch-to-zoom & pan interactive image viewer
        AsyncImage(
            model = ImageRequest.Builder(context)
                .data(Uri.parse(photo.contentUri))
                .crossfade(true)
                .build(),
            contentDescription = photo.fileName,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        val newScale = (scale * zoom).coerceIn(1f, 5f)
                        scale = newScale
                        offset = if (newScale > 1f) offset + pan else Offset.Zero
                    }
                }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onDoubleTap = {
                            if (scale > 1.2f) {
                                scale = 1f
                                offset = Offset.Zero
                            } else {
                                scale = 2.5f
                            }
                        }
                    )
                }
                .graphicsLayer(
                    scaleX = scale,
                    scaleY = scale,
                    translationX = offset.x,
                    translationY = offset.y
                )
        )

        // Floating Top Action Bar
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.55f))
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 6.dp),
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
            Text(
                text = photo.fileName,
                style = MaterialTheme.typography.titleMedium,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = MaterialTheme.colorScheme.secondary,
                modifier = Modifier
                    .padding(end = 4.dp)
                    .heightIn(min = 40.dp)
                    .clickable { onOpenPhotoStudio(photo.id) }
                    .testTag("detail_open_studio_button")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.AutoAwesome,
                        contentDescription = stringResource(R.string.cd_enhance_photo),
                        tint = MaterialTheme.colorScheme.onSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "Studio",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSecondary
                    )
                }
            }
            IconButton(
                onClick = { MediaActionHelper.sharePhoto(context, Uri.parse(photo.contentUri)) },
                modifier = Modifier.testTag("detail_share_button")
            ) {
                Icon(Icons.Filled.Share, contentDescription = stringResource(R.string.cd_share), tint = Color.White)
            }
            IconButton(
                onClick = { MediaActionHelper.openInExternalGallery(context, Uri.parse(photo.contentUri)) },
                modifier = Modifier.testTag("detail_open_gallery_button")
            ) {
                Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = stringResource(R.string.cd_open_gallery), tint = Color.White)
            }
            IconButton(
                onClick = {
                    val pending = MediaActionHelper.tryDeleteMediaStoreUris(context, listOf(Uri.parse(photo.contentUri)))
                    if (pending != null) {
                        deleteRequestLauncher.launch(IntentSenderRequest.Builder(pending.intentSender).build())
                    } else {
                        onDeletePhoto(photo.id)
                        onBack()
                    }
                },
                modifier = Modifier.testTag("detail_delete_button")
            ) {
                Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.cd_delete), tint = Color.White)
            }
        }

        // Expandable Details Sheet at bottom
        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth(),
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 18.dp, vertical = 10.dp)
            ) {
                // Sheet Handle & Toggle Row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { detailsExpanded = !detailsExpanded }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CategoryBadgePill(category = photo.effectiveCategory)
                        if (photo.userOverrideCategory != null) {
                            Text(
                                text = "Manual",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(
                            onClick = { showCategoryDialog = true },
                            modifier = Modifier.testTag("change_category_button")
                        ) {
                            Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Change Category")
                        }
                        Icon(
                            imageVector = if (detailsExpanded) Icons.Filled.ExpandMore else Icons.Filled.ExpandLess,
                            contentDescription = if (detailsExpanded) "Collapse details" else "Expand details"
                        )
                    }
                }

                AnimatedVisibility(visible = detailsExpanded) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 320.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline)

                        // Metadata Grid
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            DetailRow("File Path", photo.filePath.ifBlank { photo.folderName })
                            DetailRow("Size & Format", "${FormatUtils.formatBytes(photo.fileSizeBytes)} · ${photo.formatTag} · ${photo.orientation}")
                            DetailRow("Dimensions", FormatUtils.formatResolution(photo.width, photo.height))
                            DetailRow("Date", FormatUtils.formatDateTime(photo.createdAt))
                            photo.cameraMakeModel?.let { DetailRow("Camera EXIF", it) }
                            val placeStr = listOfNotNull(photo.city, photo.state, photo.country)
                                .filter { it.isNotBlank() }
                                .joinToString(", ")
                            if (placeStr.isNotEmpty() || photo.latitude != null) {
                                DetailRow(
                                    "Place / GPS",
                                    placeStr.ifEmpty { FormatUtils.formatCoordinates(photo.latitude, photo.longitude) }
                                )
                            }
                        }

                        // Detected Faces Strip
                        if (faces.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("Detected People (${faces.size})", style = MaterialTheme.typography.titleSmall)
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    faces.forEach { face ->
                                        val label = face.contactName ?: face.displayName ?: "Person"
                                        val thumbFile = face.faceThumbPath?.let { java.io.File(it) }?.takeIf { it.exists() }
                                        Surface(
                                            shape = RoundedCornerShape(999.dp),
                                            color = MaterialTheme.colorScheme.surfaceVariant,
                                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(start = 4.dp, end = 10.dp, top = 4.dp, bottom = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(7.dp)
                                            ) {
                                                if (thumbFile != null) {
                                                    AsyncImage(
                                                        model = ImageRequest.Builder(context)
                                                            .data(thumbFile)
                                                            .size(96)
                                                            .build(),
                                                        contentDescription = label,
                                                        contentScale = ContentScale.Crop,
                                                        modifier = Modifier
                                                            .size(28.dp)
                                                            .background(MaterialTheme.colorScheme.surface, CircleShape)
                                                            .graphicsLayer { clip = true; shape = CircleShape }
                                                    )
                                                } else {
                                                    Icon(
                                                        imageVector = Icons.Filled.Face,
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.primary,
                                                        modifier = Modifier.size(20.dp)
                                                    )
                                                }
                                                Text(
                                                    text = label,
                                                    style = MaterialTheme.typography.labelLarge,
                                                    modifier = Modifier.clickable {
                                                        face.clusterId?.let(onFilterByCluster)
                                                    }
                                                )
                                                if (face.smilingProb >= 0.60f) {
                                                    Text(
                                                        text = "· Smiling",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.secondary
                                                    )
                                                }
                                                if (face.clusterId != null) {
                                                    val clusterObj = allClusters.firstOrNull { it.id == face.clusterId }
                                                    Text(
                                                        text = if (label.startsWith("Person ")) "· Add Name" else "· Rename",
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
                                                    color = MaterialTheme.colorScheme.tertiary,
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

                        // Extracted OCR Text Box
                        if (photo.ocrText.isNotBlank()) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text("Extracted OCR Text", style = MaterialTheme.typography.titleSmall)
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            FilledTonalButton(
                                                onClick = {
                                                    MediaActionHelper.copyTextToClipboard(context, photo.fileName, photo.ocrText)
                                                    onShowMessage("Copied OCR text to clipboard")
                                                },
                                                modifier = Modifier.testTag("copy_ocr_text_button")
                                            ) {
                                                Icon(Icons.Filled.ContentCopy, contentDescription = stringResource(R.string.cd_copy_ocr), modifier = Modifier.size(15.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text("Copy")
                                            }
                                            OutlinedButton(
                                                onClick = { MediaActionHelper.sharePlainText(context, photo.ocrText) },
                                                modifier = Modifier.testTag("share_ocr_text_button")
                                            ) {
                                                Icon(Icons.Filled.Share, contentDescription = stringResource(R.string.cd_share_ocr), modifier = Modifier.size(15.dp))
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
                        Spacer(Modifier.height(4.dp))
                    }
                }
            }
        }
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
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(108.dp)
        )
        Text(
            text = value,
            style = MonoMetricStyle,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
    }
}

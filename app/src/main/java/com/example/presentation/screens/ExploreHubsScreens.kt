package com.example.presentation.screens

import android.Manifest
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MergeType
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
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
import com.example.data.local.FaceClusterEntity
import com.example.data.local.PlaceCountRow
import com.example.data.permissions.PermissionManager
import com.example.data.permissions.PermissionSnapshot
import com.example.domain.model.DeviceContact
import com.example.domain.model.PhotoCategory
import com.example.presentation.components.ContactPickerDialog
import com.example.presentation.components.categoryAccentColor
import com.example.presentation.components.categoryIcon
import com.example.ui.theme.MonoMetricStyle
import java.io.File

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PeopleScreen(
    clusters: List<FaceClusterEntity>,
    contacts: List<DeviceContact>,
    permissions: PermissionSnapshot,
    onClusterClick: (Long) -> Unit,
    onFilterMultiplePeople: (Set<Long>, Boolean) -> Unit,
    onRenameCluster: (Long, String) -> Unit,
    onLinkClusterToContact: (Long, DeviceContact) -> Unit,
    onMergeClusters: (Long, Long) -> Unit,
    onLoadContacts: (String) -> Unit,
    onRefreshPermissions: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    var searchPeopleQuery by remember { mutableStateOf("") }
    var multiSelectMode by remember { mutableStateOf(false) }
    var selectedClusterIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var matchAllTogether by remember { mutableStateOf(true) }

    var renameTarget by remember { mutableStateOf<FaceClusterEntity?>(null) }
    var linkTarget by remember { mutableStateOf<FaceClusterEntity?>(null) }
    var mergeSource by remember { mutableStateOf<FaceClusterEntity?>(null) }

    val contactsPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        onRefreshPermissions()
        if (granted) onLoadContacts("")
    }

    val visibleClusters = remember(clusters, searchPeopleQuery) {
        val q = searchPeopleQuery.trim().lowercase()
        if (q.isEmpty()) clusters else clusters.filter {
            it.displayName.lowercase().contains(q) ||
                it.contactName?.lowercase()?.contains(q) == true
        }
    }

    renameTarget?.let { cluster ->
        var text by remember(cluster.id) {
            mutableStateOf(if (cluster.displayName.startsWith("Person ")) "" else cluster.displayName)
        }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Name This Person") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it },
                        label = { Text("Enter name (e.g., Rahul, Mom)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedButton(
                        onClick = {
                            renameTarget = null
                            if (permissions.hasContacts) onLoadContacts("")
                            linkTarget = cluster
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Filled.Contacts, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Or Pick From Phone Contacts")
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (text.isNotBlank()) onRenameCluster(cluster.id, text)
                        renameTarget = null
                    }
                ) { Text("Save Name") }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text("Cancel") }
            }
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
        val candidates = clusters.filter { it.id != source.id }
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
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(target.displayName, style = MaterialTheme.typography.titleMedium)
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
            // Header + Multi-Person Chooser Toggle
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("People", style = MaterialTheme.typography.headlineMedium)
                    Text(
                        text = if (multiSelectMode || selectedClusterIds.isNotEmpty()) {
                            "Choose 2+ people to find photos of them together"
                        } else {
                            "Tap a face to see all photos, or choose multiple people"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (clusters.isNotEmpty()) {
                    FilterChip(
                        selected = multiSelectMode || selectedClusterIds.isNotEmpty(),
                        onClick = {
                            if (multiSelectMode || selectedClusterIds.isNotEmpty()) {
                                multiSelectMode = false
                                selectedClusterIds = emptySet()
                            } else {
                                multiSelectMode = true
                            }
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = if (multiSelectMode || selectedClusterIds.isNotEmpty()) Icons.Filled.Close else Icons.Filled.Group,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        label = {
                            Text(if (multiSelectMode || selectedClusterIds.isNotEmpty()) "Done" else "Choose 2+")
                        },
                        modifier = Modifier.testTag("people_multi_select_toggle")
                    )
                }
            }

            // Quick Search by Person Name
            if (clusters.isNotEmpty()) {
                OutlinedTextField(
                    value = searchPeopleQuery,
                    onValueChange = { searchPeopleQuery = it },
                    placeholder = { Text("Search person by name…") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                    trailingIcon = {
                        if (searchPeopleQuery.isNotEmpty()) {
                            IconButton(onClick = { searchPeopleQuery = "" }) {
                                Icon(Icons.Filled.Close, contentDescription = "Clear person search")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surface,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outline
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 4.dp)
                        .testTag("people_search_input")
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
                        Icon(
                            imageVector = Icons.Filled.Face,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(56.dp)
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = if (clusters.isEmpty()) "No Faces Grouped Yet" else "No Person Named \"$searchPeopleQuery\"",
                            style = MaterialTheme.typography.titleLarge
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = if (clusters.isEmpty()) {
                                "Detected faces automatically separate into individual portraits here as indexing runs."
                            } else {
                                "Try another name or tap \"Add Name\" under any face circle."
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
                            bottom = if (selectedClusterIds.isNotEmpty()) 140.dp else 20.dp
                        ),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("people_cluster_grid")
                    ) {
                        items(visibleClusters, key = { it.id }) { cluster ->
                            val isSelected = cluster.id in selectedClusterIds
                            PersonCircleItem(
                                cluster = cluster,
                                isSelected = isSelected,
                                multiSelectActive = multiSelectMode || selectedClusterIds.isNotEmpty(),
                                onClick = {
                                    if (multiSelectMode || selectedClusterIds.isNotEmpty()) {
                                        selectedClusterIds = if (isSelected) {
                                            selectedClusterIds - cluster.id
                                        } else {
                                            selectedClusterIds + cluster.id
                                        }
                                    } else {
                                        onClusterClick(cluster.id)
                                    }
                                },
                                onLongClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    multiSelectMode = true
                                    selectedClusterIds = if (isSelected) {
                                        selectedClusterIds - cluster.id
                                    } else {
                                        selectedClusterIds + cluster.id
                                    }
                                },
                                onRename = { renameTarget = cluster },
                                onLinkContact = {
                                    if (permissions.hasContacts) onLoadContacts("")
                                    linkTarget = cluster
                                },
                                onMerge = { mergeSource = cluster }
                            )
                        }
                    }
                }
            }
        }

        // Floating Multi-Person Action Bar (Filter 2+ People Together in Same Photo!)
        AnimatedVisibility(
            visible = selectedClusterIds.isNotEmpty(),
            enter = slideInVertically(initialOffsetY = { it }),
            exit = slideOutVertically(targetOffsetY = { it }),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(14.dp)
        ) {
            val selectedList = clusters.filter { it.id in selectedClusterIds }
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
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = selectedList.joinToString(" + ") { it.displayName },
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (selectedClusterIds.size > 1) {
                                    if (matchAllTogether) "Photos containing ALL selected people together" else "Photos containing ANY selected person"
                                } else {
                                    "Tap another face to find photos together"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (selectedClusterIds.size == 2) {
                            val pair = selectedClusterIds.toList()
                            TextButton(
                                onClick = {
                                    onMergeClusters(pair[0], pair[1])
                                    selectedClusterIds = emptySet()
                                    multiSelectMode = false
                                }
                            ) {
                                Text("Merge Same")
                            }
                        }
                    }

                    if (selectedClusterIds.size > 1) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = matchAllTogether,
                                onClick = { matchAllTogether = true },
                                label = { Text("Together (Same Photo)") },
                                modifier = Modifier.testTag("people_mode_together_chip")
                            )
                            FilterChip(
                                selected = !matchAllTogether,
                                onClick = { matchAllTogether = false },
                                label = { Text("Any Selected") },
                                modifier = Modifier.testTag("people_mode_any_chip")
                            )
                        }
                    }

                    Button(
                        onClick = {
                            onFilterMultiplePeople(selectedClusterIds, matchAllTogether)
                            selectedClusterIds = emptySet()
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
                                selectedClusterIds.size == 1 -> "Show ${selectedList.firstOrNull()?.displayName}'s Photos"
                                matchAllTogether -> "Find ${selectedClusterIds.size} People Together"
                                else -> "Show Photos of Any (${selectedClusterIds.size})"
                            },
                            style = MaterialTheme.typography.titleSmall
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PersonCircleItem(
    cluster: FaceClusterEntity,
    isSelected: Boolean,
    multiSelectActive: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onRename: () -> Unit,
    onLinkContact: () -> Unit,
    onMerge: () -> Unit
) {
    val context = LocalContext.current
    var menuOpen by remember { mutableStateOf(false) }
    val isUnnamed = cluster.displayName.startsWith("Person ") && cluster.contactId == null
    val thumbFile = remember(cluster.representativeThumbPath) {
        cluster.representativeThumbPath?.let { File(it) }?.takeIf { it.exists() }
    }
    val imageModel: Any? = thumbFile ?: cluster.representativePhotoUri?.let { Uri.parse(it) }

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
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .border(
                        width = if (isSelected) 3.dp else 1.5.dp,
                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                        shape = CircleShape
                    )
            ) {
                if (imageModel != null) {
                    AsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(imageModel)
                            .size(220)
                            .bitmapConfig(Bitmap.Config.RGB_565)
                            .crossfade(false)
                            .build(),
                        contentDescription = cluster.displayName,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        imageVector = Icons.Filled.Face,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(44.dp)
                    )
                }
            }

            if (isSelected) {
                Icon(
                    imageVector = Icons.Filled.CheckCircle,
                    contentDescription = "Selected person",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(26.dp)
                        .background(MaterialTheme.colorScheme.background, CircleShape)
                )
            } else if (!multiSelectActive) {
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
                            text = { Text("Add / Edit Name") },
                            leadingIcon = { Icon(Icons.Filled.Edit, contentDescription = null) },
                            onClick = {
                                menuOpen = false
                                onRename()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Link to Contact") },
                            leadingIcon = { Icon(Icons.Filled.Contacts, contentDescription = null) },
                            onClick = {
                                menuOpen = false
                                onLinkContact()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Merge Cluster") },
                            leadingIcon = { Icon(Icons.Filled.MergeType, contentDescription = null) },
                            onClick = {
                                menuOpen = false
                                onMerge()
                            }
                        )
                    }
                }
            }

            // Photo count badge at bottom-right of face circle
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier.align(Alignment.BottomEnd)
            ) {
                Text(
                    text = "${cluster.photoCount}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                )
            }
        }

        Spacer(Modifier.height(6.dp))

        if (isUnnamed) {
            Text(
                text = "+ Add Name",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                modifier = Modifier
                    .clickable(onClick = onRename)
                    .padding(vertical = 2.dp)
            )
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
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
        Triple(PhotoCategory.HANDWRITTEN_PAPER, "Handwritten Paper & Notes", "Notebooks, sketches, pen ink & irregular baselines"),
        Triple(PhotoCategory.TYPED_DOCUMENT, "Typed & Printed Documents", "Printed pages, forms, books & dense OCR blocks"),
        Triple(PhotoCategory.SCREENSHOT, "Screenshots", "Phone screen captures, chats & app UI frames"),
        Triple(PhotoCategory.RECEIPT_BILL, "Receipts & Bills", "Invoices, totals, tax summaries & itemized bills"),
        Triple(PhotoCategory.ID_CARD, "ID Cards & Passports", "Identity cards, licenses & official credentials"),
        Triple(PhotoCategory.WHITEBOARD, "Whiteboards & Slides", "Meeting boards, lectures & classroom captures")
    )

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("documents_hub_list"),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Documents Hub", style = MaterialTheme.typography.headlineMedium)
            Text(
                text = "Classified offline via ML Kit OCR geometry, Image Labeling, EXIF & keyword rules.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(4.dp))
        }

        items(hubs, key = { it.first.dbValue }) { (category, title, subtitle) ->
            val count = categoryCounts[category] ?: 0
            val accent = categoryAccentColor(category)

            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onCategoryClick(category) }
                    .testTag("doc_hub_card_${category.dbValue.lowercase()}")
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = accent.copy(alpha = 0.16f),
                        modifier = Modifier.size(52.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = categoryIcon(category),
                                contentDescription = null,
                                tint = accent,
                                modifier = Modifier.size(26.dp)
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
                            maxLines = 2
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = count.toString(),
                            style = MaterialTheme.typography.headlineSmall,
                            color = accent
                        )
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = "Open $title",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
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
    onRefreshPermissions: () -> Unit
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
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Places & Locations", style = MaterialTheme.typography.headlineMedium)
            Text(
                text = "EXIF GPS coordinates grouped into 2 km offline spatial grid caches.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(10.dp))

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.MyLocation,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(26.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Near Current Location", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = if (permissions.hasCoarseLocation) "Find photos captured within 25 km of you" else "Grant location permission to filter Near Me",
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
                        modifier = Modifier.testTag("places_near_me_button")
                    ) {
                        Text(if (permissions.hasCoarseLocation) "Filter" else "Grant")
                    }
                }
            }
        }

        if (placesByCountry.isEmpty()) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 48.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.Filled.Public,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(52.dp)
                        )
                        Spacer(Modifier.height(10.dp))
                        Text("No Geotagged Photos Yet", style = MaterialTheme.typography.titleLarge)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Grant Media Location access so EXIF GPS coordinates are read during indexing.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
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
                            .clickable { onCountryClick(country) }
                            .padding(top = 8.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Filled.Public, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                            Text(country, style = MaterialTheme.typography.titleLarge)
                        }
                        Text("$countryTotal photos", style = MonoMetricStyle, color = MaterialTheme.colorScheme.primary)
                    }
                }

                items(cities, key = { "${it.country}_${it.city}" }) { place ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onCityClick(place.city) }
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(10.dp))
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
                                        modifier = Modifier.align(Alignment.Center)
                                    )
                                }
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(place.city, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = "${place.totalCount} photo${if (place.totalCount == 1) "" else "s"}",
                                    style = MonoMetricStyle,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = "Filter by ${place.city}",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

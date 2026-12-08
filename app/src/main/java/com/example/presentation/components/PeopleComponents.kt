package com.example.presentation.components

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.MergeType
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.data.local.FaceClusterEntity
import com.example.ui.theme.MonoMetricStyle
import java.io.File

/**
 * Returns true if this cluster still has an auto-generated placeholder label ("Person 1", etc.).
 */
fun FaceClusterEntity.isUnnamedPerson(): Boolean =
    displayName.startsWith("Person ") && contactId == null

/**
 * Reusable circular cropped face portrait avatar for Google Photos-style People rows, dialogs, and chips.
 */
@Composable
fun PersonFaceAvatar(
    thumbPath: String?,
    fallbackPhotoUri: String?,
    contentDescription: String,
    size: Dp,
    borderColor: Color = MaterialTheme.colorScheme.outline,
    borderWidth: Dp = 1.5.dp,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val thumbFile = remember(thumbPath) {
        thumbPath?.let { File(it) }?.takeIf { it.exists() }
    }
    val imageModel: Any? = thumbFile ?: fallbackPhotoUri?.let { Uri.parse(it) }
    val decodePx = remember(size) { (size.value * 3f).toInt().coerceIn(72, 260) }

    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .border(width = borderWidth, color = borderColor, shape = CircleShape),
        contentAlignment = Alignment.Center
    ) {
        if (imageModel != null) {
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(imageModel)
                    .size(decodePx)
                    .bitmapConfig(Bitmap.Config.RGB_565)
                    .crossfade(false)
                    .build(),
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                imageVector = Icons.Filled.Face,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(size * 0.52f)
            )
        }
    }
}

/**
 * Google Photos-style "Who is this?" / "Name This Person" dialog:
 * - Shows a large circular face portrait & photo count of the person being named
 * - Suggests existing named people as you type so typing the same name merges duplicate faces cleanly
 * - Also offers one-tap Phone Contacts linking
 */
@Composable
fun NamePersonDialog(
    cluster: FaceClusterEntity,
    allClusters: List<FaceClusterEntity>,
    onSaveName: (String) -> Unit,
    onMergeIntoExisting: (targetClusterId: Long) -> Unit,
    onPickContact: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    var text by remember(cluster.id) {
        mutableStateOf(if (cluster.isUnnamedPerson()) "" else cluster.displayName)
    }

    val existingNamedSuggestions = remember(text, allClusters, cluster.id) {
        val q = text.trim().lowercase()
        allClusters
            .filter { candidate ->
                candidate.id != cluster.id &&
                    !candidate.isHidden &&
                    !candidate.isUnnamedPerson() &&
                    (q.isEmpty() || candidate.displayName.lowercase().contains(q))
            }
            .sortedWith(
                compareByDescending<FaceClusterEntity> {
                    q.isNotEmpty() && it.displayName.equals(q, ignoreCase = true)
                }.thenByDescending { it.photoCount }
            )
            .take(4)
    }

    val exactExistingMatch = remember(text, existingNamedSuggestions) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) null
        else existingNamedSuggestions.firstOrNull { it.displayName.equals(trimmed, ignoreCase = true) }
    }

    fun submitName() {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        if (exactExistingMatch != null) {
            onMergeIntoExisting(exactExistingMatch.id)
        } else {
            onSaveName(trimmed)
        }
        onDismiss()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                PersonFaceAvatar(
                    thumbPath = cluster.representativeThumbPath,
                    fallbackPhotoUri = cluster.representativePhotoUri,
                    contentDescription = cluster.displayName,
                    size = 54.dp,
                    borderColor = MaterialTheme.colorScheme.primary,
                    borderWidth = 2.dp
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (cluster.isUnnamedPerson()) "Who is this?" else "Edit Person Name",
                        style = MaterialTheme.typography.titleLarge
                    )
                    Text(
                        text = "Found in ${cluster.photoCount} photo${if (cluster.photoCount == 1) "" else "s"}",
                        style = MonoMetricStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("Enter name (e.g., Rahul, Mom, Priya)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Words,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(onDone = { submitName() }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("name_person_text_field")
                )

                if (exactExistingMatch != null) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.78f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.MergeType,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "\"${exactExistingMatch.displayName}\" already exists (${exactExistingMatch.photoCount} photos). Saving will merge both faces together.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                    }
                }

                if (existingNamedSuggestions.isNotEmpty()) {
                    Text(
                        text = if (text.isBlank()) "Or merge with a named person:" else "Matching named people (tap to merge):",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 156.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(existingNamedSuggestions, key = { it.id }) { candidate ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        onMergeIntoExisting(candidate.id)
                                        onDismiss()
                                    }
                                    .testTag("name_person_merge_suggestion_${candidate.id}")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    PersonFaceAvatar(
                                        thumbPath = candidate.representativeThumbPath,
                                        fallbackPhotoUri = candidate.representativePhotoUri,
                                        contentDescription = candidate.displayName,
                                        size = 34.dp
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = candidate.displayName,
                                            style = MaterialTheme.typography.titleSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${candidate.photoCount} photos · Tap to merge",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Icon(
                                        imageVector = Icons.Filled.MergeType,
                                        contentDescription = "Merge",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                if (onPickContact != null) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                    OutlinedButton(
                        onClick = {
                            onDismiss()
                            onPickContact()
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("name_person_pick_contact_button")
                    ) {
                        Icon(Icons.Filled.Contacts, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Pick From Phone Contacts")
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { submitName() },
                enabled = text.isNotBlank(),
                modifier = Modifier.testTag("name_person_save_button")
            ) {
                Text(if (exactExistingMatch != null) "Merge & Save" else "Save Name")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

/**
 * Google Photos-style horizontal circular People strip for HomeSearchScreen:
 * - In default mode: shows all distinct people found ("People (14)") with a "See All" link and quick "+ Name" taps.
 * - In live search autocomplete mode: shows matching people as the user types a name so one tap filters that person.
 */
@Composable
fun PeopleSearchStrip(
    clusters: List<FaceClusterEntity>,
    totalDistinctPeople: Int,
    isSearchSuggestionMode: Boolean,
    selectedClusterIds: Set<Long>,
    onSelectPerson: (FaceClusterEntity) -> Unit,
    onNamePerson: (FaceClusterEntity) -> Unit,
    onOpenPeopleHub: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (clusters.isEmpty()) return

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag(if (isSearchSuggestionMode) "search_people_suggestions_strip" else "home_people_strip"),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = if (isSearchSuggestionMode) {
                    "Matching People (${clusters.size})"
                } else {
                    "People ($totalDistinctPeople found)"
                },
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (!isSearchSuggestionMode) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onOpenPeopleHub)
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                        .testTag("home_people_see_all_button")
                ) {
                    Text(
                        text = "View All",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = "View all people",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }

        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(end = 6.dp)
        ) {
            items(clusters, key = { it.id }) { cluster ->
                val isSelected = cluster.id in selectedClusterIds
                val unnamed = cluster.isUnnamedPerson()
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .width(66.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onSelectPerson(cluster) }
                        .padding(vertical = 2.dp)
                        .testTag("home_person_avatar_${cluster.id}")
                ) {
                    Box {
                        PersonFaceAvatar(
                            thumbPath = cluster.representativeThumbPath,
                            fallbackPhotoUri = cluster.representativePhotoUri,
                            contentDescription = cluster.displayName,
                            size = 56.dp,
                            borderColor = when {
                                isSelected -> MaterialTheme.colorScheme.primary
                                cluster.isPinned -> MaterialTheme.colorScheme.secondary
                                else -> MaterialTheme.colorScheme.outline
                            },
                            borderWidth = if (isSelected || cluster.isPinned) 2.5.dp else 1.5.dp
                        )
                        if (cluster.isPinned) {
                            Icon(
                                imageVector = Icons.Filled.Star,
                                contentDescription = "Pinned",
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .size(16.dp)
                                    .background(MaterialTheme.colorScheme.background, CircleShape)
                                    .padding(2.dp)
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier.align(Alignment.BottomEnd)
                        ) {
                            Text(
                                text = "${cluster.photoCount}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                            )
                        }
                    }

                    Spacer(Modifier.height(4.dp))

                    if (unnamed) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.8f),
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .clickable { onNamePerson(cluster) }
                                .testTag("home_person_add_name_${cluster.id}")
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Add,
                                    contentDescription = "Add name",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(11.dp)
                                )
                                Text(
                                    text = "Name",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1
                                )
                            }
                        }
                    } else {
                        Text(
                            text = cluster.displayName,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    }
}

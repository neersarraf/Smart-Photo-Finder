package com.example.presentation.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.DataUsage
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.local.FaceClusterEntity
import com.example.data.local.FolderCountRow
import com.example.data.local.PlaceCountRow
import com.example.domain.model.DatePreset
import com.example.domain.model.FaceFilterMode
import com.example.domain.model.LocationFilterMode
import com.example.domain.model.OrientationFilter
import com.example.domain.model.PhotoCategory
import com.example.domain.model.PhotoFilterCriteria
import com.example.domain.model.ResolutionFilter
import com.example.domain.model.SizePreset
import com.example.presentation.util.FormatUtils
import com.example.ui.theme.MonoMetricStyle

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AdvancedFilterBottomSheet(
    draft: PhotoFilterCriteria,
    matchCount: Int,
    folders: List<FolderCountRow>,
    places: List<PlaceCountRow>,
    faceClusters: List<FaceClusterEntity>,
    onUpdateDraft: ((PhotoFilterCriteria) -> PhotoFilterCriteria) -> Unit,
    onRequestNearMe: () -> Unit,
    onResetAll: () -> Unit,
    onApply: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showDateRangeDialog by remember { mutableStateOf(false) }

    val minMb = ((draft.minSizeBytes ?: 0L) / (1024f * 1024f)).coerceIn(0f, 30f)
    val maxMb = ((draft.maxSizeBytes ?: (30L * 1024L * 1024L)) / (1024f * 1024f)).coerceIn(minMb, 30f)

    if (showDateRangeDialog) {
        val dateRangeState = rememberDateRangePickerState(
            initialSelectedStartDateMillis = draft.dateFromMillis,
            initialSelectedEndDateMillis = draft.dateToMillis
        )
        DatePickerDialog(
            onDismissRequest = { showDateRangeDialog = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        onUpdateDraft {
                            it.copy(
                                datePreset = DatePreset.CUSTOM,
                                dateFromMillis = dateRangeState.selectedStartDateMillis,
                                dateToMillis = dateRangeState.selectedEndDateMillis?.plus(86_399_999L)
                            )
                        }
                        showDateRangeDialog = false
                    }
                ) { Text("Apply Range") }
            },
            dismissButton = {
                TextButton(onClick = { showDateRangeDialog = false }) { Text("Cancel") }
            }
        ) {
            DateRangePicker(state = dateRangeState, modifier = Modifier.height(420.dp))
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
        ) {
            // Sheet Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        text = "Advanced Multi-Filter",
                        style = MaterialTheme.typography.headlineSmall
                    )
                    Text(
                        text = "Combine any number of on-device signals",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(
                    onClick = onResetAll,
                    modifier = Modifier.testTag("filter_reset_all_button")
                ) {
                    Text("Reset All")
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline)

            LazyColumn(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 1. Document Type
                item {
                    ExpandableFilterSection(
                        title = "Document & Paper Type",
                        icon = Icons.Filled.Description,
                        initiallyExpanded = true,
                        badge = draft.categories.size.takeIf { it > 0 }?.toString()
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            PhotoCategory.entries.forEach { cat ->
                                val selected = cat in draft.categories
                                FilterChip(
                                    selected = selected,
                                    onClick = {
                                        onUpdateDraft { cur ->
                                            val next = if (selected) cur.categories - cat else cur.categories + cat
                                            cur.copy(categories = next)
                                        }
                                    },
                                    label = { Text(cat.displayName) }
                                )
                            }
                        }
                    }
                }

                // 2. File Size
                item {
                    ExpandableFilterSection(
                        title = "File Size & Large/Duplicates",
                        icon = Icons.Filled.DataUsage,
                        initiallyExpanded = true,
                        badge = if (draft.effectiveMinSizeBytes() != null || draft.effectiveMaxSizeBytes() != null || draft.onlyLargeOrDuplicates) "Active" else null
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            SizePreset.entries.forEach { preset ->
                                val selected = draft.sizePreset == preset
                                FilterChip(
                                    selected = selected,
                                    onClick = {
                                        onUpdateDraft { cur ->
                                            cur.copy(
                                                sizePreset = if (selected) null else preset,
                                                minSizeBytes = null,
                                                maxSizeBytes = null
                                            )
                                        }
                                    },
                                    label = { Text(preset.label) }
                                )
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Custom MB Range", style = MaterialTheme.typography.labelMedium)
                            Text(
                                text = "${minMb.toInt()} MB – ${if (maxMb >= 30f) "30+ MB" else "${maxMb.toInt()} MB"}",
                                style = MonoMetricStyle,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        RangeSlider(
                            value = minMb..maxMb,
                            onValueChange = { range ->
                                onUpdateDraft { cur ->
                                    cur.copy(
                                        sizePreset = null,
                                        minSizeBytes = if (range.start <= 0.1f) null else (range.start * 1024f * 1024f).toLong(),
                                        maxSizeBytes = if (range.endInclusive >= 29.9f) null else (range.endInclusive * 1024f * 1024f).toLong()
                                    )
                                }
                            },
                            valueRange = 0f..30f
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Duplicate / Very Large (>5 MB)",
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Switch(
                                checked = draft.onlyLargeOrDuplicates,
                                onCheckedChange = { checked ->
                                    onUpdateDraft { it.copy(onlyLargeOrDuplicates = checked) }
                                }
                            )
                        }
                    }
                }

                // 3. People / Faces
                item {
                    ExpandableFilterSection(
                        title = "People & Faces",
                        icon = Icons.Filled.Face,
                        badge = if (draft.faceFilterMode != null || draft.selectedClusterIds.isNotEmpty()) "Active" else null
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(
                                FaceFilterMode.ANY_FACE,
                                FaceFilterMode.SINGLE_PERSON,
                                FaceFilterMode.GROUP_3_PLUS,
                                FaceFilterMode.NO_FACES
                            ).forEach { mode ->
                                val selected = draft.faceFilterMode == mode
                                FilterChip(
                                    selected = selected,
                                    onClick = {
                                        onUpdateDraft { cur ->
                                            cur.copy(faceFilterMode = if (selected) null else mode)
                                        }
                                    },
                                    label = { Text(mode.label) }
                                )
                            }
                        }
                        if (faceClusters.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Recognized People / Contacts",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (draft.selectedClusterIds.size > 1) {
                                    FilterChip(
                                        selected = draft.peopleMatchAll,
                                        onClick = {
                                            onUpdateDraft { it.copy(peopleMatchAll = !it.peopleMatchAll) }
                                        },
                                        label = {
                                            Text(if (draft.peopleMatchAll) "Together (Same Photo)" else "Any Selected")
                                        }
                                    )
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                faceClusters.take(24).forEach { cluster ->
                                    val selected = cluster.id in draft.selectedClusterIds
                                    FilterChip(
                                        selected = selected,
                                        onClick = {
                                            onUpdateDraft { cur ->
                                                val next = if (selected) cur.selectedClusterIds - cluster.id else cur.selectedClusterIds + cluster.id
                                                cur.copy(selectedClusterIds = next)
                                            }
                                        },
                                        label = { Text("${cluster.displayName} (${cluster.photoCount})") }
                                    )
                                }
                            }
                        }
                    }
                }

                // 4. Places / Location
                item {
                    ExpandableFilterSection(
                        title = "Places & GPS Location",
                        icon = Icons.Filled.LocationOn,
                        badge = if (draft.locationFilterMode != null || draft.selectedCities.isNotEmpty() || draft.selectedCountries.isNotEmpty()) "Active" else null
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(LocationFilterMode.HAS_LOCATION, LocationFilterMode.NO_LOCATION).forEach { mode ->
                                val selected = draft.locationFilterMode == mode
                                FilterChip(
                                    selected = selected,
                                    onClick = {
                                        onUpdateDraft { cur ->
                                            cur.copy(locationFilterMode = if (selected) null else mode)
                                        }
                                    },
                                    label = { Text(mode.label) }
                                )
                            }
                            FilterChip(
                                selected = draft.locationFilterMode == LocationFilterMode.NEAR_ME,
                                onClick = {
                                    if (draft.locationFilterMode == LocationFilterMode.NEAR_ME) {
                                        onUpdateDraft { it.copy(locationFilterMode = null) }
                                    } else {
                                        onRequestNearMe()
                                    }
                                },
                                leadingIcon = {
                                    Icon(Icons.Filled.MyLocation, contentDescription = null, modifier = Modifier.size(16.dp))
                                },
                                label = { Text("Near Me") }
                            )
                        }
                        if (places.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                places.take(12).forEach { place ->
                                    val selected = place.city in draft.selectedCities
                                    FilterChip(
                                        selected = selected,
                                        onClick = {
                                            onUpdateDraft { cur ->
                                                val next = if (selected) cur.selectedCities - place.city else cur.selectedCities + place.city
                                                cur.copy(selectedCities = next)
                                            }
                                        },
                                        label = { Text("${place.city} (${place.totalCount})") }
                                    )
                                }
                            }
                        }
                    }
                }

                // 5. Date Range
                item {
                    ExpandableFilterSection(
                        title = "Date Range",
                        icon = Icons.Filled.CalendarMonth,
                        badge = draft.datePreset?.label
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(
                                DatePreset.TODAY,
                                DatePreset.LAST_7_DAYS,
                                DatePreset.LAST_30_DAYS,
                                DatePreset.THIS_YEAR
                            ).forEach { preset ->
                                val selected = draft.datePreset == preset
                                FilterChip(
                                    selected = selected,
                                    onClick = {
                                        onUpdateDraft { cur ->
                                            cur.copy(
                                                datePreset = if (selected) null else preset,
                                                dateFromMillis = null,
                                                dateToMillis = null
                                            )
                                        }
                                    },
                                    label = { Text(preset.label) }
                                )
                            }
                            FilterChip(
                                selected = draft.datePreset == DatePreset.CUSTOM,
                                onClick = { showDateRangeDialog = true },
                                label = {
                                    Text(
                                        if (draft.datePreset == DatePreset.CUSTOM && draft.dateFromMillis != null) {
                                            "${FormatUtils.formatShortDate(draft.dateFromMillis)} – ${FormatUtils.formatShortDate(draft.dateToMillis ?: System.currentTimeMillis())}"
                                        } else {
                                            "Custom Dates…"
                                        }
                                    )
                                }
                            )
                        }
                    }
                }

                // 6. Source Folders
                item {
                    val presetFolders = listOf("Camera", "WhatsApp", "Downloads", "Screenshots", "Instagram", "Telegram")
                    val allFolders = (presetFolders + folders.map { it.folderName }).distinctBy { it.lowercase() }
                    ExpandableFilterSection(
                        title = "Source Folders",
                        icon = Icons.Filled.Folder,
                        badge = draft.folders.size.takeIf { it > 0 }?.toString()
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            allFolders.take(16).forEach { folderName ->
                                val selected = draft.folders.any { it.equals(folderName, ignoreCase = true) }
                                FilterChip(
                                    selected = selected,
                                    onClick = {
                                        onUpdateDraft { cur ->
                                            val next = if (selected) {
                                                cur.folders.filterNot { it.equals(folderName, ignoreCase = true) }.toSet()
                                            } else {
                                                cur.folders + folderName
                                            }
                                            cur.copy(folders = next)
                                        }
                                    },
                                    label = { Text(folderName) }
                                )
                            }
                        }
                    }
                }

                // 7. Resolution, Orientation & Format
                item {
                    ExpandableFilterSection(
                        title = "Resolution, Orientation & Format",
                        icon = Icons.Filled.Tune,
                        badge = if (draft.resolutionFilter != null || draft.orientationFilter != null || draft.formats.isNotEmpty()) "Active" else null
                    ) {
                        Text("Resolution", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(4.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            ResolutionFilter.entries.forEach { res ->
                                val selected = draft.resolutionFilter == res
                                FilterChip(
                                    selected = selected,
                                    onClick = { onUpdateDraft { it.copy(resolutionFilter = if (selected) null else res) } },
                                    label = { Text("${res.label} (${res.description})") }
                                )
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Text("Orientation", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(4.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            OrientationFilter.entries.forEach { orient ->
                                val selected = draft.orientationFilter == orient
                                FilterChip(
                                    selected = selected,
                                    onClick = { onUpdateDraft { it.copy(orientationFilter = if (selected) null else orient) } },
                                    label = { Text(orient.label) }
                                )
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Text("File Format", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(4.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("JPG", "PNG", "WEBP", "HEIC").forEach { fmt ->
                                val selected = fmt in draft.formats
                                FilterChip(
                                    selected = selected,
                                    onClick = {
                                        onUpdateDraft { cur ->
                                            cur.copy(formats = if (selected) cur.formats - fmt else cur.formats + fmt)
                                        }
                                    },
                                    label = { Text(fmt) }
                                )
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline)

            // Sticky Primary CTA with Live Count Preview
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier.height(50.dp)
                ) {
                    Text("Cancel")
                }
                Button(
                    onClick = onApply,
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .testTag("apply_filters_button"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text(
                        text = "Show $matchCount Matching Photo${if (matchCount == 1) "" else "s"}",
                        style = MaterialTheme.typography.titleMedium
                    )
                }
            }
        }
    }
}

@Composable
private fun ExpandableFilterSection(
    title: String,
    icon: ImageVector,
    initiallyExpanded: Boolean = false,
    badge: String? = null,
    content: @Composable () -> Unit
) {
    var expanded by remember { mutableStateOf(initiallyExpanded) }
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f)
                )
                if (badge != null) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Text(
                            text = badge,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                }
                Icon(
                    imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = if (expanded) "Collapse $title" else "Expand $title",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            AnimatedVisibility(visible = expanded) {
                Column(modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp)) {
                    content()
                }
            }
        }
    }
}

package com.example.presentation.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FilterNone
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.FaceClusterEntity
import com.example.data.local.FilterQueryBuilder
import com.example.data.local.FolderCountRow
import com.example.data.local.PlaceCountRow
import com.example.data.local.SavedSearchShortcutEntity
import com.example.domain.model.PhotoCategory
import com.example.domain.model.TimelineMonthSummary
import com.example.domain.model.TimelineYearSummary
import com.example.ui.theme.MonoMetricStyle

private val SmartVoicePrompts = listOf(
    "2024 screenshots",
    "pichle mahine ke bills",
    "solo smiling",
    "aaj ke photos",
    "marksheet",
    "handwritten notes"
)

private fun shortcutIconForKey(iconKey: String): ImageVector = when (iconKey) {
    "PERSON" -> Icons.Filled.Face
    "DOCUMENT" -> Icons.Filled.Description
    "PLACE" -> Icons.Filled.LocationOn
    "DATE" -> Icons.Filled.CalendarMonth
    "FAVORITE" -> Icons.Filled.Favorite
    else -> Icons.Filled.Bookmark
}

private fun formatCompactCount(count: Int): String = when {
    count >= 10_000 -> "${count / 1000}k"
    count >= 1_000 -> String.format("%.1fk", count / 1000f).replace(".0k", "k")
    else -> count.toString()
}

/**
 * Full-screen Smart Search Hub overlay opened when tapping the Home search pill.
 * Provides instant zero-latency (<5ms) type-ahead across People, Saved Shortcuts,
 * Years/Months, Places, Folders, Categories, and AI Scene Tags + Hindi/English Voice Search.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SmartSearchHubOverlay(
    initialQuery: String,
    onSubmitQuery: (String) -> Unit,
    onClose: () -> Unit,
    onLaunchVoiceSearch: () -> Unit,
    onOpenCameraSearch: () -> Unit,
    onPickPersonPhoto: () -> Unit,
    onPickSimilarPhoto: () -> Unit,
    faceClusters: List<FaceClusterEntity>,
    savedShortcuts: List<SavedSearchShortcutEntity>,
    timelineYears: List<TimelineYearSummary>,
    places: List<PlaceCountRow>,
    folders: List<FolderCountRow>,
    recentSearches: List<String>,
    topSceneTags: List<String>,
    onSelectPerson: (Long) -> Unit,
    onSelectPeopleTogether: (Set<Long>, String) -> Unit = { _, _ -> },
    onApplyShortcut: (SavedSearchShortcutEntity) -> Unit,
    onDeleteShortcut: (SavedSearchShortcutEntity) -> Unit,
    onSelectYear: (Int) -> Unit,
    onSelectMonth: (Int, Int) -> Unit,
    onSelectCity: (String) -> Unit,
    onSelectFolder: (String) -> Unit,
    onSelectCategory: (PhotoCategory) -> Unit,
    onRemoveRecentSearch: (String) -> Unit,
    onClearRecentSearches: () -> Unit
) {
    BackHandler(enabled = true) { onClose() }

    // Keep typing 100% in-memory inside the Search Hub so keystrokes ("B", "B2") trigger
    // ZERO SQLite queries while typing — pure 120fps instant filtering!
    var draftQuery by remember(initialQuery) { mutableStateOf(initialQuery) }

    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    val cleanQuery = draftQuery.trim().lowercase()
    val visiblePeople = remember(faceClusters) {
        val active = faceClusters.filter { !it.isHidden }
        val recurring = active.filter { it.photoCount >= 2 || !it.isUnnamedPerson() || it.isPinned }
        if (recurring.isNotEmpty()) recurring else active
    }

    val matchedTogetherPeople = remember(visiblePeople, draftQuery) {
        val parsed = FilterQueryBuilder.parseNaturalSearchQuery(draftQuery, preserveConjunctions = true)
        val segments = FilterQueryBuilder.splitMultiPersonQuerySegments(parsed.remainingQuery)
        if (segments.size < 2 || visiblePeople.size < 2) {
            emptyList()
        } else {
            val ranked = visiblePeople.sortedWith(
                compareByDescending<FaceClusterEntity> { it.isPinned }
                    .thenByDescending { it.photoCount }
            )
            val resolved = mutableListOf<FaceClusterEntity>()
            val usedIds = HashSet<Long>()
            var allMatched = true
            for (seg in segments) {
                val s = seg.trim()
                val sl = s.lowercase()
                val hit = ranked.firstOrNull { c ->
                    c.id !in usedIds && (
                        c.displayName.equals(s, ignoreCase = true) ||
                            c.contactName?.equals(s, ignoreCase = true) == true
                        )
                } ?: if (s.length >= 2) {
                    ranked.firstOrNull { c ->
                        c.id !in usedIds && (
                            c.displayName.lowercase().startsWith(sl) ||
                                c.contactName?.lowercase()?.startsWith(sl) == true
                            )
                    }
                } else {
                    null
                } ?: if (s.length >= 3) {
                    ranked.firstOrNull { c ->
                        c.id !in usedIds && (
                            c.displayName.lowercase().contains(sl) ||
                                c.contactName?.lowercase()?.contains(sl) == true
                            )
                    }
                } else {
                    null
                }
                if (hit == null) {
                    allMatched = false
                    break
                }
                usedIds.add(hit.id)
                resolved.add(hit)
            }
            if (allMatched && resolved.size >= 2) resolved else emptyList()
        }
    }

    val matchedPeople = remember(visiblePeople, cleanQuery) {
        if (cleanQuery.isEmpty()) {
            visiblePeople.take(12)
        } else {
            visiblePeople
                .filter {
                    it.displayName.lowercase().contains(cleanQuery) ||
                        it.contactName?.lowercase()?.contains(cleanQuery) == true
                }
                .sortedWith(
                    compareByDescending<FaceClusterEntity> {
                        it.displayName.equals(cleanQuery, ignoreCase = true) ||
                            it.contactName?.equals(cleanQuery, ignoreCase = true) == true
                    }.thenByDescending {
                        it.displayName.lowercase().startsWith(cleanQuery) ||
                            it.contactName?.lowercase()?.startsWith(cleanQuery) == true
                    }.thenByDescending { it.photoCount }
                )
                .take(8)
        }
    }

    val matchedShortcuts = remember(savedShortcuts, cleanQuery) {
        if (cleanQuery.isEmpty()) savedShortcuts
        else savedShortcuts.filter { it.title.lowercase().contains(cleanQuery) }.take(6)
    }

    val matchedPlaces = remember(places, cleanQuery) {
        if (cleanQuery.isEmpty()) emptyList()
        else places.filter {
            it.city.lowercase().contains(cleanQuery) || it.country.lowercase().contains(cleanQuery)
        }.take(6)
    }

    val matchedFolders = remember(folders, cleanQuery) {
        if (cleanQuery.isEmpty()) emptyList()
        else folders.filter { it.folderName.lowercase().contains(cleanQuery) }.take(6)
    }

    val matchedCategories = remember(cleanQuery) {
        if (cleanQuery.isEmpty()) emptyList()
        else PhotoCategory.entries.filter {
            it != PhotoCategory.PHOTO && (
                it.displayName.lowercase().contains(cleanQuery) ||
                    it.shortBadge.lowercase().contains(cleanQuery)
                )
        }.take(4)
    }

    val matchedDates = remember(timelineYears, cleanQuery) {
        if (cleanQuery.isEmpty()) emptyList<Pair<String, Pair<Int, Int?>>>()
        else buildList {
            for (yr in timelineYears) {
                if (yr.year.toString().contains(cleanQuery)) {
                    add("${yr.year} (${formatCompactCount(yr.totalCount)} photos)" to (yr.year to null))
                }
                for (m in yr.months) {
                    if (m.fullLabel.lowercase().contains(cleanQuery) || m.shortLabel.lowercase().contains(cleanQuery)) {
                        add("${m.fullLabel} (${m.totalCount} photos)" to (m.year to m.month))
                    }
                }
            }
        }.take(6)
    }

    val matchedTags = remember(topSceneTags, cleanQuery) {
        if (cleanQuery.isEmpty()) topSceneTags.take(10)
        else topSceneTags.filter { it.lowercase().contains(cleanQuery) }.take(8)
    }

    Surface(
        color = MaterialTheme.colorScheme.background,
        modifier = Modifier
            .fillMaxSize()
            .testTag("smart_search_hub_overlay")
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top Search Header Bar
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp)
            ) {
                IconButton(
                    onClick = onClose,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("search_hub_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Close search hub"
                    )
                }

                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(start = 14.dp, end = 4.dp)
                    ) {
                        Box(
                            modifier = Modifier.weight(1f),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            if (draftQuery.isEmpty()) {
                                Text(
                                    text = "Search people, A and B, 2024, bills…",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            BasicTextField(
                                value = draftQuery,
                                onValueChange = { draftQuery = it },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyMedium.copy(
                                    color = MaterialTheme.colorScheme.onSurface
                                ),
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(
                                    onSearch = {
                                        onSubmitQuery(draftQuery)
                                        onClose()
                                    }
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .focusRequester(focusRequester)
                                    .testTag("search_hub_input")
                            )
                        }

                        if (draftQuery.isNotEmpty()) {
                            IconButton(
                                onClick = { draftQuery = "" },
                                modifier = Modifier.size(40.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = "Clear search text",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }

                        IconButton(
                            onClick = onLaunchVoiceSearch,
                            modifier = Modifier
                                .size(42.dp)
                                .testTag("search_hub_voice_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Mic,
                                contentDescription = "Voice search in Hindi or English",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        IconButton(
                            onClick = {
                                onClose()
                                onOpenCameraSearch()
                            },
                            modifier = Modifier
                                .size(42.dp)
                                .testTag("search_hub_camera_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.CameraAlt,
                                contentDescription = "Camera visual search",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))

            LazyColumn(
                contentPadding = PaddingValues(vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.weight(1f)
            ) {
                if (cleanQuery.isNotEmpty()) {
                    // Instant 1-tap MULTI-PERSON TOGETHER match ("A and B", "B2 aur Neeraj")
                    if (matchedTogetherPeople.size >= 2) {
                        item(key = "live_together_people_card") {
                            val namesLabel = matchedTogetherPeople.joinToString(" & ") { it.displayName }
                            val idsSet = matchedTogetherPeople.map { it.id }.toSet()
                            SearchHubSectionHeader(title = "Together in Same Photo")
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                                border = BorderStroke(
                                    1.dp,
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 4.dp)
                                    .clip(RoundedCornerShape(18.dp))
                                    .clickable {
                                        onSelectPeopleTogether(idsSet, namesLabel)
                                        onClose()
                                    }
                                    .testTag("search_hub_together_people_card")
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                                ) {
                                    Row(horizontalArrangement = Arrangement.spacedBy((-10).dp)) {
                                        matchedTogetherPeople.take(3).forEach { person ->
                                            PersonFaceAvatar(cluster = person, size = 40.dp)
                                        }
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Photos with $namesLabel",
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "Only photos containing all ${matchedTogetherPeople.size} people together",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(999.dp),
                                        color = MaterialTheme.colorScheme.primary
                                    ) {
                                        Text(
                                            text = "Open",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onPrimary,
                                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Instant 1-tap Person Matches FIRST (ranked exact/prefix first) so typing "B" or "B2"
                    // opens that person's complete photo album in 1 tap (<5ms)!
                    if (matchedPeople.isNotEmpty()) {
                        item(key = "live_people_section") {
                            SearchHubSectionHeader(title = "People · Instant View")
                            Column {
                                matchedPeople.forEach { person ->
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                onSelectPerson(person.id)
                                                onClose()
                                            }
                                            .padding(horizontal = 16.dp, vertical = 8.dp)
                                            .testTag("search_hub_person_${person.id}")
                                    ) {
                                        PersonFaceAvatar(cluster = person, size = 44.dp)
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = person.displayName,
                                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = "${person.photoCount} photo${if (person.photoCount == 1) "" else "s"} · Tap for instant view",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Surface(
                                            shape = RoundedCornerShape(999.dp),
                                            color = MaterialTheme.colorScheme.primaryContainer
                                        ) {
                                            Text(
                                                text = "Open",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Direct search submission row
                    item(key = "direct_search_row") {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onSubmitQuery(draftQuery)
                                    onClose()
                                }
                                .padding(horizontal = 16.dp, vertical = 10.dp)
                                .testTag("search_hub_submit_query_row")
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Search,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Search \"$draftQuery\"",
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "Instant search across text, people, dates & AI tags",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    // Live matched Saved Shortcuts
                    if (matchedShortcuts.isNotEmpty()) {
                        item(key = "live_shortcuts_section") {
                            SearchHubSectionHeader(title = "Saved Shortcuts")
                            Column {
                                matchedShortcuts.forEach { sc ->
                                    SearchHubSuggestionRow(
                                        icon = shortcutIconForKey(sc.iconKey),
                                        title = sc.title,
                                        subtitle = "Saved 1-tap shortcut",
                                        onClick = {
                                            onApplyShortcut(sc)
                                            onClose()
                                        }
                                    )
                                }
                            }
                        }
                    }

                    // Live matched Years & Months
                    if (matchedDates.isNotEmpty()) {
                        item(key = "live_dates_section") {
                            SearchHubSectionHeader(title = "Timeline Dates")
                            Column {
                                matchedDates.forEach { (label, ym) ->
                                    SearchHubSuggestionRow(
                                        icon = Icons.Filled.CalendarMonth,
                                        title = label,
                                        subtitle = "Jump directly to this period",
                                        onClick = {
                                            val (yr, mo) = ym
                                            if (mo == null) onSelectYear(yr) else onSelectMonth(yr, mo)
                                            onClose()
                                        }
                                    )
                                }
                            }
                        }
                    }

                    // Live matched Places
                    if (matchedPlaces.isNotEmpty()) {
                        item(key = "live_places_section") {
                            SearchHubSectionHeader(title = "Places")
                            Column {
                                matchedPlaces.forEach { place ->
                                    SearchHubSuggestionRow(
                                        icon = Icons.Filled.LocationOn,
                                        title = place.city,
                                        subtitle = "${place.country} · ${place.totalCount} photos",
                                        onClick = {
                                            onSelectCity(place.city)
                                            onClose()
                                        }
                                    )
                                }
                            }
                        }
                    }

                    // Live matched Categories & Folders
                    if (matchedCategories.isNotEmpty() || matchedFolders.isNotEmpty()) {
                        item(key = "live_folders_cats_section") {
                            SearchHubSectionHeader(title = "Documents & Folders")
                            Column {
                                matchedCategories.forEach { cat ->
                                    SearchHubSuggestionRow(
                                        icon = categoryIcon(cat),
                                        title = cat.displayName,
                                        subtitle = "Smart category",
                                        onClick = {
                                            onSelectCategory(cat)
                                            onClose()
                                        }
                                    )
                                }
                                matchedFolders.forEach { folder ->
                                    SearchHubSuggestionRow(
                                        icon = Icons.Filled.Folder,
                                        title = folder.folderName,
                                        subtitle = "${folder.totalCount} photos",
                                        onClick = {
                                            onSelectFolder(folder.folderName)
                                            onClose()
                                        }
                                    )
                                }
                            }
                        }
                    }

                    // Live matched AI Scene Tags
                    if (matchedTags.isNotEmpty()) {
                        item(key = "live_tags_section") {
                            SearchHubSectionHeader(title = "AI Recognized Topics")
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(matchedTags, key = { "hub_tag_$it" }) { tag ->
                                    InputChip(
                                        selected = false,
                                        onClick = {
                                            onSubmitQuery(tag)
                                            onClose()
                                        },
                                        shape = RoundedCornerShape(999.dp),
                                        leadingIcon = {
                                            Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(14.dp))
                                        },
                                        label = { Text(tag, style = MaterialTheme.typography.labelMedium) }
                                    )
                                }
                            }
                        }
                    }
                } else {
                    // ZERO-STATE DISCOVERY HUB

                    // 1. Quick Visual & Voice Actions
                    item(key = "hub_quick_actions") {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            item(key = "hub_act_voice") {
                                FilterChip(
                                    selected = true,
                                    onClick = onLaunchVoiceSearch,
                                    shape = RoundedCornerShape(999.dp),
                                    leadingIcon = {
                                        Icon(Icons.Filled.Mic, contentDescription = null, modifier = Modifier.size(16.dp))
                                    },
                                    label = { Text("Voice (Hindi / Eng)") },
                                    modifier = Modifier.testTag("search_hub_voice_chip")
                                )
                            }
                            item(key = "hub_act_person") {
                                FilterChip(
                                    selected = false,
                                    onClick = {
                                        onClose()
                                        onPickPersonPhoto()
                                    },
                                    shape = RoundedCornerShape(999.dp),
                                    leadingIcon = {
                                        Icon(Icons.Filled.Face, contentDescription = null, modifier = Modifier.size(16.dp))
                                    },
                                    label = { Text("Find Person by Photo") },
                                    modifier = Modifier.testTag("search_hub_find_person_chip")
                                )
                            }
                            item(key = "hub_act_similar") {
                                FilterChip(
                                    selected = false,
                                    onClick = {
                                        onClose()
                                        onPickSimilarPhoto()
                                    },
                                    shape = RoundedCornerShape(999.dp),
                                    leadingIcon = {
                                        Icon(Icons.Filled.FilterNone, contentDescription = null, modifier = Modifier.size(16.dp))
                                    },
                                    label = { Text("Find Similar") }
                                )
                            }
                        }
                    }

                    // 2. Saved 1-Tap Search Shortcuts
                    if (savedShortcuts.isNotEmpty()) {
                        item(key = "hub_saved_shortcuts") {
                            SearchHubSectionHeader(title = "Saved 1-Tap Shortcuts")
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                items(savedShortcuts, key = { "sc_${it.id}" }) { sc ->
                                    Surface(
                                        shape = RoundedCornerShape(16.dp),
                                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f),
                                        border = BorderStroke(
                                            1.dp,
                                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                                        ),
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(16.dp))
                                            .combinedClickable(
                                                onClick = {
                                                    onApplyShortcut(sc)
                                                    onClose()
                                                },
                                                onLongClick = { onDeleteShortcut(sc) }
                                            )
                                            .testTag("saved_shortcut_card_${sc.id}")
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            modifier = Modifier.padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp)
                                        ) {
                                            Icon(
                                                imageVector = shortcutIconForKey(sc.iconKey),
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(17.dp)
                                            )
                                            Text(
                                                text = sc.title,
                                                style = MaterialTheme.typography.labelLarge,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            IconButton(
                                                onClick = { onDeleteShortcut(sc) },
                                                modifier = Modifier.size(28.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.Close,
                                                    contentDescription = "Delete shortcut ${sc.title}",
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.size(14.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 3. Top People Strip
                    if (visiblePeople.isNotEmpty()) {
                        item(key = "hub_top_people") {
                            SearchHubSectionHeader(title = "People")
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                items(visiblePeople.take(14), key = { "hub_top_p_${it.id}" }) { person ->
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        modifier = Modifier
                                            .width(68.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .clickable {
                                                onSelectPerson(person.id)
                                                onClose()
                                            }
                                            .padding(vertical = 4.dp)
                                    ) {
                                        PersonFaceAvatar(cluster = person, size = 54.dp)
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            text = person.displayName,
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 4. Jump by Year
                    if (timelineYears.isNotEmpty()) {
                        item(key = "hub_years") {
                            SearchHubSectionHeader(title = "Jump by Year")
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(timelineYears, key = { "hub_yr_${it.year}" }) { yr ->
                                    FilterChip(
                                        selected = false,
                                        onClick = {
                                            onSelectYear(yr.year)
                                            onClose()
                                        },
                                        shape = RoundedCornerShape(999.dp),
                                        leadingIcon = {
                                            Icon(Icons.Filled.CalendarMonth, contentDescription = null, modifier = Modifier.size(15.dp))
                                        },
                                        label = {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                                            ) {
                                                Text(yr.year.toString(), style = MaterialTheme.typography.labelLarge)
                                                Text(
                                                    text = formatCompactCount(yr.totalCount),
                                                    style = MonoMetricStyle,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }

                    // 5. Recent Searches
                    if (recentSearches.isNotEmpty()) {
                        item(key = "hub_recent") {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp)
                            ) {
                                Text(
                                    text = "Recent Searches",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                TextButton(onClick = onClearRecentSearches) {
                                    Text("Clear all", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 2.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(recentSearches, key = { "hub_rec_$it" }) { recent ->
                                    InputChip(
                                        selected = false,
                                        onClick = {
                                            onSubmitQuery(recent)
                                            onClose()
                                        },
                                        shape = RoundedCornerShape(999.dp),
                                        leadingIcon = {
                                            Icon(Icons.Filled.History, contentDescription = null, modifier = Modifier.size(15.dp))
                                        },
                                        label = { Text(recent, style = MaterialTheme.typography.labelMedium) },
                                        trailingIcon = {
                                            Icon(
                                                imageVector = Icons.Filled.Close,
                                                contentDescription = "Remove recent search",
                                                modifier = Modifier
                                                    .size(14.dp)
                                                    .clickable { onRemoveRecentSearch(recent) }
                                            )
                                        }
                                    )
                                }
                            }
                        }
                    }

                    // 6. Smart Hindi / English Voice & Search Prompts
                    item(key = "hub_smart_prompts") {
                        val namedPeople = remember(visiblePeople) {
                            visiblePeople.filter { !it.isUnnamedPerson() }.take(2)
                        }
                        val dynamicPrompts = remember(namedPeople) {
                            if (namedPeople.size >= 2) {
                                listOf("${namedPeople[0].displayName} and ${namedPeople[1].displayName}") + SmartVoicePrompts
                            } else {
                                SmartVoicePrompts
                            }
                        }
                        SearchHubSectionHeader(title = "Try Asking or Typing")
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(dynamicPrompts, key = { "prompt_$it" }) { prompt ->
                                InputChip(
                                    selected = false,
                                    onClick = {
                                        onSubmitQuery(prompt)
                                        onClose()
                                    },
                                    shape = RoundedCornerShape(999.dp),
                                    leadingIcon = {
                                        Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(14.dp))
                                    },
                                    label = { Text(prompt, style = MaterialTheme.typography.labelMedium) }
                                )
                            }
                        }
                    }

                    // 7. Top AI Scene Tags
                    if (matchedTags.isNotEmpty()) {
                        item(key = "hub_ai_topics") {
                            SearchHubSectionHeader(title = "Smart Topics")
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(matchedTags, key = { "hub_topic_$it" }) { tag ->
                                    InputChip(
                                        selected = false,
                                        onClick = {
                                            onSubmitQuery(tag)
                                            onClose()
                                        },
                                        shape = RoundedCornerShape(999.dp),
                                        label = { Text(tag, style = MaterialTheme.typography.labelMedium) }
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

@Composable
private fun SearchHubSectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)
    )
}

@Composable
private fun SearchHubSuggestionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Compact 2-tap Year -> Month Timeline Jump Bar for instant navigation across 35,000+ photos.
 * Tapping a Year immediately filters to that year and smoothly reveals its Month pills underneath.
 */
@Composable
fun TimelineJumpBar(
    years: List<TimelineYearSummary>,
    selectedYear: Int?,
    selectedMonth: Int?,
    onSelectYear: (Int?) -> Unit,
    onSelectMonth: (Int, Int?) -> Unit,
    modifier: Modifier = Modifier
) {
    if (years.isEmpty()) return
    val activeYearObj = remember(years, selectedYear) {
        selectedYear?.let { sy -> years.firstOrNull { it.year == sy } }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("timeline_jump_bar"),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            item(key = "timeline_all_years") {
                FilterChip(
                    selected = selectedYear == null,
                    onClick = { onSelectYear(null) },
                    shape = RoundedCornerShape(999.dp),
                    border = null,
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    label = { Text("All Years", style = MaterialTheme.typography.labelSmall) },
                    modifier = Modifier.testTag("timeline_year_all")
                )
            }
            items(years, key = { "yr_${it.year}" }) { yr ->
                val isSelected = selectedYear == yr.year
                FilterChip(
                    selected = isSelected,
                    onClick = { onSelectYear(yr.year) },
                    shape = RoundedCornerShape(999.dp),
                    border = null,
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    label = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(yr.year.toString(), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                            Text(
                                text = formatCompactCount(yr.totalCount),
                                style = MonoMetricStyle,
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f)
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                    },
                    modifier = Modifier.testTag("timeline_year_${yr.year}")
                )
            }
        }

        AnimatedVisibility(
            visible = activeYearObj != null && activeYearObj.months.isNotEmpty(),
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically()
        ) {
            activeYearObj?.let { yr ->
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    item(key = "month_all_${yr.year}") {
                        FilterChip(
                            selected = selectedMonth == null,
                            onClick = { onSelectMonth(yr.year, null) },
                            shape = RoundedCornerShape(999.dp),
                            border = null,
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                                selectedContainerColor = MaterialTheme.colorScheme.secondary,
                                selectedLabelColor = MaterialTheme.colorScheme.onSecondary
                            ),
                            label = { Text("All ${yr.year}", style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                    items(yr.months, key = { "mo_${it.year}_${it.month}" }) { mo: TimelineMonthSummary ->
                        val isMoSelected = selectedMonth == mo.month
                        FilterChip(
                            selected = isMoSelected,
                            onClick = { onSelectMonth(yr.year, mo.month) },
                            shape = RoundedCornerShape(999.dp),
                            border = null,
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                                selectedContainerColor = MaterialTheme.colorScheme.secondary,
                                selectedLabelColor = MaterialTheme.colorScheme.onSecondary
                            ),
                            label = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(mo.shortLabel, style = MaterialTheme.typography.labelSmall)
                                    Text(
                                        text = mo.totalCount.toString(),
                                        style = MonoMetricStyle,
                                        color = if (isMoSelected) {
                                            MaterialTheme.colorScheme.onSecondary.copy(alpha = 0.85f)
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        }
                                    )
                                }
                            },
                            modifier = Modifier.testTag("timeline_month_${yr.year}_${mo.month}")
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun SaveSearchShortcutDialog(
    defaultTitle: String,
    onConfirmSave: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var titleText by remember(defaultTitle) { mutableStateOf(defaultTitle) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Save 1-Tap Shortcut") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Re-open this exact search anytime in 1 tap from the Smart Search Hub.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = titleText,
                    onValueChange = { titleText = it.take(40) },
                    label = { Text("Shortcut name") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("shortcut_name_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onConfirmSave(titleText.trim().ifEmpty { defaultTitle })
                    onDismiss()
                },
                modifier = Modifier.testTag("confirm_save_shortcut_button")
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

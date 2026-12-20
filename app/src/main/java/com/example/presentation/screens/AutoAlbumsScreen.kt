package com.example.presentation.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Celebration
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.FlightTakeoff
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Slideshow
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.domain.model.AutoAlbum
import com.example.domain.model.AutoAlbumType
import com.example.domain.model.OnThisDayMemory
import com.example.domain.model.PeopleHighlightReel
import com.example.ui.theme.MonoMetricStyle
import java.io.File

@Composable
fun AutoAlbumsScreen(
    albums: List<AutoAlbum>,
    onThisDayMemories: List<OnThisDayMemory>,
    peopleHighlightReels: List<PeopleHighlightReel>,
    isGenerating: Boolean,
    totalPhotoCount: Int,
    onRefreshAlbums: () -> Unit,
    onOpenAlbumPhotos: (AutoAlbum) -> Unit,
    onMakeAlbumSlideshow: (AutoAlbum) -> Unit,
    onRenameAlbum: (String, String?) -> Unit,
    onToggleAlbumPinned: (String, Boolean) -> Unit,
    onToggleAlbumHidden: (String, Boolean) -> Unit,
    onUnhideAllAlbums: () -> Unit,
    onOpenOnThisDayPhotos: (OnThisDayMemory) -> Unit,
    onWatchOnThisDayReel: (OnThisDayMemory) -> Unit,
    onWatchPersonReel: (PeopleHighlightReel) -> Unit,
    onCreateCustomSlideshow: (List<Uri>) -> Unit,
    onCreateCollage: (List<Uri>) -> Unit = {},
    onStartGalleryScan: () -> Unit
) {
    var selectedTypeFilter by remember { mutableStateOf<AutoAlbumType?>(null) }
    var showHiddenAlbums by remember { mutableStateOf(false) }
    var renamingAlbum by remember { mutableStateOf<AutoAlbum?>(null) }
    var hasSyncedOnce by remember { mutableStateOf(false) }

    LaunchedEffect(totalPhotoCount) {
        if (totalPhotoCount > 0 && !hasSyncedOnce) {
            hasSyncedOnce = true
            onRefreshAlbums()
        }
    }

    val customPhotoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 30)
    ) { uris ->
        if (uris.isNotEmpty()) {
            onCreateCustomSlideshow(uris)
        }
    }

    val collagePhotoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 6)
    ) { uris ->
        if (uris.size >= 2) {
            onCreateCollage(uris)
        }
    }

    val visibleAlbums = remember(albums) { albums.filter { !it.isHidden } }
    val hiddenAlbums = remember(albums) { albums.filter { it.isHidden } }

    LaunchedEffect(hiddenAlbums.size) {
        if (hiddenAlbums.isEmpty() && showHiddenAlbums) {
            showHiddenAlbums = false
        }
    }

    val activePool = if (showHiddenAlbums) hiddenAlbums else visibleAlbums
    val tripCount = remember(visibleAlbums) { visibleAlbums.count { it.type == AutoAlbumType.TRIP } }
    val holidayCount = remember(visibleAlbums) { visibleAlbums.count { it.type == AutoAlbumType.HOLIDAY } }
    val eventCount = remember(visibleAlbums) { visibleAlbums.count { it.type == AutoAlbumType.EVENT } }

    val filteredAlbums = remember(activePool, selectedTypeFilter, showHiddenAlbums) {
        if (showHiddenAlbums || selectedTypeFilter == null) activePool
        else activePool.filter { it.type == selectedTypeFilter }
    }

    val showMemoriesStrip = !showHiddenAlbums && selectedTypeFilter == null &&
        (onThisDayMemories.isNotEmpty() || peopleHighlightReels.isNotEmpty())

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("auto_albums_screen")
    ) {
        // Editorial Top Header
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 6.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Auto Albums",
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (visibleAlbums.isNotEmpty()) {
                        "$tripCount trips · $holidayCount holidays · $eventCount events"
                    } else {
                        "Smart GPS trips, memories & cinema reels"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(
                onClick = {
                    collagePhotoPicker.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                },
                modifier = Modifier
                    .size(48.dp)
                    .testTag("create_collage_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.GridView,
                    contentDescription = "Create HD photo collage"
                )
            }
            FilledTonalButton(
                onClick = {
                    customPhotoPicker.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                },
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                modifier = Modifier.testTag("create_custom_slideshow_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.MovieCreation,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text("New Video", style = MaterialTheme.typography.labelLarge)
            }
            IconButton(
                onClick = onRefreshAlbums,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("refresh_auto_albums_button")
            ) {
                if (isGenerating) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                } else {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = "Regenerate auto albums"
                    )
                }
            }
        }

        // Type & Hidden Filter Chips
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item(key = "filter_all") {
                FilterChip(
                    selected = !showHiddenAlbums && selectedTypeFilter == null,
                    onClick = {
                        showHiddenAlbums = false
                        selectedTypeFilter = null
                    },
                    shape = RoundedCornerShape(999.dp),
                    label = { Text("All (${visibleAlbums.size})") },
                    modifier = Modifier.testTag("album_filter_all")
                )
            }
            item(key = "filter_trips") {
                FilterChip(
                    selected = !showHiddenAlbums && selectedTypeFilter == AutoAlbumType.TRIP,
                    onClick = {
                        showHiddenAlbums = false
                        selectedTypeFilter = if (selectedTypeFilter == AutoAlbumType.TRIP) null else AutoAlbumType.TRIP
                    },
                    shape = RoundedCornerShape(999.dp),
                    leadingIcon = {
                        Icon(Icons.Filled.FlightTakeoff, contentDescription = null, modifier = Modifier.size(16.dp))
                    },
                    label = { Text("Trips ($tripCount)") },
                    modifier = Modifier.testTag("album_filter_trips")
                )
            }
            item(key = "filter_holidays") {
                FilterChip(
                    selected = !showHiddenAlbums && selectedTypeFilter == AutoAlbumType.HOLIDAY,
                    onClick = {
                        showHiddenAlbums = false
                        selectedTypeFilter = if (selectedTypeFilter == AutoAlbumType.HOLIDAY) null else AutoAlbumType.HOLIDAY
                    },
                    shape = RoundedCornerShape(999.dp),
                    leadingIcon = {
                        Icon(Icons.Filled.Celebration, contentDescription = null, modifier = Modifier.size(16.dp))
                    },
                    label = { Text("Holidays ($holidayCount)") },
                    modifier = Modifier.testTag("album_filter_holidays")
                )
            }
            item(key = "filter_events") {
                FilterChip(
                    selected = !showHiddenAlbums && selectedTypeFilter == AutoAlbumType.EVENT,
                    onClick = {
                        showHiddenAlbums = false
                        selectedTypeFilter = if (selectedTypeFilter == AutoAlbumType.EVENT) null else AutoAlbumType.EVENT
                    },
                    shape = RoundedCornerShape(999.dp),
                    leadingIcon = {
                        Icon(Icons.Filled.Event, contentDescription = null, modifier = Modifier.size(16.dp))
                    },
                    label = { Text("Events ($eventCount)") },
                    modifier = Modifier.testTag("album_filter_events")
                )
            }
            if (hiddenAlbums.isNotEmpty()) {
                item(key = "filter_hidden") {
                    FilterChip(
                        selected = showHiddenAlbums,
                        onClick = {
                            showHiddenAlbums = !showHiddenAlbums
                            if (showHiddenAlbums) selectedTypeFilter = null
                        },
                        shape = RoundedCornerShape(999.dp),
                        leadingIcon = {
                            Icon(Icons.Filled.VisibilityOff, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                        label = { Text("Hidden (${hiddenAlbums.size})") },
                        modifier = Modifier.testTag("album_filter_hidden")
                    )
                }
            }
        }

        if (isGenerating && albums.isEmpty() && !showMemoriesStrip) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(24.dp)
                ) {
                    CircularProgressIndicator()
                    Text(
                        text = "Grouping GPS trips, holidays & memories…",
                        style = MaterialTheme.typography.titleSmall
                    )
                }
            }
        } else if (filteredAlbums.isEmpty() && !showMemoriesStrip) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(28.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(64.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Filled.AutoAwesome,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(30.dp)
                            )
                        }
                    }
                    Text(
                        text = when {
                            showHiddenAlbums -> "No hidden albums"
                            selectedTypeFilter != null -> "No ${selectedTypeFilter?.label?.lowercase()} albums detected yet"
                            else -> "No auto-albums detected yet"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Auto Albums detects trips from GPS locations, major holidays, On This Day anniversaries, and photo bursts automatically.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = {
                                customPhotoPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            modifier = Modifier.testTag("empty_make_video_button")
                        ) {
                            Icon(Icons.Filled.Slideshow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Make Slideshow")
                        }
                        if (totalPhotoCount == 0) {
                            OutlinedButton(onClick = onStartGalleryScan) {
                                Text("Scan Photos")
                            }
                        } else if (selectedTypeFilter != null || showHiddenAlbums) {
                            OutlinedButton(
                                onClick = {
                                    selectedTypeFilter = null
                                    showHiddenAlbums = false
                                }
                            ) {
                                Text("Show All")
                            }
                        }
                    }
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 310.dp),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                if (showHiddenAlbums && hiddenAlbums.isNotEmpty()) {
                    item(key = "hidden_restore_banner", span = { GridItemSpan(maxLineSpan) }) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                            ) {
                                Text(
                                    text = "${hiddenAlbums.size} hidden album${if (hiddenAlbums.size == 1) "" else "s"}",
                                    style = MaterialTheme.typography.titleSmall
                                )
                                TextButton(
                                    onClick = onUnhideAllAlbums,
                                    modifier = Modifier.testTag("restore_all_hidden_albums_button")
                                ) {
                                    Text("Restore All")
                                }
                            }
                        }
                    }
                }

                // On This Day Memories (past years on today's date ±1 day)
                if (!showHiddenAlbums && selectedTypeFilter == null && onThisDayMemories.isNotEmpty()) {
                    item(key = "on_this_day_section", span = { GridItemSpan(maxLineSpan) }) {
                        OnThisDayMemoriesSection(
                            memories = onThisDayMemories,
                            onViewMemory = onOpenOnThisDayPhotos,
                            onWatchReel = onWatchOnThisDayReel
                        )
                    }
                }

                // People Highlight Reels (1-tap best smiling shots per named person)
                if (!showHiddenAlbums && selectedTypeFilter == null && peopleHighlightReels.isNotEmpty()) {
                    item(key = "people_reels_section", span = { GridItemSpan(maxLineSpan) }) {
                        PeopleHighlightReelsSection(
                            reels = peopleHighlightReels,
                            onWatchPersonReel = onWatchPersonReel
                        )
                    }
                }

                // Quick banner highlighting Slideshow Studio
                if (!showHiddenAlbums) {
                    item(key = "slideshow_promo_strip", span = { GridItemSpan(maxLineSpan) }) {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(40.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Filled.Slideshow,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onPrimary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Cinematic Slideshow Studio",
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                                    )
                                    Text(
                                        text = "Beat-synced online music, trim & fade, 6 film filters, captions & fast HD MP4 export.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }

                items(filteredAlbums, key = { it.id }) { album ->
                    AutoAlbumHeroCard(
                        album = album,
                        onViewPhotos = { onOpenAlbumPhotos(album) },
                        onMakeVideo = { onMakeAlbumSlideshow(album) },
                        onRenameClick = { renamingAlbum = album },
                        onTogglePin = { onToggleAlbumPinned(album.id, !album.isPinned) },
                        onToggleHide = { onToggleAlbumHidden(album.id, !album.isHidden) }
                    )
                }
            }
        }
    }

    // Rename Auto Album Dialog
    renamingAlbum?.let { target ->
        RenameAutoAlbumDialog(
            album = target,
            onDismiss = { renamingAlbum = null },
            onSave = { newName ->
                onRenameAlbum(target.id, newName)
                renamingAlbum = null
            }
        )
    }
}

@Composable
private fun OnThisDayMemoriesSection(
    memories: List<OnThisDayMemory>,
    onViewMemory: (OnThisDayMemory) -> Unit,
    onWatchReel: (OnThisDayMemory) -> Unit
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("on_this_day_section")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.tertiaryContainer,
                modifier = Modifier.size(30.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Filled.History,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.size(17.dp)
                    )
                }
            }
            Column {
                Text(
                    text = "On This Day",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                )
                Text(
                    text = "Memories from past years",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(memories, key = { "otd_${it.year}" }) { memory ->
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .width(256.dp)
                        .testTag("on_this_day_card_${memory.year}")
                ) {
                    Column {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(16f / 10f)
                                .clickable { onViewMemory(memory) }
                        ) {
                            if (memory.coverUris.isNotEmpty()) {
                                AlbumCoverImage(
                                    uriString = memory.coverUris.first(),
                                    contentDescription = memory.title,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        Brush.verticalGradient(
                                            0.0f to Color.Black.copy(alpha = 0.25f),
                                            0.45f to Color.Transparent,
                                            1.0f to Color.Black.copy(alpha = 0.85f)
                                        )
                                    )
                            )
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.92f),
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(10.dp)
                            ) {
                                Text(
                                    text = "${memory.year}",
                                    style = MonoMetricStyle.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onTertiary,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = Color.Black.copy(alpha = 0.6f),
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(10.dp)
                            ) {
                                Text(
                                    text = "${memory.photoCount} photos",
                                    style = MonoMetricStyle,
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                            Column(
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(12.dp)
                            ) {
                                Text(
                                    text = memory.title,
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = memory.dateLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White.copy(alpha = 0.86f)
                                )
                            }
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { onViewMemory(memory) },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("View", style = MaterialTheme.typography.labelMedium)
                            }
                            Button(
                                onClick = { onWatchReel(memory) },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                modifier = Modifier
                                    .weight(1.25f)
                                    .testTag("on_this_day_reel_${memory.year}")
                            ) {
                                Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Watch Reel", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PeopleHighlightReelsSection(
    reels: List<PeopleHighlightReel>,
    onWatchPersonReel: (PeopleHighlightReel) -> Unit
) {
    val context = LocalContext.current
    Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("people_highlight_reels_section")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(30.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Filled.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            Column {
                Text(
                    text = "People Highlight Reels",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                )
                Text(
                    text = "1-tap best smiling shots into a music reel",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(reels, key = { "reel_${it.clusterId}" }) { reel ->
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                    modifier = Modifier
                        .width(108.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .clickable { onWatchPersonReel(reel) }
                        .testTag("person_reel_card_${reel.clusterId}")
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp)
                    ) {
                        Box(modifier = Modifier.size(66.dp)) {
                            val avatarData: Any? = remember(reel.faceThumbPath, reel.coverUris) {
                                val thumb = reel.faceThumbPath?.let { File(it) }?.takeIf { it.exists() }
                                thumb ?: reel.coverUris.firstOrNull()?.let { Uri.parse(it) }
                            }
                            AsyncImage(
                                model = ImageRequest.Builder(context)
                                    .data(avatarData)
                                    .size(220)
                                    .crossfade(true)
                                    .build(),
                                contentDescription = "Highlight reel for ${reel.personName}",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clip(CircleShape)
                                    .border(
                                        width = 2.5.dp,
                                        brush = Brush.linearGradient(
                                            listOf(
                                                MaterialTheme.colorScheme.primary,
                                                MaterialTheme.colorScheme.tertiary
                                            )
                                        ),
                                        shape = CircleShape
                                    )
                            )
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primary,
                                border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.surface),
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .size(24.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Filled.PlayArrow,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = reel.personName,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = "${reel.photoIds.size} best",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AutoAlbumHeroCard(
    album: AutoAlbum,
    onViewPhotos: () -> Unit,
    onMakeVideo: () -> Unit,
    onRenameClick: () -> Unit,
    onTogglePin: () -> Unit,
    onToggleHide: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }

    val typeIcon: ImageVector = when (album.type) {
        AutoAlbumType.TRIP -> Icons.Filled.FlightTakeoff
        AutoAlbumType.HOLIDAY -> Icons.Filled.Celebration
        AutoAlbumType.EVENT -> Icons.Filled.AutoAwesome
    }
    val badgeColor = when (album.type) {
        AutoAlbumType.TRIP -> MaterialTheme.colorScheme.primary
        AutoAlbumType.HOLIDAY -> MaterialTheme.colorScheme.tertiary
        AutoAlbumType.EVENT -> MaterialTheme.colorScheme.secondary
    }
    val onBadgeColor = when (album.type) {
        AutoAlbumType.TRIP -> MaterialTheme.colorScheme.onPrimary
        AutoAlbumType.HOLIDAY -> MaterialTheme.colorScheme.onTertiary
        AutoAlbumType.EVENT -> MaterialTheme.colorScheme.onSecondary
    }

    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
        border = BorderStroke(
            width = if (album.isPinned) 1.5.dp else 1.dp,
            color = if (album.isPinned) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("auto_album_card_${album.id}")
    ) {
        Column {
            // Magazine Collage Cover
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 10f)
                    .clickable(onClick = onViewPhotos)
            ) {
                val covers = album.coverUris
                if (covers.size >= 3) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        AlbumCoverImage(
                            uriString = covers[0],
                            contentDescription = album.title,
                            modifier = Modifier
                                .weight(1.9f)
                                .fillMaxHeight()
                        )
                        Column(
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        ) {
                            AlbumCoverImage(
                                uriString = covers[1],
                                contentDescription = null,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                            )
                            AlbumCoverImage(
                                uriString = covers[2],
                                contentDescription = null,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                            )
                        }
                    }
                } else if (covers.isNotEmpty()) {
                    AlbumCoverImage(
                        uriString = covers.first(),
                        contentDescription = album.title,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                // Bottom Gradient Scrim
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0.0f to Color.Black.copy(alpha = 0.22f),
                                0.45f to Color.Transparent,
                                1.0f to Color.Black.copy(alpha = 0.84f)
                            )
                        )
                )

                // Top-left Album Type + Pinned Pills
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(12.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = badgeColor.copy(alpha = 0.92f)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Icon(
                                imageVector = typeIcon,
                                contentDescription = null,
                                tint = onBadgeColor,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = album.type.label.uppercase(),
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = onBadgeColor
                            )
                        }
                    }
                    if (album.isPinned) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = Color.Black.copy(alpha = 0.68f)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.PushPin,
                                    contentDescription = "Pinned album",
                                    tint = Color(0xFFFFD54F),
                                    modifier = Modifier.size(12.dp)
                                )
                                Text(
                                    text = "PINNED",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = Color.White
                                )
                            }
                        }
                    }
                }

                // Top-right Photo Count & Trip Distance Pill
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = Color.Black.copy(alpha = 0.62f),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(12.dp)
                ) {
                    Text(
                        text = buildString {
                            append("${album.photoCount} photos")
                            if (album.type == AutoAlbumType.TRIP && album.distanceFromHomeKm != null) {
                                append(" · ${album.distanceFromHomeKm} km")
                            }
                        },
                        style = MonoMetricStyle,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }

                // Bottom Overlay Title + Date + Location
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                ) {
                    Text(
                        text = album.title,
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(2.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = album.dateRangeLabel,
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.88f),
                            maxLines = 1
                        )
                        if (!album.locationLabel.isNullOrBlank()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.LocationOn,
                                    contentDescription = null,
                                    tint = Color.White.copy(alpha = 0.88f),
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = album.locationLabel,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White.copy(alpha = 0.88f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            // Action Footer + Permanent Album Management Menu (Rename / Pin / Hide)
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp)
            ) {
                OutlinedButton(
                    onClick = onViewPhotos,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("album_view_photos_${album.id}")
                ) {
                    Icon(Icons.Filled.PhotoLibrary, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("View Photos", maxLines = 1)
                }
                Button(
                    onClick = onMakeVideo,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("album_make_video_${album.id}")
                ) {
                    Icon(Icons.Filled.MovieCreation, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("Make Video", maxLines = 1)
                }
                Box {
                    IconButton(
                        onClick = { menuExpanded = true },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("album_more_menu_${album.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.MoreVert,
                            contentDescription = "Manage ${album.title}"
                        )
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("Rename Album") },
                            leadingIcon = { Icon(Icons.Filled.Edit, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onRenameClick()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(if (album.isPinned) "Unpin Album" else "Pin to Top") },
                            leadingIcon = { Icon(Icons.Filled.PushPin, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onTogglePin()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(if (album.isHidden) "Restore Album" else "Hide Album") },
                            leadingIcon = {
                                Icon(
                                    imageVector = if (album.isHidden) Icons.Filled.Visibility else Icons.Filled.VisibilityOff,
                                    contentDescription = null
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onToggleHide()
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RenameAutoAlbumDialog(
    album: AutoAlbum,
    onDismiss: () -> Unit,
    onSave: (String?) -> Unit
) {
    var draftName by remember(album.id) { mutableStateOf(album.title) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rename Auto Album") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Saved permanently on device even when new photos are added.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = draftName,
                    onValueChange = { draftName = it.take(44) },
                    label = { Text("Album Title") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("rename_auto_album_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(draftName.trim().ifEmpty { null }) },
                modifier = Modifier.testTag("rename_auto_album_save")
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (album.title != album.defaultTitle) {
                    TextButton(onClick = { onSave(null) }) {
                        Text("Reset")
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text("Cancel")
                }
            }
        }
    )
}

@Composable
private fun AlbumCoverImage(
    uriString: String,
    contentDescription: String?,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val request = remember(uriString) {
        ImageRequest.Builder(context)
            .data(Uri.parse(uriString))
            .size(480)
            .crossfade(true)
            .build()
    }
    AsyncImage(
        model = request,
        contentDescription = contentDescription,
        contentScale = ContentScale.Crop,
        modifier = modifier.background(MaterialTheme.colorScheme.surfaceVariant)
    )
}

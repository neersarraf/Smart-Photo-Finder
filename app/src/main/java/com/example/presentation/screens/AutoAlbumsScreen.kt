package com.example.presentation.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Celebration
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.FlightTakeoff
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Slideshow
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.domain.model.AutoAlbum
import com.example.domain.model.AutoAlbumType
import com.example.ui.theme.MonoMetricStyle

@Composable
fun AutoAlbumsScreen(
    albums: List<AutoAlbum>,
    isGenerating: Boolean,
    totalPhotoCount: Int,
    onRefreshAlbums: () -> Unit,
    onOpenAlbumPhotos: (AutoAlbum) -> Unit,
    onMakeAlbumSlideshow: (AutoAlbum) -> Unit,
    onCreateCustomSlideshow: (List<Uri>) -> Unit,
    onStartGalleryScan: () -> Unit
) {
    var selectedTypeFilter by remember { mutableStateOf<AutoAlbumType?>(null) }

    LaunchedEffect(totalPhotoCount) {
        if (albums.isEmpty() && totalPhotoCount > 0) {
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

    val tripCount = remember(albums) { albums.count { it.type == AutoAlbumType.TRIP } }
    val holidayCount = remember(albums) { albums.count { it.type == AutoAlbumType.HOLIDAY } }
    val eventCount = remember(albums) { albums.count { it.type == AutoAlbumType.EVENT } }

    val filteredAlbums = remember(albums, selectedTypeFilter) {
        if (selectedTypeFilter == null) albums else albums.filter { it.type == selectedTypeFilter }
    }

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
                    text = if (albums.isNotEmpty()) {
                        "$tripCount trips · $holidayCount holidays · $eventCount events"
                    } else {
                        "Smart GPS trips, holidays & slideshow videos"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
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

        // Type Filter Chips
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item(key = "filter_all") {
                FilterChip(
                    selected = selectedTypeFilter == null,
                    onClick = { selectedTypeFilter = null },
                    shape = RoundedCornerShape(999.dp),
                    label = { Text("All (${albums.size})") },
                    modifier = Modifier.testTag("album_filter_all")
                )
            }
            item(key = "filter_trips") {
                FilterChip(
                    selected = selectedTypeFilter == AutoAlbumType.TRIP,
                    onClick = {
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
                    selected = selectedTypeFilter == AutoAlbumType.HOLIDAY,
                    onClick = {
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
                    selected = selectedTypeFilter == AutoAlbumType.EVENT,
                    onClick = {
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
        }

        if (isGenerating && albums.isEmpty()) {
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
                        text = "Grouping GPS trips, holidays & events…",
                        style = MaterialTheme.typography.titleSmall
                    )
                }
            }
        } else if (filteredAlbums.isEmpty()) {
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
                        text = if (selectedTypeFilter != null) {
                            "No ${selectedTypeFilter?.label?.lowercase()} albums detected yet"
                        } else {
                            "No auto-albums detected yet"
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Auto Albums detects trips from GPS locations, major holidays, and photo bursts automatically. You can also pick photos anytime to make a music slideshow video.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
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
                        } else if (selectedTypeFilter != null) {
                            OutlinedButton(onClick = { selectedTypeFilter = null }) {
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
                // Quick banner highlighting Slideshow + Online Audio studio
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
                                    text = "Slideshow Studio + Online Music",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                                )
                                Text(
                                    text = "Tap Make Video on any album to search songs online and export an HD MP4 reel.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                items(filteredAlbums, key = { it.id }) { album ->
                    AutoAlbumHeroCard(
                        album = album,
                        onViewPhotos = { onOpenAlbumPhotos(album) },
                        onMakeVideo = { onMakeAlbumSlideshow(album) }
                    )
                }
            }
        }
    }
}

@Composable
private fun AutoAlbumHeroCard(
    album: AutoAlbum,
    onViewPhotos: () -> Unit,
    onMakeVideo: () -> Unit
) {
    val context = LocalContext.current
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
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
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

                // Top-left Album Type Pill
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = badgeColor.copy(alpha = 0.92f),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(12.dp)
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

            // Action Footer
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                OutlinedButton(
                    onClick = onViewPhotos,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("album_view_photos_${album.id}")
                ) {
                    Icon(Icons.Filled.PhotoLibrary, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("View Photos", maxLines = 1)
                }
                Button(
                    onClick = onMakeVideo,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("album_make_video_${album.id}")
                ) {
                    Icon(Icons.Filled.MovieCreation, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Make Video", maxLines = 1)
                }
            }
        }
    }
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

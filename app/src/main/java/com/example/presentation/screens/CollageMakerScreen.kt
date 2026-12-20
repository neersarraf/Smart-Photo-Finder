package com.example.presentation.screens

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.data.export.CollageBitmapRenderer
import com.example.domain.model.CollageAspectRatio
import com.example.domain.model.CollageBackground
import com.example.domain.model.CollageConfig
import com.example.domain.model.CollageExportState
import com.example.domain.model.CollageLayout
import com.example.domain.model.SlideshowColorFilter
import com.example.presentation.util.FormatUtils
import com.example.ui.theme.CalmSageDark
import com.example.ui.theme.CinemaGlowBlue
import com.example.ui.theme.CinemaGlowGold
import com.example.ui.theme.GlassBorderDark
import com.example.ui.theme.GlassSurfaceDark

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CollageMakerScreen(
    photoUris: List<String>,
    config: CollageConfig,
    exportState: CollageExportState,
    onUpdateConfig: (CollageConfig) -> Unit,
    onSwapPhotos: (Int, Int) -> Unit,
    onReplacePhotos: (List<String>) -> Unit,
    onExportCollage: () -> Unit,
    onResetExportState: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    var swapFirstSlot by remember { mutableIntStateOf(-1) }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 6)
    ) { uris ->
        if (uris.size >= 2) {
            swapFirstSlot = -1
            onResetExportState()
            onReplacePhotos(uris.map { it.toString() })
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "Collage Studio",
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${photoUris.size} photos · Tap any 2 tiles to swap",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("collage_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back"
                        )
                    }
                },
                actions = {
                    FilledTonalButton(
                        onClick = {
                            photoPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier
                            .padding(end = 8.dp)
                            .testTag("collage_pick_photos_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AddPhotoAlternate,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Photos", style = MaterialTheme.typography.labelMedium)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        bottomBar = {
            Surface(
                color = GlassSurfaceDark,
                border = BorderStroke(1.dp, GlassBorderDark),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AnimatedVisibility(
                        visible = exportState is CollageExportState.Completed,
                        enter = fadeIn(),
                        exit = fadeOut()
                    ) {
                        val completed = exportState as? CollageExportState.Completed
                        if (completed != null) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = CalmSageDark.copy(alpha = 0.16f),
                                border = BorderStroke(1.dp, CalmSageDark.copy(alpha = 0.45f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.CheckCircle,
                                            contentDescription = null,
                                            tint = CalmSageDark,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Column {
                                            Text(
                                                text = "Saved HD Collage to Gallery",
                                                style = MaterialTheme.typography.labelLarge,
                                                color = Color.White
                                            )
                                            Text(
                                                text = "${completed.fileName} · ${FormatUtils.formatBytes(completed.fileSizeBytes)}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = Color.White.copy(alpha = 0.72f),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    FilledTonalButton(
                                        onClick = {
                                            val intent = CollageBitmapRenderer.buildShareCollageIntent(
                                                context,
                                                completed.contentUri
                                            )
                                            context.startActivity(intent)
                                        },
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.testTag("collage_share_btn")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Share,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(Modifier.width(5.dp))
                                        Text("Share")
                                    }
                                }
                            }
                        }
                    }

                    if (exportState is CollageExportState.Error) {
                        Text(
                            text = exportState.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    Button(
                        onClick = onExportCollage,
                        enabled = photoUris.size >= 2 && exportState !is CollageExportState.Exporting,
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("collage_export_hd_btn")
                    ) {
                        if (exportState is CollageExportState.Exporting) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(Modifier.width(10.dp))
                            Text("Rendering HD Collage...")
                        } else {
                            Icon(
                                imageVector = Icons.Filled.SaveAlt,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Save HD Collage (${config.aspectRatio.width}×${config.aspectRatio.height})")
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (photoUris.size < 2) {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, GlassBorderDark),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(260.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.Filled.GridView,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(44.dp)
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = "Pick 2 to 6 photos for your collage",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Spacer(Modifier.height(12.dp))
                        Button(
                            onClick = {
                                photoPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier.testTag("collage_empty_pick_btn")
                        ) {
                            Icon(Icons.Filled.AddPhotoAlternate, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Select Photos")
                        }
                    }
                }
            } else {
                // Live Interactive Collage Stage
                val ratioFloat = config.aspectRatio.width.toFloat() / config.aspectRatio.height.toFloat()
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    LiveCollagePreviewCanvas(
                        photoUris = photoUris,
                        config = config,
                        selectedSwapSlot = swapFirstSlot,
                        onSlotTap = { slotIdx ->
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            if (swapFirstSlot == -1) {
                                swapFirstSlot = slotIdx
                            } else if (swapFirstSlot == slotIdx) {
                                swapFirstSlot = -1
                            } else {
                                onSwapPhotos(swapFirstSlot, slotIdx)
                                swapFirstSlot = -1
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth(if (ratioFloat < 0.7f) 0.68f else 0.94f)
                            .aspectRatio(ratioFloat)
                            .testTag("collage_preview_stage")
                    )
                }

                if (swapFirstSlot >= 0) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = CinemaGlowGold.copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, CinemaGlowGold.copy(alpha = 0.5f)),
                        modifier = Modifier.align(Alignment.CenterHorizontally)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.SwapHoriz,
                                contentDescription = null,
                                tint = CinemaGlowGold,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Tap another tile to swap with #${swapFirstSlot + 1}",
                                style = MaterialTheme.typography.labelMedium,
                                color = CinemaGlowGold
                            )
                        }
                    }
                }

                // 1. Layout Selector
                StudioSectionHeader("Layout")
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(CollageLayout.entries) { layout ->
                        val selected = config.layout == layout
                        FilterChip(
                            selected = selected,
                            onClick = {
                                swapFirstSlot = -1
                                onUpdateConfig(config.copy(layout = layout))
                            },
                            label = { Text(layout.label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer
                            ),
                            modifier = Modifier.testTag("collage_layout_${layout.name.lowercase()}")
                        )
                    }
                }

                // 2. Aspect Ratio Selector
                StudioSectionHeader("Aspect Ratio")
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(CollageAspectRatio.entries) { ratio ->
                        FilterChip(
                            selected = config.aspectRatio == ratio,
                            onClick = { onUpdateConfig(config.copy(aspectRatio = ratio)) },
                            label = { Text(ratio.label) },
                            modifier = Modifier.testTag("collage_ratio_${ratio.name.lowercase()}")
                        )
                    }
                }

                // 3. Background Mat Palette
                StudioSectionHeader("Mat Background")
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(CollageBackground.entries) { bg ->
                        val selected = config.background == bg
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onUpdateConfig(config.copy(background = bg)) }
                                .padding(4.dp)
                                .testTag("collage_bg_${bg.name.lowercase()}")
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(
                                        Brush.linearGradient(
                                            listOf(Color(bg.startHex), Color(bg.endHex))
                                        )
                                    )
                                    .border(
                                        width = if (selected) 2.5.dp else 1.dp,
                                        color = if (selected) CinemaGlowGold else GlassBorderDark,
                                        shape = CircleShape
                                    )
                            )
                            Text(
                                text = bg.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // 4. Film Color Filter
                StudioSectionHeader("Film Color Grade")
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(SlideshowColorFilter.entries) { filter ->
                        FilterChip(
                            selected = config.colorFilter == filter,
                            onClick = { onUpdateConfig(config.copy(colorFilter = filter)) },
                            label = { Text(filter.label) },
                            modifier = Modifier.testTag("collage_filter_${filter.name.lowercase()}")
                        )
                    }
                }

                // 5. Spacing & Corner Radius Sliders
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, GlassBorderDark.copy(alpha = 0.55f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Tile Spacing", style = MaterialTheme.typography.labelLarge)
                            Text(
                                text = "${config.spacingDp.toInt()} dp",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Slider(
                            value = config.spacingDp,
                            onValueChange = { onUpdateConfig(config.copy(spacingDp = it)) },
                            valueRange = 0f..22f,
                            modifier = Modifier.testTag("collage_spacing_slider")
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Corner Roundness", style = MaterialTheme.typography.labelLarge)
                            Text(
                                text = "${config.cornerRadiusDp.toInt()} dp",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Slider(
                            value = config.cornerRadiusDp,
                            onValueChange = { onUpdateConfig(config.copy(cornerRadiusDp = it)) },
                            valueRange = 0f..28f,
                            modifier = Modifier.testTag("collage_corner_slider")
                        )
                    }
                }

                // 6. Optional Caption
                OutlinedTextField(
                    value = config.caption,
                    onValueChange = { onUpdateConfig(config.copy(caption = it.take(48))) },
                    label = { Text("Optional Bottom Caption") },
                    placeholder = { Text("e.g., Goa Sunset · Dec 2026") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("collage_caption_input")
                )

                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun StudioSectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurface
    )
}

@Composable
private fun LiveCollagePreviewCanvas(
    photoUris: List<String>,
    config: CollageConfig,
    selectedSwapSlot: Int,
    onSlotTap: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val slots = remember(config.layout) { CollageBitmapRenderer.computeNormalizedSlots(config.layout) }
    val composeColorFilter = remember(config.colorFilter) {
        config.colorFilter.colorMatrix?.let { ColorFilter.colorMatrix(ColorMatrix(it)) }
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        shadowElevation = 8.dp,
        border = BorderStroke(1.dp, GlassBorderDark),
        modifier = modifier
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.linearGradient(
                        listOf(Color(config.background.startHex), Color(config.background.endHex))
                    )
                )
        ) {
            val scale = (maxWidth.value / 360f).coerceIn(0.45f, 1.4f)
            val outerPad = (config.spacingDp * scale).dp
            val halfGap = (config.spacingDp * 0.5f * scale).dp
            val corner = (config.cornerRadiusDp * scale).dp

            val trimmedCaption = config.caption.trim()
            val footerFraction = when {
                trimmedCaption.isNotEmpty() -> 0.095f
                config.layout == CollageLayout.POLAROID_STRIP -> 0.06f
                else -> 0f
            }
            val footerHeight = maxHeight * footerFraction
            val areaWidth = (maxWidth - outerPad * 2).coerceAtLeast(40.dp)
            val areaHeight = (maxHeight - outerPad * 2 - footerHeight).coerceAtLeast(40.dp)

            slots.forEachIndexed { idx, norm ->
                val uriStr = photoUris[idx % photoUris.size]
                val left = outerPad + areaWidth * norm.left + if (norm.left > 0.001f) halfGap else 0.dp
                val top = outerPad + areaHeight * norm.top + if (norm.top > 0.001f) halfGap else 0.dp
                val right = outerPad + areaWidth * norm.right - if (norm.right < 0.999f) halfGap else 0.dp
                val bottom = outerPad + areaHeight * norm.bottom - if (norm.bottom < 0.999f) halfGap else 0.dp
                val tileW = (right - left).coerceAtLeast(12.dp)
                val tileH = (bottom - top).coerceAtLeast(12.dp)
                val isSelectedForSwap = idx == selectedSwapSlot

                Box(
                    modifier = Modifier
                        .offset(x = left, y = top)
                        .size(width = tileW, height = tileH)
                        .clip(RoundedCornerShape(corner))
                        .border(
                            width = if (isSelectedForSwap) 2.5.dp else 0.8.dp,
                            color = if (isSelectedForSwap) {
                                CinemaGlowGold
                            } else if (config.background.isDark) {
                                Color.White.copy(alpha = 0.16f)
                            } else {
                                Color.Black.copy(alpha = 0.10f)
                            },
                            shape = RoundedCornerShape(corner)
                        )
                        .clickable { onSlotTap(idx) }
                        .testTag("collage_slot_$idx")
                ) {
                    AsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(Uri.parse(uriStr))
                            .size(560)
                            .bitmapConfig(Bitmap.Config.RGB_565)
                            .build(),
                        contentDescription = "Collage photo slot ${idx + 1}",
                        contentScale = ContentScale.Crop,
                        colorFilter = composeColorFilter,
                        modifier = Modifier.fillMaxSize()
                    )
                    if (isSelectedForSwap) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(CinemaGlowGold.copy(alpha = 0.22f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = CinemaGlowBlue.copy(alpha = 0.9f)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.SwapHoriz,
                                    contentDescription = "Selected for swap",
                                    tint = Color.White,
                                    modifier = Modifier
                                        .padding(8.dp)
                                        .size(20.dp)
                                )
                            }
                        }
                    }
                }
            }

            if (trimmedCaption.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(footerHeight),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = trimmedCaption,
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontStyle = if (config.layout == CollageLayout.POLAROID_STRIP) FontStyle.Italic else FontStyle.Normal,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = if (config.background.isDark) Color(0xFFF5F7FC) else Color(0xFF161822),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

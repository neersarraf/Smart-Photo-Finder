package com.example.presentation.screens

import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.data.export.AudioBeatAndTrimProcessor
import com.example.data.export.OnlineAudioSearchService
import com.example.data.export.SlideshowVideoExporter
import com.example.domain.model.AudioAnalysisResult
import com.example.domain.model.OnlineAudioTrack
import com.example.domain.model.SlideshowAspectRatio
import com.example.domain.model.SlideshowColorFilter
import com.example.domain.model.SlideshowConfig
import com.example.domain.model.SlideshowExportState
import com.example.domain.model.SlideshowTemplate
import com.example.domain.model.SlideshowTextStyle
import com.example.domain.model.SlideshowTransition
import com.example.domain.model.SlideshowVisualEffect
import com.example.presentation.util.FormatUtils
import com.example.ui.theme.MonoMetricStyle
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SlideshowMakerScreen(
    photoUris: List<String>,
    config: SlideshowConfig,
    audioAnalysis: AudioAnalysisResult?,
    isAnalyzingAudio: Boolean,
    exportState: SlideshowExportState,
    onlineAudioQuery: String,
    onlineAudioResults: List<OnlineAudioTrack>,
    isSearchingAudio: Boolean,
    audioSearchError: String?,
    onBack: () -> Unit,
    onAddPhotos: (List<Uri>) -> Unit,
    onRemovePhotoAt: (Int) -> Unit,
    onMovePhoto: (Int, Int) -> Unit,
    onSetSlideCaption: (String, String) -> Unit,
    onUpdateConfig: ((SlideshowConfig) -> SlideshowConfig) -> Unit,
    onSearchOnlineAudio: (String) -> Unit,
    onSelectAudio: (OnlineAudioTrack?) -> Unit,
    onExportVideo: () -> Unit,
    onCancelExport: () -> Unit,
    onResetExport: () -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    var isPlayingPreview by remember { mutableStateOf(false) }
    var currentSlideIndex by remember { mutableIntStateOf(0) }
    var showAudioSearchSheet by remember { mutableStateOf(false) }
    var captionEditingTarget by remember { mutableStateOf<Pair<Int, String>?>(null) }

    // Live audio preview player state (shared cleanly between stage preview, trim cut preview, and search preview)
    var playingAudioTrackId by remember { mutableStateOf<String?>(null) }
    var preparingAudioTrackId by remember { mutableStateOf<String?>(null) }
    val mediaPlayerHolder = remember { arrayOfNulls<MediaPlayer>(1) }

    fun stopAudioPreview() {
        runCatching {
            mediaPlayerHolder[0]?.stop()
            mediaPlayerHolder[0]?.reset()
            mediaPlayerHolder[0]?.release()
        }
        mediaPlayerHolder[0] = null
        playingAudioTrackId = null
        preparingAudioTrackId = null
    }

    fun startAudioPreview(
        track: OnlineAudioTrack,
        loop: Boolean = false,
        startOffsetMs: Long = 0L
    ) {
        stopAudioPreview()
        preparingAudioTrackId = track.id
        runCatching {
            val mp = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                isLooping = loop
                if (track.isLocalFile) {
                    setDataSource(context, Uri.parse(track.previewUrl))
                } else {
                    setDataSource(track.previewUrl)
                }
                setOnPreparedListener { player ->
                    preparingAudioTrackId = null
                    playingAudioTrackId = track.id
                    if (startOffsetMs > 0L) {
                        runCatching { player.seekTo(startOffsetMs.toInt()) }
                    }
                    player.start()
                }
                setOnCompletionListener {
                    if (!loop) {
                        playingAudioTrackId = null
                    }
                }
                setOnErrorListener { _, _, _ ->
                    stopAudioPreview()
                    onShowMessage("Could not stream preview audio")
                    true
                }
                prepareAsync()
            }
            mediaPlayerHolder[0] = mp
        }.onFailure {
            stopAudioPreview()
            onShowMessage("Audio playback unavailable")
        }
    }

    DisposableEffect(Unit) {
        onDispose { stopAudioPreview() }
    }

    BackHandler(enabled = showAudioSearchSheet) {
        stopAudioPreview()
        showAudioSearchSheet = false
    }

    val slideDurationsMs = remember(
        photoUris.size,
        config.secondsPerSlide,
        config.beatSyncEnabled,
        config.audioTrimStartMs,
        audioAnalysis
    ) {
        AudioBeatAndTrimProcessor.computeSlideDurationsMs(
            slideCount = photoUris.size,
            defaultSecondsPerSlide = config.secondsPerSlide,
            beatSyncEnabled = config.beatSyncEnabled,
            trimStartMs = config.audioTrimStartMs,
            analysis = audioAnalysis
        )
    }

    // Keep currentSlideIndex valid when slides change
    LaunchedEffect(photoUris.size) {
        if (photoUris.isEmpty()) {
            currentSlideIndex = 0
            isPlayingPreview = false
            stopAudioPreview()
        } else if (currentSlideIndex >= photoUris.size) {
            currentSlideIndex = 0
        }
    }

    // Live preview playback timer + beat-synced & trim-offset audio playback
    LaunchedEffect(
        isPlayingPreview,
        photoUris.size,
        slideDurationsMs,
        config.selectedAudio?.id,
        config.audioTrimStartMs
    ) {
        if (isPlayingPreview && photoUris.isNotEmpty()) {
            config.selectedAudio?.let { track ->
                startAudioPreview(track, loop = true, startOffsetMs = config.audioTrimStartMs)
            }
            while (isPlayingPreview && photoUris.isNotEmpty()) {
                val safeIdx = currentSlideIndex.coerceIn(0, photoUris.lastIndex)
                val waitMs = slideDurationsMs.getOrElse(safeIdx) {
                    (config.secondsPerSlide * 1000f).toLong().coerceAtLeast(1000L)
                }
                delay(waitMs)
                currentSlideIndex = (currentSlideIndex + 1) % photoUris.size
            }
        } else if (!showAudioSearchSheet && playingAudioTrackId == config.selectedAudio?.id) {
            stopAudioPreview()
        }
    }

    val addPhotosPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 30)
    ) { uris ->
        if (uris.isNotEmpty()) onAddPhotos(uris)
    }

    val localAudioPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val displayName = runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
            }.getOrNull()?.substringBeforeLast('.') ?: "Device Audio"
            onSelectAudio(
                OnlineAudioTrack(
                    id = "local_${uri.hashCode()}",
                    title = displayName,
                    artist = "Device Audio File",
                    genre = "Local",
                    previewUrl = uri.toString(),
                    isLocalFile = true
                )
            )
            stopAudioPreview()
            showAudioSearchSheet = false
        }
    }

    val estimatedDurationSec = remember(slideDurationsMs) {
        (slideDurationsMs.sum() / 1000L).toInt().coerceAtLeast(1)
    }

    val composeColorFilter = remember(config.colorFilter) {
        config.colorFilter.colorMatrix?.let { ColorFilter.colorMatrix(ColorMatrix(it)) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "Slideshow Studio",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                        )
                        Text(
                            text = "${photoUris.size} slides · ~${estimatedDurationSec}s · ${config.aspectRatio.label}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = {
                            stopAudioPreview()
                            onBack()
                        },
                        modifier = Modifier.testTag("slideshow_back_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    TextButton(
                        onClick = {
                            isPlayingPreview = false
                            stopAudioPreview()
                            showAudioSearchSheet = true
                        },
                        modifier = Modifier.testTag("slideshow_top_audio_button")
                    ) {
                        Icon(Icons.Filled.MusicNote, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Audio")
                    }
                }
            )
        },
        bottomBar = {
            Surface(
                tonalElevation = 4.dp,
                shadowElevation = 6.dp,
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    when (exportState) {
                        is SlideshowExportState.Idle -> {
                            Button(
                                onClick = {
                                    isPlayingPreview = false
                                    stopAudioPreview()
                                    onExportVideo()
                                },
                                enabled = photoUris.isNotEmpty(),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(52.dp)
                                    .testTag("export_slideshow_mp4_button")
                            ) {
                                Icon(Icons.Filled.MovieCreation, contentDescription = null, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = if (config.selectedAudio != null) {
                                        "Export HD Video with Audio (${estimatedDurationSec}s)"
                                    } else {
                                        "Export HD Slideshow Video (${estimatedDurationSec}s)"
                                    },
                                    style = MaterialTheme.typography.titleSmall
                                )
                            }
                        }

                        is SlideshowExportState.Exporting -> {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = exportState.statusLabel,
                                    style = MaterialTheme.typography.labelLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = "${(exportState.progress * 100).toInt()}%",
                                    style = MonoMetricStyle,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                TextButton(onClick = onCancelExport) {
                                    Text("Cancel")
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            LinearProgressIndicator(
                                progress = { exportState.progress.coerceIn(0f, 1f) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(7.dp)
                                    .clip(RoundedCornerShape(999.dp))
                            )
                        }

                        is SlideshowExportState.Completed -> {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.padding(12.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.CheckCircle,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "HD Video Saved to Movies",
                                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                                            )
                                            Text(
                                                text = "${exportState.durationSeconds}s · ${FormatUtils.formatBytes(exportState.fileSizeBytes)}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        IconButton(onClick = onResetExport, modifier = Modifier.size(36.dp)) {
                                            Icon(Icons.Filled.Close, contentDescription = "Dismiss")
                                        }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        FilledTonalButton(
                                            onClick = {
                                                runCatching {
                                                    context.startActivity(
                                                        SlideshowVideoExporter.buildWatchVideoIntent(context, exportState)
                                                    )
                                                }.onFailure {
                                                    onShowMessage("No video player app found")
                                                }
                                            },
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("watch_exported_video_button")
                                        ) {
                                            Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Watch")
                                        }
                                        Button(
                                            onClick = {
                                                runCatching {
                                                    val shareIntent = SlideshowVideoExporter.buildShareVideoIntent(context, exportState)
                                                    context.startActivity(android.content.Intent.createChooser(shareIntent, "Share Slideshow Video"))
                                                }.onFailure {
                                                    onShowMessage("Could not open share sheet")
                                                }
                                            },
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("share_exported_video_button")
                                        ) {
                                            Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Share MP4")
                                        }
                                    }
                                }
                            }
                        }

                        is SlideshowExportState.Error -> {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = exportState.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.weight(1f)
                                )
                                Button(onClick = onExportVideo) {
                                    Text("Retry")
                                }
                            }
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Column(
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp)
                .testTag("slideshow_maker_screen")
        ) {
            // 1. Live Cinema Preview Stage
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF0C0E14))
                    .padding(vertical = 14.dp, horizontal = 16.dp)
            ) {
                val frameRatio = config.aspectRatio.width.toFloat() / config.aspectRatio.height.toFloat()
                Box(
                    modifier = Modifier
                        .heightIn(min = 230.dp, max = 310.dp)
                        .aspectRatio(frameRatio)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.Black)
                        .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(16.dp))
                        .clickable {
                            if (photoUris.isNotEmpty()) {
                                isPlayingPreview = !isPlayingPreview
                            }
                        }
                        .testTag("slideshow_preview_stage")
                ) {
                    if (photoUris.isEmpty()) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(16.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.AddPhotoAlternate,
                                contentDescription = null,
                                tint = Color.White.copy(alpha = 0.65f),
                                modifier = Modifier.size(40.dp)
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = "Add photos to preview slideshow",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.75f),
                                textAlign = TextAlign.Center
                            )
                        }
                    } else {
                        val safeIdx = currentSlideIndex.coerceIn(0, photoUris.lastIndex)
                        val kenBurnsScale by animateFloatAsState(
                            targetValue = if (isPlayingPreview) {
                                when (config.transition) {
                                    SlideshowTransition.KEN_BURNS -> if (safeIdx % 2 == 0) 1.12f else 1.03f
                                    SlideshowTransition.ZOOM_PULSE -> 1.14f
                                    else -> 1.04f
                                }
                            } else {
                                1.0f
                            },
                            animationSpec = tween(
                                durationMillis = (config.secondsPerSlide * 950).toInt().coerceAtLeast(800),
                                easing = LinearEasing
                            ),
                            label = "kb_scale"
                        )

                        AnimatedContent(
                            targetState = safeIdx,
                            transitionSpec = {
                                when (config.transition) {
                                    SlideshowTransition.SLIDE_LEFT -> {
                                        (slideInHorizontally(tween(420)) { it } + fadeIn(tween(300))) togetherWith
                                            (slideOutHorizontally(tween(420)) { -it / 2 } + fadeOut(tween(300)))
                                    }
                                    else -> {
                                        fadeIn(tween(450)) togetherWith fadeOut(tween(450))
                                    }
                                }
                            },
                            label = "slide_anim"
                        ) { idx ->
                            val uriStr = photoUris[idx.coerceIn(0, photoUris.lastIndex)]
                            val slideCaption = config.slideCaptions[uriStr]
                            Box(modifier = Modifier.fillMaxSize()) {
                                // Ambient dimmed backdrop with matching film color look
                                AsyncImage(
                                    model = ImageRequest.Builder(context)
                                        .data(Uri.parse(uriStr))
                                        .size(120)
                                        .build(),
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    colorFilter = composeColorFilter,
                                    alpha = 0.35f,
                                    modifier = Modifier.fillMaxSize()
                                )
                                // Foreground animated slide with matching film color look
                                AsyncImage(
                                    model = ImageRequest.Builder(context)
                                        .data(Uri.parse(uriStr))
                                        .size(720)
                                        .build(),
                                    contentDescription = "Slide ${idx + 1}",
                                    contentScale = ContentScale.Crop,
                                    colorFilter = composeColorFilter,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .graphicsLayer {
                                            scaleX = kenBurnsScale
                                            scaleY = kenBurnsScale
                                        }
                                )
                                // Live Atmospheric Film Effect (1:1 parity with exported MP4)
                                when (config.visualEffect) {
                                    SlideshowVisualEffect.NONE -> Unit
                                    SlideshowVisualEffect.SOFT_VIGNETTE -> {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .background(
                                                    Brush.radialGradient(
                                                        0.52f to Color.Transparent,
                                                        1.0f to Color.Black.copy(alpha = 0.52f)
                                                    )
                                                )
                                        )
                                    }
                                    SlideshowVisualEffect.FILM_GRAIN -> {
                                        Canvas(modifier = Modifier.fillMaxSize()) {
                                            drawRect(
                                                brush = Brush.radialGradient(
                                                    0.5f to Color.Transparent,
                                                    1.0f to Color(0xFF0A0806).copy(alpha = 0.45f)
                                                )
                                            )
                                            var seed = (idx * 9187 + 1337) and 0x7FFFFFFF
                                            for (g in 0 until 90) {
                                                seed = (seed * 1103515245 + 12345) and 0x7FFFFFFF
                                                val gx = ((seed % 1000) / 1000f) * size.width
                                                seed = (seed * 1103515245 + 12345) and 0x7FFFFFFF
                                                val gy = ((seed % 1000) / 1000f) * size.height
                                                drawRect(
                                                    color = if ((g and 1) == 0) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.18f),
                                                    topLeft = Offset(gx, gy),
                                                    size = Size(2f, 2f)
                                                )
                                            }
                                        }
                                    }
                                    SlideshowVisualEffect.WARM_LIGHT_LEAK -> {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .background(
                                                    Brush.radialGradient(
                                                        colors = listOf(
                                                            Color(0xFFFFA848).copy(alpha = 0.36f),
                                                            Color(0xFFFF6878).copy(alpha = 0.15f),
                                                            Color.Transparent
                                                        ),
                                                        center = Offset(40f, 40f),
                                                        radius = 520f
                                                    )
                                                )
                                        )
                                    }
                                }

                                val overlayFontFamily = when (config.textStyle) {
                                    SlideshowTextStyle.CINEMA_SERIF -> FontFamily.Serif
                                    SlideshowTextStyle.POLAROID_STRIP -> FontFamily.Monospace
                                    else -> FontFamily.SansSerif
                                }
                                val overlayFontStyle = if (config.textStyle == SlideshowTextStyle.CINEMA_SERIF) {
                                    FontStyle.Italic
                                } else {
                                    FontStyle.Normal
                                }
                                val isPolaroid = config.textStyle == SlideshowTextStyle.POLAROID_STRIP
                                val isEditorial = config.textStyle == SlideshowTextStyle.BOLD_EDITORIAL

                                if (idx == 0 && config.showTitleCard && config.title.isNotBlank()) {
                                    if (isPolaroid) {
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            modifier = Modifier
                                                .align(Alignment.BottomCenter)
                                                .fillMaxWidth()
                                                .background(Color(0xF2F8F5EE))
                                                .padding(horizontal = 12.dp, vertical = 10.dp)
                                        ) {
                                            Text(
                                                text = config.title,
                                                style = MaterialTheme.typography.titleMedium.copy(
                                                    fontFamily = overlayFontFamily,
                                                    fontWeight = FontWeight.Bold
                                                ),
                                                color = Color(0xFF1A1A20),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                textAlign = TextAlign.Center
                                            )
                                            if (config.subtitle.isNotBlank()) {
                                                Text(
                                                    text = config.subtitle,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = Color(0xFF5C5C66),
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    } else {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .background(
                                                    Brush.verticalGradient(
                                                        0.55f to Color.Transparent,
                                                        1.0f to Color.Black.copy(alpha = 0.84f)
                                                    )
                                                )
                                        )
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            modifier = Modifier
                                                .align(Alignment.BottomCenter)
                                                .padding(horizontal = 12.dp, vertical = 14.dp)
                                        ) {
                                            if (isEditorial) {
                                                Box(
                                                    modifier = Modifier
                                                        .width(34.dp)
                                                        .height(3.dp)
                                                        .clip(RoundedCornerShape(999.dp))
                                                        .background(Color(0xFFE9B45A))
                                                )
                                                Spacer(Modifier.height(6.dp))
                                            }
                                            Text(
                                                text = if (isEditorial) config.title.uppercase() else config.title,
                                                style = MaterialTheme.typography.titleMedium.copy(
                                                    fontFamily = overlayFontFamily,
                                                    fontStyle = overlayFontStyle,
                                                    fontWeight = FontWeight.Bold,
                                                    letterSpacing = if (isEditorial) 1.5.sp else 0.sp
                                                ),
                                                color = if (config.textStyle == SlideshowTextStyle.CINEMA_SERIF) {
                                                    Color(0xFFFFF4D6)
                                                } else {
                                                    Color.White
                                                },
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                textAlign = TextAlign.Center
                                            )
                                            if (config.subtitle.isNotBlank()) {
                                                Text(
                                                    text = config.subtitle,
                                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = overlayFontFamily),
                                                    color = Color.White.copy(alpha = 0.86f),
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }
                                } else if (!slideCaption.isNullOrBlank()) {
                                    Surface(
                                        shape = RoundedCornerShape(if (isPolaroid || isEditorial) 8.dp else 999.dp),
                                        color = if (isPolaroid) Color(0xF0F8F5EE) else Color.Black.copy(alpha = 0.68f),
                                        border = if (!isPolaroid) BorderStroke(0.8.dp, Color.White.copy(alpha = 0.22f)) else null,
                                        modifier = Modifier
                                            .align(Alignment.BottomCenter)
                                            .padding(horizontal = 12.dp, vertical = 12.dp)
                                    ) {
                                        Text(
                                            text = if (isEditorial) slideCaption.uppercase() else slideCaption,
                                            style = MaterialTheme.typography.labelMedium.copy(
                                                fontFamily = overlayFontFamily,
                                                fontStyle = overlayFontStyle,
                                                fontWeight = FontWeight.SemiBold,
                                                letterSpacing = if (isEditorial) 1.sp else 0.sp
                                            ),
                                            color = if (isPolaroid) Color(0xFF1A1A20) else Color.White,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                            textAlign = TextAlign.Center,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                        )
                                    }
                                }
                            }
                        }

                        // Slide counter badge
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = Color.Black.copy(alpha = 0.6f),
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(8.dp)
                        ) {
                            Text(
                                text = "${safeIdx + 1}/${photoUris.size}",
                                style = MonoMetricStyle,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }

                        // Play / Pause Floating Center Button (visible when paused, subtle corner when playing)
                        Surface(
                            shape = CircleShape,
                            color = Color.Black.copy(alpha = if (isPlayingPreview) 0.45f else 0.65f),
                            modifier = Modifier
                                .align(if (isPlayingPreview) Alignment.TopStart else Alignment.Center)
                                .padding(8.dp)
                                .size(if (isPlayingPreview) 36.dp else 54.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (isPlayingPreview) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                    contentDescription = if (isPlayingPreview) "Pause preview" else "Play slideshow preview",
                                    tint = Color.White,
                                    modifier = Modifier.size(if (isPlayingPreview) 20.dp else 30.dp)
                                )
                            }
                        }
                    }
                }
            }

            // 1B. One-Tap Cinema Templates Strip
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(horizontal = 16.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "One-Tap Cinema Templates",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                    )
                }
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(SlideshowTemplate.entries, key = { it.name }) { tmpl ->
                        val isActive = config.activeTemplate == tmpl
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (isActive) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.78f)
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                            },
                            border = BorderStroke(
                                width = if (isActive) 1.5.dp else 1.dp,
                                color = if (isActive) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.12f)
                            ),
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .clickable {
                                    onUpdateConfig {
                                        it.copy(
                                            activeTemplate = tmpl,
                                            colorFilter = tmpl.colorFilter,
                                            transition = tmpl.transition,
                                            secondsPerSlide = tmpl.secondsPerSlide,
                                            textStyle = tmpl.textStyle,
                                            visualEffect = tmpl.visualEffect
                                        )
                                    }
                                    onShowMessage("Applied ${tmpl.label} template")
                                }
                                .testTag("slideshow_template_${tmpl.name.lowercase()}")
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(16.dp)
                                        .clip(CircleShape)
                                        .background(Color(tmpl.accentHex))
                                        .border(1.dp, Color.White.copy(alpha = 0.65f), CircleShape)
                                )
                                Column {
                                    Text(
                                        text = tmpl.label,
                                        style = MaterialTheme.typography.labelLarge,
                                        maxLines = 1
                                    )
                                    Text(
                                        text = "${tmpl.colorFilter.label} · ${tmpl.visualEffect.label}",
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

            // 2. Online Audio & Background Music Card
            Column(modifier = Modifier.padding(horizontal = 16.dp)) {
                Text(
                    text = "Background Audio",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                )
                Spacer(Modifier.height(8.dp))
                val audio = config.selectedAudio
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = if (audio != null) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
                    },
                    border = BorderStroke(
                        1.dp,
                        if (audio != null) MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
                        else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .clickable {
                            isPlayingPreview = false
                            stopAudioPreview()
                            showAudioSearchSheet = true
                        }
                        .testTag("open_online_audio_search_card")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.padding(12.dp)
                    ) {
                        if (audio?.artworkUrl != null) {
                            AsyncImage(
                                model = audio.artworkUrl,
                                contentDescription = audio.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(46.dp)
                                    .clip(RoundedCornerShape(10.dp))
                            )
                        } else {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(46.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = if (audio != null) Icons.Filled.GraphicEq else Icons.Filled.LibraryMusic,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimary
                                    )
                                }
                            }
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = audio?.title ?: "Search Online Music & Audio",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (audio != null) {
                                    "${audio.artist} · Tap to change song"
                                } else {
                                    "Search Bollywood, Lo-Fi, Travel, Acoustic or pick from phone"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        if (audio != null) {
                            IconButton(
                                onClick = {
                                    stopAudioPreview()
                                    onSelectAudio(null)
                                },
                                modifier = Modifier.size(40.dp)
                            ) {
                                Icon(Icons.Filled.Close, contentDescription = "Remove audio")
                            }
                        } else {
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = MaterialTheme.colorScheme.primary
                            ) {
                                Text(
                                    text = "Search",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }

                // Inline Audio Trim Start Slider, Waveform Visualizer, Beat Sync & Fade Controls
                if (audio != null) {
                    Spacer(Modifier.height(10.dp))
                    AudioTrimAndBeatCard(
                        track = audio,
                        config = config,
                        analysis = audioAnalysis,
                        isAnalyzing = isAnalyzingAudio,
                        isPreviewingCut = playingAudioTrackId == audio.id && !isPlayingPreview,
                        onTrimStartChange = { newStartMs ->
                            onUpdateConfig { it.copy(audioTrimStartMs = newStartMs) }
                        },
                        onTogglePreviewCut = {
                            if (playingAudioTrackId == audio.id && !isPlayingPreview) {
                                stopAudioPreview()
                            } else {
                                isPlayingPreview = false
                                startAudioPreview(audio, loop = false, startOffsetMs = config.audioTrimStartMs)
                            }
                        },
                        onToggleBeatSync = {
                            onUpdateConfig { it.copy(beatSyncEnabled = !it.beatSyncEnabled) }
                        },
                        onToggleAudioFade = {
                            onUpdateConfig { it.copy(audioFadeEnabled = !it.audioFadeEnabled) }
                        }
                    )
                }
            }

            // 3. Slides Photo Strip
            Column {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                ) {
                    Text(
                        text = "Slides (${photoUris.size}/30)",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                    )
                    TextButton(
                        onClick = {
                            addPhotosPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        modifier = Modifier.testTag("slideshow_add_photos_button")
                    ) {
                        Icon(Icons.Filled.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Add Photos")
                    }
                }
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    itemsIndexed(photoUris, key = { idx, uri -> "${idx}_$uri" }) { index, uriStr ->
                        val isCurrent = index == currentSlideIndex
                        val hasCaption = !config.slideCaptions[uriStr].isNullOrBlank()
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(
                                modifier = Modifier
                                    .size(78.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .border(
                                        width = if (isCurrent) 2.5.dp else 1.dp,
                                        color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                    .clickable { currentSlideIndex = index }
                            ) {
                                AsyncImage(
                                    model = ImageRequest.Builder(context)
                                        .data(Uri.parse(uriStr))
                                        .size(200)
                                        .build(),
                                    contentDescription = "Slide ${index + 1}",
                                    contentScale = ContentScale.Crop,
                                    colorFilter = composeColorFilter,
                                    modifier = Modifier.fillMaxSize()
                                )
                                Surface(
                                    shape = CircleShape,
                                    color = Color.Black.copy(alpha = 0.68f),
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(4.dp)
                                        .size(22.dp)
                                        .clickable { onRemovePhotoAt(index) }
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Filled.Close,
                                            contentDescription = "Remove slide ${index + 1}",
                                            tint = Color.White,
                                            modifier = Modifier.size(13.dp)
                                        )
                                    }
                                }
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = Color.Black.copy(alpha = 0.62f),
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .padding(4.dp)
                                ) {
                                    Text(
                                        text = "${index + 1}",
                                        style = MonoMetricStyle,
                                        color = Color.White,
                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                    )
                                }
                                if (hasCaption) {
                                    Surface(
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier
                                            .align(Alignment.BottomEnd)
                                            .padding(4.dp)
                                            .size(18.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = Icons.Filled.EditNote,
                                                contentDescription = "Has caption",
                                                tint = MaterialTheme.colorScheme.onPrimary,
                                                modifier = Modifier.size(12.dp)
                                            )
                                        }
                                    }
                                }
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                if (index > 0) {
                                    IconButton(
                                        onClick = { onMovePhoto(index, index - 1) },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.SwapHoriz,
                                            contentDescription = "Swap slide ${index + 1} left",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = { captionEditingTarget = index to uriStr },
                                    modifier = Modifier
                                        .size(32.dp)
                                        .testTag("slide_caption_button_$index")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.EditNote,
                                        contentDescription = "Caption for slide ${index + 1}",
                                        tint = if (hasCaption) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(17.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 4. Aspect Ratio, Transition & Speed Controls
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.padding(horizontal = 16.dp)
            ) {
                Text(
                    text = "Video Format",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SlideshowAspectRatio.entries.forEach { ratio ->
                        FilterChip(
                            selected = config.aspectRatio == ratio,
                            onClick = { onUpdateConfig { it.copy(aspectRatio = ratio) } },
                            shape = RoundedCornerShape(999.dp),
                            label = { Text(ratio.label) }
                        )
                    }
                }

                Text(
                    text = "Cinematic Color Look",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(SlideshowColorFilter.entries, key = { it.name }) { look ->
                        FilterChip(
                            selected = config.colorFilter == look,
                            onClick = { onUpdateConfig { it.copy(colorFilter = look, activeTemplate = null) } },
                            shape = RoundedCornerShape(999.dp),
                            leadingIcon = {
                                Box(
                                    modifier = Modifier
                                        .size(14.dp)
                                        .clip(CircleShape)
                                        .background(Color(look.swatchHex))
                                        .border(1.dp, Color.White.copy(alpha = 0.7f), CircleShape)
                                )
                            },
                            label = { Text(look.label) },
                            modifier = Modifier.testTag("color_filter_${look.name.lowercase()}")
                        )
                    }
                }

                Text(
                    text = "Atmospheric Visual Effect",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(SlideshowVisualEffect.entries, key = { it.name }) { fx ->
                        FilterChip(
                            selected = config.visualEffect == fx,
                            onClick = { onUpdateConfig { it.copy(visualEffect = fx, activeTemplate = null) } },
                            shape = RoundedCornerShape(999.dp),
                            label = { Text(fx.label) },
                            modifier = Modifier.testTag("visual_effect_${fx.name.lowercase()}")
                        )
                    }
                }

                Text(
                    text = "Title & Caption Typography",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(SlideshowTextStyle.entries, key = { it.name }) { style ->
                        FilterChip(
                            selected = config.textStyle == style,
                            onClick = { onUpdateConfig { it.copy(textStyle = style, activeTemplate = null) } },
                            shape = RoundedCornerShape(999.dp),
                            label = { Text(style.label) },
                            modifier = Modifier.testTag("text_style_${style.name.lowercase()}")
                        )
                    }
                }

                Text(
                    text = "Slide Motion & Transition",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(SlideshowTransition.entries, key = { it.name }) { style ->
                        FilterChip(
                            selected = config.transition == style,
                            onClick = { onUpdateConfig { it.copy(transition = style, activeTemplate = null) } },
                            shape = RoundedCornerShape(999.dp),
                            label = { Text(style.label) }
                        )
                    }
                }

                Text(
                    text = "Duration Per Photo",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1.5f, 2.5f, 3.5f, 5.0f).forEach { sec ->
                        FilterChip(
                            selected = config.secondsPerSlide == sec,
                            onClick = { onUpdateConfig { it.copy(secondsPerSlide = sec) } },
                            shape = RoundedCornerShape(999.dp),
                            label = { Text("${sec}s") }
                        )
                    }
                }

                // Title Card Editor
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Intro Title Overlay",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                        )
                        Text(
                            text = "Show album name & date on opening slide",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = config.showTitleCard,
                        onCheckedChange = { enabled -> onUpdateConfig { it.copy(showTitleCard = enabled) } }
                    )
                }

                if (config.showTitleCard) {
                    OutlinedTextField(
                        value = config.title,
                        onValueChange = { v -> onUpdateConfig { it.copy(title = v.take(40)) } },
                        label = { Text("Video Title") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }

    // Online Audio Search Modal Sheet
    if (showAudioSearchSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        var draftAudioQuery by remember(onlineAudioQuery) { mutableStateOf(onlineAudioQuery) }

        ModalBottomSheet(
            onDismissRequest = {
                stopAudioPreview()
                showAudioSearchSheet = false
            },
            sheetState = sheetState
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 420.dp, max = 640.dp)
                    .padding(horizontal = 16.dp)
                    .testTag("online_audio_search_sheet")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Search Audio Online",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                        )
                        Text(
                            text = "Preview & add music directly to your slideshow MP4",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OutlinedButton(
                        onClick = { localAudioPicker.launch(arrayOf("audio/*")) },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier.testTag("pick_local_audio_button")
                    ) {
                        Icon(Icons.Filled.AudioFile, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Phone", style = MaterialTheme.typography.labelMedium)
                    }
                }

                Spacer(Modifier.height(12.dp))

                // Online Search Input
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedTextField(
                        value = draftAudioQuery,
                        onValueChange = { draftAudioQuery = it },
                        placeholder = { Text("Search song, artist, mood (e.g. Arijit, lofi)…") },
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                        trailingIcon = {
                            if (draftAudioQuery.isNotEmpty()) {
                                IconButton(onClick = { draftAudioQuery = "" }) {
                                    Icon(Icons.Filled.Close, contentDescription = "Clear search")
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(
                            onSearch = {
                                stopAudioPreview()
                                onSearchOnlineAudio(draftAudioQuery)
                            }
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("online_audio_search_input")
                    )
                    Button(
                        onClick = {
                            stopAudioPreview()
                            onSearchOnlineAudio(draftAudioQuery)
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .height(54.dp)
                            .testTag("online_audio_search_submit")
                    ) {
                        Text("Find")
                    }
                }

                Spacer(Modifier.height(10.dp))

                // 1-Tap Mood & Genre Quick Search Chips
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(OnlineAudioSearchService.QuickMoodQueries, key = { it.first }) { (label, query) ->
                        FilterChip(
                            selected = onlineAudioQuery.equals(query, ignoreCase = true),
                            onClick = {
                                draftAudioQuery = query
                                stopAudioPreview()
                                onSearchOnlineAudio(query)
                            },
                            shape = RoundedCornerShape(999.dp),
                            label = { Text(label) }
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

                if (isSearchingAudio) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            CircularProgressIndicator()
                            Text("Searching online audio tracks…", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                } else if (audioSearchError != null && onlineAudioResults.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(16.dp)
                        ) {
                            Text(
                                text = audioSearchError,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                            OutlinedButton(onClick = { onSearchOnlineAudio(draftAudioQuery.ifBlank { "travel acoustic" }) }) {
                                Text("Retry Search")
                            }
                        }
                    }
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                    ) {
                        items(onlineAudioResults, key = { it.id }) { track ->
                            val isSelected = config.selectedAudio?.id == track.id
                            val isTrackPlaying = playingAudioTrackId == track.id
                            val isTrackLoading = preparingAudioTrackId == track.id

                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable {
                                        stopAudioPreview()
                                        onSelectAudio(track)
                                        showAudioSearchSheet = false
                                    }
                                    .testTag("online_audio_track_${track.id}")
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                                ) {
                                    // Live Play/Pause Preview Button overlaid on Cover Art
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .size(48.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(MaterialTheme.colorScheme.surfaceVariant)
                                            .clickable {
                                                if (isTrackPlaying || isTrackLoading) {
                                                    stopAudioPreview()
                                                } else {
                                                    startAudioPreview(track, loop = false)
                                                }
                                            }
                                    ) {
                                        if (track.artworkUrl != null) {
                                            AsyncImage(
                                                model = track.artworkUrl,
                                                contentDescription = null,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        }
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .background(Color.Black.copy(alpha = 0.42f)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            if (isTrackLoading) {
                                                CircularProgressIndicator(
                                                    color = Color.White,
                                                    strokeWidth = 2.dp,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            } else {
                                                Icon(
                                                    imageVector = if (isTrackPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                                    contentDescription = if (isTrackPlaying) "Stop preview" else "Preview ${track.title}",
                                                    tint = Color.White,
                                                    modifier = Modifier.size(22.dp)
                                                )
                                            }
                                        }
                                    }

                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = track.title,
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = buildString {
                                                append(track.artist)
                                                if (track.genre.isNotBlank()) append(" · ${track.genre}")
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }

                                    if (isSelected) {
                                        Surface(
                                            shape = RoundedCornerShape(999.dp),
                                            color = MaterialTheme.colorScheme.primary
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.Check,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.onPrimary,
                                                    modifier = Modifier.size(14.dp)
                                                )
                                                Spacer(Modifier.width(4.dp))
                                                Text(
                                                    text = "Selected",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onPrimary
                                                )
                                            }
                                        }
                                    } else {
                                        FilledTonalButton(
                                            onClick = {
                                                stopAudioPreview()
                                                onSelectAudio(track)
                                                showAudioSearchSheet = false
                                            },
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                                        ) {
                                            Text("Use", style = MaterialTheme.typography.labelMedium)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Per-Slide Caption Editor Dialog
    captionEditingTarget?.let { (slideIdx, slideUri) ->
        var draftCaption by remember(slideUri) { mutableStateOf(config.slideCaptions[slideUri].orEmpty()) }
        AlertDialog(
            onDismissRequest = { captionEditingTarget = null },
            title = { Text("Slide ${slideIdx + 1} Caption") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Shown as a frosted cinematic pill on this photo in preview & exported HD MP4.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = draftCaption,
                        onValueChange = { draftCaption = it.take(72) },
                        label = { Text("Caption text") },
                        placeholder = { Text("e.g. Sunset at Goa Beach") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("slide_caption_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSetSlideCaption(slideUri, draftCaption)
                        captionEditingTarget = null
                    },
                    modifier = Modifier.testTag("slide_caption_save")
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (draftCaption.isNotEmpty()) {
                        TextButton(
                            onClick = {
                                onSetSlideCaption(slideUri, "")
                                captionEditingTarget = null
                            }
                        ) {
                            Text("Clear")
                        }
                    }
                    TextButton(onClick = { captionEditingTarget = null }) {
                        Text("Cancel")
                    }
                }
            }
        )
    }
}

@Composable
private fun AudioTrimAndBeatCard(
    track: OnlineAudioTrack,
    config: SlideshowConfig,
    analysis: AudioAnalysisResult?,
    isAnalyzing: Boolean,
    isPreviewingCut: Boolean,
    onTrimStartChange: (Long) -> Unit,
    onTogglePreviewCut: () -> Unit,
    onToggleBeatSync: () -> Unit,
    onToggleAudioFade: () -> Unit
) {
    val totalMs = (analysis?.durationMs ?: track.durationMillis).coerceAtLeast(6_000L)
    val maxTrimMs = (totalMs - 3_000L).coerceAtLeast(0L)
    val clampedTrimMs = config.audioTrimStartMs.coerceIn(0L, maxTrimMs)
    val trimFraction = if (totalMs > 0L) (clampedTrimMs.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f) else 0f

    val bars = remember(analysis) {
        analysis?.waveformBars?.takeIf { it.isNotEmpty() }
            ?: List(48) { idx ->
                val wave = kotlin.math.abs(kotlin.math.sin((idx * 0.42).toDouble())).toFloat()
                (0.24f + wave * 0.62f).coerceIn(0.18f, 0.92f)
            }
    }

    val activeColor = MaterialTheme.colorScheme.primary
    val inactiveColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
    val beatTickColor = MaterialTheme.colorScheme.tertiary

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("audio_trim_waveform_card")
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Audio Start Trim & Beat Sync",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                    )
                    Text(
                        text = "Starts at ${formatAudioTime(clampedTrimMs)} / ${formatAudioTime(totalMs)}",
                        style = MonoMetricStyle,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                FilledTonalButton(
                    onClick = onTogglePreviewCut,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier.testTag("preview_audio_trim_button")
                ) {
                    Icon(
                        imageVector = if (isPreviewingCut) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(if (isPreviewingCut) "Stop" else "Preview Cut", style = MaterialTheme.typography.labelMedium)
                }
            }

            // 48-bar Waveform + Beat Markers + Trim Cursor
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(42.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.7f))
                    .padding(horizontal = 4.dp, vertical = 4.dp)
            ) {
                val count = bars.size.coerceAtLeast(1)
                val slotWidth = size.width / count.toFloat()
                val barWidth = (slotWidth * 0.62f).coerceAtLeast(2f)
                val centerY = size.height / 2f

                for (i in 0 until count) {
                    val barFrac = i.toFloat() / count.toFloat()
                    val h = (bars[i].coerceIn(0.12f, 1f) * size.height * 0.88f).coerceAtLeast(4f)
                    val left = i * slotWidth + (slotWidth - barWidth) / 2f
                    drawRoundRect(
                        color = if (barFrac >= trimFraction) activeColor else inactiveColor,
                        topLeft = Offset(left, centerY - h / 2f),
                        size = Size(barWidth, h),
                        cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
                    )
                }

                // Draw detected musical beat dots along the bottom edge
                if (analysis != null && analysis.beatTimestampsMs.isNotEmpty() && totalMs > 0L) {
                    for (beatMs in analysis.beatTimestampsMs) {
                        val bx = (beatMs.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f) * size.width
                        drawCircle(
                            color = beatTickColor.copy(alpha = if (beatMs >= clampedTrimMs) 0.9f else 0.3f),
                            radius = 2.2f,
                            center = Offset(bx, size.height - 3f)
                        )
                    }
                }

                // Vertical trim start playhead line
                val cursorX = (trimFraction * size.width).coerceIn(2f, size.width - 2f)
                drawLine(
                    color = beatTickColor,
                    start = Offset(cursorX, 0f),
                    end = Offset(cursorX, size.height),
                    strokeWidth = 3f
                )
            }

            if (maxTrimMs > 0L) {
                Slider(
                    value = clampedTrimMs.toFloat(),
                    onValueChange = { raw ->
                        val snapped = ((raw / 500f).toLong() * 500L).coerceIn(0L, maxTrimMs)
                        onTrimStartChange(snapped)
                    },
                    valueRange = 0f..maxTrimMs.toFloat(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("audio_trim_start_slider")
                )
            }

            // Beat Sync + Smooth Fade In/Out Toggle Chips
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                FilterChip(
                    selected = config.beatSyncEnabled,
                    onClick = onToggleBeatSync,
                    shape = RoundedCornerShape(999.dp),
                    leadingIcon = {
                        if (isAnalyzing) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 1.8.dp)
                        } else {
                            Icon(Icons.Filled.GraphicEq, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                    },
                    label = {
                        Text(
                            text = when {
                                isAnalyzing -> "Detecting beats…"
                                analysis != null && analysis.estimatedBpm > 0 -> "Beat Sync · ${analysis.estimatedBpm} BPM"
                                else -> "Beat Sync"
                            },
                            maxLines = 1
                        )
                    },
                    modifier = Modifier.testTag("toggle_beat_sync_chip")
                )
                FilterChip(
                    selected = config.audioFadeEnabled,
                    onClick = onToggleAudioFade,
                    shape = RoundedCornerShape(999.dp),
                    leadingIcon = {
                        Icon(Icons.Filled.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                    },
                    label = { Text("Fade In/Out", maxLines = 1) },
                    modifier = Modifier.testTag("toggle_audio_fade_chip")
                )
            }
        }
    }
}

private fun formatAudioTime(millis: Long): String {
    val totalSec = (millis / 1000L).coerceAtLeast(0L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return "%d:%02d".format(mins, secs)
}


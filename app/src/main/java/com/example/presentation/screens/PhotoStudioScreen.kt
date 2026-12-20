package com.example.presentation.screens

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BlurOn
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.CropRotate
import androidx.compose.material.icons.filled.FilterFrames
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.IndexedPhotoEntity
import com.example.data.studio.AdjustGroup
import com.example.data.studio.AdjustParam
import com.example.data.studio.AutoRemasterMetrics
import com.example.data.studio.CropAspectRatio
import com.example.data.studio.PhotoEditState
import com.example.data.studio.PhotoStudioEngine
import com.example.data.studio.PhotographicStyle
import com.example.data.studio.SavedStudioPhoto
import com.example.data.studio.StudioToolTab
import com.example.data.studio.SubjectMaskData
import com.example.presentation.components.StudioCropPanel
import com.example.presentation.components.StudioFocusReticleOverlay
import com.example.presentation.components.StudioFramesAndStampPanel
import com.example.presentation.components.StudioPortraitPanel
import com.example.presentation.components.StudioProAdjustPanel
import com.example.presentation.components.StudioRemasterPanel
import com.example.presentation.components.StudioStylesPanel
import com.example.ui.theme.GalleryBlack
import com.example.ui.theme.GalleryBlueDark
import com.example.ui.theme.GalleryElevatedDark
import com.example.ui.theme.GalleryOutlineDark
import com.example.ui.theme.GallerySurfaceDark
import com.example.ui.theme.MonoMetricStyle
import com.example.ui.theme.WarmSandDark
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val StudioDarkroomBg = GalleryBlack
private val StudioDockBg = GallerySurfaceDark
private val StudioDockOutline = GalleryOutlineDark
private val StudioGold = WarmSandDark
private val StudioAccent = GalleryBlueDark

@Composable
fun PhotoStudioScreen(
    photo: IndexedPhotoEntity?,
    onBack: () -> Unit,
    onSavedHdCopy: (SavedStudioPhoto) -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val engine = remember { PhotoStudioEngine() }

    DisposableEffect(Unit) {
        onDispose {
            engine.close()
        }
    }

    if (photo == null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(StudioDarkroomBg),
            contentAlignment = Alignment.Center
        ) {
            Text("Loading photo…", color = Color.White)
        }
        return
    }

    var sourceBitmap by remember(photo.id) { mutableStateOf<Bitmap?>(null) }
    var renderedBitmap by remember(photo.id) { mutableStateOf<Bitmap?>(null) }
    var subjectMask by remember(photo.id) { mutableStateOf<SubjectMaskData?>(null) }
    var isMaskReady by remember(photo.id) { mutableStateOf(false) }
    var autoMetrics by remember(photo.id) { mutableStateOf<AutoRemasterMetrics?>(null) }
    var styleThumbnails by remember(photo.id) { mutableStateOf<Map<PhotographicStyle, Bitmap>>(emptyMap()) }

    var editState by remember(photo.id) { mutableStateOf(PhotoEditState()) }
    var history by remember(photo.id) { mutableStateOf(listOf(PhotoEditState())) }
    var historyIndex by remember(photo.id) { mutableIntStateOf(0) }

    var activeTab by remember { mutableStateOf(StudioToolTab.REMASTER) }
    var selectedAdjustGroup by remember { mutableStateOf(AdjustGroup.LIGHT) }
    var selectedAdjustParam by remember { mutableStateOf(AdjustParam.EXPOSURE) }

    var isComparingOriginal by remember { mutableStateOf(false) }
    var isSavingHd by remember { mutableStateOf(false) }
    var isRenderingPreview by remember { mutableStateOf(false) }
    var showDiscardDialog by remember { mutableStateOf(false) }

    fun pushHistory(newState: PhotoEditState) {
        if (history.getOrNull(historyIndex) == newState) return
        val trimmed = history.take(historyIndex + 1) + newState
        val capped = if (trimmed.size > 30) trimmed.takeLast(30) else trimmed
        history = capped
        historyIndex = capped.lastIndex
    }

    fun updateAndCommit(transform: (PhotoEditState) -> PhotoEditState) {
        val next = transform(editState)
        editState = next
        pushHistory(next)
    }

    fun handleBackAttempt() {
        if (isSavingHd) return
        if (editState.isModified()) {
            showDiscardDialog = true
        } else {
            onBack()
        }
    }

    BackHandler(onBack = ::handleBackAttempt)

    // Initial load: decode ~1080px preview + run offline AI histogram, style thumbnails, & subject mask
    LaunchedEffect(photo.id, photo.contentUri) {
        val decoded = engine.loadPreviewBitmap(context, Uri.parse(photo.contentUri), maxDimension = 1080)
        if (decoded == null) {
            onShowMessage("Unable to open photo in Studio")
            onBack()
            return@LaunchedEffect
        }
        sourceBitmap = decoded
        renderedBitmap = decoded

        // Analyze histogram immediately for One-Tap AI Remaster
        autoMetrics = withContext(Dispatchers.Default) {
            engine.analyzeForRemaster(decoded)
        }

        // Generate live style filmstrip thumbnails & offline AI subject mask in background
        launch {
            styleThumbnails = engine.generateStyleThumbnails(decoded)
        }
        launch {
            subjectMask = engine.computeSubjectMask(decoded)
            isMaskReady = true
        }
    }

    // Reactive live preview renderer (debounced 22ms while dragging sliders for buttery smoothness)
    LaunchedEffect(sourceBitmap, subjectMask, autoMetrics, editState) {
        val src = sourceBitmap ?: return@LaunchedEffect
        if (!editState.isModified()) {
            renderedBitmap = src
            isRenderingPreview = false
            return@LaunchedEffect
        }
        delay(22L)
        isRenderingPreview = true
        val output = withContext(Dispatchers.Default) {
            engine.renderEditedBitmap(
                source = src,
                mask = subjectMask,
                autoMetrics = autoMetrics,
                state = editState
            )
        }
        renderedBitmap = output
        isRenderingPreview = false
    }

    if (showDiscardDialog) {
        AlertDialog(
            onDismissRequest = { showDiscardDialog = false },
            title = { Text("Discard Studio Edits?") },
            text = { Text("Your original photo is untouched. Leave without saving an enhanced HD copy?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDiscardDialog = false
                        onBack()
                    }
                ) {
                    Text("Discard")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardDialog = false }) {
                    Text("Keep Editing")
                }
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(StudioDarkroomBg)
    ) {
        // 1. Flagship Top Darkroom Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            IconButton(
                onClick = ::handleBackAttempt,
                modifier = Modifier.testTag("studio_close_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "Close Photo Studio",
                    tint = Color.White
                )
            }

            IconButton(
                onClick = {
                    if (historyIndex > 0) {
                        historyIndex -= 1
                        editState = history[historyIndex]
                    }
                },
                enabled = historyIndex > 0 && !isSavingHd,
                modifier = Modifier.testTag("studio_undo_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Undo,
                    contentDescription = "Undo edit",
                    tint = if (historyIndex > 0) Color.White else Color.White.copy(alpha = 0.28f)
                )
            }

            IconButton(
                onClick = {
                    if (historyIndex < history.lastIndex) {
                        historyIndex += 1
                        editState = history[historyIndex]
                    }
                },
                enabled = historyIndex < history.lastIndex && !isSavingHd,
                modifier = Modifier.testTag("studio_redo_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Redo,
                    contentDescription = "Redo edit",
                    tint = if (historyIndex < history.lastIndex) Color.White else Color.White.copy(alpha = 0.28f)
                )
            }

            if (editState.isModified()) {
                IconButton(
                    onClick = { updateAndCommit { PhotoEditState() } },
                    enabled = !isSavingHd,
                    modifier = Modifier.testTag("studio_reset_all_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.RestartAlt,
                        contentDescription = "Reset all edits",
                        tint = Color.White.copy(alpha = 0.8f)
                    )
                }
            }

            Spacer(Modifier.weight(1f))

            // Hold-to-Compare Before & After Pill
            if (editState.isModified()) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (isComparingOriginal) StudioGold else GalleryElevatedDark,
                    modifier = Modifier
                        .heightIn(min = 44.dp)
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false)
                                isComparingOriginal = true
                                waitForUpOrCancellation()
                                isComparingOriginal = false
                            }
                        }
                        .testTag("studio_hold_compare_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Compare,
                            contentDescription = "Hold to compare before and after",
                            tint = if (isComparingOriginal) Color.Black else Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Compare",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isComparingOriginal) Color.Black else Color.White,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            // Save New HD Copy Button
            Button(
                onClick = {
                    if (isSavingHd) return@Button
                    isSavingHd = true
                    scope.launch {
                        val saved = engine.saveEditedHdCopy(
                            context = context,
                            sourceUri = Uri.parse(photo.contentUri),
                            originalFileName = photo.fileName,
                            state = editState
                        )
                        isSavingHd = false
                        if (saved != null) {
                            onSavedHdCopy(saved)
                        } else {
                            onShowMessage("Could not save copy. Please try again.")
                        }
                    }
                },
                enabled = editState.isModified() && !isSavingHd,
                shape = RoundedCornerShape(999.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = StudioGold,
                    contentColor = Color.Black,
                    disabledContainerColor = GalleryElevatedDark,
                    disabledContentColor = Color.White.copy(alpha = 0.38f)
                ),
                modifier = Modifier
                    .heightIn(min = 44.dp)
                    .testTag("studio_save_hd_button")
            ) {
                if (isSavingHd) {
                    CircularProgressIndicator(
                        color = Color.Black,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Saving…", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                } else {
                    Text("Save HD", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                }
            }
        }

        // 2. Full-Bleed Live Canvas (with accurate tap-to-focus coordinate mapping & long-press compare)
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center
        ) {
            val density = LocalDensity.current
            val boxW = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
            val boxH = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)

            val displayedBitmap = if (isComparingOriginal) sourceBitmap else (renderedBitmap ?: sourceBitmap)

            if (displayedBitmap == null) {
                CircularProgressIndicator(color = StudioGold)
            } else {
                val bmpW = displayedBitmap.width.toFloat().coerceAtLeast(1f)
                val bmpH = displayedBitmap.height.toFloat().coerceAtLeast(1f)
                val fitScale = minOf(boxW / bmpW, boxH / bmpH)
                val drawW = bmpW * fitScale
                val drawH = bmpH * fitScale
                val drawLeft = (boxW - drawW) * 0.5f
                val drawTop = (boxH - drawH) * 0.5f

                val imageBitmap = remember(displayedBitmap) { displayedBitmap.asImageBitmap() }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(activeTab, drawLeft, drawTop, drawW, drawH) {
                            detectTapGestures(
                                onTap = { tap ->
                                    if (activeTab == StudioToolTab.PORTRAIT) {
                                        val nx = ((tap.x - drawLeft) / drawW).coerceIn(0f, 1f)
                                        val ny = ((tap.y - drawTop) / drawH).coerceIn(0f, 1f)
                                        updateAndCommit { cur ->
                                            cur.copy(
                                                portraitBlurEnabled = true,
                                                focusPoint = Offset(nx, ny)
                                            )
                                        }
                                    }
                                },
                                onPress = {
                                    if (activeTab != StudioToolTab.PORTRAIT && editState.isModified()) {
                                        isComparingOriginal = true
                                        try {
                                            tryAwaitRelease()
                                        } finally {
                                            isComparingOriginal = false
                                        }
                                    }
                                }
                            )
                        }
                ) {
                    Image(
                        bitmap = imageBitmap,
                        contentDescription = photo.fileName,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )

                    // Golden DSLR Focus Reticle when Portrait tab is active and focus is tapped
                    val focusPt = editState.focusPoint
                    if (activeTab == StudioToolTab.PORTRAIT && focusPt != null && !isComparingOriginal) {
                        StudioFocusReticleOverlay(
                            normalizedFocus = focusPt,
                            imageLeft = drawLeft,
                            imageTop = drawTop,
                            imageWidth = drawW,
                            imageHeight = drawH
                        )
                    }

                    // Top-center live status pill
                    val badgeText = when {
                        isComparingOriginal -> "Original"
                        isSavingHd -> "Saving copy…"
                        editState.portraitBlurEnabled -> "Portrait · ${editState.fStopLabel}"
                        editState.remasterEnabled -> "Auto Enhanced"
                        editState.style != PhotographicStyle.ORIGINAL -> editState.style.label
                        else -> null
                    }
                    if (badgeText != null) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = if (isComparingOriginal) StudioGold else Color.Black.copy(alpha = 0.65f),
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 8.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (isRenderingPreview && !isComparingOriginal) {
                                    CircularProgressIndicator(
                                        color = StudioGold,
                                        strokeWidth = 1.5.dp,
                                        modifier = Modifier.size(11.dp)
                                    )
                                }
                                Text(
                                    text = badgeText,
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = if (isComparingOriginal) Color.Black else Color.White
                                )
                            }
                        }
                    }
                }
            }
        }

        // 3. Flagship Studio Controls & 4-Tab Dock
        Surface(
            color = StudioDockBg,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            border = BorderStroke(1.dp, StudioDockOutline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
            ) {
                // Active Tool Panel
                when (activeTab) {
                    StudioToolTab.REMASTER -> {
                        StudioRemasterPanel(
                            state = editState,
                            onToggleRemaster = { enabled ->
                                updateAndCommit { it.copy(remasterEnabled = enabled) }
                            },
                            onRemasterIntensityChange = { v ->
                                editState = editState.copy(remasterIntensity = v)
                            },
                            onSmartHdrChange = { v ->
                                editState = editState.copy(smartHdr = v)
                            },
                            onCommitHistory = { pushHistory(editState) }
                        )
                    }

                    StudioToolTab.PORTRAIT -> {
                        StudioPortraitPanel(
                            state = editState,
                            hasAiSubject = subjectMask?.hasStrongSubject == true,
                            isMaskReady = isMaskReady,
                            onTogglePortraitBlur = { enabled ->
                                updateAndCommit { it.copy(portraitBlurEnabled = enabled) }
                            },
                            onApertureChange = { fStop ->
                                editState = editState.copy(apertureFStop = fStop)
                            },
                            onBokehStyleChange = { bStyle ->
                                updateAndCommit { it.copy(bokehStyle = bStyle) }
                            },
                            onEdgeSoftnessChange = { soft ->
                                editState = editState.copy(edgeSoftness = soft)
                            },
                            onResetFocusToAuto = {
                                updateAndCommit { it.copy(focusPoint = null) }
                            },
                            onCommitHistory = { pushHistory(editState) }
                        )
                    }

                    StudioToolTab.STYLES -> {
                        StudioStylesPanel(
                            state = editState,
                            styleThumbnails = styleThumbnails,
                            onSelectStyle = { style ->
                                updateAndCommit { it.copy(style = style) }
                            },
                            onStyleIntensityChange = { strength ->
                                editState = editState.copy(styleIntensity = strength)
                            },
                            onCommitHistory = { pushHistory(editState) }
                        )
                    }

                    StudioToolTab.ADJUST -> {
                        StudioProAdjustPanel(
                            state = editState,
                            selectedGroup = selectedAdjustGroup,
                            selectedParam = selectedAdjustParam,
                            onSelectGroup = { group ->
                                selectedAdjustGroup = group
                                selectedAdjustParam = AdjustParam.entries.first { it.group == group }
                            },
                            onSelectParam = { param -> selectedAdjustParam = param },
                            onParamValueChange = { param, value ->
                                editState = editState.withParam(param, value)
                            },
                            onCommitHistory = { pushHistory(editState) }
                        )
                    }

                    StudioToolTab.CROP -> {
                        StudioCropPanel(
                            state = editState,
                            onRotateLeft = {
                                updateAndCommit { it.copy(rotationQuarterTurns = (it.rotationQuarterTurns + 3) % 4) }
                            },
                            onRotateRight = {
                                updateAndCommit { it.copy(rotationQuarterTurns = (it.rotationQuarterTurns + 1) % 4) }
                            },
                            onToggleFlipH = {
                                updateAndCommit { it.copy(flipHorizontal = !it.flipHorizontal) }
                            },
                            onToggleFlipV = {
                                updateAndCommit { it.copy(flipVertical = !it.flipVertical) }
                            },
                            onStraightenChange = { deg ->
                                editState = editState.copy(straightenDegrees = deg)
                            },
                            onSelectAspect = { aspect ->
                                updateAndCommit { it.copy(cropAspect = aspect) }
                            },
                            onResetGeometry = {
                                updateAndCommit {
                                    it.copy(
                                        rotationQuarterTurns = 0,
                                        straightenDegrees = 0f,
                                        flipHorizontal = false,
                                        flipVertical = false,
                                        cropAspect = CropAspectRatio.ORIGINAL
                                    )
                                }
                            },
                            onCommitHistory = { pushHistory(editState) }
                        )
                    }

                    StudioToolTab.FRAMES -> {
                        val formattedDate = remember(photo.createdAt) {
                            val ts = if (photo.createdAt > 0L) photo.createdAt else System.currentTimeMillis()
                            java.text.SimpleDateFormat("dd MMM yyyy", java.util.Locale.US).format(java.util.Date(ts))
                        }
                        StudioFramesAndStampPanel(
                            state = editState,
                            formattedDateLabel = formattedDate,
                            onSelectFrame = { frame ->
                                updateAndCommit { it.copy(frameStyle = frame) }
                            },
                            onToggleDateStamp = { enabled ->
                                updateAndCommit {
                                    it.copy(
                                        showDateStamp = enabled,
                                        dateStampText = if (enabled) formattedDate else it.dateStampText
                                    )
                                }
                            },
                            onToggleAmberStyle = { amber ->
                                updateAndCommit { it.copy(stampWarmAmber = amber) }
                            },
                            onSelectPosition = { pos ->
                                updateAndCommit { it.copy(stampPosition = pos) }
                            },
                            onWatermarkChange = { text ->
                                editState = editState.copy(customWatermark = text)
                            }
                        )
                    }
                }

                HorizontalDivider(color = StudioDockOutline)

                // Bottom 6-Tab Studio Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    StudioToolTab.entries.forEach { tab ->
                        val selected = tab == activeTab
                        val tabIcon = when (tab) {
                            StudioToolTab.REMASTER -> Icons.Filled.AutoAwesome
                            StudioToolTab.PORTRAIT -> Icons.Filled.BlurOn
                            StudioToolTab.STYLES -> Icons.Filled.Palette
                            StudioToolTab.ADJUST -> Icons.Filled.Tune
                            StudioToolTab.CROP -> Icons.Filled.CropRotate
                            StudioToolTab.FRAMES -> Icons.Filled.FilterFrames
                        }
                        val hasActiveEdits = when (tab) {
                            StudioToolTab.REMASTER -> editState.remasterEnabled || editState.smartHdr > 0.01f
                            StudioToolTab.PORTRAIT -> editState.portraitBlurEnabled
                            StudioToolTab.STYLES -> editState.style != PhotographicStyle.ORIGINAL
                            StudioToolTab.ADJUST -> AdjustParam.entries.any {
                                kotlin.math.abs(editState.valueOf(it)) > 0.01f
                            }
                            StudioToolTab.CROP -> editState.hasGeometryEdits()
                            StudioToolTab.FRAMES -> editState.hasFrameOrStamp()
                        }

                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 52.dp)
                                .clickable { activeTab = tab }
                                .padding(vertical = 4.dp)
                                .testTag("studio_tab_${tab.name.lowercase()}")
                        ) {
                            Icon(
                                imageVector = tabIcon,
                                contentDescription = tab.label,
                                tint = when {
                                    selected -> StudioGold
                                    hasActiveEdits -> StudioAccent
                                    else -> Color(0xFF8C8C98)
                                },
                                modifier = Modifier.size(21.dp)
                            )
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = tab.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = when {
                                    selected -> StudioGold
                                    hasActiveEdits -> StudioAccent
                                    else -> Color(0xFF8C8C98)
                                },
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                            )
                        }
                    }
                }
            }
        }
    }
}

package com.example.presentation.components

import android.graphics.Bitmap
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.RotateLeft
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BlurOn
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Flip
import androidx.compose.material.icons.filled.HdrStrong
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.studio.AdjustGroup
import com.example.data.studio.AdjustParam
import com.example.data.studio.BokehStyle
import com.example.data.studio.CropAspectRatio
import com.example.data.studio.PhotoEditState
import com.example.data.studio.PhotographicStyle
import com.example.ui.theme.GalleryBlueDark
import com.example.ui.theme.GalleryElevatedDark
import com.example.ui.theme.GalleryOutlineDark
import com.example.ui.theme.GallerySurfaceDark
import com.example.ui.theme.GalleryTextPrimaryDark
import com.example.ui.theme.GalleryTextSecondaryDark
import com.example.ui.theme.MonoMetricStyle
import com.example.ui.theme.WarmSandDark
import kotlin.math.abs
import kotlin.math.roundToInt

private val StudioSurfaceElevated = GallerySurfaceDark
private val StudioSurfaceCard = GalleryElevatedDark
private val StudioOutline = GalleryOutlineDark
private val StudioTextPrimary = GalleryTextPrimaryDark
private val StudioTextMuted = GalleryTextSecondaryDark
private val StudioGold = WarmSandDark
private val StudioAccent = GalleryBlueDark

@Composable
fun StudioFocusReticleOverlay(
    normalizedFocus: Offset,
    imageLeft: Float,
    imageTop: Float,
    imageWidth: Float,
    imageHeight: Float,
    modifier: Modifier = Modifier
) {
    val cx = imageLeft + normalizedFocus.x * imageWidth
    val cy = imageTop + normalizedFocus.y * imageHeight
    val pulse by animateFloatAsState(
        targetValue = 1f,
        animationSpec = tween(durationMillis = 240),
        label = "focus_reticle"
    )

    Canvas(modifier = modifier.fillMaxSize()) {
        val boxHalf = 34.dp.toPx() * pulse
        val corner = 11.dp.toPx()
        val stroke = 2.dp.toPx()
        val gold = StudioGold

        // Outer soft halo
        drawCircle(
            color = gold.copy(alpha = 0.14f),
            radius = boxHalf * 1.15f,
            center = Offset(cx, cy)
        )
        // Four DSLR autofocus corner brackets
        val l = cx - boxHalf
        val r = cx + boxHalf
        val t = cy - boxHalf
        val b = cy + boxHalf

        drawLine(gold, Offset(l, t), Offset(l + corner, t), strokeWidth = stroke, cap = StrokeCap.Round)
        drawLine(gold, Offset(l, t), Offset(l, t + corner), strokeWidth = stroke, cap = StrokeCap.Round)

        drawLine(gold, Offset(r, t), Offset(r - corner, t), strokeWidth = stroke, cap = StrokeCap.Round)
        drawLine(gold, Offset(r, t), Offset(r, t + corner), strokeWidth = stroke, cap = StrokeCap.Round)

        drawLine(gold, Offset(l, b), Offset(l + corner, b), strokeWidth = stroke, cap = StrokeCap.Round)
        drawLine(gold, Offset(l, b), Offset(l, b - corner), strokeWidth = stroke, cap = StrokeCap.Round)

        drawLine(gold, Offset(r, b), Offset(r - corner, b), strokeWidth = stroke, cap = StrokeCap.Round)
        drawLine(gold, Offset(r, b), Offset(r, b - corner), strokeWidth = stroke, cap = StrokeCap.Round)

        // Center dot
        drawCircle(
            color = gold,
            radius = 3.dp.toPx(),
            center = Offset(cx, cy)
        )
    }
}

@Composable
fun StudioRemasterPanel(
    state: PhotoEditState,
    onToggleRemaster: (Boolean) -> Unit,
    onRemasterIntensityChange: (Float) -> Unit,
    onSmartHdrChange: (Float) -> Unit,
    onCommitHistory: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // One-Tap Enhance Card
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = if (state.remasterEnabled) StudioGold.copy(alpha = 0.14f) else StudioSurfaceCard,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 58.dp)
                .clickable { onToggleRemaster(!state.remasterEnabled) }
                .testTag("studio_remaster_toggle_card")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(
                            if (state.remasterEnabled) StudioGold else StudioSurfaceElevated
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.AutoAwesome,
                        contentDescription = null,
                        tint = if (state.remasterEnabled) Color.Black else StudioGold,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Auto Enhance",
                        style = MaterialTheme.typography.titleSmall,
                        color = StudioTextPrimary,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = if (state.remasterEnabled) {
                            "Lighting, contrast, and color balanced"
                        } else {
                            "Instantly brighten shadows, color, and clarity"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = StudioTextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Switch(
                    checked = state.remasterEnabled,
                    onCheckedChange = onToggleRemaster,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.Black,
                        checkedTrackColor = StudioGold,
                        uncheckedTrackColor = StudioSurfaceElevated
                    ),
                    modifier = Modifier.testTag("studio_remaster_switch")
                )
            }
        }

        if (state.remasterEnabled) {
            StudioPrecisionSlider(
                label = "Strength",
                valueLabel = "${(state.remasterIntensity * 100).roundToInt()}%",
                value = state.remasterIntensity,
                valueRange = 0.1f..1f,
                accentColor = StudioGold,
                onValueChange = onRemasterIntensityChange,
                onValueChangeFinished = onCommitHistory,
                testTag = "studio_remaster_strength_slider"
            )
        }

        // Smart HDR Slider
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.HdrStrong,
                contentDescription = null,
                tint = StudioAccent,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = "Smart HDR",
                style = MaterialTheme.typography.labelLarge,
                color = StudioTextPrimary
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = "${(state.smartHdr * 100).roundToInt()}%",
                style = MonoMetricStyle,
                color = if (state.smartHdr > 0.01f) StudioAccent else StudioTextMuted
            )
        }
        Slider(
            value = state.smartHdr,
            onValueChange = onSmartHdrChange,
            onValueChangeFinished = onCommitHistory,
            valueRange = 0f..1f,
            colors = SliderDefaults.colors(
                thumbColor = StudioAccent,
                activeTrackColor = StudioAccent,
                inactiveTrackColor = StudioOutline
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("studio_smart_hdr_slider")
        )
    }
}

@Composable
fun StudioPortraitPanel(
    state: PhotoEditState,
    hasAiSubject: Boolean,
    isMaskReady: Boolean,
    onTogglePortraitBlur: (Boolean) -> Unit,
    onApertureChange: (Float) -> Unit,
    onBokehStyleChange: (BokehStyle) -> Unit,
    onEdgeSoftnessChange: (Float) -> Unit,
    onResetFocusToAuto: () -> Unit,
    onCommitHistory: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Top row: Toggle + Aperture badge + Focus Reset
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = if (state.portraitBlurEnabled) StudioGold else StudioSurfaceCard,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .clickable { onTogglePortraitBlur(!state.portraitBlurEnabled) }
                    .testTag("studio_portrait_blur_toggle")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.BlurOn,
                        contentDescription = null,
                        tint = if (state.portraitBlurEnabled) Color.Black else StudioGold,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = if (state.portraitBlurEnabled) "Portrait On" else "Background Blur",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (state.portraitBlurEnabled) Color.Black else StudioTextPrimary,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            // Aperture f-stop pill
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = StudioSurfaceCard
            ) {
                Text(
                    text = state.fStopLabel,
                    style = MonoMetricStyle.copy(fontSize = 14.sp, fontWeight = FontWeight.Bold),
                    color = if (state.portraitBlurEnabled) StudioGold else StudioTextMuted,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }

            Spacer(Modifier.weight(1f))

            if (state.focusPoint != null) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = StudioSurfaceCard,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clickable(onClick = onResetFocusToAuto)
                        .testTag("studio_reset_focus_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CenterFocusStrong,
                            contentDescription = "Reset focus to auto subject",
                            tint = StudioAccent,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Auto Focus",
                            style = MaterialTheme.typography.labelMedium,
                            color = StudioAccent
                        )
                    }
                }
            } else {
                Text(
                    text = when {
                        !isMaskReady -> "Detecting subject…"
                        hasAiSubject -> "Tap photo to shift focus"
                        else -> "Tap subject to focus"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = StudioTextMuted,
                    maxLines = 1
                )
            }
        }

        // Aperture F-Stop Slider (f/1.4 deepest blur -> f/16 sharpest)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("f/1.4  Blur", style = MonoMetricStyle, color = StudioGold)
                Text("Depth", style = MaterialTheme.typography.labelSmall, color = StudioTextMuted)
                Text("f/16  Sharp", style = MonoMetricStyle, color = StudioTextMuted)
            }
            Slider(
                value = state.apertureFStop,
                onValueChange = { fStop ->
                    if (!state.portraitBlurEnabled) onTogglePortraitBlur(true)
                    onApertureChange(fStop)
                },
                onValueChangeFinished = onCommitHistory,
                valueRange = 1.4f..16.0f,
                colors = SliderDefaults.colors(
                    thumbColor = StudioGold,
                    activeTrackColor = StudioGold,
                    inactiveTrackColor = StudioOutline
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("studio_aperture_slider")
            )
        }

        // Bokeh Style Selector Chips
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            BokehStyle.entries.forEach { bStyle ->
                val selected = state.bokehStyle == bStyle
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (selected) StudioAccent.copy(alpha = 0.16f) else StudioSurfaceCard,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clickable {
                            if (!state.portraitBlurEnabled) onTogglePortraitBlur(true)
                            onBokehStyleChange(bStyle)
                        }
                        .testTag("studio_bokeh_style_${bStyle.name.lowercase()}")
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = bStyle.label,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (selected) StudioAccent else StudioTextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                        )
                    }
                }
            }
        }

        // Subtle Edge Feathering control
        if (state.portraitBlurEnabled) {
            StudioPrecisionSlider(
                label = "Edge Softness",
                valueLabel = "${(state.edgeSoftness * 100).roundToInt()}%",
                value = state.edgeSoftness,
                valueRange = 0f..1f,
                accentColor = StudioAccent,
                onValueChange = onEdgeSoftnessChange,
                onValueChangeFinished = onCommitHistory,
                testTag = "studio_edge_softness_slider"
            )
        }
    }
}

@Composable
fun StudioStylesPanel(
    state: PhotoEditState,
    styleThumbnails: Map<PhotographicStyle, Bitmap>,
    onSelectStyle: (PhotographicStyle) -> Unit,
    onStyleIntensityChange: (Float) -> Unit,
    onCommitHistory: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(PhotographicStyle.entries, key = { it.name }) { style ->
                val selected = state.style == style
                val thumb = styleThumbnails[style]
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier
                        .width(74.dp)
                        .clickable { onSelectStyle(style) }
                        .testTag("studio_style_${style.name.lowercase()}")
                ) {
                    Box(
                        modifier = Modifier
                            .size(72.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(StudioSurfaceCard)
                            .border(
                                width = if (selected) 2.5.dp else 0.dp,
                                color = if (selected) StudioGold else Color.Transparent,
                                shape = RoundedCornerShape(14.dp)
                            )
                    ) {
                        if (thumb != null) {
                            val imageBitmap = remember(thumb) { thumb.asImageBitmap() }
                            Image(
                                bitmap = imageBitmap,
                                contentDescription = style.label,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = if (selected) StudioGold else Color.Black.copy(alpha = 0.62f),
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(4.dp)
                        ) {
                            Text(
                                text = style.badge,
                                style = MonoMetricStyle.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                                color = if (selected) Color.Black else Color.White,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                            )
                        }
                    }
                    Text(
                        text = style.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) StudioGold else StudioTextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                    )
                }
            }
        }

        if (state.style != PhotographicStyle.ORIGINAL) {
            Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                StudioPrecisionSlider(
                    label = "${state.style.label} Strength",
                    valueLabel = "${(state.styleIntensity * 100).roundToInt()}%",
                    value = state.styleIntensity,
                    valueRange = 0.1f..1f,
                    accentColor = StudioGold,
                    onValueChange = onStyleIntensityChange,
                    onValueChangeFinished = onCommitHistory,
                    testTag = "studio_style_strength_slider"
                )
            }
        }
    }
}

@Composable
fun StudioProAdjustPanel(
    state: PhotoEditState,
    selectedGroup: AdjustGroup,
    selectedParam: AdjustParam,
    onSelectGroup: (AdjustGroup) -> Unit,
    onSelectParam: (AdjustParam) -> Unit,
    onParamValueChange: (AdjustParam, Float) -> Unit,
    onCommitHistory: () -> Unit
) {
    val groupParams = remember(selectedGroup) {
        AdjustParam.entries.filter { it.group == selectedGroup }
    }
    val currentValue = state.valueOf(selectedParam)
    val displayInt = (currentValue * 100f).roundToInt()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Group selector (Light / Color / Detail)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            AdjustGroup.entries.forEach { group ->
                val selected = group == selectedGroup
                val hasModifiedInGroup = AdjustParam.entries
                    .any { it.group == group && abs(state.valueOf(it)) > 0.01f }
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (selected) StudioAccent.copy(alpha = 0.16f) else StudioSurfaceCard,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clickable { onSelectGroup(group) }
                        .testTag("studio_adjust_group_${group.name.lowercase()}")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = group.label,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (selected) StudioAccent else StudioTextPrimary
                        )
                        if (hasModifiedInGroup) {
                            Spacer(Modifier.width(6.dp))
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(StudioGold)
                            )
                        }
                    }
                }
            }
        }

        // Scrollable parameter pills within chosen group
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            groupParams.forEach { param ->
                val isSelected = param == selectedParam
                val pVal = (state.valueOf(param) * 100f).roundToInt()
                val isEdited = abs(pVal) >= 1
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (isSelected) StudioGold.copy(alpha = 0.18f) else StudioSurfaceCard,
                    border = if (isSelected) BorderStroke(1.dp, StudioGold) else null,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clickable { onSelectParam(param) }
                        .testTag("studio_param_${param.name.lowercase()}")
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = param.label,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isSelected) StudioGold else StudioTextPrimary
                        )
                        Text(
                            text = if (pVal > 0) "+$pVal" else "$pVal",
                            style = MonoMetricStyle.copy(fontSize = 11.sp),
                            color = if (isEdited) StudioGold else StudioTextMuted
                        )
                    }
                }
            }
        }

        // Precision slider for selected parameter + quick zero reset
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = selectedParam.label,
                    style = MaterialTheme.typography.labelLarge,
                    color = StudioTextPrimary
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = if (displayInt > 0) "+$displayInt" else "$displayInt",
                        style = MonoMetricStyle,
                        color = if (abs(displayInt) >= 1) StudioGold else StudioTextMuted
                    )
                    if (abs(currentValue) > 0.01f) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = StudioSurfaceCard,
                            modifier = Modifier
                                .clickable {
                                    onParamValueChange(selectedParam, 0f)
                                    onCommitHistory()
                                }
                                .testTag("studio_reset_param_button")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.RestartAlt,
                                    contentDescription = "Reset parameter",
                                    tint = StudioTextMuted,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text("Reset", style = MaterialTheme.typography.labelSmall, color = StudioTextMuted)
                            }
                        }
                    }
                }
            }
            Slider(
                value = currentValue,
                onValueChange = { onParamValueChange(selectedParam, it) },
                onValueChangeFinished = onCommitHistory,
                valueRange = selectedParam.minValue..selectedParam.maxValue,
                colors = SliderDefaults.colors(
                    thumbColor = StudioGold,
                    activeTrackColor = StudioGold,
                    inactiveTrackColor = StudioOutline
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("studio_pro_value_slider")
            )
        }
    }
}

@Composable
private fun StudioPrecisionSlider(
    label: String,
    valueLabel: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    accentColor: Color,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    testTag: String
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = StudioTextPrimary
            )
            Text(
                text = valueLabel,
                style = MonoMetricStyle,
                color = accentColor
            )
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            onValueChangeFinished = onValueChangeFinished,
            valueRange = valueRange,
            colors = SliderDefaults.colors(
                thumbColor = accentColor,
                activeTrackColor = accentColor,
                inactiveTrackColor = StudioOutline
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag(testTag)
        )
    }
}

@Composable
fun StudioCropPanel(
    state: PhotoEditState,
    onRotateLeft: () -> Unit,
    onRotateRight: () -> Unit,
    onToggleFlipH: () -> Unit,
    onToggleFlipV: () -> Unit,
    onStraightenChange: (Float) -> Unit,
    onSelectAspect: (CropAspectRatio) -> Unit,
    onResetGeometry: () -> Unit,
    onCommitHistory: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Aspect Ratio Pills
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            CropAspectRatio.entries.forEach { aspect ->
                val selected = state.cropAspect == aspect
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (selected) StudioGold else StudioSurfaceCard,
                    modifier = Modifier
                        .heightIn(min = 42.dp)
                        .clickable { onSelectAspect(aspect) }
                        .testTag("studio_aspect_${aspect.name.lowercase()}")
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = aspect.label,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (selected) Color.Black else StudioTextPrimary,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                        )
                    }
                }
            }
        }

        // Rotate & Flip Action Row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            CropActionPill(
                icon = Icons.AutoMirrored.Filled.RotateLeft,
                label = "90° Left",
                active = false,
                testTag = "studio_rotate_left_button",
                onClick = onRotateLeft,
                modifier = Modifier.weight(1f)
            )
            CropActionPill(
                icon = Icons.AutoMirrored.Filled.RotateRight,
                label = "90° Right",
                active = false,
                testTag = "studio_rotate_right_button",
                onClick = onRotateRight,
                modifier = Modifier.weight(1f)
            )
            CropActionPill(
                icon = Icons.Filled.Flip,
                label = "Flip H",
                active = state.flipHorizontal,
                testTag = "studio_flip_h_button",
                onClick = onToggleFlipH,
                modifier = Modifier.weight(1f)
            )
            if (state.hasGeometryEdits()) {
                CropActionPill(
                    icon = Icons.Filled.RestartAlt,
                    label = "Reset",
                    active = false,
                    testTag = "studio_crop_reset_button",
                    onClick = onResetGeometry,
                    modifier = Modifier.weight(1f)
                )
            } else {
                CropActionPill(
                    icon = Icons.Filled.Flip,
                    label = "Flip V",
                    active = state.flipVertical,
                    testTag = "studio_flip_v_button",
                    onClick = onToggleFlipV,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Straighten Slider (-45° .. +45°)
        val degRounded = state.straightenDegrees.roundToInt()
        Box(modifier = Modifier.padding(horizontal = 16.dp)) {
            StudioPrecisionSlider(
                label = "Straighten",
                valueLabel = if (degRounded > 0) "+${degRounded}°" else "${degRounded}°",
                value = state.straightenDegrees,
                valueRange = -45f..45f,
                accentColor = StudioAccent,
                onValueChange = onStraightenChange,
                onValueChangeFinished = onCommitHistory,
                testTag = "studio_straighten_slider"
            )
        }
    }
}

@Composable
private fun CropActionPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    active: Boolean,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (active) StudioAccent.copy(alpha = 0.18f) else StudioSurfaceCard,
        modifier = modifier
            .heightIn(min = 48.dp)
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 7.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (active) StudioAccent else StudioTextPrimary,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = if (active) StudioAccent else StudioTextMuted,
                maxLines = 1
            )
        }
    }
}

@Composable
fun StudioFramesAndStampPanel(
    state: com.example.data.studio.PhotoEditState,
    formattedDateLabel: String,
    onSelectFrame: (com.example.data.studio.PhotoFrameStyle) -> Unit,
    onToggleDateStamp: (Boolean) -> Unit,
    onToggleAmberStyle: (Boolean) -> Unit,
    onSelectPosition: (com.example.data.studio.StampPosition) -> Unit,
    onWatermarkChange: (String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 12.dp, bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Gallery & Polaroid Frame Chips
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(com.example.data.studio.PhotoFrameStyle.entries) { style ->
                val selected = state.frameStyle == style
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (selected) StudioGold else StudioSurfaceCard,
                    modifier = Modifier
                        .heightIn(min = 40.dp)
                        .clickable { onSelectFrame(style) }
                        .testTag("studio_frame_${style.name.lowercase()}")
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = style.label,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (selected) Color.Black else StudioTextPrimary,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                        )
                    }
                }
            }
        }

        // Date Stamp & Position Row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (state.showDateStamp) StudioGold.copy(alpha = 0.22f) else StudioSurfaceCard,
                modifier = Modifier
                    .heightIn(min = 44.dp)
                    .clickable { onToggleDateStamp(!state.showDateStamp) }
                    .testTag("studio_date_stamp_toggle")
            ) {
                Box(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (state.showDateStamp) "Date: $formattedDateLabel" else "Add Date Stamp",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (state.showDateStamp) StudioGold else StudioTextPrimary,
                        maxLines = 1
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (state.stampWarmAmber) Color(0x33FFA63E) else StudioSurfaceCard,
                modifier = Modifier
                    .heightIn(min = 44.dp)
                    .clickable { onToggleAmberStyle(!state.stampWarmAmber) }
                    .testTag("studio_stamp_color_toggle")
            ) {
                Box(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (state.stampWarmAmber) "35mm Amber" else "Clean White",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (state.stampWarmAmber) Color(0xFFFFA63E) else StudioTextPrimary
                    )
                }
            }
        }

        // Stamp Position Pills + Custom Watermark Input
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            com.example.data.studio.StampPosition.entries.forEach { pos ->
                val selected = state.stampPosition == pos
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (selected) StudioAccent.copy(alpha = 0.22f) else StudioSurfaceCard,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 40.dp)
                        .clickable { onSelectPosition(pos) }
                        .testTag("studio_stamp_pos_${pos.name.lowercase()}")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = pos.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (selected) StudioAccent else StudioTextMuted,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                        )
                    }
                }
            }
        }

        androidx.compose.material3.OutlinedTextField(
            value = state.customWatermark,
            onValueChange = { onWatermarkChange(it.take(28)) },
            placeholder = {
                Text(
                    text = "Optional signature / location stamp...",
                    style = MaterialTheme.typography.bodySmall,
                    color = StudioTextMuted
                )
            },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodySmall.copy(color = Color.White),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .testTag("studio_custom_watermark_input")
        )
    }
}


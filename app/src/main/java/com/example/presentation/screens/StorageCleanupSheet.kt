package com.example.presentation.screens

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.HistoryToggleOff
import androidx.compose.material.icons.filled.PhotoSizeSelectLarge
import androidx.compose.material.icons.filled.Screenshot
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.model.CleanupSummary
import com.example.presentation.util.FormatUtils
import com.example.ui.theme.CalmSageDark
import com.example.ui.theme.CinemaGlowBlue
import com.example.ui.theme.CinemaGlowGold
import com.example.ui.theme.GlassBorderDark
import com.example.ui.theme.MonoMetricStyle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StorageCleanupBottomSheet(
    summary: CleanupSummary,
    onReviewDuplicates: () -> Unit,
    onAutoSelectRedundantDuplicates: () -> Unit = onReviewDuplicates,
    onReviewLargeFiles: () -> Unit,
    onReviewScreenshots: () -> Unit,
    onReviewOldScreenshots: () -> Unit = onReviewScreenshots,
    onReviewWhatsappMedia: () -> Unit = {},
    onOpenBestShotCleaner: () -> Unit = {},
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var animateMeter by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { animateMeter = true }

    val totalBreakdownBytes = (
        summary.redundantDuplicateBytes +
            summary.oldScreenshotBytes +
            summary.whatsappBytes +
            summary.largeBytes
        ).coerceAtLeast(1L)

    val dupFrac by animateFloatAsState(
        targetValue = if (animateMeter) (summary.redundantDuplicateBytes.toFloat() / totalBreakdownBytes).coerceIn(0f, 1f) else 0f,
        animationSpec = tween(550, easing = FastOutSlowInEasing),
        label = "dup_meter"
    )
    val oldScreenFrac by animateFloatAsState(
        targetValue = if (animateMeter) (summary.oldScreenshotBytes.toFloat() / totalBreakdownBytes).coerceIn(0f, 1f) else 0f,
        animationSpec = tween(650, easing = FastOutSlowInEasing),
        label = "screen_meter"
    )
    val waFrac by animateFloatAsState(
        targetValue = if (animateMeter) (summary.whatsappBytes.toFloat() / totalBreakdownBytes).coerceIn(0f, 1f) else 0f,
        animationSpec = tween(750, easing = FastOutSlowInEasing),
        label = "wa_meter"
    )
    val largeFrac by animateFloatAsState(
        targetValue = if (animateMeter) (summary.largeBytes.toFloat() / totalBreakdownBytes).coerceIn(0f, 1f) else 0f,
        animationSpec = tween(850, easing = FastOutSlowInEasing),
        label = "large_meter"
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                    modifier = Modifier.size(40.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Filled.CleaningServices,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Column {
                    Text(
                        text = "Smart Storage Cleanup",
                        style = MaterialTheme.typography.titleLarge
                    )
                    Text(
                        text = "Safely reclaim space without losing originals",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Cinema Dark Reclaimable Space Meter Hero Card
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(1.dp, GlassBorderDark.copy(alpha = 0.65f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("cleanup_hero_meter_card")
            ) {
                Column(
                    modifier = Modifier
                        .background(
                            Brush.linearGradient(
                                colors = listOf(
                                    CinemaGlowBlue.copy(alpha = 0.14f),
                                    Color.Transparent,
                                    CinemaGlowGold.copy(alpha = 0.10f)
                                )
                            )
                        )
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Bottom
                    ) {
                        Column {
                            Text(
                                text = "QUICKLY RECLAIMABLE",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = FormatUtils.formatBytes(summary.totalReclaimableBytes),
                                style = MaterialTheme.typography.headlineMedium.merge(MonoMetricStyle),
                                fontWeight = FontWeight.Bold
                            )
                        }
                        if (summary.redundantDuplicateIds.isNotEmpty()) {
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = CalmSageDark.copy(alpha = 0.16f)
                            ) {
                                Text(
                                    text = "${summary.redundantDuplicateIds.size} exact copies",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = CalmSageDark,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }

                    // Animated multi-segment storage breakdown bar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(10.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)),
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        if (dupFrac > 0.01f) {
                            Box(
                                modifier = Modifier
                                    .weight(dupFrac.coerceAtLeast(0.04f))
                                    .fillMaxHeight()
                                    .background(CinemaGlowGold)
                            )
                        }
                        if (oldScreenFrac > 0.01f) {
                            Box(
                                modifier = Modifier
                                    .weight(oldScreenFrac.coerceAtLeast(0.04f))
                                    .fillMaxHeight()
                                    .background(CalmSageDark)
                            )
                        }
                        if (waFrac > 0.01f) {
                            Box(
                                modifier = Modifier
                                    .weight(waFrac.coerceAtLeast(0.04f))
                                    .fillMaxHeight()
                                    .background(Color(0xFF4ADE80))
                            )
                        }
                        if (largeFrac > 0.01f) {
                            Box(
                                modifier = Modifier
                                    .weight(largeFrac.coerceAtLeast(0.04f))
                                    .fillMaxHeight()
                                    .background(CinemaGlowBlue)
                            )
                        }
                    }

                    // Legend dots
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        StorageLegendDot(color = CinemaGlowGold, label = "Copies")
                        StorageLegendDot(color = CalmSageDark, label = "Old Screens")
                        StorageLegendDot(color = Color(0xFF4ADE80), label = "WhatsApp")
                        StorageLegendDot(color = CinemaGlowBlue, label = "Large")
                    }

                    // 1-Tap Auto-Select Redundant Duplicates CTA
                    if (summary.redundantDuplicateIds.isNotEmpty()) {
                        Button(
                            onClick = {
                                onDismiss()
                                onAutoSelectRedundantDuplicates()
                            },
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("cleanup_auto_select_duplicates_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.DeleteSweep,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Auto-Select ${summary.redundantDuplicateIds.size} Redundant Copies (${FormatUtils.formatBytes(summary.redundantDuplicateBytes)})",
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            CleanupCategoryCard(
                icon = Icons.Filled.AutoAwesome,
                tint = MaterialTheme.colorScheme.primary,
                title = "Best Shot & Blurry Cleaner",
                subtitle = "Keep sharpest smiling shot from bursts & find blurry/closed-eye photos",
                enabled = true,
                testTag = "cleanup_best_shot_card",
                onClick = {
                    onDismiss()
                    onOpenBestShotCleaner()
                }
            )

            CleanupCategoryCard(
                icon = Icons.Filled.ContentCopy,
                tint = CinemaGlowGold,
                title = "Duplicate Photos",
                subtitle = if (summary.duplicateCount > 0) {
                    "${summary.duplicateCount} matching files · ${FormatUtils.formatBytes(summary.redundantDuplicateBytes)} safe to free"
                } else {
                    "No exact duplicates found"
                },
                enabled = summary.duplicateCount > 0,
                testTag = "cleanup_duplicates_card",
                onClick = {
                    onDismiss()
                    onReviewDuplicates()
                }
            )

            CleanupCategoryCard(
                icon = Icons.Filled.HistoryToggleOff,
                tint = CalmSageDark,
                title = "Old Screenshots (> 30 Days)",
                subtitle = if (summary.oldScreenshotCount > 0) {
                    "${summary.oldScreenshotCount} older screenshots · ${FormatUtils.formatBytes(summary.oldScreenshotBytes)}"
                } else {
                    "No screenshots older than 30 days"
                },
                enabled = summary.oldScreenshotCount > 0,
                testTag = "cleanup_old_screenshots_card",
                onClick = {
                    onDismiss()
                    onReviewOldScreenshots()
                }
            )

            CleanupCategoryCard(
                icon = Icons.Filled.Forum,
                tint = Color(0xFF4ADE80),
                title = "WhatsApp Media",
                subtitle = if (summary.whatsappCount > 0) {
                    "${summary.whatsappCount} WhatsApp photos · ${FormatUtils.formatBytes(summary.whatsappBytes)}"
                } else {
                    "No WhatsApp media folders found"
                },
                enabled = summary.whatsappCount > 0,
                testTag = "cleanup_whatsapp_card",
                onClick = {
                    onDismiss()
                    onReviewWhatsappMedia()
                }
            )

            CleanupCategoryCard(
                icon = Icons.Filled.PhotoSizeSelectLarge,
                tint = CinemaGlowBlue,
                title = "Large Photos (> 5 MB)",
                subtitle = if (summary.largeCount > 0) {
                    "${summary.largeCount} photos · ${FormatUtils.formatBytes(summary.largeBytes)}"
                } else {
                    "No large photos above 5 MB"
                },
                enabled = summary.largeCount > 0,
                testTag = "cleanup_large_card",
                onClick = {
                    onDismiss()
                    onReviewLargeFiles()
                }
            )

            CleanupCategoryCard(
                icon = Icons.Filled.Screenshot,
                tint = MaterialTheme.colorScheme.tertiary,
                title = "All Screenshots",
                subtitle = if (summary.screenshotCount > 0) {
                    "${summary.screenshotCount} screenshots · ${FormatUtils.formatBytes(summary.screenshotBytes)}"
                } else {
                    "No screenshots found"
                },
                enabled = summary.screenshotCount > 0,
                testTag = "cleanup_screenshots_card",
                onClick = {
                    onDismiss()
                    onReviewScreenshots()
                }
            )
        }
    }
}

@Composable
private fun StorageLegendDot(color: Color, label: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun CleanupCategoryCard(
    icon: ImageVector,
    tint: Color,
    title: String,
    subtitle: String,
    enabled: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = tint.copy(alpha = if (enabled) 0.14f else 0.06f)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (enabled) tint else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .padding(10.dp)
                        .size(22.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (enabled) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

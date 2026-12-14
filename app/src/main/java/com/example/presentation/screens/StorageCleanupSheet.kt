package com.example.presentation.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.PhotoSizeSelectLarge
import androidx.compose.material.icons.filled.Screenshot
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.domain.model.CleanupSummary
import com.example.presentation.util.FormatUtils

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StorageCleanupBottomSheet(
    summary: CleanupSummary,
    onReviewDuplicates: () -> Unit,
    onReviewLargeFiles: () -> Unit,
    onReviewScreenshots: () -> Unit,
    onOpenBestShotCleaner: () -> Unit = {},
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.CleaningServices,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
                Column {
                    Text(
                        text = "Free Up Space",
                        style = MaterialTheme.typography.titleLarge
                    )
                    Text(
                        text = "Review and select photos to remove safely",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(Modifier.height(2.dp))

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
                tint = MaterialTheme.colorScheme.secondary,
                title = "Duplicate Photos",
                subtitle = if (summary.duplicateCount > 0) {
                    "${summary.duplicateCount} matching files · ${FormatUtils.formatBytes(summary.duplicateBytes)}"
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
                icon = Icons.Filled.PhotoSizeSelectLarge,
                tint = MaterialTheme.colorScheme.primary,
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
                title = "Screenshots",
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

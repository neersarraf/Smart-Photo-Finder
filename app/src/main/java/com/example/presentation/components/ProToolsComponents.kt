package com.example.presentation.components

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.data.ai.BestShotScanReport
import com.example.data.local.IndexedPhotoEntity
import com.example.presentation.util.FormatUtils
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Returns Android's system Fingerprint / Face / Pattern / PIN unlock Intent if the device has
 * a secure screen lock configured, or null if the phone has no screen lock (in which case
 * the app falls back seamlessly to its built-in 4-digit offline Vault PIN dialog).
 */
@Suppress("DEPRECATION")
fun createDeviceVaultUnlockIntent(context: Context): Intent? {
    return runCatching {
        val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager ?: return null
        if (!km.isDeviceSecure) return null
        km.createConfirmDeviceCredentialIntent(
            "Unlock Private Vault",
            "Verify your fingerprint, pattern, or PIN to view locked photos & documents"
        )
    }.getOrNull()
}

@Composable
fun VaultPinDialog(
    hasExistingPin: Boolean,
    errorText: String?,
    onDismiss: () -> Unit,
    onSubmitPin: (String) -> Unit
) {
    var pin by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Filled.Lock,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Text(if (hasExistingPin) "Enter Vault PIN" else "Create Private Vault PIN")
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = if (hasExistingPin) {
                        "Enter your 4-digit PIN to open locked photos and documents."
                    } else {
                        "Your phone has no screen lock set. Create a 4-digit offline PIN to protect your Private Vault."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = pin,
                    onValueChange = { input ->
                        if (input.length <= 6 && input.all { it.isDigit() }) {
                            pin = input
                        }
                    },
                    label = { Text("4-6 digit PIN") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    isError = !errorText.isNullOrBlank(),
                    supportingText = if (!errorText.isNullOrBlank()) {
                        { Text(errorText) }
                    } else null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("vault_pin_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSubmitPin(pin) },
                enabled = pin.length >= 4,
                modifier = Modifier.testTag("vault_pin_confirm_button")
            ) {
                Text(if (hasExistingPin) "Unlock" else "Set PIN & Open")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

/**
 * Full-screen Best-Shot & Blurry/Closed-Eyes Cleaner overlay.
 * Automatically pre-selects non-best duplicate burst shots so users can free up space in 1 tap.
 */
@Composable
fun BestShotCleanerOverlay(
    isScanning: Boolean,
    report: BestShotScanReport?,
    onClose: () -> Unit,
    onDeletePhotos: (List<IndexedPhotoEntity>) -> Unit,
    onPhotoClick: (Long) -> Unit
) {
    BackHandler(enabled = true) { onClose() }

    var activeTab by remember { mutableIntStateOf(0) } // 0 = Burst Best Shots, 1 = Blurry & Closed Eyes
    var selectedToDelete by remember { mutableStateOf<Set<Long>>(emptySet()) }

    // Pre-select extra burst shots when scan finishes
    LaunchedEffect(report) {
        if (report != null) {
            selectedToDelete = report.burstGroups.flatMap { it.extraPhotoIds }.toSet()
        }
    }

    val allPhotosMap = remember(report) {
        buildMap<Long, IndexedPhotoEntity> {
            report?.burstGroups?.forEach { g ->
                g.photos.forEach { put(it.photo.id, it.photo) }
            }
            report?.blurryOrBlinkPhotos?.forEach { c ->
                put(c.photo.id, c.photo)
            }
        }
    }

    val selectedPhotos = remember(selectedToDelete, allPhotosMap) {
        selectedToDelete.mapNotNull { allPhotosMap[it] }
    }
    val selectedBytes = remember(selectedPhotos) {
        selectedPhotos.sumOf { it.fileSizeBytes }
    }

    val context = LocalContext.current
    val dateFmt = remember { SimpleDateFormat("dd MMM yyyy · h:mm a", Locale.getDefault()) }

    Surface(
        color = MaterialTheme.colorScheme.background,
        modifier = Modifier
            .fillMaxSize()
            .testTag("best_shot_cleaner_overlay")
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top bar
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 10.dp)
            ) {
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.testTag("best_shot_close_button")
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Close Best Shot Cleaner")
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Best Shot & Blurry Cleaner",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = when {
                            isScanning -> "Analyzing sharpness, smiles & open eyes…"
                            report != null -> "Found ${report.burstGroups.size} burst groups · ${report.blurryOrBlinkPhotos.size} blurry/blink"
                            else -> "100% offline smart photo quality check"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Tab switcher
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                FilterChip(
                    selected = activeTab == 0,
                    onClick = { activeTab = 0 },
                    leadingIcon = {
                        Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                    },
                    label = {
                        Text("Best Shots (${report?.burstGroups?.size ?: 0})")
                    },
                    modifier = Modifier.testTag("best_shot_tab_bursts")
                )
                FilterChip(
                    selected = activeTab == 1,
                    onClick = { activeTab = 1 },
                    leadingIcon = {
                        Icon(Icons.Filled.VisibilityOff, contentDescription = null, modifier = Modifier.size(16.dp))
                    },
                    label = {
                        Text("Blurry / Blink (${report?.blurryOrBlinkPhotos?.size ?: 0})")
                    },
                    modifier = Modifier.testTag("best_shot_tab_blurry")
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            if (isScanning || report == null) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator()
                        Text(
                            text = "Checking sharpness, smiling & eye focus…",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            } else if (activeTab == 0) {
                if (report.burstGroups.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "No similar burst groups found in recent photos — your gallery is super clean!",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        items(report.burstGroups, key = { it.groupId }) { group ->
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "${group.photos.size} similar shots · ${dateFmt.format(Date(group.timestampMillis))}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Text(
                                            text = "Save ${FormatUtils.formatBytes(group.reclaimableBytes)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    Spacer(Modifier.height(10.dp))
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        items(group.photos, key = { "b_${it.photo.id}" }) { item ->
                                            val isMarkedDelete = item.photo.id in selectedToDelete
                                            Column(
                                                modifier = Modifier
                                                    .width(116.dp)
                                                    .clickable {
                                                        selectedToDelete = if (isMarkedDelete) {
                                                            selectedToDelete - item.photo.id
                                                        } else {
                                                            selectedToDelete + item.photo.id
                                                        }
                                                    }
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .aspectRatio(0.85f)
                                                        .clip(RoundedCornerShape(12.dp))
                                                        .border(
                                                            width = if (item.isBestShot) 2.5.dp else if (isMarkedDelete) 2.dp else 0.dp,
                                                            color = when {
                                                                item.isBestShot -> Color(0xFF22C55E)
                                                                isMarkedDelete -> MaterialTheme.colorScheme.error
                                                                else -> Color.Transparent
                                                            },
                                                            shape = RoundedCornerShape(12.dp)
                                                        )
                                                ) {
                                                    AsyncImage(
                                                        model = remember(item.photo.contentUri) {
                                                            ImageRequest.Builder(context)
                                                                .data(Uri.parse(item.photo.contentUri))
                                                                .size(260)
                                                                .crossfade(false)
                                                                .build()
                                                        },
                                                        contentDescription = item.photo.fileName,
                                                        contentScale = ContentScale.Crop,
                                                        modifier = Modifier.fillMaxSize()
                                                    )
                                                    if (item.isBestShot) {
                                                        Surface(
                                                            shape = RoundedCornerShape(999.dp),
                                                            color = Color(0xFF16A34A),
                                                            modifier = Modifier
                                                                .align(Alignment.TopStart)
                                                                .padding(6.dp)
                                                        ) {
                                                            Row(
                                                                verticalAlignment = Alignment.CenterVertically,
                                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                            ) {
                                                                Icon(
                                                                    imageVector = Icons.Filled.Star,
                                                                    contentDescription = null,
                                                                    tint = Color.White,
                                                                    modifier = Modifier.size(11.dp)
                                                                )
                                                                Spacer(Modifier.width(2.dp))
                                                                Text(
                                                                    text = "Best",
                                                                    style = MaterialTheme.typography.labelSmall,
                                                                    color = Color.White
                                                                )
                                                            }
                                                        }
                                                    }
                                                    if (isMarkedDelete) {
                                                        Box(
                                                            modifier = Modifier
                                                                .fillMaxSize()
                                                                .background(Color.Black.copy(alpha = 0.28f))
                                                        )
                                                        Icon(
                                                            imageVector = Icons.Filled.CheckCircle,
                                                            contentDescription = "Marked to delete",
                                                            tint = MaterialTheme.colorScheme.error,
                                                            modifier = Modifier
                                                                .align(Alignment.TopEnd)
                                                                .padding(6.dp)
                                                                .size(22.dp)
                                                                .background(Color.White, CircleShape)
                                                        )
                                                    }
                                                }
                                                Spacer(Modifier.height(4.dp))
                                                Text(
                                                    text = item.reasonTag,
                                                    style = MaterialTheme.typography.labelSmall.copy(
                                                        fontWeight = if (item.isBestShot) FontWeight.SemiBold else FontWeight.Normal
                                                    ),
                                                    color = if (item.isBestShot) Color(0xFF16A34A) else MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                if (report.blurryOrBlinkPhotos.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "No blurry or closed-eye photos detected!",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(report.blurryOrBlinkPhotos, key = { "bl_${it.photo.id}" }) { cand ->
                            val isSelected = cand.photo.id in selectedToDelete
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        selectedToDelete = if (isSelected) {
                                            selectedToDelete - cand.photo.id
                                        } else {
                                            selectedToDelete + cand.photo.id
                                        }
                                    }
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    modifier = Modifier.padding(10.dp)
                                ) {
                                    AsyncImage(
                                        model = remember(cand.photo.contentUri) {
                                            ImageRequest.Builder(context)
                                                .data(Uri.parse(cand.photo.contentUri))
                                                .size(180)
                                                .crossfade(false)
                                                .build()
                                        },
                                        contentDescription = cand.photo.fileName,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(64.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable { onPhotoClick(cand.photo.id) }
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = cand.reason,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.error
                                        )
                                        Text(
                                            text = "${cand.photo.fileName} · ${FormatUtils.formatBytes(cand.photo.fileSizeBytes)}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Icon(
                                        imageVector = Icons.Filled.CheckCircle,
                                        contentDescription = if (isSelected) "Selected" else "Not selected",
                                        tint = if (isSelected) {
                                            MaterialTheme.colorScheme.error
                                        } else {
                                            MaterialTheme.colorScheme.outlineVariant
                                        },
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Bottom action bar
            if (selectedPhotos.isNotEmpty()) {
                Surface(
                    tonalElevation = 4.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = "${selectedPhotos.size} selected to clean",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = "Free up ${FormatUtils.formatBytes(selectedBytes)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Button(
                            onClick = { onDeletePhotos(selectedPhotos) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError
                            ),
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier.testTag("best_shot_delete_selected_button")
                        ) {
                            Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Delete")
                        }
                    }
                }
            }
        }
    }
}

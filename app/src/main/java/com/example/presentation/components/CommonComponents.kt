package com.example.presentation.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Photo
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Screenshot
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SystemUpdateAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.update.GitHubUpdateChecker
import com.example.domain.model.DeviceContact
import com.example.domain.model.GitHubReleaseInfo
import com.example.domain.model.IndexingProgress
import com.example.domain.model.PhotoCategory
import com.example.ui.theme.MonoMetricStyle

fun categoryIcon(category: PhotoCategory): ImageVector = when (category) {
    PhotoCategory.PHOTO -> Icons.Filled.Photo
    PhotoCategory.SCREENSHOT -> Icons.Filled.Screenshot
    PhotoCategory.HANDWRITTEN_PAPER -> Icons.Filled.EditNote
    PhotoCategory.TYPED_DOCUMENT -> Icons.Filled.Description
    PhotoCategory.RECEIPT_BILL -> Icons.Filled.ReceiptLong
    PhotoCategory.ID_CARD -> Icons.Filled.Badge
    PhotoCategory.WHITEBOARD -> Icons.Filled.Draw
}

@Composable
fun categoryAccentColor(category: PhotoCategory): Color = when (category) {
    PhotoCategory.HANDWRITTEN_PAPER -> MaterialTheme.colorScheme.secondary
    PhotoCategory.TYPED_DOCUMENT -> MaterialTheme.colorScheme.primary
    PhotoCategory.SCREENSHOT -> MaterialTheme.colorScheme.tertiary
    PhotoCategory.RECEIPT_BILL -> MaterialTheme.colorScheme.secondary
    PhotoCategory.ID_CARD -> MaterialTheme.colorScheme.error
    PhotoCategory.WHITEBOARD -> MaterialTheme.colorScheme.primary
    PhotoCategory.PHOTO -> MaterialTheme.colorScheme.onSurfaceVariant
}

@Composable
fun CategoryBadgePill(
    category: PhotoCategory,
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    val accent = categoryAccentColor(category)
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = accent.copy(alpha = 0.18f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.45f))
    ) {
        Row(
            modifier = Modifier.padding(
                horizontal = if (compact) 6.dp else 10.dp,
                vertical = if (compact) 3.dp else 5.dp
            ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = categoryIcon(category),
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(if (compact) 12.dp else 15.dp)
            )
            Text(
                text = if (compact) category.shortBadge else category.displayName,
                style = if (compact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium,
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun PrivacyAssuranceChip(modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(999.dp),
        color = MaterialTheme.colorScheme.surfaceVariant
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.Shield,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.size(15.dp)
            )
            Text(
                text = stringResource(R.string.privacy_badge),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2
            )
        }
    }
}

@Composable
fun IndexingProgressBanner(
    progress: IndexingProgress,
    onPause: () -> Unit,
    onResume: () -> Unit,
    hasNotificationPermission: Boolean = true,
    onRequestNotificationPermission: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    if (!progress.isRunning && !progress.isPaused) return
    var expanded by remember { mutableStateOf(true) }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("indexing_progress_banner"),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    val speedSuffix = if (!progress.isPaused && progress.photosPerSecond >= 2f) {
                        " · ${progress.photosPerSecond.toInt()}/s"
                    } else ""
                    val etaSuffix = if (!progress.isPaused && progress.etaSeconds in 2..14_400) {
                        val hrs = progress.etaSeconds / 3600
                        val mins = (progress.etaSeconds % 3600) / 60
                        val secs = progress.etaSeconds % 60
                        when {
                            hrs > 0 -> " · ~${hrs}h ${mins}m left"
                            mins > 0 -> " · ~${mins}m left"
                            else -> " · ~${secs}s left"
                        }
                    } else ""
                    Text(
                        text = if (progress.isPaused) {
                            "Paused"
                        } else {
                            val label = when (progress.stageNumber) {
                                1 -> "Scanning faces"
                                2 -> "Scanning text & docs"
                                else -> "Organizing photos"
                            }
                            "$label$speedSuffix$etaSuffix"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (progress.totalCount > 0) {
                            val pct = ((progress.indexedCount * 100L) / progress.totalCount).toInt().coerceIn(0, 100)
                            "${progress.indexedCount} / ${progress.totalCount} ($pct%) · Runs in background"
                        } else {
                            progress.statusMessage
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = { if (progress.isPaused) onResume() else onPause() },
                    modifier = Modifier.testTag("indexing_pause_resume_button")
                ) {
                    Icon(
                        imageVector = if (progress.isPaused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                        contentDescription = if (progress.isPaused) "Resume organizing" else "Pause organizing",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                IconButton(onClick = { expanded = !expanded }) {
                    Icon(
                        imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        contentDescription = if (expanded) "Hide progress bar" else "Show progress bar",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            AnimatedVisibility(visible = expanded) {
                Column {
                    Spacer(Modifier.height(6.dp))
                    if (progress.totalCount > 0) {
                        LinearProgressIndicator(
                            progress = { progress.fraction },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(RoundedCornerShape(999.dp)),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant
                        )
                    } else {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(RoundedCornerShape(999.dp)),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = if (progress.isPaused) {
                                "Tap play anytime to continue in background"
                            } else {
                                "Safe to close app or lock screen — auto-resumes"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (!hasNotificationPermission && onRequestNotificationPermission != null) {
                            androidx.compose.material3.TextButton(
                                onClick = onRequestNotificationPermission,
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                modifier = Modifier.testTag("indexing_enable_notification_button")
                            ) {
                                Text(
                                    text = "Show progress",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun PartialAccessBanner(
    onExpandAccess: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("partial_access_banner"),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.85f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = stringResource(R.string.partial_access_banner),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.weight(1f)
            )
            FilledTonalButton(
                onClick = onExpandAccess,
                modifier = Modifier.testTag("expand_photo_access_button")
            ) {
                Text(stringResource(R.string.action_expand_access))
            }
        }
    }
}

@Composable
fun UpdateAvailableBanner(
    release: GitHubReleaseInfo,
    downloadState: com.example.domain.model.UpdateDownloadState = com.example.domain.model.UpdateDownloadState.Idle,
    onDownloadClick: () -> Unit,
    onCancelDownloadClick: () -> Unit = {},
    onInstallReadyClick: () -> Unit = {},
    onDismissClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isThisDownloading = downloadState is com.example.domain.model.UpdateDownloadState.Downloading &&
        downloadState.tagName == release.tagName
    val isThisVerifying = downloadState is com.example.domain.model.UpdateDownloadState.Verifying &&
        downloadState.tagName == release.tagName
    val isThisPermRequired = downloadState is com.example.domain.model.UpdateDownloadState.PermissionRequired &&
        downloadState.tagName == release.tagName
    val isThisReady = downloadState is com.example.domain.model.UpdateDownloadState.ReadyToInstall &&
        downloadState.tagName == release.tagName
    val thisError = (downloadState as? com.example.domain.model.UpdateDownloadState.Error)
        ?.takeIf { it.tagName == release.tagName }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("github_update_banner"),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.SystemUpdateAlt,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = when {
                            isThisDownloading -> "Downloading ${release.tagName}…"
                            isThisVerifying -> "Verifying ${release.tagName} APK…"
                            isThisReady -> "${release.tagName} ready to install"
                            isThisPermRequired -> "Allow app installs to update"
                            else -> stringResource(R.string.update_banner_title, release.tagName)
                        },
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val subtitle = when {
                        isThisDownloading -> {
                            val d = downloadState as com.example.domain.model.UpdateDownloadState.Downloading
                            val dlText = com.example.presentation.util.FormatUtils.formatBytes(d.downloadedBytes)
                            if (d.totalBytes > 0L) {
                                val pct = (d.progress * 100f).toInt().coerceIn(0, 100)
                                val totText = com.example.presentation.util.FormatUtils.formatBytes(d.totalBytes)
                                "$pct% • $dlText / $totText"
                            } else {
                                "$dlText downloaded…"
                            }
                        }
                        isThisVerifying -> "Checking package integrity before install…"
                        isThisPermRequired -> "Grant 'Install unknown apps' once — update resumes automatically"
                        isThisReady -> "Tap Install to open Android's system update dialog"
                        thisError != null -> thisError.message
                        release.signingCompatibility == com.example.domain.model.SigningCompatibility.MISMATCH ->
                            "Legacy key switch: uninstall old build once before installing"
                        release.signingCompatibility == com.example.domain.model.SigningCompatibility.COMPATIBLE -> {
                            val sizePart = if (release.apkSizeBytes > 0L) {
                                " • ${com.example.presentation.util.FormatUtils.formatBytes(release.apkSizeBytes)}"
                            } else ""
                            "Direct in-app update ready$sizePart"
                        }
                        else -> {
                            if (!release.apkFileName.isNullOrBlank() && release.apkSizeBytes > 0L) {
                                "${release.apkFileName} • ${com.example.presentation.util.FormatUtils.formatBytes(release.apkSizeBytes)}"
                            } else if (!release.apkFileName.isNullOrBlank()) {
                                release.apkFileName
                            } else {
                                stringResource(R.string.update_banner_subtitle)
                            }
                        }
                    }
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (thisError != null || release.signingCompatibility == com.example.domain.model.SigningCompatibility.MISMATCH) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                        },
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                when {
                    isThisDownloading -> {
                        TextButton(
                            onClick = onCancelDownloadClick,
                            modifier = Modifier.testTag("home_cancel_update_button")
                        ) {
                            Text("Cancel")
                        }
                    }
                    isThisVerifying -> Unit
                    isThisPermRequired -> {
                        FilledTonalButton(
                            onClick = onInstallReadyClick,
                            modifier = Modifier.testTag("home_allow_install_button")
                        ) {
                            Text("Allow")
                        }
                    }
                    isThisReady -> {
                        FilledTonalButton(
                            onClick = onInstallReadyClick,
                            modifier = Modifier.testTag("home_install_update_button")
                        ) {
                            Text("Install")
                        }
                    }
                    else -> {
                        FilledTonalButton(
                            onClick = onDownloadClick,
                            modifier = Modifier.testTag("home_download_update_button")
                        ) {
                            Text(if (thisError != null) "Retry" else "Update")
                        }
                    }
                }

                if (!isThisDownloading && !isThisVerifying) {
                    IconButton(
                        onClick = onDismissClick,
                        modifier = Modifier.testTag("home_dismiss_update_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = stringResource(R.string.cd_dismiss_update),
                            tint = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }

            if (isThisDownloading) {
                val d = downloadState as com.example.domain.model.UpdateDownloadState.Downloading
                if (d.progress >= 0f) {
                    LinearProgressIndicator(
                        progress = { d.progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 12.dp, bottom = 10.dp)
                            .height(5.dp)
                            .clip(RoundedCornerShape(999.dp))
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 12.dp, bottom = 10.dp)
                            .height(5.dp)
                            .clip(RoundedCornerShape(999.dp))
                    )
                }
            } else if (isThisVerifying) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 12.dp, bottom = 10.dp)
                        .height(5.dp)
                        .clip(RoundedCornerShape(999.dp))
                )
            }
        }
    }
}

@Composable
fun ContactPickerDialog(
    contacts: List<DeviceContact>,
    hasContactsPermission: Boolean,
    onRequestContactsPermission: () -> Unit,
    onSearchQueryChanged: (String) -> Unit,
    onSelectContact: (DeviceContact) -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Link to Phone Contact") },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                if (!hasContactsPermission) {
                    Text(
                        text = "Grant Contacts permission to link this face cluster with a person in your address book.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(12.dp))
                    FilledTonalButton(
                        onClick = onRequestContactsPermission,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("grant_contacts_in_dialog_button")
                    ) {
                        Text("Grant Contacts Access")
                    }
                } else {
                    OutlinedTextField(
                        value = query,
                        onValueChange = {
                            query = it
                            onSearchQueryChanged(it)
                        },
                        placeholder = { Text("Search contacts…") },
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                        trailingIcon = {
                            if (query.isNotEmpty()) {
                                IconButton(onClick = {
                                    query = ""
                                    onSearchQueryChanged("")
                                }) {
                                    Icon(Icons.Filled.Close, contentDescription = "Clear contact query")
                                }
                            }
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(10.dp))
                    if (contacts.isEmpty()) {
                        Text(
                            text = "No matching contacts found on this device.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 280.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            items(contacts, key = { it.id }) { contact ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onSelectContact(contact) }
                                        .padding(vertical = 10.dp, horizontal = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Person,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    Text(
                                        text = contact.name,
                                        style = MaterialTheme.typography.bodyLarge
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

object MediaActionHelper {
    fun sharePhoto(context: Context, uri: Uri) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "image/*"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Share photo"))
    }

    fun shareMultiplePhotos(context: Context, uris: List<Uri>) {
        if (uris.isEmpty()) return
        if (uris.size == 1) {
            sharePhoto(context, uris.first())
            return
        }
        val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "image/*"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Share ${uris.size} photos"))
    }

    fun openInExternalGallery(context: Context, uri: Uri) {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "image/*")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            context.startActivity(Intent.createChooser(intent, "Open in gallery"))
        } catch (_: Throwable) {
        }
    }

    fun copyTextToClipboard(context: Context, label: String, text: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
    }

    fun sharePlainText(context: Context, text: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        context.startActivity(Intent.createChooser(intent, "Share extracted text"))
    }

    fun tryDeleteMediaStoreUris(context: Context, uris: List<Uri>): android.app.PendingIntent? {
        val mediaStoreUris = uris.filter { it.authority == MediaStore.AUTHORITY }
        if (mediaStoreUris.isEmpty()) return null
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                MediaStore.createDeleteRequest(context.contentResolver, mediaStoreUris)
            } catch (_: Throwable) {
                null
            }
        } else {
            mediaStoreUris.forEach { uri ->
                try {
                    context.contentResolver.delete(uri, null, null)
                } catch (_: Throwable) {
                }
            }
            null
        }
    }

    fun openVerifiedGitHubUrl(context: Context, url: String): Boolean {
        val verified = GitHubUpdateChecker.verifyGitHubWebUrl(url) ?: return false
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(verified)).apply {
            addCategory(Intent.CATEGORY_BROWSABLE)
        }
        return try {
            context.startActivity(intent)
            true
        } catch (_: Throwable) {
            false
        }
    }
}

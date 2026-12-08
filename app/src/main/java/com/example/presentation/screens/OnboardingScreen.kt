package com.example.presentation.screens

import android.Manifest
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.permissions.PermissionManager
import com.example.data.permissions.PermissionSnapshot
import com.example.data.permissions.PhotoAccessLevel
import com.example.presentation.components.PrivacyAssuranceChip

@Composable
fun OnboardingScreen(
    permissions: PermissionSnapshot,
    customFolderCount: Int,
    onRefreshPermissions: () -> Unit,
    onImportPickedPhotos: (List<android.net.Uri>) -> Unit,
    onAddCustomFolder: (android.net.Uri) -> Unit,
    onContinueToApp: () -> Unit
) {
    val context = LocalContext.current
    var deniedPhotoOnce by remember { mutableStateOf(false) }
    var deniedOptionalOnce by remember { mutableStateOf(false) }

    val photoPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        if (results.values.none { it }) deniedPhotoOnce = true
        onRefreshPermissions()
    }

    val locationPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        if (results.values.none { it }) deniedOptionalOnce = true
        onRefreshPermissions()
    }

    val singlePermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) deniedOptionalOnce = true
        onRefreshPermissions()
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 50)
    ) { uris ->
        if (uris.isNotEmpty()) {
            onImportPickedPhotos(uris)
            onContinueToApp()
        }
    }

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    treeUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Throwable) {
            }
            onAddCustomFolder(treeUri)
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 640.dp),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Hero Art Header
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(210.dp)
                            .clip(RoundedCornerShape(22.dp))
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.img_onboarding_hero_1796656263520),
                            contentDescription = "SmartPhoto Finder offline darkroom illustration",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(
                                            Color.Transparent,
                                            MaterialTheme.colorScheme.background.copy(alpha = 0.92f)
                                        )
                                    )
                                )
                        )
                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            PrivacyAssuranceChip()
                            Text(
                                text = stringResource(R.string.onboarding_title),
                                style = MaterialTheme.typography.headlineMedium,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                        }
                    }
                }

                item {
                    Text(
                        text = stringResource(R.string.onboarding_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // Step 1: Photos Library (Required)
                item {
                    val badgeText = when (permissions.photoAccess) {
                        PhotoAccessLevel.FULL -> stringResource(R.string.badge_granted)
                        PhotoAccessLevel.LIMITED -> stringResource(R.string.badge_limited)
                        PhotoAccessLevel.NONE -> stringResource(R.string.badge_required)
                    }
                    PermissionRationaleCard(
                        icon = Icons.Filled.PhotoLibrary,
                        title = "Photos Library (API ${permissions.apiLevel})",
                        rationale = "Scans downscaled thumbnails locally to index file names, sizes, OCR text, faces, and albums. Supports Android 14+ Selected Photos.",
                        badgeText = badgeText,
                        isGranted = permissions.photoAccess == PhotoAccessLevel.FULL,
                        isRequired = true,
                        showSettingsFallback = deniedPhotoOnce && !permissions.canScanGallery,
                        testTag = "grant_photos_button",
                        onGrant = { photoPermLauncher.launch(PermissionManager.photoPermissionsForCurrentApi()) },
                        onOpenSettings = { PermissionManager.openAppSettings(context) }
                    )
                }

                // Step 2: Custom Folders via SAF (Optional)
                item {
                    PermissionRationaleCard(
                        icon = Icons.Filled.FolderOpen,
                        title = "Custom Folders (WhatsApp, Telegram, Downloads)",
                        rationale = if (customFolderCount > 0) {
                            "$customFolderCount custom folder(s) linked via Storage Access Framework."
                        } else {
                            "Optionally add specific document or messaging folders using Android's secure folder picker."
                        },
                        badgeText = if (customFolderCount > 0) "$customFolderCount Added" else stringResource(R.string.badge_optional),
                        isGranted = customFolderCount > 0,
                        isRequired = false,
                        showSettingsFallback = false,
                        grantLabel = "Add Folder",
                        testTag = "add_custom_folder_button",
                        onGrant = { folderPickerLauncher.launch(null) },
                        onOpenSettings = { PermissionManager.openAppSettings(context) }
                    )
                }

                // Step 3: Media GPS Location (Optional)
                item {
                    val granted = permissions.hasMediaLocation && permissions.hasCoarseLocation
                    PermissionRationaleCard(
                        icon = Icons.Filled.LocationOn,
                        title = "Photo GPS & Near Me Location",
                        rationale = "Reads unredacted EXIF coordinates from photos to group cities offline and filter photos taken near you.",
                        badgeText = if (granted) stringResource(R.string.badge_granted) else stringResource(R.string.badge_optional),
                        isGranted = granted,
                        isRequired = false,
                        showSettingsFallback = deniedOptionalOnce && !granted,
                        testTag = "grant_location_button",
                        onGrant = { locationPermLauncher.launch(PermissionManager.locationPermissionsForCurrentApi()) },
                        onOpenSettings = { PermissionManager.openAppSettings(context) }
                    )
                }

                // Step 4: Contacts (Optional)
                item {
                    PermissionRationaleCard(
                        icon = Icons.Filled.Contacts,
                        title = "Phone Contacts",
                        rationale = "Links detected face clusters to real Contact names so you can search photos by typing a person's name.",
                        badgeText = if (permissions.hasContacts) stringResource(R.string.badge_granted) else stringResource(R.string.badge_optional),
                        isGranted = permissions.hasContacts,
                        isRequired = false,
                        showSettingsFallback = deniedOptionalOnce && !permissions.hasContacts,
                        testTag = "grant_contacts_button",
                        onGrant = { singlePermLauncher.launch(Manifest.permission.READ_CONTACTS) },
                        onOpenSettings = { PermissionManager.openAppSettings(context) }
                    )
                }

                // Step 5: Camera (Optional)
                item {
                    PermissionRationaleCard(
                        icon = Icons.Filled.CameraAlt,
                        title = "Camera Visual Search",
                        rationale = "Snap a live face or paper document to find matching people or similar printed/handwritten notes in your gallery.",
                        badgeText = if (permissions.hasCamera) stringResource(R.string.badge_granted) else stringResource(R.string.badge_optional),
                        isGranted = permissions.hasCamera,
                        isRequired = false,
                        showSettingsFallback = deniedOptionalOnce && !permissions.hasCamera,
                        testTag = "grant_camera_button",
                        onGrant = { singlePermLauncher.launch(Manifest.permission.CAMERA) },
                        onOpenSettings = { PermissionManager.openAppSettings(context) }
                    )
                }

                // Step 6: Notifications (Android 13+ Optional)
                PermissionManager.notificationPermissionIfNeeded()?.let { notifPerm ->
                    item {
                        PermissionRationaleCard(
                            icon = Icons.Filled.Notifications,
                            title = "Indexing Progress Notification",
                            rationale = "Shows live on-device indexing progress on Android 13+ so large 10,000+ photo scans aren't interrupted.",
                            badgeText = if (permissions.hasNotifications) stringResource(R.string.badge_granted) else stringResource(R.string.badge_optional),
                            isGranted = permissions.hasNotifications,
                            isRequired = false,
                            showSettingsFallback = deniedOptionalOnce && !permissions.hasNotifications,
                            testTag = "grant_notifications_button",
                            onGrant = { singlePermLauncher.launch(notifPerm) },
                            onOpenSettings = { PermissionManager.openAppSettings(context) }
                        )
                    }
                }

                // Action CTAs
                item {
                    Spacer(Modifier.height(6.dp))
                    Button(
                        onClick = onContinueToApp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .testTag("continue_to_gallery_button"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.action_continue_gallery),
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("zero_permission_picker_button"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text(stringResource(R.string.action_pick_photos))
                    }
                    Spacer(Modifier.height(16.dp))
                }
            }
        }
    }
}

@Composable
private fun PermissionRationaleCard(
    icon: ImageVector,
    title: String,
    rationale: String,
    badgeText: String,
    isGranted: Boolean,
    isRequired: Boolean,
    showSettingsFallback: Boolean,
    testTag: String,
    grantLabel: String = stringResource(R.string.action_grant),
    onGrant: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val badgeBg = when {
        isGranted -> MaterialTheme.colorScheme.tertiaryContainer
        isRequired -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val badgeFg = when {
        isGranted -> MaterialTheme.colorScheme.tertiary
        isRequired -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp,
            if (isGranted) MaterialTheme.colorScheme.tertiary.copy(alpha = 0.4f) else MaterialTheme.colorScheme.outline
        )
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.size(40.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = if (isGranted) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = badgeBg
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (isGranted) {
                            Icon(
                                imageVector = Icons.Filled.CheckCircle,
                                contentDescription = null,
                                tint = badgeFg,
                                modifier = Modifier.size(13.dp)
                            )
                        }
                        Text(
                            text = badgeText,
                            style = MaterialTheme.typography.labelSmall,
                            color = badgeFg
                        )
                    }
                }
            }

            Text(
                text = rationale,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (!isGranted) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilledTonalButton(
                        onClick = onGrant,
                        modifier = Modifier.testTag(testTag)
                    ) {
                        Text(grantLabel)
                    }
                    if (showSettingsFallback) {
                        OutlinedButton(onClick = onOpenSettings) {
                            Icon(
                                imageVector = Icons.Filled.Settings,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.action_open_settings))
                        }
                    }
                }
            }
        }
    }
}

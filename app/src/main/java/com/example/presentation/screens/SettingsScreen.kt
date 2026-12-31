package com.example.presentation.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SystemUpdateAlt
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.R
import com.example.data.permissions.PermissionManager
import com.example.data.permissions.PermissionSnapshot
import com.example.data.permissions.PhotoAccessLevel
import com.example.data.update.AppSigningInfoHelper
import com.example.domain.model.AppSettings
import com.example.domain.model.GitHubReleaseInfo
import com.example.domain.model.SigningCompatibility
import com.example.domain.model.ThemeMode
import com.example.domain.model.UpdateCheckState
import com.example.domain.model.UpdateDownloadState
import com.example.presentation.components.MediaActionHelper
import com.example.presentation.util.FormatUtils
import com.example.ui.theme.MonoMetricStyle
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settings: AppSettings,
    permissions: PermissionSnapshot,
    totalPhotoCount: Int,
    indexedPhotoCount: Int,
    isUsingTfliteMobileFaceNet: Boolean,
    faceEngineDiagnostics: String = "",
    installedSigningCertSha256: String?,
    updateState: UpdateCheckState,
    updateDownloadState: UpdateDownloadState = UpdateDownloadState.Idle,
    onBack: () -> Unit,
    onSyncNow: () -> Unit,
    onFullReindex: () -> Unit,
    onReclusterFaces: () -> Unit = {},
    onDeepRescanFaces: () -> Unit = {},
    isReclusteringFaces: Boolean = false,
    onClearCaches: () -> Unit,
    onFaceThresholdChange: (Float) -> Unit,
    onChargingOnlyChange: (Boolean) -> Unit,
    onThemeModeChange: (ThemeMode) -> Unit,
    onAddCustomFolder: (Uri) -> Unit,
    onRemoveCustomFolder: (String) -> Unit,
    onSaveGitHubRepoAndCheck: (String) -> Unit,
    onCheckForUpdatesNow: () -> Unit,
    onDownloadAndInstallUpdate: (GitHubReleaseInfo) -> Unit = {},
    onCancelUpdateDownload: () -> Unit = {},
    onInstallReadyUpdate: () -> Unit = {},
    onAutoCheckUpdatesChange: (Boolean) -> Unit,
    isBackupBusy: Boolean = false,
    onExportOfflineBackup: (Uri) -> Unit = {},
    onImportOfflineBackup: (Uri) -> Unit = {},
    onTriggerBackgroundAutoScan: () -> Unit = {},
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    var repoInput by remember { mutableStateOf(settings.githubRepoSlug) }
    var advancedExpanded by remember { mutableStateOf(false) }
    LaunchedEffect(settings.githubRepoSlug) {
        repoInput = settings.githubRepoSlug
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

    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { destUri ->
        if (destUri != null) onExportOfflineBackup(destUri)
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { srcUri ->
        if (srcUri != null) onImportOfflineBackup(srcUri)
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("settings_screen_list"),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("settings_back_button")
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cd_back))
                }
                Text("Settings", style = MaterialTheme.typography.headlineMedium)
            }
        }

        // 1. Photo Library (Clean everyday controls)
        item {
            SettingsSectionCard(title = "Photo Library", icon = Icons.Filled.PhotoLibrary) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "$indexedPhotoCount of $totalPhotoCount photos ready",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "New photos are added automatically",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    FilledTonalButton(
                        onClick = onSyncNow,
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.testTag("settings_sync_button")
                    ) {
                        Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Scan New")
                    }
                }

                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 12.dp),
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Organize only while charging", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "Save battery during large library scans",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = settings.chargingOnlyIndexing,
                        onCheckedChange = onChargingOnlyChange,
                        modifier = Modifier.testTag("charging_only_switch")
                    )
                }

                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 12.dp),
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Background auto-scan", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "Auto-scans new photos while charging or screen off. Set battery to Unrestricted for 35k+ libraries.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(
                            onClick = onTriggerBackgroundAutoScan,
                            modifier = Modifier.testTag("settings_queue_bg_scan_button")
                        ) {
                            Text("Queue")
                        }
                        TextButton(
                            onClick = { PermissionManager.openBatteryOptimizationSettings(context) },
                            modifier = Modifier.testTag("settings_battery_optimization_button")
                        ) {
                            Text("Battery")
                        }
                    }
                }

                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 12.dp),
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Extra folders", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = if (settings.customFolderUris.isEmpty()) {
                                "Add WhatsApp, Telegram, or Downloads"
                            } else {
                                "${settings.customFolderUris.size} folder(s) included"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    TextButton(onClick = { folderPickerLauncher.launch(null) }) {
                        Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Add")
                    }
                }

                if (settings.customFolderUris.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        settings.customFolderUris.forEach { uriStr ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = Uri.decode(uriStr).substringAfterLast(':'),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(onClick = { onRemoveCustomFolder(uriStr) }) {
                                    Icon(
                                        Icons.Filled.DeleteOutline,
                                        contentDescription = "Remove folder",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 2. Offline Backup & Restore (Face Names, Shortcuts, Favorites, Private Vault)
        item {
            SettingsSectionCard(title = "Backup & Restore (Offline)", icon = Icons.Filled.Backup) {
                Text(
                    text = "Save all your Face Names (e.g. family & spouse names), 1-tap Search Shortcuts, Favorites, and Private Vault list into one offline file. Restore anytime even on a new phone.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    FilledTonalButton(
                        onClick = {
                            val stamp = java.text.SimpleDateFormat("yyyyMMdd", Locale.US).format(java.util.Date())
                            exportBackupLauncher.launch("SmartPhotoFinder_Backup_$stamp.json")
                        },
                        enabled = !isBackupBusy,
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("settings_export_backup_button")
                    ) {
                        if (isBackupBusy) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Filled.Backup, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                        Spacer(Modifier.width(6.dp))
                        Text("Export")
                    }
                    OutlinedButton(
                        onClick = { importBackupLauncher.launch(arrayOf("application/json", "*/*")) },
                        enabled = !isBackupBusy,
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("settings_import_backup_button")
                    ) {
                        Icon(Icons.Filled.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Restore")
                    }
                }
            }
        }

        // 3. Appearance
        item {
            SettingsSectionCard(title = "Appearance") {
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    ThemeMode.entries.forEachIndexed { idx, mode ->
                        SegmentedButton(
                            selected = settings.themeMode == mode,
                            onClick = { onThemeModeChange(mode) },
                            shape = SegmentedButtonDefaults.itemShape(idx, ThemeMode.entries.size)
                        ) {
                            Text(mode.label)
                        }
                    }
                }
            }
        }

        // 3. App Updates (Clean consumer experience with direct in-app download)
        item {
            SettingsSectionCard(title = "Updates", icon = Icons.Filled.SystemUpdateAlt) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "Version ${BuildConfig.VERSION_NAME}",
                            style = MaterialTheme.typography.titleMedium
                        )
                        val statusText = when (updateState) {
                            is UpdateCheckState.UpToDate -> "You’re on the latest version"
                            is UpdateCheckState.Checking -> "Checking for updates…"
                            is UpdateCheckState.UpdateAvailable -> "${updateState.release.tagName} is ready"
                            is UpdateCheckState.Error -> updateState.message
                            else -> "Tap to check for new versions"
                        }
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (updateState is UpdateCheckState.Error) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                    FilledTonalButton(
                        onClick = {
                            if (settings.githubRepoSlug.isNotBlank()) {
                                onCheckForUpdatesNow()
                            } else {
                                advancedExpanded = true
                                onShowMessage("Set an update source in Advanced below")
                            }
                        },
                        enabled = updateState !is UpdateCheckState.Checking,
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.testTag("settings_check_updates_now_button")
                    ) {
                        if (updateState is UpdateCheckState.Checking) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Text("Check")
                        }
                    }
                }

                if (updateState is UpdateCheckState.UpdateAvailable) {
                    val rel = updateState.release
                    val dlState = updateDownloadState
                    val isDownloadingThis = dlState is UpdateDownloadState.Downloading && dlState.tagName == rel.tagName
                    val isVerifyingThis = dlState is UpdateDownloadState.Verifying && dlState.tagName == rel.tagName
                    val isPermReqThis = dlState is UpdateDownloadState.PermissionRequired && dlState.tagName == rel.tagName
                    val isReadyThis = dlState is UpdateDownloadState.ReadyToInstall && dlState.tagName == rel.tagName
                    val errThis = (dlState as? UpdateDownloadState.Error)?.takeIf { it.tagName == rel.tagName }

                    Spacer(Modifier.height(12.dp))
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Update ${rel.tagName}",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                if (rel.apkSizeBytes > 0L) {
                                    Text(
                                        text = FormatUtils.formatBytes(rel.apkSizeBytes),
                                        style = MonoMetricStyle,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                                    )
                                }
                            }
                            if (rel.signingCompatibility == SigningCompatibility.MISMATCH) {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = stringResource(R.string.signing_mismatch_body),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                            when {
                                isDownloadingThis -> {
                                    val pct = if (dlState.progress >= 0f) (dlState.progress * 100f).toInt().coerceIn(0, 100) else -1
                                    val dlText = FormatUtils.formatBytes(dlState.downloadedBytes)
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = if (pct >= 0) "Downloading $pct%" else "Downloading $dlText…",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                        TextButton(
                                            onClick = onCancelUpdateDownload,
                                            modifier = Modifier.testTag("settings_cancel_download_button")
                                        ) {
                                            Text("Cancel")
                                        }
                                    }
                                    if (dlState.progress >= 0f) {
                                        LinearProgressIndicator(
                                            progress = { dlState.progress },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(5.dp)
                                                .clip(RoundedCornerShape(999.dp))
                                        )
                                    } else {
                                        LinearProgressIndicator(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(5.dp)
                                                .clip(RoundedCornerShape(999.dp))
                                        )
                                    }
                                }
                                isVerifyingThis -> {
                                    Text(
                                        text = "Preparing update…",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    LinearProgressIndicator(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(5.dp)
                                            .clip(RoundedCornerShape(999.dp))
                                    )
                                }
                                isPermReqThis -> {
                                    Button(
                                        onClick = onInstallReadyUpdate,
                                        shape = RoundedCornerShape(999.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("settings_allow_install_button")
                                    ) {
                                        Text("Allow App Installs & Update")
                                    }
                                }
                                isReadyThis -> {
                                    Button(
                                        onClick = onInstallReadyUpdate,
                                        shape = RoundedCornerShape(999.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("settings_install_update_button")
                                    ) {
                                        Text("Install ${rel.tagName}")
                                    }
                                }
                                else -> {
                                    if (errThis != null) {
                                        Text(
                                            text = errThis.message,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.error
                                        )
                                        Spacer(Modifier.height(6.dp))
                                    }
                                    Button(
                                        onClick = { onDownloadAndInstallUpdate(rel) },
                                        shape = RoundedCornerShape(999.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("settings_download_update_button")
                                    ) {
                                        Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(if (errThis != null) "Retry Download" else "Download & Install")
                                    }
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 12.dp),
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Check automatically", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "Notify when a newer version is available",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = settings.autoCheckUpdates,
                        onCheckedChange = onAutoCheckUpdatesChange,
                        modifier = Modifier.testTag("auto_check_updates_switch")
                    )
                }
            }
        }

        // 4. Privacy Assurance (Simple, calm)
        item {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Shield,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.size(22.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text("100% Private & Offline", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "Face recognition, text search, and photo editing run completely on your phone.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // 5. Advanced (Collapsible — keeps every power-user & technical setting neatly tucked away)
        item {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .clickable { advancedExpanded = !advancedExpanded }
                            .testTag("settings_advanced_toggle"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Tune,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                            Text("Advanced", style = MaterialTheme.typography.titleMedium)
                        }
                        Icon(
                            imageVector = if (advancedExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                            contentDescription = if (advancedExpanded) "Hide advanced" else "Show advanced",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    AnimatedVisibility(visible = advancedExpanded) {
                        Column(
                            modifier = Modifier.padding(bottom = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))

                            // Face Match Strictness
                            Column {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Face match strictness", style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        text = String.format(Locale.US, "%.2f", settings.faceMatchThreshold),
                                        style = MonoMetricStyle,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                Slider(
                                    value = settings.faceMatchThreshold.coerceIn(0.38f, 0.76f),
                                    onValueChange = onFaceThresholdChange,
                                    valueRange = 0.38f..0.76f,
                                    modifier = Modifier.testTag("face_threshold_slider")
                                )
                                Text(
                                    text = "Default 0.50 is calibrated for MobileFaceNet 192-D AI. Lower (0.42–0.48) finds tougher angles & lighting; higher (0.55–0.65) is stricter.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(Modifier.height(8.dp))
                                OutlinedButton(
                                    onClick = onReclusterFaces,
                                    enabled = !isReclusteringFaces,
                                    shape = RoundedCornerShape(999.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("settings_regroup_faces_button")
                                ) {
                                    if (isReclusteringFaces) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 2.dp
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text("Re-grouping Faces…")
                                    } else {
                                        Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Re-group Faces Now (~1s)")
                                    }
                                }
                                Spacer(Modifier.height(6.dp))
                                FilledTonalButton(
                                    onClick = onDeepRescanFaces,
                                    enabled = !isReclusteringFaces,
                                    shape = RoundedCornerShape(999.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("settings_deep_face_rescan_button")
                                ) {
                                    Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Deep AI Face Re-Scan (keeps names & OCR)")
                                }
                            }

                            // Re-scan & Cache
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                FilledTonalButton(
                                    onClick = onFullReindex,
                                    shape = RoundedCornerShape(999.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("settings_reindex_button")
                                ) {
                                    Text("Re-Scan All")
                                }
                                OutlinedButton(
                                    onClick = onClearCaches,
                                    shape = RoundedCornerShape(999.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("settings_clear_cache_button")
                                ) {
                                    Icon(Icons.Filled.CleaningServices, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Clear Cache")
                                }
                            }

                            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))

                            // Update source (GitHub repo)
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Update source", style = MaterialTheme.typography.titleSmall)
                                OutlinedTextField(
                                    value = repoInput,
                                    onValueChange = { repoInput = it },
                                    label = { Text("GitHub Repository") },
                                    placeholder = { Text("username/smartphoto-finder") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("settings_github_repo_input")
                                )
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    FilledTonalButton(
                                        onClick = { onSaveGitHubRepoAndCheck(repoInput) },
                                        enabled = updateState !is UpdateCheckState.Checking,
                                        shape = RoundedCornerShape(999.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("settings_save_check_update_button")
                                    ) {
                                        Text(stringResource(R.string.action_save_and_check))
                                    }
                                    if (settings.githubRepoSlug.isNotBlank()) {
                                        OutlinedButton(
                                            onClick = {
                                                val url = "https://github.com/${settings.githubRepoSlug}/releases"
                                                if (!MediaActionHelper.openVerifiedGitHubUrl(context, url)) {
                                                    onShowMessage("No browser found")
                                                }
                                            },
                                            shape = RoundedCornerShape(999.dp),
                                            modifier = Modifier.testTag("settings_open_releases_page_button")
                                        ) {
                                            Icon(Icons.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(15.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Releases")
                                        }
                                    }
                                }
                                if (updateState is UpdateCheckState.UpdateAvailable) {
                                    OutlinedButton(
                                        onClick = {
                                            MediaActionHelper.copyTextToClipboard(
                                                context,
                                                "Update APK URL",
                                                updateState.release.preferredDownloadUrl
                                            )
                                            onShowMessage("Download link copied")
                                        },
                                        shape = RoundedCornerShape(999.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("settings_copy_apk_url_button")
                                    ) {
                                        Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Copy APK link")
                                    }
                                }
                            }

                            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))

                            // Permissions & Build Info
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("Permissions & App Info", style = MaterialTheme.typography.titleSmall)
                                PermissionStatusRow(
                                    "Photos",
                                    when (permissions.photoAccess) {
                                        PhotoAccessLevel.FULL -> "Allowed"
                                        PhotoAccessLevel.LIMITED -> "Selected only"
                                        PhotoAccessLevel.NONE -> "Not allowed"
                                    },
                                    granted = permissions.photoAccess == PhotoAccessLevel.FULL
                                )
                                PermissionStatusRow("Location", if (permissions.hasCoarseLocation) "Allowed" else "Off", permissions.hasCoarseLocation)
                                PermissionStatusRow("Contacts", if (permissions.hasContacts) "Allowed" else "Off", permissions.hasContacts)
                                PermissionStatusRow("Camera", if (permissions.hasCamera) "Allowed" else "Off", permissions.hasCamera)
                                PermissionStatusRow(
                                    "Build",
                                    "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                                    granted = true
                                )
                                PermissionStatusRow(
                                    "Face engine",
                                    faceEngineDiagnostics.ifBlank {
                                        if (isUsingTfliteMobileFaceNet) "MobileFaceNet 192-D AI (Active)" else "Standard"
                                    },
                                    granted = isUsingTfliteMobileFaceNet
                                )
                                if (!installedSigningCertSha256.isNullOrBlank()) {
                                    PermissionStatusRow(
                                        "Signature",
                                        AppSigningInfoHelper.formatShortFingerprint(installedSigningCertSha256),
                                        granted = true
                                    )
                                }
                                Spacer(Modifier.height(6.dp))
                                OutlinedButton(
                                    onClick = { PermissionManager.openAppSettings(context) },
                                    shape = RoundedCornerShape(999.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("settings_open_app_settings_button")
                                ) {
                                    Text("Manage Android Permissions")
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    content: @Composable () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (icon != null) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(12.dp))
            content()
        }
    }
}

@Composable
private fun PermissionStatusRow(label: String, status: String, granted: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            text = status,
            style = MonoMetricStyle,
            color = if (granted) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

package com.example.presentation.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SystemUpdateAlt
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import com.example.presentation.components.PrivacyAssuranceChip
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
    installedSigningCertSha256: String?,
    updateState: UpdateCheckState,
    updateDownloadState: UpdateDownloadState = UpdateDownloadState.Idle,
    onBack: () -> Unit,
    onSyncNow: () -> Unit,
    onFullReindex: () -> Unit,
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
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    var repoInput by remember { mutableStateOf(settings.githubRepoSlug) }
    var installHelpExpanded by remember { mutableStateOf(false) }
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

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("settings_screen_list"),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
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
                Text("Settings & Storage", style = MaterialTheme.typography.headlineSmall)
            }
        }

        item {
            PrivacyAssuranceChip()
        }

        // Index Status & AI Engine Card
        item {
            SettingsCard(title = "Offline AI Index & Storage", icon = Icons.Filled.Memory) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text("Indexed Photos", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            text = "$indexedPhotoCount / $totalPhotoCount",
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text("Face Recognition Engine", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            text = if (isUsingTfliteMobileFaceNet) "MobileFaceNet Neural AI" else "ML Kit Fallback",
                            style = MonoMetricStyle,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    }
                }
                if (!isUsingTfliteMobileFaceNet) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Offline MobileFaceNet model not found; using fallback detector.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = onSyncNow,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("settings_sync_button")
                    ) {
                        Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Delta Sync")
                    }
                    FilledTonalButton(
                        onClick = onFullReindex,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("settings_reindex_button")
                    ) {
                        Text("Full Re-Index")
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onClearCaches,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_clear_cache_button")
                ) {
                    Icon(Icons.Filled.CleaningServices, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Clear OCR, Face & Location Cache")
                }
            }
        }

        // GitHub Releases App Updates Card
        item {
            SettingsCard(title = "App Updates (GitHub Releases)", icon = Icons.Filled.SystemUpdateAlt) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Installed Version", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        text = "v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})",
                        style = MonoMetricStyle,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Installed Signing Key", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        text = AppSigningInfoHelper.formatShortFingerprint(installedSigningCertSha256),
                        style = MonoMetricStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (BuildConfig.DEFAULT_GITHUB_REPO.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Auto-configured from GitHub build (${BuildConfig.DEFAULT_GITHUB_REPO})",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                }
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = repoInput,
                    onValueChange = { repoInput = it },
                    label = { Text("Public GitHub Repository") },
                    placeholder = { Text("username/smartphoto-finder") },
                    supportingText = {
                        Text("Auto-detected on GitHub builds, or paste owner/repo. Photos stay 100% offline.")
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_github_repo_input")
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Button(
                        onClick = { onSaveGitHubRepoAndCheck(repoInput) },
                        enabled = updateState !is UpdateCheckState.Checking,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("settings_save_check_update_button")
                    ) {
                        if (updateState is UpdateCheckState.Checking) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Checking…")
                        } else {
                            Text(stringResource(R.string.action_save_and_check))
                        }
                    }
                    if (settings.githubRepoSlug.isNotBlank()) {
                        FilledTonalButton(
                            onClick = onCheckForUpdatesNow,
                            enabled = updateState !is UpdateCheckState.Checking,
                            modifier = Modifier.testTag("settings_check_updates_now_button")
                        ) {
                            Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Check")
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                when (updateState) {
                    is UpdateCheckState.UpdateAvailable -> {
                        val rel = updateState.release
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = rel.releaseName,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = rel.tagName,
                                        style = MonoMetricStyle,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                if (!rel.apkFileName.isNullOrBlank()) {
                                    Spacer(Modifier.height(4.dp))
                                    val sizeLabel = if (rel.apkSizeBytes > 0L) {
                                        " • ${FormatUtils.formatBytes(rel.apkSizeBytes)}"
                                    } else {
                                        ""
                                    }
                                    Text(
                                        text = "APK: ${rel.apkFileName}$sizeLabel",
                                        style = MonoMetricStyle,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = rel.preferredDownloadUrl,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (rel.releaseNotes.isNotBlank()) {
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        text = rel.releaseNotes,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        maxLines = 5,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (rel.signingCompatibility == SigningCompatibility.COMPATIBLE) {
                                    Spacer(Modifier.height(8.dp))
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.85f),
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.45f)),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("settings_signing_compatible_badge")
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.VerifiedUser,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.tertiary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = stringResource(R.string.signing_compatible_badge),
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = MaterialTheme.colorScheme.onTertiaryContainer
                                                )
                                                if (rel.signingCertSha256.isNotBlank()) {
                                                    Text(
                                                        text = "Release Key: ${AppSigningInfoHelper.formatShortFingerprint(rel.signingCertSha256)}",
                                                        style = MonoMetricStyle,
                                                        color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.8f)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                } else if (rel.signingCompatibility == SigningCompatibility.MISMATCH) {
                                    Spacer(Modifier.height(8.dp))
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.9f),
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.55f)),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("settings_signing_mismatch_banner")
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.Top,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.WarningAmber,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.error,
                                                modifier = Modifier
                                                    .padding(top = 2.dp)
                                                    .size(18.dp)
                                            )
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = stringResource(R.string.signing_mismatch_title),
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = MaterialTheme.colorScheme.onErrorContainer
                                                )
                                                Spacer(Modifier.height(2.dp))
                                                Text(
                                                    text = stringResource(R.string.signing_mismatch_body),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onErrorContainer
                                                )
                                                if (rel.signingCertSha256.isNotBlank()) {
                                                    Spacer(Modifier.height(4.dp))
                                                    Text(
                                                        text = "New Unified Key: ${AppSigningInfoHelper.formatShortFingerprint(rel.signingCertSha256)}",
                                                        style = MonoMetricStyle,
                                                        color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.85f)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                                Spacer(Modifier.height(10.dp))
                                val dlState = updateDownloadState
                                val isDownloadingThis = dlState is UpdateDownloadState.Downloading && dlState.tagName == rel.tagName
                                val isVerifyingThis = dlState is UpdateDownloadState.Verifying && dlState.tagName == rel.tagName
                                val isPermReqThis = dlState is UpdateDownloadState.PermissionRequired && dlState.tagName == rel.tagName
                                val isReadyThis = dlState is UpdateDownloadState.ReadyToInstall && dlState.tagName == rel.tagName
                                val errThis = (dlState as? UpdateDownloadState.Error)?.takeIf { it.tagName == rel.tagName }

                                when {
                                    isDownloadingThis -> {
                                        val d = dlState as UpdateDownloadState.Downloading
                                        val pct = if (d.progress >= 0f) (d.progress * 100f).toInt().coerceIn(0, 100) else -1
                                        val dlText = FormatUtils.formatBytes(d.downloadedBytes)
                                        val totalText = if (d.totalBytes > 0L) FormatUtils.formatBytes(d.totalBytes) else ""
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = if (pct >= 0) "Downloading $pct% ($dlText / $totalText)" else "Downloading $dlText…",
                                                style = MonoMetricStyle,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer
                                            )
                                            TextButton(
                                                onClick = onCancelUpdateDownload,
                                                modifier = Modifier.testTag("settings_cancel_download_button")
                                            ) {
                                                Text("Cancel")
                                            }
                                        }
                                        if (d.progress >= 0f) {
                                            androidx.compose.material3.LinearProgressIndicator(
                                                progress = { d.progress },
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(6.dp)
                                            )
                                        } else {
                                            androidx.compose.material3.LinearProgressIndicator(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(6.dp)
                                            )
                                        }
                                    }
                                    isVerifyingThis -> {
                                        Text(
                                            text = "Verifying APK package integrity…",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                        Spacer(Modifier.height(6.dp))
                                        androidx.compose.material3.LinearProgressIndicator(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(6.dp)
                                        )
                                    }
                                    isPermReqThis -> {
                                        Text(
                                            text = "APK downloaded! Allow 'Install unknown apps' once to finish updating.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                        Spacer(Modifier.height(8.dp))
                                        Button(
                                            onClick = onInstallReadyUpdate,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("settings_allow_install_button")
                                        ) {
                                            Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Allow Unknown Apps & Install")
                                        }
                                    }
                                    isReadyThis -> {
                                        Button(
                                            onClick = onInstallReadyUpdate,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("settings_install_update_button")
                                        ) {
                                            Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Install Update (${rel.tagName})")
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
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("settings_download_update_button")
                                        ) {
                                            Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text(
                                                if (errThis != null) "Retry In-App Download (${rel.tagName})"
                                                else "Download & Install (${rel.tagName})"
                                            )
                                        }
                                    }
                                }
                                Spacer(Modifier.height(6.dp))
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            MediaActionHelper.copyTextToClipboard(
                                                context,
                                                "GitHub APK URL",
                                                rel.preferredDownloadUrl
                                            )
                                            onShowMessage("APK download link copied")
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("settings_copy_apk_url_button")
                                    ) {
                                        Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Copy Link")
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            val opened = MediaActionHelper.openVerifiedGitHubUrl(
                                                context,
                                                rel.allReleasesUrl.ifBlank { rel.releasePageUrl }
                                            )
                                            if (!opened) {
                                                onShowMessage("No browser found to open GitHub Releases")
                                            }
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("settings_all_releases_button")
                                    ) {
                                        Icon(Icons.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("All Releases")
                                    }
                                }
                            }
                        }
                    }
                    is UpdateCheckState.UpToDate -> {
                        Text(
                            text = "Up to date — latest GitHub release is ${updateState.latestVersion}.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                        val rel = updateState.release
                        if (rel != null) {
                            if (rel.signingCompatibility == SigningCompatibility.COMPATIBLE) {
                                Spacer(Modifier.height(4.dp))
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.VerifiedUser,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.tertiary,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Text(
                                        text = "Unified signing key matched (${AppSigningInfoHelper.formatShortFingerprint(rel.signingCertSha256)})",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.tertiary
                                    )
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "APK Location: ${rel.preferredDownloadUrl}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(8.dp))
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        MediaActionHelper.copyTextToClipboard(
                                            context,
                                            "GitHub APK URL",
                                            rel.preferredDownloadUrl
                                        )
                                        onShowMessage("APK download link copied")
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Copy APK Link")
                                }
                                OutlinedButton(
                                    onClick = {
                                        val opened = MediaActionHelper.openVerifiedGitHubUrl(
                                            context,
                                            rel.allReleasesUrl.ifBlank { rel.releasePageUrl }
                                        )
                                        if (!opened) {
                                            onShowMessage("No browser found to open GitHub Releases")
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Releases")
                                }
                            }
                        }
                    }
                    is UpdateCheckState.Error -> {
                        Text(
                            text = updateState.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                        if (settings.githubRepoSlug.isNotBlank()) {
                            val releasesUrl = "https://github.com/${settings.githubRepoSlug}/releases/latest"
                            Spacer(Modifier.height(8.dp))
                            OutlinedButton(
                                onClick = {
                                    val opened = MediaActionHelper.openVerifiedGitHubUrl(context, releasesUrl)
                                    if (!opened) {
                                        onShowMessage("No browser found to open GitHub Releases")
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("settings_error_open_releases_button")
                            ) {
                                Icon(Icons.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Open Latest Release on GitHub")
                            }
                        }
                    }
                    else -> {
                        Text(
                            text = "Every push to main or master on GitHub automatically builds and publishes the next v1.0.X APK release.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (settings.githubRepoSlug.isNotBlank()) {
                            val releasesUrl = "https://github.com/${settings.githubRepoSlug}/releases"
                            Spacer(Modifier.height(8.dp))
                            OutlinedButton(
                                onClick = {
                                    val opened = MediaActionHelper.openVerifiedGitHubUrl(context, releasesUrl)
                                    if (!opened) {
                                        onShowMessage("No browser found to open GitHub Releases")
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("settings_open_releases_page_button")
                            ) {
                                Icon(Icons.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Open GitHub Releases Page")
                            }
                        }
                    }
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.outline)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable { installHelpExpanded = !installHelpExpanded }
                        .testTag("settings_install_help_toggle"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.HelpOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = stringResource(R.string.install_help_title),
                            style = MaterialTheme.typography.titleSmall
                        )
                    }
                    Icon(
                        imageVector = if (installHelpExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        contentDescription = if (installHelpExpanded) "Hide install help" else "Show install help",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                AnimatedVisibility(visible = installHelpExpanded) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "1. Upgrading from an older temporary-key GitHub build (one-time): Uninstall the old app once, then install the new APK. All future GitHub Releases and AI Studio APKs use one locked signing key and will update directly without uninstalling.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "2. Google Play Protect warning: Tap \"More details\" → \"Install anyway\" when installing self-distributed GitHub APKs.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "3. Storage & version check: Keep at least 150 MB free and confirm the downloaded release is newer than v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE}).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.outline)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Auto-Check on App Launch", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "Quietly check GitHub Releases once when opening the app",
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

        // Face Match Sensitivity + Charging-Only Toggle
        item {
            SettingsCard(title = "AI Matching & Background Policy", icon = Icons.Filled.BatteryChargingFull) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Face Match Cosine Threshold", style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = String.format(Locale.US, "%.2f", settings.faceMatchThreshold),
                        style = MonoMetricStyle,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Slider(
                    value = settings.faceMatchThreshold.coerceIn(0.45f, 0.85f),
                    onValueChange = onFaceThresholdChange,
                    valueRange = 0.45f..0.85f,
                    modifier = Modifier.testTag("face_threshold_slider")
                )
                Text(
                    text = "Higher = stricter face identity match; lower = find more angles and lighting variations. Default 0.62 works best for MobileFaceNet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.outline)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Charging-Only Indexing", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "Only run heavy background scans while plugged in",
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
            }
        }

        // Theme Mode
        item {
            SettingsCard(title = "Appearance", icon = Icons.Filled.Settings) {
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

        // Custom Folders (SAF)
        item {
            SettingsCard(title = "Custom Folders (SAF)", icon = Icons.Filled.FolderOpen) {
                if (settings.customFolderUris.isEmpty()) {
                    Text(
                        text = "No extra folders linked. Add WhatsApp, Telegram, or Downloads folders using Android's folder picker.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        settings.customFolderUris.forEach { uriStr ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = Uri.decode(uriStr).substringAfterLast(':'),
                                    style = MonoMetricStyle,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(onClick = { onRemoveCustomFolder(uriStr) }) {
                                    Icon(Icons.Filled.DeleteOutline, contentDescription = "Remove custom folder")
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                FilledTonalButton(
                    onClick = { folderPickerLauncher.launch(null) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Add Custom Folder")
                }
            }
        }

        // Permissions Status Panel
        item {
            SettingsCard(title = "Device & Permissions Status (API ${permissions.apiLevel})", icon = Icons.Filled.Security) {
                PermissionStatusRow("Package ID", context.packageName, granted = true)
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outline)
                PermissionStatusRow(
                    "Photos Library",
                    when (permissions.photoAccess) {
                        PhotoAccessLevel.FULL -> "Full Access"
                        PhotoAccessLevel.LIMITED -> "Selected Only"
                        PhotoAccessLevel.NONE -> "Not Granted"
                    },
                    granted = permissions.photoAccess == PhotoAccessLevel.FULL
                )
                PermissionStatusRow("Media EXIF Location", if (permissions.hasMediaLocation) "Granted" else "Not Granted", permissions.hasMediaLocation)
                PermissionStatusRow("Near Me Location", if (permissions.hasCoarseLocation) "Granted" else "Not Granted", permissions.hasCoarseLocation)
                PermissionStatusRow("Phone Contacts", if (permissions.hasContacts) "Granted" else "Not Granted", permissions.hasContacts)
                PermissionStatusRow("Camera Lookup", if (permissions.hasCamera) "Granted" else "Not Granted", permissions.hasCamera)
                PermissionStatusRow("Notifications", if (permissions.hasNotifications) "Granted" else "Not Granted", permissions.hasNotifications)

                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = { PermissionManager.openAppSettings(context) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_open_app_settings_button")
                ) {
                    Text(stringResource(R.string.action_open_settings))
                }
            }
        }
    }
}

@Composable
private fun SettingsCard(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    content: @Composable () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                Text(title, style = MaterialTheme.typography.titleMedium)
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
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Text(
            text = status,
            style = MonoMetricStyle,
            color = if (granted) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.secondary
        )
    }
}

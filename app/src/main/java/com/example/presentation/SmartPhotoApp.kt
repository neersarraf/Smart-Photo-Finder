package com.example.presentation

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesomeMotion
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.outlined.AutoAwesomeMotion
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Face
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.domain.model.AppSettings
import com.example.domain.model.UpdateCheckState
import com.example.presentation.navigation.AutoAlbumsRoute
import com.example.presentation.navigation.CameraSearchRoute
import com.example.presentation.navigation.CollageMakerRoute
import com.example.presentation.navigation.DocumentsRoute
import com.example.presentation.navigation.HomeSearchRoute
import com.example.presentation.navigation.OnboardingRoute
import com.example.presentation.navigation.PeopleRoute
import com.example.presentation.navigation.PhotoDetailRoute
import com.example.presentation.navigation.PhotoStudioRoute
import com.example.presentation.navigation.PlacesRoute
import com.example.presentation.navigation.SettingsRoute
import com.example.presentation.navigation.SlideshowMakerRoute
import com.example.presentation.components.PickFaceToSearchDialog
import com.example.presentation.screens.AdvancedFilterBottomSheet
import com.example.presentation.screens.AutoAlbumsScreen
import com.example.presentation.screens.CameraSearchScreen
import com.example.presentation.screens.CollageMakerScreen
import com.example.presentation.screens.DocumentsHubScreen
import com.example.presentation.screens.HomeSearchScreen
import com.example.presentation.screens.OnboardingScreen
import com.example.presentation.screens.PeopleScreen
import com.example.presentation.screens.PhotoDetailScreen
import com.example.presentation.screens.PhotoStudioScreen
import com.example.presentation.screens.PlacesHubScreen
import com.example.presentation.screens.SettingsScreen
import com.example.presentation.screens.SlideshowMakerScreen
import com.example.presentation.viewmodel.SmartPhotoViewModel
import com.example.ui.theme.GlassBorderDark
import com.example.ui.theme.GlassSurfaceDark
import com.example.ui.theme.SmartPhotoFinderTheme

private data class TopLevelTab(
    val route: Any,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

private val TopLevelTabs = listOf(
    TopLevelTab(HomeSearchRoute, "Photos", Icons.Filled.PhotoLibrary, Icons.Outlined.PhotoLibrary, "nav_tab_search"),
    TopLevelTab(AutoAlbumsRoute, "Albums", Icons.Filled.AutoAwesomeMotion, Icons.Outlined.AutoAwesomeMotion, "nav_tab_albums"),
    TopLevelTab(PeopleRoute, "People", Icons.Filled.Face, Icons.Outlined.Face, "nav_tab_people"),
    TopLevelTab(DocumentsRoute, "Docs", Icons.Filled.Description, Icons.Outlined.Description, "nav_tab_documents"),
    TopLevelTab(PlacesRoute, "Places", Icons.Filled.LocationOn, Icons.Outlined.LocationOn, "nav_tab_places")
)

@Composable
fun SmartPhotoApp(viewModel: SmartPhotoViewModel = viewModel()) {
    val loadedSettings by viewModel.settingsState.collectAsStateWithLifecycle()
    val isUsingTfliteMobileFaceNet by viewModel.isUsingTfliteMobileFaceNet.collectAsStateWithLifecycle()
    val installedSigningCertSha256 by viewModel.installedSigningCertSha256.collectAsStateWithLifecycle()

    if (loadedSettings == null) {
        // Hold ~5–15ms until DataStore delivers real persisted preferences so NavHost
        // starts directly on the true destination with zero mid-frame graph recreation.
        SmartPhotoFinderTheme {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
            )
        }
        return
    }

    SmartPhotoLoadedContent(
        settings = loadedSettings!!,
        isUsingTfliteMobileFaceNet = isUsingTfliteMobileFaceNet,
        installedSigningCertSha256 = installedSigningCertSha256,
        viewModel = viewModel
    )
}

@Composable
private fun SmartPhotoLoadedContent(
    settings: AppSettings,
    isUsingTfliteMobileFaceNet: Boolean,
    installedSigningCertSha256: String?,
    viewModel: SmartPhotoViewModel
) {
    val permissions by viewModel.permissions.collectAsStateWithLifecycle()
    val indexingProgress by viewModel.indexingProgress.collectAsStateWithLifecycle()
    val totalPhotoCount by viewModel.totalPhotoCount.collectAsStateWithLifecycle()
    val indexedPhotoCount by viewModel.indexedPhotoCount.collectAsStateWithLifecycle()
    val faceIndexedPhotoCount by viewModel.faceIndexedPhotoCount.collectAsStateWithLifecycle()
    val criteria by viewModel.filterCriteria.collectAsStateWithLifecycle()
    val draftCriteria by viewModel.draftCriteria.collectAsStateWithLifecycle()
    val draftMatchCount by viewModel.draftMatchCount.collectAsStateWithLifecycle()
    val filteredPhotos by viewModel.filteredPhotos.collectAsStateWithLifecycle()
    val filteredMatchCount by viewModel.filteredMatchCount.collectAsStateWithLifecycle()
    val categoryCounts by viewModel.categoryCounts.collectAsStateWithLifecycle()
    val folders by viewModel.folders.collectAsStateWithLifecycle()
    val places by viewModel.places.collectAsStateWithLifecycle()
    val placesByCountry by viewModel.placesByCountry.collectAsStateWithLifecycle()
    val faceClusters by viewModel.faceClusters.collectAsStateWithLifecycle()
    val visiblePeopleCount = remember(faceClusters) { faceClusters.count { !it.isHidden } }
    val showHiddenClusters by viewModel.showHiddenClusters.collectAsStateWithLifecycle()
    val borderlineCandidates by viewModel.borderlineCandidates.collectAsStateWithLifecycle()
    val similarClusterSuggestions by viewModel.similarClusterSuggestions.collectAsStateWithLifecycle()
    val selectedIds by viewModel.selectedPhotoIds.collectAsStateWithLifecycle()
    val deviceContacts by viewModel.deviceContacts.collectAsStateWithLifecycle()
    val visualSearchBusy by viewModel.visualSearchBusy.collectAsStateWithLifecycle()
    val isReclusteringFaces by viewModel.isReclusteringFaces.collectAsStateWithLifecycle()
    val snackbarMessage by viewModel.snackbarMessage.collectAsStateWithLifecycle()
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()
    val updateDownloadState by viewModel.updateDownloadState.collectAsStateWithLifecycle()
    val recentSearches by viewModel.recentSearches.collectAsStateWithLifecycle()
    val topSceneTags by viewModel.topSceneTags.collectAsStateWithLifecycle()
    val pendingFacePickChoices by viewModel.pendingFacePickChoices.collectAsStateWithLifecycle()
    val isPersonVisualSearchActive by viewModel.isPersonVisualSearchActive.collectAsStateWithLifecycle()
    val activePersonSearchPreview by viewModel.activePersonSearchPreview.collectAsStateWithLifecycle()
    val activePersonSearchStrict by viewModel.activePersonSearchStrict.collectAsStateWithLifecycle()
    val lockedPhotoCount by viewModel.lockedPhotoCount.collectAsStateWithLifecycle()
    val isExportingPdf by viewModel.isExportingPdf.collectAsStateWithLifecycle()
    val isBackupBusy by viewModel.isBackupBusy.collectAsStateWithLifecycle()
    val isScanningBestShots by viewModel.isScanningBestShots.collectAsStateWithLifecycle()
    val bestShotReport by viewModel.bestShotReport.collectAsStateWithLifecycle()
    val savedSearchShortcuts by viewModel.savedSearchShortcuts.collectAsStateWithLifecycle()
    val timelineYears by viewModel.timelineYears.collectAsStateWithLifecycle()
    val selectedTimelineYear by viewModel.selectedTimelineYear.collectAsStateWithLifecycle()
    val selectedTimelineMonth by viewModel.selectedTimelineMonth.collectAsStateWithLifecycle()
    val cleanupSummary by viewModel.cleanupSummary.collectAsStateWithLifecycle()
    val autoAlbums by viewModel.autoAlbums.collectAsStateWithLifecycle()
    val onThisDayMemories by viewModel.onThisDayMemories.collectAsStateWithLifecycle()
    val peopleHighlightReels by viewModel.peopleHighlightReels.collectAsStateWithLifecycle()
    val isGeneratingAutoAlbums by viewModel.isGeneratingAutoAlbums.collectAsStateWithLifecycle()
    val slideshowPhotoUris by viewModel.slideshowPhotoUris.collectAsStateWithLifecycle()
    val slideshowConfig by viewModel.slideshowConfig.collectAsStateWithLifecycle()
    val audioAnalysis by viewModel.audioAnalysis.collectAsStateWithLifecycle()
    val isAnalyzingAudio by viewModel.isAnalyzingAudio.collectAsStateWithLifecycle()
    val slideshowExportState by viewModel.slideshowExportState.collectAsStateWithLifecycle()
    val onlineAudioQuery by viewModel.onlineAudioQuery.collectAsStateWithLifecycle()
    val onlineAudioResults by viewModel.onlineAudioResults.collectAsStateWithLifecycle()
    val isSearchingOnlineAudio by viewModel.isSearchingOnlineAudio.collectAsStateWithLifecycle()
    val onlineAudioError by viewModel.onlineAudioError.collectAsStateWithLifecycle()
    val mapPhotoClusters by viewModel.mapPhotoClusters.collectAsStateWithLifecycle()
    val collagePhotoUris by viewModel.collagePhotoUris.collectAsStateWithLifecycle()
    val collageConfig by viewModel.collageConfig.collectAsStateWithLifecycle()
    val collageExportState by viewModel.collageExportState.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    var showFilterSheet by remember { mutableStateOf(false) }

    LaunchedEffect(places.size) {
        viewModel.refreshMapPhotoClusters()
    }

    LaunchedEffect(snackbarMessage) {
        snackbarMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.consumeMessage()
        }
    }

    LaunchedEffect(settings.githubRepoSlug, settings.autoCheckUpdates) {
        viewModel.checkForUpdatesOnLaunchIfEnabled()
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refreshPermissions(autoSyncIfGranted = settings.onboardingCompleted)
        viewModel.resumePendingUpdateInstallIfPermitted()
    }

    SmartPhotoFinderTheme(themeMode = settings.themeMode) {
        val navController = rememberNavController()
        val backStackEntry by navController.currentBackStackEntryAsState()
        val currentDest = backStackEntry?.destination

        val showMainChrome = currentDest != null && (
            currentDest.hasRoute<HomeSearchRoute>() ||
                currentDest.hasRoute<AutoAlbumsRoute>() ||
                currentDest.hasRoute<PeopleRoute>() ||
                currentDest.hasRoute<DocumentsRoute>() ||
                currentDest.hasRoute<PlacesRoute>()
            )

        // Computed ONCE from real persisted DataStore value — never mutates NavHost graph
        val startDestination: Any = remember {
            if (settings.onboardingCompleted) HomeSearchRoute else OnboardingRoute
        }

        fun navigateToTab(route: Any) {
            if (route == HomeSearchRoute) {
                val popped = navController.popBackStack<HomeSearchRoute>(inclusive = false)
                if (!popped) {
                    navController.navigate(HomeSearchRoute) {
                        popUpTo(0) { inclusive = true }
                        launchSingleTop = true
                    }
                }
                return
            }
            navController.navigate(route) {
                popUpTo<HomeSearchRoute> {
                    saveState = true
                }
                launchSingleTop = true
                restoreState = true
            }
        }

        if (showFilterSheet) {
            AdvancedFilterBottomSheet(
                draft = draftCriteria,
                matchCount = draftMatchCount,
                folders = folders,
                places = places,
                faceClusters = faceClusters,
                onUpdateDraft = viewModel::updateDraft,
                onRequestNearMe = { viewModel.activateNearMeFilter() },
                onResetAll = viewModel::resetDraftFilters,
                onApply = {
                    viewModel.applyDraftFilters()
                    showFilterSheet = false
                },
                onDismiss = { showFilterSheet = false }
            )
        }

        if (pendingFacePickChoices.isNotEmpty()) {
            PickFaceToSearchDialog(
                faces = pendingFacePickChoices,
                onSelectFace = viewModel::selectFaceChoiceToSearch,
                onDismiss = viewModel::dismissFacePickChoices
            )
        }

        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useNavRail = maxWidth >= 600.dp

            Scaffold(
                snackbarHost = { SnackbarHost(snackbarHostState) },
                contentWindowInsets = WindowInsets.safeDrawing,
                containerColor = MaterialTheme.colorScheme.background,
                bottomBar = {
                    if (showMainChrome && !useNavRail) {
                        val isDarkSurface = MaterialTheme.colorScheme.background.red < 0.2f
                        androidx.compose.foundation.layout.Column {
                            HorizontalDivider(
                                thickness = 1.dp,
                                color = if (isDarkSurface) GlassBorderDark else MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
                            )
                            NavigationBar(
                                containerColor = if (isDarkSurface) GlassSurfaceDark else MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                                tonalElevation = 0.dp
                            ) {
                                TopLevelTabs.forEach { tab ->
                                    val selected = currentDest?.hasRoute(tab.route::class) == true
                                    NavigationBarItem(
                                        selected = selected,
                                        onClick = { navigateToTab(tab.route) },
                                        colors = NavigationBarItemDefaults.colors(
                                            selectedIconColor = MaterialTheme.colorScheme.primary,
                                            selectedTextColor = MaterialTheme.colorScheme.primary,
                                            indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = if (isDarkSurface) 0.22f else 0.14f),
                                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                        ),
                                        icon = {
                                            Icon(
                                                imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                                contentDescription = tab.label
                                            )
                                        },
                                        label = {
                                            Text(
                                                text = tab.label,
                                                style = MaterialTheme.typography.labelSmall
                                            )
                                        },
                                        modifier = Modifier.testTag(tab.testTag)
                                    )
                                }
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    if (showMainChrome && useNavRail) {
                        NavigationRail(containerColor = MaterialTheme.colorScheme.surface) {
                            TopLevelTabs.forEach { tab ->
                                val selected = currentDest?.hasRoute(tab.route::class) == true
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { navigateToTab(tab.route) },
                                    icon = {
                                        if (tab.route == PeopleRoute && visiblePeopleCount > 0) {
                                            BadgedBox(
                                                badge = {
                                                    Badge(containerColor = MaterialTheme.colorScheme.primary) {
                                                        Text(if (visiblePeopleCount > 99) "99+" else "$visiblePeopleCount")
                                                    }
                                                }
                                            ) {
                                                Icon(
                                                    imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                                    contentDescription = tab.label
                                                )
                                            }
                                        } else {
                                            Icon(
                                                imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                                contentDescription = tab.label
                                            )
                                        }
                                    },
                                    label = { Text(tab.label) },
                                    modifier = Modifier.testTag(tab.testTag)
                                )
                            }
                        }
                    }

                    Box(modifier = Modifier.weight(1f)) {
                        NavHost(
                            navController = navController,
                            startDestination = startDestination,
                            enterTransition = {
                                fadeIn(animationSpec = tween(210, easing = FastOutSlowInEasing)) +
                                    scaleIn(initialScale = 0.985f, animationSpec = tween(210, easing = FastOutSlowInEasing))
                            },
                            exitTransition = {
                                fadeOut(animationSpec = tween(160, easing = FastOutSlowInEasing))
                            },
                            popEnterTransition = {
                                fadeIn(animationSpec = tween(190, easing = FastOutSlowInEasing)) +
                                    scaleIn(initialScale = 0.99f, animationSpec = tween(190, easing = FastOutSlowInEasing))
                            },
                            popExitTransition = {
                                fadeOut(animationSpec = tween(150, easing = FastOutSlowInEasing))
                            }
                        ) {
                            composable<OnboardingRoute> {
                                OnboardingScreen(
                                    permissions = permissions,
                                    customFolderCount = settings.customFolderUris.size,
                                    onRefreshPermissions = { viewModel.refreshPermissions(autoSyncIfGranted = false) },
                                    onImportPickedPhotos = viewModel::importPickedPhotos,
                                    onAddCustomFolder = viewModel::addCustomFolder,
                                    onContinueToApp = {
                                        viewModel.completeOnboardingAndSync()
                                        navController.navigate(HomeSearchRoute) {
                                            popUpTo<OnboardingRoute> { inclusive = true }
                                        }
                                    }
                                )
                            }

                            composable<HomeSearchRoute> {
                                val availableUpdate = (updateState as? UpdateCheckState.UpdateAvailable)
                                    ?.release
                                    ?.takeIf { it.tagName != settings.dismissedUpdateTag }
                                HomeSearchScreen(
                                    photos = filteredPhotos,
                                    totalFilteredCount = filteredMatchCount,
                                    onLoadMorePhotos = viewModel::loadMorePhotos,
                                    totalPhotoCount = totalPhotoCount,
                                    faceClusters = faceClusters,
                                    borderlineCandidates = borderlineCandidates,
                                    criteria = criteria,
                                    indexingProgress = indexingProgress,
                                    permissions = permissions,
                                    selectedIds = selectedIds,
                                    onSearchQueryChange = viewModel::updateSearchQuery,
                                    onSubmitSearchQuery = viewModel::submitSearchQuery,
                                    onToggleQuickFilter = viewModel::toggleQuickFilter,
                                    onSortChange = viewModel::updateSort,
                                    onTogglePeopleMatchMode = viewModel::togglePeopleMatchMode,
                                    onToggleSmilingFilter = viewModel::toggleSmilingFilter,
                                    onToggleEyesOpenFilter = viewModel::toggleEyesOpenFilter,
                                    onToggleCloseUpFilter = viewModel::toggleCloseUpFilter,
                                    onClearPeopleFilter = viewModel::clearPeopleFilter,
                                    onClearAllFilters = viewModel::clearAllFilters,
                                    onClearVisualSearch = viewModel::clearVisualSearch,
                                    onOpenFilterSheet = {
                                        viewModel.openFilterSheet()
                                        showFilterSheet = true
                                    },
                                    onOpenCameraSearch = { navController.navigate(CameraSearchRoute) },
                                    onOpenSettings = { navController.navigate(SettingsRoute) },
                                    onPhotoClick = { id -> navController.navigate(PhotoDetailRoute(id)) },
                                    onToggleSelect = viewModel::togglePhotoSelection,
                                    onClearSelection = viewModel::clearSelection,
                                    onDeleteSelectedFromIndex = viewModel::deletePhotosFromIndex,
                                    onPauseIndexing = viewModel::pauseIndexing,
                                    onResumeIndexing = viewModel::resumeIndexing,
                                    onStartSync = { viewModel.startIncrementalSync(forceFullReindex = false) },
                                    onRefreshPermissions = { viewModel.refreshPermissions(autoSyncIfGranted = true) },
                                    onImportPickedPhotos = viewModel::importPickedPhotos,
                                    onAddCustomFolder = viewModel::addCustomFolder,
                                    onSelectPersonCluster = viewModel::selectPersonFromSearch,
                                    onSelectPeopleTogether = viewModel::selectPeopleTogetherFromSearch,
                                    onOpenPeopleTab = { navigateToTab(PeopleRoute) },
                                    onRenameCluster = viewModel::renameCluster,
                                    onMergeClusters = viewModel::mergeClusters,
                                    onConfirmFaceMatch = viewModel::confirmFaceMatch,
                                    onRejectFaceMatch = viewModel::rejectFaceMatch,
                                    onSkipFaceCandidate = viewModel::skipFaceCandidate,
                                    availableUpdate = availableUpdate,
                                    updateDownloadState = updateDownloadState,
                                    onDownloadAndInstallUpdate = viewModel::downloadAndInstallUpdate,
                                    onCancelUpdateDownload = viewModel::cancelUpdateDownload,
                                    onInstallReadyUpdate = viewModel::installReadyUpdate,
                                    onDismissUpdateBanner = viewModel::dismissUpdateBanner,
                                    recentSearches = recentSearches,
                                    cleanupSummary = cleanupSummary,
                                    visualSearchBusy = visualSearchBusy,
                                    onCommitSearchHistory = viewModel::commitSearchToHistory,
                                    onRemoveRecentSearch = viewModel::removeRecentSearch,
                                    onClearRecentSearches = viewModel::clearRecentSearches,
                                    onFindSimilarByUri = { uri -> viewModel.findSimilarToGalleryUri(uri) },
                                    onFindSimilarByPhotoId = { photoId -> viewModel.findSimilarToPhoto(photoId) },
                                    onFindPersonByUri = { uri -> viewModel.runGalleryPhotoFaceSearch(uri) },
                                    onFindPersonByPhotoId = { photoId -> viewModel.findPersonFromPhotoId(photoId) },
                                    isPersonVisualSearchActive = isPersonVisualSearchActive,
                                    activePersonSearchPreview = activePersonSearchPreview,
                                    activePersonSearchStrict = activePersonSearchStrict,
                                    faceIndexedPhotoCount = faceIndexedPhotoCount,
                                    onTogglePersonStrictMode = viewModel::togglePersonSearchStrictMode,
                                    onToggleSoloPersonOnly = viewModel::toggleSoloPersonOnly,
                                    savedSearchShortcuts = savedSearchShortcuts,
                                    timelineYears = timelineYears,
                                    selectedTimelineYear = selectedTimelineYear,
                                    selectedTimelineMonth = selectedTimelineMonth,
                                    places = places,
                                    folders = folders,
                                    defaultShortcutTitle = viewModel.buildDefaultShortcutTitle(criteria),
                                    onVoiceSearchTranscript = viewModel::applyVoiceSearchQuery,
                                    onSelectTimelineYear = viewModel::selectTimelineYear,
                                    onSelectTimelineMonth = viewModel::selectTimelineMonth,
                                    onSaveSearchShortcut = viewModel::saveCurrentSearchShortcut,
                                    onApplySearchShortcut = viewModel::applySavedSearchShortcut,
                                    onDeleteSearchShortcut = viewModel::deleteSavedSearchShortcut,
                                    onSelectCityFromSearch = viewModel::filterByCity,
                                    onSelectFolderFromSearch = viewModel::filterByFolder,
                                    onSelectCategoryFromSearch = viewModel::filterByCategory,
                                    topSceneTags = topSceneTags,
                                    onRemovePhotosFromPerson = viewModel::removeSelectedPhotosFromPerson,
                                    onOpenCleanupMode = viewModel::openCleanupFilter,
                                    onAutoSelectRedundantDuplicates = viewModel::selectRedundantDuplicatesForCleanup,
                                    lockedPhotoCount = lockedPhotoCount,
                                    hasVaultPin = settings.hasVaultPin,
                                    onOpenLockedVault = viewModel::openLockedVault,
                                    onCloseLockedVault = viewModel::closeLockedVault,
                                    onSetPhotosLocked = viewModel::setPhotosLocked,
                                    onSetVaultPinAndOpen = viewModel::setVaultPinAndOpen,
                                    onVerifyVaultPinAndOpen = viewModel::verifyVaultPinAndOpen,
                                    isExportingPdf = isExportingPdf,
                                    onExportSelectedToPdf = { list -> viewModel.exportPhotosToPdf(list) },
                                    onCreateSlideshowFromSelected = { list ->
                                        viewModel.clearSelection()
                                        viewModel.prepareSlideshowFromPhotos(
                                            photos = list,
                                            title = viewModel.buildDefaultShortcutTitle(criteria)
                                        )
                                        navController.navigate(SlideshowMakerRoute)
                                    },
                                    onCreateCollageFromSelected = { list ->
                                        viewModel.clearSelection()
                                        viewModel.prepareCollageFromPhotos(list)
                                        navController.navigate(CollageMakerRoute)
                                    },
                                    isScanningBestShots = isScanningBestShots,
                                    bestShotReport = bestShotReport,
                                    onRunBestShotScan = viewModel::runBestShotScan,
                                    onClearBestShotReport = viewModel::clearBestShotReport,
                                    onRemoveFromBestShotReport = viewModel::removeDeletedFromBestShotReport,
                                    onShowMessage = viewModel::showMessage
                                )
                            }

                            composable<AutoAlbumsRoute> {
                                AutoAlbumsScreen(
                                    albums = autoAlbums,
                                    onThisDayMemories = onThisDayMemories,
                                    peopleHighlightReels = peopleHighlightReels,
                                    isGenerating = isGeneratingAutoAlbums,
                                    totalPhotoCount = totalPhotoCount,
                                    onRefreshAlbums = { viewModel.refreshAutoAlbums(force = true) },
                                    onOpenAlbumPhotos = { album ->
                                        viewModel.openAutoAlbumInGallery(album)
                                        navigateToTab(HomeSearchRoute)
                                    },
                                    onMakeAlbumSlideshow = { album ->
                                        viewModel.prepareSlideshowFromAlbum(album) {
                                            navController.navigate(SlideshowMakerRoute)
                                        }
                                    },
                                    onRenameAlbum = viewModel::renameAutoAlbum,
                                    onToggleAlbumPinned = viewModel::toggleAutoAlbumPinned,
                                    onToggleAlbumHidden = viewModel::hideAutoAlbum,
                                    onUnhideAllAlbums = viewModel::unhideAllAutoAlbums,
                                    onOpenOnThisDayPhotos = { memory ->
                                        viewModel.openOnThisDayInGallery(memory)
                                        navigateToTab(HomeSearchRoute)
                                    },
                                    onWatchOnThisDayReel = { memory ->
                                        viewModel.prepareSlideshowFromOnThisDay(memory) {
                                            navController.navigate(SlideshowMakerRoute)
                                        }
                                    },
                                    onWatchPersonReel = { reel ->
                                        viewModel.prepareSlideshowFromPersonReel(reel) {
                                            navController.navigate(SlideshowMakerRoute)
                                        }
                                    },
                                    onCreateCustomSlideshow = { uris ->
                                        viewModel.prepareSlideshowFromUris(uris)
                                        navController.navigate(SlideshowMakerRoute)
                                    },
                                    onCreateCollage = { uris ->
                                        viewModel.prepareCollageFromUris(uris)
                                        navController.navigate(CollageMakerRoute)
                                    },
                                    onStartGalleryScan = { viewModel.startIncrementalSync(forceFullReindex = false) }
                                )
                            }

                            composable<SlideshowMakerRoute> {
                                SlideshowMakerScreen(
                                    photoUris = slideshowPhotoUris,
                                    config = slideshowConfig,
                                    audioAnalysis = audioAnalysis,
                                    isAnalyzingAudio = isAnalyzingAudio,
                                    exportState = slideshowExportState,
                                    onlineAudioQuery = onlineAudioQuery,
                                    onlineAudioResults = onlineAudioResults,
                                    isSearchingAudio = isSearchingOnlineAudio,
                                    audioSearchError = onlineAudioError,
                                    onBack = { navController.popBackStack() },
                                    onAddPhotos = viewModel::addSlideshowPhotoUris,
                                    onRemovePhotoAt = viewModel::removeSlideshowPhotoAt,
                                    onMovePhoto = viewModel::moveSlideshowPhoto,
                                    onSetSlideCaption = viewModel::setSlideCaption,
                                    onUpdateConfig = viewModel::updateSlideshowConfig,
                                    onSearchOnlineAudio = viewModel::searchOnlineAudio,
                                    onSelectAudio = viewModel::selectSlideshowAudio,
                                    onExportVideo = viewModel::exportSlideshowVideo,
                                    onCancelExport = viewModel::cancelSlideshowExport,
                                    onResetExport = viewModel::resetSlideshowExportState,
                                    onShowMessage = viewModel::showMessage
                                )
                            }

                            composable<CollageMakerRoute> {
                                CollageMakerScreen(
                                    photoUris = collagePhotoUris,
                                    config = collageConfig,
                                    exportState = collageExportState,
                                    onUpdateConfig = viewModel::updateCollageConfig,
                                    onSwapPhotos = viewModel::swapCollagePhotos,
                                    onReplacePhotos = viewModel::replaceCollagePhotoUris,
                                    onExportCollage = viewModel::exportCollageImage,
                                    onResetExportState = viewModel::resetCollageExportState,
                                    onBack = { navController.popBackStack() }
                                )
                            }

                            composable<PeopleRoute> {
                                PeopleScreen(
                                    clusters = faceClusters,
                                    totalPhotoCount = totalPhotoCount,
                                    faceIndexedCount = faceIndexedPhotoCount,
                                    isScanningFaces = indexingProgress.isRunning && faceIndexedPhotoCount < totalPhotoCount,
                                    isUsingNeuralFaceAi = isUsingTfliteMobileFaceNet,
                                    borderlineCandidates = borderlineCandidates,
                                    similarSuggestions = similarClusterSuggestions,
                                    showHiddenClusters = showHiddenClusters,
                                    visualSearchBusy = visualSearchBusy,
                                    isReclusteringFaces = isReclusteringFaces,
                                    contacts = deviceContacts,
                                    permissions = permissions,
                                    onClusterClick = { clusterId ->
                                        viewModel.filterByCluster(clusterId)
                                        navigateToTab(HomeSearchRoute)
                                    },
                                    onFilterMultiplePeople = { includedIds, excludedIds, matchAllTogether, smilingOnly ->
                                        viewModel.filterByPeople(
                                            includedIds = includedIds,
                                            excludedIds = excludedIds,
                                            matchAllTogether = matchAllTogether,
                                            smilingOnly = smilingOnly
                                        )
                                        navigateToTab(HomeSearchRoute)
                                    },
                                    onFindByGalleryPhoto = { uri ->
                                        viewModel.runGalleryPhotoFaceSearch(uri) { matched ->
                                            if (matched) navigateToTab(HomeSearchRoute)
                                        }
                                    },
                                    onOpenCameraSearch = { navController.navigate(CameraSearchRoute) },
                                    onScanFacesNow = { viewModel.startIncrementalSync(forceFullReindex = false) },
                                    onReclusterFaces = viewModel::reclusterFacesNow,
                                    onDeepRescanFaces = viewModel::startDeepFaceRescanOnly,
                                    onRenameCluster = viewModel::renameCluster,
                                    onLinkClusterToContact = viewModel::linkClusterToContact,
                                    onMergeClusters = viewModel::mergeClusters,
                                    onDismissMergeSuggestion = viewModel::dismissMergeSuggestion,
                                    onConfirmFaceMatch = viewModel::confirmFaceMatch,
                                    onRejectFaceMatch = viewModel::rejectFaceMatch,
                                    onSkipFaceCandidate = viewModel::skipFaceCandidate,
                                    onTogglePinned = viewModel::toggleClusterPinned,
                                    onToggleHidden = viewModel::toggleClusterHidden,
                                    onToggleShowHidden = viewModel::toggleShowHiddenClusters,
                                    onLoadContacts = viewModel::loadContacts,
                                    onRefreshPermissions = { viewModel.refreshPermissions(autoSyncIfGranted = false) }
                                )
                            }

                            composable<DocumentsRoute> {
                                DocumentsHubScreen(
                                    categoryCounts = categoryCounts,
                                    onCategoryClick = { cat ->
                                        viewModel.filterByCategory(cat)
                                        navigateToTab(HomeSearchRoute)
                                    }
                                )
                            }

                            composable<PlacesRoute> {
                                LaunchedEffect(Unit) {
                                    viewModel.refreshMapPhotoClusters()
                                }
                                PlacesHubScreen(
                                    placesByCountry = placesByCountry,
                                    permissions = permissions,
                                    onCityClick = { city ->
                                        viewModel.filterByCity(city)
                                        navigateToTab(HomeSearchRoute)
                                    },
                                    onCountryClick = { country ->
                                        viewModel.filterByCountry(country)
                                        navigateToTab(HomeSearchRoute)
                                    },
                                    onNearMeClick = {
                                        viewModel.activateNearMeFilter {
                                            navigateToTab(HomeSearchRoute)
                                        }
                                    },
                                    onRefreshPermissions = { viewModel.refreshPermissions(autoSyncIfGranted = false) },
                                    mapClusters = mapPhotoClusters,
                                    onOpenMapClusterPhotos = { cluster ->
                                        viewModel.openMapClusterInGallery(cluster)
                                        navigateToTab(HomeSearchRoute)
                                    },
                                    onMakeMapClusterVideo = { cluster ->
                                        viewModel.prepareSlideshowFromMapCluster(cluster) {
                                            navController.navigate(SlideshowMakerRoute)
                                        }
                                    }
                                )
                            }

                            composable<SettingsRoute> {
                                SettingsScreen(
                                    settings = settings,
                                    permissions = permissions,
                                    totalPhotoCount = totalPhotoCount,
                                    indexedPhotoCount = indexedPhotoCount,
                                    isUsingTfliteMobileFaceNet = isUsingTfliteMobileFaceNet,
                                    faceEngineDiagnostics = remember(isUsingTfliteMobileFaceNet) {
                                        viewModel.getFaceEngineDiagnostics()
                                    },
                                    installedSigningCertSha256 = installedSigningCertSha256,
                                    updateState = updateState,
                                    updateDownloadState = updateDownloadState,
                                    onBack = { navController.popBackStack() },
                                    onSyncNow = {
                                        viewModel.startIncrementalSync(forceFullReindex = false)
                                        viewModel.showMessage("Incremental offline sync started")
                                    },
                                    onFullReindex = {
                                        viewModel.startIncrementalSync(forceFullReindex = true)
                                        viewModel.showMessage("Full offline re-indexing started")
                                    },
                                    onReclusterFaces = viewModel::reclusterFacesNow,
                                    onDeepRescanFaces = viewModel::startDeepFaceRescanOnly,
                                    isReclusteringFaces = isReclusteringFaces,
                                    onClearCaches = viewModel::clearAiCaches,
                                    onFaceThresholdChange = viewModel::setFaceMatchThreshold,
                                    onChargingOnlyChange = viewModel::setChargingOnlyIndexing,
                                    onThemeModeChange = viewModel::setThemeMode,
                                    onAddCustomFolder = viewModel::addCustomFolder,
                                    onRemoveCustomFolder = viewModel::removeCustomFolder,
                                    onSaveGitHubRepoAndCheck = viewModel::saveGitHubRepoAndCheck,
                                    onCheckForUpdatesNow = viewModel::checkForUpdatesNow,
                                    onDownloadAndInstallUpdate = viewModel::downloadAndInstallUpdate,
                                    onCancelUpdateDownload = viewModel::cancelUpdateDownload,
                                    onInstallReadyUpdate = viewModel::installReadyUpdate,
                                    onAutoCheckUpdatesChange = viewModel::setAutoCheckUpdates,
                                    isBackupBusy = isBackupBusy,
                                    onExportOfflineBackup = viewModel::exportOfflineBackup,
                                    onImportOfflineBackup = viewModel::importOfflineBackup,
                                    onTriggerBackgroundAutoScan = viewModel::triggerBackgroundAutoScanNow,
                                    onShowMessage = viewModel::showMessage
                                )
                            }

                            composable<CameraSearchRoute> {
                                CameraSearchScreen(
                                    permissions = permissions,
                                    isBusy = visualSearchBusy,
                                    onRefreshPermissions = { viewModel.refreshPermissions(autoSyncIfGranted = false) },
                                    onFindFace = viewModel::runCameraFaceSearch,
                                    onFindDocument = viewModel::runCameraDocumentSearch,
                                    onMatchesFound = { navController.popBackStack() },
                                    onBack = { navController.popBackStack() }
                                )
                            }

                            composable<PhotoDetailRoute> { entry ->
                                val route = entry.toRoute<PhotoDetailRoute>()
                                val fallbackPhoto by viewModel.observePhoto(route.photoId).collectAsStateWithLifecycle(initialValue = null)
                                PhotoDetailScreen(
                                    initialPhotoId = route.photoId,
                                    galleryPhotos = filteredPhotos,
                                    fallbackPhoto = fallbackPhoto,
                                    observeFaces = viewModel::observeFacesForPhoto,
                                    allClusters = faceClusters,
                                    contacts = deviceContacts,
                                    permissions = permissions,
                                    isFindingSimilar = visualSearchBusy,
                                    onBack = { navController.popBackStack() },
                                    onToggleFavorite = viewModel::togglePhotoFavorite,
                                    onFindSimilar = { photoId ->
                                        viewModel.findSimilarToPhoto(photoId) { found ->
                                            if (found) navController.popBackStack()
                                        }
                                    },
                                    onFindPersonInPhoto = { photoId ->
                                        viewModel.findPersonFromPhotoId(photoId) { found ->
                                            if (found) navController.popBackStack()
                                        }
                                    },
                                    onEnsurePhotoAnalyzed = viewModel::ensurePhotoAnalyzed,
                                    onSearchByTag = { tag ->
                                        viewModel.searchByAiTag(tag)
                                        navController.popBackStack()
                                    },
                                    onOverrideCategory = viewModel::overridePhotoCategory,
                                    onFilterByCluster = { clusterId ->
                                        viewModel.filterByCluster(clusterId)
                                        navController.popBackStack()
                                    },
                                    onRenameCluster = viewModel::renameCluster,
                                    onMergeClusters = viewModel::mergeClusters,
                                    onLinkClusterToContact = viewModel::linkClusterToContact,
                                    onReassignFaceToCluster = viewModel::reassignFaceToCluster,
                                    onSplitFaceToNewCluster = viewModel::splitFaceToNewCluster,
                                    onLoadContacts = viewModel::loadContacts,
                                    onRefreshPermissions = { viewModel.refreshPermissions(autoSyncIfGranted = false) },
                                    onOpenPhotoStudio = { id -> navController.navigate(PhotoStudioRoute(id)) },
                                    onToggleLocked = viewModel::setPhotoLocked,
                                    onExportPdf = { photoItem -> viewModel.exportPhotosToPdf(listOf(photoItem), photoItem.fileName.substringBeforeLast('.')) },
                                    onDeletePhoto = { id -> viewModel.deletePhotosFromIndex(listOf(id)) },
                                    onShowMessage = viewModel::showMessage
                                )
                            }

                            composable<PhotoStudioRoute> { entry ->
                                val route = entry.toRoute<PhotoStudioRoute>()
                                val photo by viewModel.observePhoto(route.photoId).collectAsStateWithLifecycle(initialValue = null)
                                PhotoStudioScreen(
                                    photo = photo,
                                    onBack = { navController.popBackStack() },
                                    onSavedHdCopy = { saved ->
                                        viewModel.registerSavedStudioCopy(saved)
                                        navController.popBackStack()
                                    },
                                    onShowMessage = viewModel::showMessage
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

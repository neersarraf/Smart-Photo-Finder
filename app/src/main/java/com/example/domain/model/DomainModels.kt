package com.example.domain.model

enum class PhotoCategory(
    val dbValue: String,
    val displayName: String,
    val shortBadge: String,
    val isDocumentType: Boolean
) {
    PHOTO("PHOTO", "Photo", "Photo", false),
    SCREENSHOT("SCREENSHOT", "Screenshot", "Screen", true),
    HANDWRITTEN_PAPER("HANDWRITTEN_PAPER", "Handwritten Paper", "Notes", true),
    TYPED_DOCUMENT("TYPED_DOCUMENT", "Typed Document", "Typed", true),
    RECEIPT_BILL("RECEIPT_BILL", "Receipt & Bill", "Receipt", true),
    ID_CARD("ID_CARD", "ID Card", "ID", true),
    WHITEBOARD("WHITEBOARD", "Whiteboard", "Board", true);

    companion object {
        fun fromDb(value: String?): PhotoCategory =
            entries.firstOrNull { it.dbValue == value } ?: PHOTO

        val documentCategories: List<PhotoCategory> =
            entries.filter { it.isDocumentType }
    }
}

enum class OrientationFilter(val dbValue: String, val label: String) {
    PORTRAIT("PORTRAIT", "Portrait"),
    LANDSCAPE("LANDSCAPE", "Landscape"),
    SQUARE("SQUARE", "Square");

    companion object {
        fun fromDimensions(width: Int, height: Int): OrientationFilter {
            if (width <= 0 || height <= 0) return PORTRAIT
            val ratio = width.toFloat() / height.toFloat()
            return when {
                ratio in 0.9f..1.1f -> SQUARE
                width > height -> LANDSCAPE
                else -> PORTRAIT
            }
        }
    }
}

enum class ResolutionFilter(val label: String, val description: String) {
    LOW_RES("Low-Res", "< 720p"),
    HD("HD", "720p – 1080p"),
    FULL_HD("Full HD", "1080p – 4K"),
    FOUR_K_PLUS("4K+", "≥ 8 MP")
}

enum class SizePreset(val label: String, val minBytes: Long?, val maxBytes: Long?) {
    UNDER_500KB("< 500 KB", null, 500L * 1024L),
    KB500_TO_2MB("500 KB – 2 MB", 500L * 1024L, 2L * 1024L * 1024L),
    MB2_TO_10MB("2 MB – 10 MB", 2L * 1024L * 1024L, 10L * 1024L * 1024L),
    OVER_10MB("> 10 MB", 10L * 1024L * 1024L, null)
}

enum class DatePreset(val label: String) {
    TODAY("Today"),
    LAST_7_DAYS("Last 7 Days"),
    LAST_30_DAYS("Last 30 Days"),
    THIS_YEAR("This Year"),
    CUSTOM("Custom Range")
}

enum class FaceFilterMode(val label: String) {
    ANY_FACE("Any Recognized Person"),
    SPECIFIC_PEOPLE("Selected People")
}

enum class LocationFilterMode(val label: String) {
    HAS_LOCATION("With Location"),
    NO_LOCATION("No Location"),
    NEAR_ME("Near Me (25 km)")
}

enum class PhotoSortOption(val label: String) {
    DATE_DESC("Newest First"),
    DATE_ASC("Oldest First"),
    SIZE_DESC("Largest Size"),
    SIZE_ASC("Smallest Size"),
    NAME_ASC("Name (A–Z)"),
    RELEVANCE("Best Match")
}

enum class ThemeMode(val label: String) {
    DARK("Darkroom"),
    LIGHT("Daylight"),
    SYSTEM("System")
}

data class PhotoFilterCriteria(
    val searchQuery: String = "",
    val categories: Set<PhotoCategory> = emptySet(),
    val sizePreset: SizePreset? = null,
    val minSizeBytes: Long? = null,
    val maxSizeBytes: Long? = null,
    val resolutionFilter: ResolutionFilter? = null,
    val orientationFilter: OrientationFilter? = null,
    val formats: Set<String> = emptySet(),
    val datePreset: DatePreset? = null,
    val dateFromMillis: Long? = null,
    val dateToMillis: Long? = null,
    val folders: Set<String> = emptySet(),
    val faceFilterMode: FaceFilterMode? = null,
    val selectedClusterIds: Set<Long> = emptySet(),
    val excludedClusterIds: Set<Long> = emptySet(),
    val peopleMatchAll: Boolean = true,
    val smilingOnly: Boolean = false,
    val eyesOpenOnly: Boolean = false,
    val frontFacingOnly: Boolean = false,
    val closeUpOnly: Boolean = false,
    val onlySingleFace: Boolean = false,
    val locationFilterMode: LocationFilterMode? = null,
    val selectedCities: Set<String> = emptySet(),
    val selectedCountries: Set<String> = emptySet(),
    val nearLatitude: Double? = null,
    val nearLongitude: Double? = null,
    val nearRadiusKm: Double = 25.0,
    val onlyLargeOrDuplicates: Boolean = false,
    val onlyExactDuplicates: Boolean = false,
    val favoritesOnly: Boolean = false,
    val lockedVaultOnly: Boolean = false,
    val excludeScreenshots: Boolean = false,
    val visualMatchedPhotoIds: List<Long>? = null,
    val visualMatchLabel: String? = null,
    val sortBy: PhotoSortOption = PhotoSortOption.DATE_DESC
) {
    fun effectiveMinSizeBytes(): Long? = minSizeBytes ?: sizePreset?.minBytes
    fun effectiveMaxSizeBytes(): Long? = maxSizeBytes ?: sizePreset?.maxBytes

    fun hasFaceQualityFilters(): Boolean =
        smilingOnly || eyesOpenOnly || frontFacingOnly || closeUpOnly || onlySingleFace

    fun activeFilterCount(): Int {
        var count = 0
        if (categories.isNotEmpty()) count++
        if (effectiveMinSizeBytes() != null || effectiveMaxSizeBytes() != null) count++
        if (resolutionFilter != null) count++
        if (orientationFilter != null) count++
        if (formats.isNotEmpty()) count++
        if (datePreset != null || dateFromMillis != null || dateToMillis != null) count++
        if (folders.isNotEmpty()) count++
        if (faceFilterMode != null || selectedClusterIds.isNotEmpty() || excludedClusterIds.isNotEmpty() || hasFaceQualityFilters()) count++
        if (locationFilterMode != null || selectedCities.isNotEmpty() || selectedCountries.isNotEmpty()) count++
        if (onlyLargeOrDuplicates) count++
        if (onlyExactDuplicates) count++
        if (favoritesOnly) count++
        if (lockedVaultOnly) count++
        if (excludeScreenshots) count++
        if (visualMatchedPhotoIds != null) count++
        return count
    }

    fun hasAnyActiveFilters(): Boolean =
        searchQuery.isNotBlank() || activeFilterCount() > 0
}

data class CleanupSummary(
    val duplicateCount: Int = 0,
    val duplicateBytes: Long = 0L,
    val redundantDuplicateIds: List<Long> = emptyList(),
    val redundantDuplicateBytes: Long = 0L,
    val largeCount: Int = 0,
    val largeBytes: Long = 0L,
    val screenshotCount: Int = 0,
    val screenshotBytes: Long = 0L,
    val oldScreenshotCount: Int = 0,
    val oldScreenshotBytes: Long = 0L,
    val whatsappCount: Int = 0,
    val whatsappBytes: Long = 0L
) {
    val totalActionableItems: Int
        get() = duplicateCount + largeCount + screenshotCount

    val totalReclaimableBytes: Long
        get() = redundantDuplicateBytes + largeBytes + oldScreenshotBytes
}

data class AppSettings(
    val faceMatchThreshold: Float = 0.62f,
    val chargingOnlyIndexing: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.DARK,
    val onboardingCompleted: Boolean = false,
    val customFolderUris: Set<String> = emptySet(),
    val githubRepoSlug: String = "",
    val autoCheckUpdates: Boolean = true,
    val dismissedUpdateTag: String = "",
    val hasVaultPin: Boolean = false
)

enum class SigningCompatibility {
    COMPATIBLE,
    MISMATCH,
    UNKNOWN
}

data class GitHubReleaseInfo(
    val tagName: String,
    val releaseName: String,
    val releaseNotes: String,
    val releasePageUrl: String,
    val allReleasesUrl: String = "",
    val apkFileName: String? = null,
    val apkSizeBytes: Long = 0L,
    val apkDownloadUrl: String? = null,
    val publishedAt: String = "",
    val signingCertSha256: String = "",
    val signingCompatibility: SigningCompatibility = SigningCompatibility.UNKNOWN
) {
    val preferredDownloadUrl: String
        get() = apkDownloadUrl ?: releasePageUrl
}

sealed interface UpdateCheckState {
    data object Idle : UpdateCheckState
    data object NotConfigured : UpdateCheckState
    data object Checking : UpdateCheckState
    data class UpToDate(
        val latestVersion: String,
        val release: GitHubReleaseInfo? = null
    ) : UpdateCheckState
    data class UpdateAvailable(val release: GitHubReleaseInfo) : UpdateCheckState
    data class Error(val message: String) : UpdateCheckState
}

sealed interface UpdateDownloadState {
    data object Idle : UpdateDownloadState
    data class Downloading(
        val tagName: String,
        val downloadedBytes: Long,
        val totalBytes: Long
    ) : UpdateDownloadState {
        val progress: Float
            get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else -1f
    }
    data class Verifying(val tagName: String) : UpdateDownloadState
    data class PermissionRequired(
        val tagName: String,
        val apkFilePath: String
    ) : UpdateDownloadState
    data class ReadyToInstall(
        val tagName: String,
        val apkFilePath: String
    ) : UpdateDownloadState
    data class Error(
        val tagName: String,
        val message: String
    ) : UpdateDownloadState
}

data class IndexingProgress(
    val isRunning: Boolean = false,
    val isPaused: Boolean = false,
    val stageNumber: Int = 0,
    val stageLabel: String = "",
    val indexedCount: Int = 0,
    val totalCount: Int = 0,
    val photosPerSecond: Float = 0f,
    val etaSeconds: Int = -1,
    val currentFileName: String = "",
    val statusMessage: String = "Ready",
    val errorMessage: String? = null
) {
    val fraction: Float
        get() = if (totalCount > 0) (indexedCount.toFloat() / totalCount.toFloat()).coerceIn(0f, 1f) else 0f
}

data class DeviceContact(
    val id: String,
    val name: String,
    val photoUri: String? = null
)

data class TimelineMonthSummary(
    val year: Int,
    val month: Int, // 1..12
    val shortLabel: String,
    val fullLabel: String,
    val totalCount: Int
)

data class TimelineYearSummary(
    val year: Int,
    val totalCount: Int,
    val months: List<TimelineMonthSummary>
)

@kotlinx.serialization.Serializable
data class SavedSearchCriteriaPayload(
    val searchQuery: String = "",
    val categories: List<String> = emptyList(),
    val folders: List<String> = emptyList(),
    val selectedClusterIds: List<Long> = emptyList(),
    val excludedClusterIds: List<Long> = emptyList(),
    val peopleMatchAll: Boolean = true,
    val faceFilterMode: String? = null,
    val smilingOnly: Boolean = false,
    val eyesOpenOnly: Boolean = false,
    val frontFacingOnly: Boolean = false,
    val closeUpOnly: Boolean = false,
    val onlySingleFace: Boolean = false,
    val selectedCities: List<String> = emptyList(),
    val selectedCountries: List<String> = emptyList(),
    val locationFilterMode: String? = null,
    val datePreset: String? = null,
    val dateFromMillis: Long? = null,
    val dateToMillis: Long? = null,
    val favoritesOnly: Boolean = false,
    val excludeScreenshots: Boolean = false,
    val onlyLargeOrDuplicates: Boolean = false,
    val onlyExactDuplicates: Boolean = false,
    val sortBy: String = PhotoSortOption.DATE_DESC.name
)

fun PhotoFilterCriteria.toSavedPayload(): SavedSearchCriteriaPayload = SavedSearchCriteriaPayload(
    searchQuery = searchQuery,
    categories = categories.map { it.dbValue },
    folders = folders.toList(),
    selectedClusterIds = selectedClusterIds.toList(),
    excludedClusterIds = excludedClusterIds.toList(),
    peopleMatchAll = peopleMatchAll,
    faceFilterMode = faceFilterMode?.name,
    smilingOnly = smilingOnly,
    eyesOpenOnly = eyesOpenOnly,
    frontFacingOnly = frontFacingOnly,
    closeUpOnly = closeUpOnly,
    onlySingleFace = onlySingleFace,
    selectedCities = selectedCities.toList(),
    selectedCountries = selectedCountries.toList(),
    locationFilterMode = locationFilterMode?.name,
    datePreset = datePreset?.name,
    dateFromMillis = dateFromMillis,
    dateToMillis = dateToMillis,
    favoritesOnly = favoritesOnly,
    excludeScreenshots = excludeScreenshots,
    onlyLargeOrDuplicates = onlyLargeOrDuplicates,
    onlyExactDuplicates = onlyExactDuplicates,
    sortBy = sortBy.name
)

fun SavedSearchCriteriaPayload.toPhotoFilterCriteria(): PhotoFilterCriteria = PhotoFilterCriteria(
    searchQuery = searchQuery,
    categories = categories.mapNotNull { db -> PhotoCategory.entries.firstOrNull { it.dbValue == db } }.toSet(),
    folders = folders.toSet(),
    selectedClusterIds = selectedClusterIds.toSet(),
    excludedClusterIds = excludedClusterIds.toSet(),
    peopleMatchAll = peopleMatchAll,
    faceFilterMode = faceFilterMode?.let { n -> FaceFilterMode.entries.firstOrNull { it.name == n } },
    smilingOnly = smilingOnly,
    eyesOpenOnly = eyesOpenOnly,
    frontFacingOnly = frontFacingOnly,
    closeUpOnly = closeUpOnly,
    onlySingleFace = onlySingleFace,
    selectedCities = selectedCities.toSet(),
    selectedCountries = selectedCountries.toSet(),
    locationFilterMode = locationFilterMode?.let { n -> LocationFilterMode.entries.firstOrNull { it.name == n } },
    datePreset = datePreset?.let { n -> DatePreset.entries.firstOrNull { it.name == n } },
    dateFromMillis = dateFromMillis,
    dateToMillis = dateToMillis,
    favoritesOnly = favoritesOnly,
    excludeScreenshots = excludeScreenshots,
    onlyLargeOrDuplicates = onlyLargeOrDuplicates,
    onlyExactDuplicates = onlyExactDuplicates,
    sortBy = PhotoSortOption.entries.firstOrNull { it.name == sortBy } ?: PhotoSortOption.DATE_DESC
)

enum class AutoAlbumType(val label: String) {
    TRIP("Trip"),
    HOLIDAY("Holiday"),
    EVENT("Event")
}

data class AutoAlbum(
    val id: String,
    val title: String,
    val subtitle: String,
    val type: AutoAlbumType,
    val startMillis: Long,
    val endMillis: Long,
    val dateRangeLabel: String,
    val locationLabel: String? = null,
    val distanceFromHomeKm: Int? = null,
    val centerLatitude: Double? = null,
    val centerLongitude: Double? = null,
    val photoIds: List<Long>,
    val coverUris: List<String>,
    val highlightPhotoIds: List<Long> = photoIds.take(24),
    val defaultTitle: String = title,
    val isPinned: Boolean = false,
    val isHidden: Boolean = false
) {
    val photoCount: Int get() = photoIds.size
}

data class OnThisDayMemory(
    val year: Int,
    val yearsAgo: Int,
    val title: String,
    val dateLabel: String,
    val photoIds: List<Long>,
    val highlightPhotoIds: List<Long>,
    val coverUris: List<String>
) {
    val photoCount: Int get() = photoIds.size
}

data class PeopleHighlightReel(
    val clusterId: Long,
    val personName: String,
    val faceThumbPath: String?,
    val photoCount: Int,
    val photoIds: List<Long>,
    val coverUris: List<String>
)

data class OnlineAudioTrack(
    val id: String,
    val title: String,
    val artist: String,
    val albumName: String = "",
    val genre: String = "",
    val previewUrl: String,
    val artworkUrl: String? = null,
    val durationMillis: Long = 30_000L,
    val isLocalFile: Boolean = false
)

data class AudioAnalysisResult(
    val trackId: String,
    val durationMs: Long,
    val waveformBars: List<Float>,
    val beatTimestampsMs: List<Long>,
    val estimatedBpm: Int
)

enum class SlideshowAspectRatio(val label: String, val width: Int, val height: Int) {
    PORTRAIT_9_16("9:16 Reel", 720, 1280),
    LANDSCAPE_16_9("16:9 Cinema", 1280, 720),
    SQUARE_1_1("1:1 Square", 960, 960)
}

enum class SlideshowTransition(val label: String) {
    KEN_BURNS("Ken Burns"),
    CROSSFADE("Crossfade"),
    SLIDE_LEFT("Slide"),
    ZOOM_PULSE("Zoom Pulse")
}

enum class SlideshowColorFilter(
    val label: String,
    val swatchHex: Long,
    val colorMatrix: FloatArray?
) {
    ORIGINAL("Original", 0xFF9E9E9E, null),
    WARM_GOLDEN(
        "Warm Golden",
        0xFFE8A455,
        floatArrayOf(
            1.12f, 0.04f, 0.00f, 0f, 8f,
            0.00f, 1.04f, 0.00f, 0f, 4f,
            0.00f, 0.00f, 0.86f, 0f, -6f,
            0f, 0f, 0f, 1f, 0f
        )
    ),
    CINEMA_TEAL(
        "Cinema Teal",
        0xFF39A2AE,
        floatArrayOf(
            1.06f, 0.00f, -0.05f, 0f, 2f,
            0.00f, 1.02f, 0.06f, 0f, 0f,
            -0.06f, 0.08f, 1.12f, 0f, 4f,
            0f, 0f, 0f, 1f, 0f
        )
    ),
    VINTAGE_FILM(
        "Vintage Film",
        0xFFC49468,
        floatArrayOf(
            0.96f, 0.16f, 0.06f, 0f, 12f,
            0.08f, 0.90f, 0.06f, 0f, 8f,
            0.04f, 0.10f, 0.72f, 0f, 14f,
            0f, 0f, 0f, 1f, 0f
        )
    ),
    CRISP_VIVID(
        "Crisp Vivid",
        0xFF42A5F5,
        floatArrayOf(
            1.18f, -0.07f, -0.07f, 0f, 2f,
            -0.07f, 1.18f, -0.07f, 0f, 2f,
            -0.07f, -0.07f, 1.18f, 0f, 2f,
            0f, 0f, 0f, 1f, 0f
        )
    ),
    NOIR_BW(
        "Noir B&W",
        0xFF424242,
        floatArrayOf(
            0.34f, 0.66f, 0.12f, 0f, -10f,
            0.34f, 0.66f, 0.12f, 0f, -10f,
            0.34f, 0.66f, 0.12f, 0f, -10f,
            0f, 0f, 0f, 1f, 0f
        )
    )
}

enum class SlideshowTextStyle(val label: String) {
    MODERN_GLASS("Modern Glass"),
    CINEMA_SERIF("Cinema Serif"),
    BOLD_EDITORIAL("Bold Editorial"),
    POLAROID_STRIP("Polaroid Strip")
}

enum class SlideshowVisualEffect(val label: String) {
    NONE("Clean"),
    SOFT_VIGNETTE("Cinema Vignette"),
    FILM_GRAIN("35mm Grain"),
    WARM_LIGHT_LEAK("Light Leak")
}

enum class SlideshowTemplate(
    val label: String,
    val accentHex: Long,
    val colorFilter: SlideshowColorFilter,
    val transition: SlideshowTransition,
    val secondsPerSlide: Float,
    val textStyle: SlideshowTextStyle,
    val visualEffect: SlideshowVisualEffect
) {
    TRAVEL_VLOG(
        label = "Travel Vlog",
        accentHex = 0xFF39A2AE,
        colorFilter = SlideshowColorFilter.CINEMA_TEAL,
        transition = SlideshowTransition.KEN_BURNS,
        secondsPerSlide = 2.5f,
        textStyle = SlideshowTextStyle.BOLD_EDITORIAL,
        visualEffect = SlideshowVisualEffect.SOFT_VIGNETTE
    ),
    WEDDING_GOLD(
        label = "Wedding Gold",
        accentHex = 0xFFE9B45A,
        colorFilter = SlideshowColorFilter.WARM_GOLDEN,
        transition = SlideshowTransition.CROSSFADE,
        secondsPerSlide = 3.5f,
        textStyle = SlideshowTextStyle.CINEMA_SERIF,
        visualEffect = SlideshowVisualEffect.WARM_LIGHT_LEAK
    ),
    RETRO_FILM(
        label = "Retro 35mm",
        accentHex = 0xFFC49468,
        colorFilter = SlideshowColorFilter.VINTAGE_FILM,
        transition = SlideshowTransition.KEN_BURNS,
        secondsPerSlide = 2.5f,
        textStyle = SlideshowTextStyle.POLAROID_STRIP,
        visualEffect = SlideshowVisualEffect.FILM_GRAIN
    ),
    BIRTHDAY_POP(
        label = "Birthday Pop",
        accentHex = 0xFF6BA4FF,
        colorFilter = SlideshowColorFilter.CRISP_VIVID,
        transition = SlideshowTransition.ZOOM_PULSE,
        secondsPerSlide = 1.5f,
        textStyle = SlideshowTextStyle.MODERN_GLASS,
        visualEffect = SlideshowVisualEffect.NONE
    ),
    MINIMAL_EDITORIAL(
        label = "Minimal",
        accentHex = 0xFFB0B8C8,
        colorFilter = SlideshowColorFilter.ORIGINAL,
        transition = SlideshowTransition.SLIDE_LEFT,
        secondsPerSlide = 2.5f,
        textStyle = SlideshowTextStyle.MODERN_GLASS,
        visualEffect = SlideshowVisualEffect.SOFT_VIGNETTE
    ),
    MOODY_NOIR(
        label = "Moody Noir",
        accentHex = 0xFF5A5E6B,
        colorFilter = SlideshowColorFilter.NOIR_BW,
        transition = SlideshowTransition.CROSSFADE,
        secondsPerSlide = 3.5f,
        textStyle = SlideshowTextStyle.CINEMA_SERIF,
        visualEffect = SlideshowVisualEffect.FILM_GRAIN
    )
}

data class SlideshowConfig(
    val title: String = "My Memories",
    val subtitle: String = "",
    val aspectRatio: SlideshowAspectRatio = SlideshowAspectRatio.PORTRAIT_9_16,
    val transition: SlideshowTransition = SlideshowTransition.KEN_BURNS,
    val colorFilter: SlideshowColorFilter = SlideshowColorFilter.ORIGINAL,
    val textStyle: SlideshowTextStyle = SlideshowTextStyle.MODERN_GLASS,
    val visualEffect: SlideshowVisualEffect = SlideshowVisualEffect.SOFT_VIGNETTE,
    val activeTemplate: SlideshowTemplate? = null,
    val secondsPerSlide: Float = 2.5f,
    val showTitleCard: Boolean = true,
    val slideCaptions: Map<String, String> = emptyMap(),
    val selectedAudio: OnlineAudioTrack? = null,
    val audioTrimStartMs: Long = 0L,
    val beatSyncEnabled: Boolean = false,
    val audioFadeEnabled: Boolean = true
)

sealed interface SlideshowExportState {
    data object Idle : SlideshowExportState
    data class Exporting(
        val progress: Float,
        val statusLabel: String
    ) : SlideshowExportState
    data class Completed(
        val filePath: String,
        val contentUri: String,
        val fileName: String,
        val durationSeconds: Int,
        val fileSizeBytes: Long
    ) : SlideshowExportState
    data class Error(val message: String) : SlideshowExportState
}

data class MapPhotoCluster(
    val id: String,
    val label: String,
    val country: String,
    val latitude: Double,
    val longitude: Double,
    val photoCount: Int,
    val samplePhotoUri: String?,
    val photoIds: List<Long>
)

enum class CollageLayout(val label: String, val slotCount: Int) {
    SPLIT_VERTICAL("2 Vertical", 2),
    SPLIT_HORIZONTAL("2 Stacked", 2),
    HERO_THREE("3 Hero", 3),
    GRID_FOUR("4 Grid", 4),
    POLAROID_STRIP("Polaroid", 3),
    BENTO_SIX("6 Bento", 6)
}

enum class CollageAspectRatio(val label: String, val width: Int, val height: Int) {
    SQUARE_1_1("1:1 Square", 1440, 1440),
    PORTRAIT_4_5("4:5 Post", 1440, 1800),
    STORY_9_16("9:16 Story", 1080, 1920),
    CINEMA_16_9("16:9 Wide", 1920, 1080)
}

enum class CollageBackground(
    val label: String,
    val startHex: Long,
    val endHex: Long,
    val isDark: Boolean
) {
    OBSIDIAN("Obsidian", 0xFF0A0C12, 0xFF181C28, true),
    ALABASTER("Alabaster", 0xFFFDFDFF, 0xFFEFF1F7, false),
    WARM_CREAM("Warm Cream", 0xFFFAF3E6, 0xFFF1E2C8, false),
    SUNSET_GLOW("Sunset", 0xFF2B132C, 0xFF6B2D38, true),
    SAPPHIRE_MIST("Sapphire", 0xFF0D1D3A, 0xFF1B3A63, true)
}

data class CollageConfig(
    val layout: CollageLayout = CollageLayout.GRID_FOUR,
    val aspectRatio: CollageAspectRatio = CollageAspectRatio.SQUARE_1_1,
    val background: CollageBackground = CollageBackground.OBSIDIAN,
    val colorFilter: SlideshowColorFilter = SlideshowColorFilter.ORIGINAL,
    val spacingDp: Float = 10f,
    val cornerRadiusDp: Float = 14f,
    val caption: String = ""
)

sealed interface CollageExportState {
    data object Idle : CollageExportState
    data object Exporting : CollageExportState
    data class Completed(
        val contentUri: String,
        val fileName: String,
        val fileSizeBytes: Long
    ) : CollageExportState
    data class Error(val message: String) : CollageExportState
}



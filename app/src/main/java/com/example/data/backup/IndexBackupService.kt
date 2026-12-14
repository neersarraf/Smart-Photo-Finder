package com.example.data.backup

import android.content.Context
import android.net.Uri
import android.util.Base64
import com.example.data.ai.FaceRecognitionService
import com.example.data.local.PreferencesRepository
import com.example.data.local.SavedSearchShortcutEntity
import com.example.data.local.SmartPhotoDao
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class SmartPhotoBackupPayload(
    val formatVersion: Int = 1,
    val exportedAtMillis: Long = System.currentTimeMillis(),
    val faceMatchThreshold: Float = 0.62f,
    val chargingOnlyIndexing: Boolean = false,
    val clusters: List<BackedUpCluster> = emptyList(),
    val shortcuts: List<BackedUpShortcut> = emptyList(),
    val photoStates: List<BackedUpPhotoState> = emptyList()
)

@Serializable
data class BackedUpCluster(
    val displayName: String,
    val contactId: String? = null,
    val contactName: String? = null,
    val isPinned: Boolean = false,
    val isHidden: Boolean = false,
    val centroidBase64: String = ""
)

@Serializable
data class BackedUpShortcut(
    val title: String,
    val iconKey: String = "SEARCH",
    val criteriaJson: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Serializable
data class BackedUpPhotoState(
    val assetId: String,
    val fileName: String,
    val fileSizeBytes: Long,
    val isFavorite: Boolean = false,
    val isLocked: Boolean = false,
    val userOverrideCategory: String? = null
)

data class BackupExportSummary(
    val clusterCount: Int,
    val shortcutCount: Int,
    val photoStateCount: Int
)

data class BackupRestoreSummary(
    val clustersRestored: Int,
    val shortcutsRestored: Int,
    val photoStatesRestored: Int
)

/**
 * 100% offline JSON backup & restore of Face Names (with centroid face-matching across new phones!),
 * Saved 1-Tap Search Shortcuts, Favorites, Private Locked Vault list, and manual Category overrides.
 */
class IndexBackupService(
    private val context: Context,
    private val dao: SmartPhotoDao,
    private val preferences: PreferencesRepository
) {
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
    }

    suspend fun exportToUri(destinationUri: Uri): Result<BackupExportSummary> = withContext(Dispatchers.IO) {
        runCatching {
            val settings = preferences.settingsFlow.first()
            val allClusters = dao.getAllFaceClusters()
            val meaningfulClusters = allClusters.filter { cluster ->
                val isCustomNamed = !cluster.displayName.startsWith("Person ", ignoreCase = true) ||
                    !cluster.contactName.isNullOrBlank()
                isCustomNamed || cluster.isPinned || cluster.isHidden
            }
            val backedClusters = meaningfulClusters.map { c ->
                BackedUpCluster(
                    displayName = c.displayName,
                    contactId = c.contactId,
                    contactName = c.contactName,
                    isPinned = c.isPinned,
                    isHidden = c.isHidden,
                    centroidBase64 = if (c.centroidBlob.isNotEmpty()) {
                        Base64.encodeToString(c.centroidBlob, Base64.NO_WRAP)
                    } else ""
                )
            }

            val shortcuts = dao.getAllSavedSearchShortcuts().map { sc ->
                BackedUpShortcut(
                    title = sc.title,
                    iconKey = sc.iconKey,
                    criteriaJson = sc.criteriaJson,
                    createdAt = sc.createdAt
                )
            }

            val photoStates = dao.getCustomizedPhotosForBackup().map { p ->
                BackedUpPhotoState(
                    assetId = p.assetId,
                    fileName = p.fileName,
                    fileSizeBytes = p.fileSizeBytes,
                    isFavorite = p.isFavorite,
                    isLocked = p.isLocked,
                    userOverrideCategory = p.userOverrideCategory
                )
            }

            val payload = SmartPhotoBackupPayload(
                formatVersion = 1,
                exportedAtMillis = System.currentTimeMillis(),
                faceMatchThreshold = settings.faceMatchThreshold,
                chargingOnlyIndexing = settings.chargingOnlyIndexing,
                clusters = backedClusters,
                shortcuts = shortcuts,
                photoStates = photoStates
            )

            val serialized = json.encodeToString(payload)
            context.contentResolver.openOutputStream(destinationUri, "wt")?.use { out ->
                out.write(serialized.toByteArray(Charsets.UTF_8))
                out.flush()
            } ?: error("Unable to open backup file for writing")

            BackupExportSummary(
                clusterCount = backedClusters.size,
                shortcutCount = shortcuts.size,
                photoStateCount = photoStates.size
            )
        }
    }

    suspend fun importFromUri(sourceUri: Uri): Result<BackupRestoreSummary> = withContext(Dispatchers.IO) {
        runCatching {
            val rawText = context.contentResolver.openInputStream(sourceUri)?.use { stream ->
                stream.bufferedReader(Charsets.UTF_8).readText()
            } ?: error("Unable to read backup file")

            val payload = json.decodeFromString<SmartPhotoBackupPayload>(rawText)

            // 1. Restore preferences
            preferences.setFaceMatchThreshold(payload.faceMatchThreshold)
            preferences.setChargingOnlyIndexing(payload.chargingOnlyIndexing)

            // 2. Restore saved search shortcuts (deduplicated by title + criteriaJson)
            val existingShortcuts = dao.getAllSavedSearchShortcuts()
            val existingKeys = existingShortcuts.map { "${it.title}|${it.criteriaJson}" }.toHashSet()
            var shortcutsRestored = 0
            for (sc in payload.shortcuts) {
                val key = "${sc.title}|${sc.criteriaJson}"
                if (key !in existingKeys) {
                    dao.insertSavedSearchShortcut(
                        SavedSearchShortcutEntity(
                            title = sc.title,
                            iconKey = sc.iconKey,
                            criteriaJson = sc.criteriaJson,
                            createdAt = sc.createdAt
                        )
                    )
                    existingKeys.add(key)
                    shortcutsRestored++
                }
            }

            // 3. Restore Face Cluster names/pinned/hidden by exact name OR centroid cosine similarity >= 0.72f
            val localClusters = dao.getAllFaceClusters()
            val localDecoded = localClusters.map { c ->
                c to FaceRecognitionService.fromByteArray(c.centroidBlob)
            }
            val claimedLocalIds = HashSet<Long>()
            var clustersRestored = 0

            for (backed in payload.clusters) {
                val backedVec = if (backed.centroidBase64.isNotBlank()) {
                    runCatching {
                        val bytes = Base64.decode(backed.centroidBase64, Base64.DEFAULT)
                        FaceRecognitionService.fromByteArray(bytes)
                    }.getOrNull()
                } else null

                var bestMatch = localClusters.firstOrNull { c ->
                    c.id !in claimedLocalIds && (
                        c.displayName.equals(backed.displayName, ignoreCase = true) ||
                            (!backed.contactId.isNullOrBlank() && c.contactId == backed.contactId)
                        )
                }

                if (bestMatch == null && backedVec != null && !FaceRecognitionService.isLegacyFallbackEmbedding(backedVec)) {
                    var bestSim = 0.72f
                    for ((local, localVec) in localDecoded) {
                        if (local.id in claimedLocalIds) continue
                        if (FaceRecognitionService.isLegacyFallbackEmbedding(localVec)) continue
                        val sim = FaceRecognitionService.cosineSimilarity(backedVec, localVec)
                        if (sim > bestSim) {
                            bestSim = sim
                            bestMatch = local
                        }
                    }
                }

                if (bestMatch != null) {
                    claimedLocalIds.add(bestMatch.id)
                    if (!backed.contactId.isNullOrBlank() && !backed.contactName.isNullOrBlank()) {
                        dao.linkClusterToContact(bestMatch.id, backed.contactId, backed.contactName)
                    }
                    dao.renameCluster(bestMatch.id, backed.displayName)
                    dao.setClusterPinned(bestMatch.id, backed.isPinned)
                    dao.setClusterHidden(bestMatch.id, backed.isHidden)
                    clustersRestored++
                }
            }

            // 4. Restore Favorites, Locked Vault flags, and manual Category overrides
            var photoStatesRestored = 0
            for (st in payload.photoStates) {
                val localPhoto = dao.getPhotoByAssetId(st.assetId)
                    ?: dao.findPhotoByNameAndSize(st.fileName, st.fileSizeBytes)
                    ?: continue
                var touched = false
                if (st.isFavorite && !localPhoto.isFavorite) {
                    dao.setPhotoFavorite(localPhoto.id, true)
                    touched = true
                }
                if (st.isLocked && !localPhoto.isLocked) {
                    dao.setPhotoLocked(localPhoto.id, true)
                    touched = true
                }
                if (st.userOverrideCategory != null && localPhoto.userOverrideCategory != st.userOverrideCategory) {
                    dao.setUserCategoryOverride(localPhoto.id, st.userOverrideCategory)
                    touched = true
                }
                if (touched) photoStatesRestored++
            }

            BackupRestoreSummary(
                clustersRestored = clustersRestored,
                shortcutsRestored = shortcutsRestored,
                photoStatesRestored = photoStatesRestored
            )
        }
    }
}

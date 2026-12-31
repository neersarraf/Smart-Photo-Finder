package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.BuildConfig
import com.example.domain.model.AppSettings
import com.example.domain.model.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.smartPhotoDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "smart_photo_settings",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }
)

class PreferencesRepository(private val context: Context) {

    private object Keys {
        val FACE_THRESHOLD = floatPreferencesKey("face_match_threshold")
        val CHARGING_ONLY = booleanPreferencesKey("charging_only_indexing")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val ONBOARDING_DONE = booleanPreferencesKey("onboarding_completed")
        val CUSTOM_FOLDERS = stringSetPreferencesKey("custom_folder_uris")
        val GITHUB_REPO_SLUG = stringPreferencesKey("github_repo_slug")
        val AUTO_CHECK_UPDATES = booleanPreferencesKey("auto_check_updates")
        val DISMISSED_UPDATE_TAG = stringPreferencesKey("dismissed_update_tag")
        val FACE_ENGINE_VERSION = intPreferencesKey("face_engine_version")
        val FACE_CLUSTERING_VERSION = intPreferencesKey("face_clustering_version")
        val LAST_SYNCED_FINGERPRINT = stringPreferencesKey("last_synced_media_fingerprint")
        val LAST_SYNC_COMPLETED_AT = longPreferencesKey("last_sync_completed_at")
        val RECENT_SEARCHES = stringPreferencesKey("recent_searches_delimited")
        val VAULT_PIN_HASH = stringPreferencesKey("vault_pin_hash_v1")
        val DISMISSED_MERGE_PAIRS = stringSetPreferencesKey("dismissed_merge_pairs_v1")
        val SKIPPED_FACE_PAIRS = stringSetPreferencesKey("skipped_face_pairs_v1")
    }

    private val safeData: Flow<Preferences> = context.smartPhotoDataStore.data
        .catch { err ->
            if (err is IOException) {
                emit(emptyPreferences())
            } else {
                emit(emptyPreferences())
            }
        }

    val settingsFlow: Flow<AppSettings> = safeData.map { prefs ->
        val themeStr = prefs[Keys.THEME_MODE] ?: ThemeMode.DARK.name
        val themeMode = ThemeMode.entries.firstOrNull { it.name == themeStr } ?: ThemeMode.DARK
        val savedThreshold = prefs[Keys.FACE_THRESHOLD]
        val savedClusterVer = prefs[Keys.FACE_CLUSTERING_VERSION] ?: 0
        // Calibrate MobileFaceNet 192-D threshold to 0.50f (optimal LFW/real-world operating point
        // for 5-point ArcFace alignment + illumination normalization + Flip-TTA).
        // Auto-migrate users upgrading from v7's overly strict 0.62f default cleanly to 0.50f.
        val effectiveThreshold = when {
            savedThreshold == null -> 0.50f
            savedClusterVer < 8 && savedThreshold >= 0.58f -> 0.50f
            else -> savedThreshold.coerceIn(0.38f, 0.76f)
        }
        AppSettings(
            faceMatchThreshold = effectiveThreshold,
            chargingOnlyIndexing = prefs[Keys.CHARGING_ONLY] ?: false,
            themeMode = themeMode,
            onboardingCompleted = prefs[Keys.ONBOARDING_DONE] ?: false,
            customFolderUris = prefs[Keys.CUSTOM_FOLDERS] ?: emptySet(),
            githubRepoSlug = prefs[Keys.GITHUB_REPO_SLUG] ?: BuildConfig.DEFAULT_GITHUB_REPO,
            autoCheckUpdates = prefs[Keys.AUTO_CHECK_UPDATES] ?: true,
            dismissedUpdateTag = prefs[Keys.DISMISSED_UPDATE_TAG] ?: "",
            hasVaultPin = !prefs[Keys.VAULT_PIN_HASH].isNullOrBlank()
        )
    }

    suspend fun getFaceEngineVersion(): Int =
        safeData.map { it[Keys.FACE_ENGINE_VERSION] ?: 0 }.first()

    suspend fun setFaceEngineVersion(version: Int) {
        runCatching {
            context.smartPhotoDataStore.edit { it[Keys.FACE_ENGINE_VERSION] = version }
        }
    }

    suspend fun getFaceClusteringVersion(): Int =
        safeData.map { it[Keys.FACE_CLUSTERING_VERSION] ?: 0 }.first()

    suspend fun setFaceClusteringVersion(version: Int) {
        runCatching {
            context.smartPhotoDataStore.edit { it[Keys.FACE_CLUSTERING_VERSION] = version }
        }
    }

    suspend fun getLastSyncedMediaFingerprint(): String =
        safeData.map { it[Keys.LAST_SYNCED_FINGERPRINT] ?: "" }.first()

    suspend fun getLastSyncCompletedAt(): Long =
        safeData.map { it[Keys.LAST_SYNC_COMPLETED_AT] ?: 0L }.first()

    suspend fun saveSyncCheckpoint(fingerprint: String, completedAtMs: Long) {
        runCatching {
            context.smartPhotoDataStore.edit { prefs ->
                prefs[Keys.LAST_SYNCED_FINGERPRINT] = fingerprint
                prefs[Keys.LAST_SYNC_COMPLETED_AT] = completedAtMs
            }
        }
    }

    suspend fun clearSyncCheckpoint() {
        runCatching {
            context.smartPhotoDataStore.edit { prefs ->
                prefs.remove(Keys.LAST_SYNCED_FINGERPRINT)
                prefs.remove(Keys.LAST_SYNC_COMPLETED_AT)
            }
        }
    }

    suspend fun setFaceMatchThreshold(threshold: Float) {
        runCatching {
            context.smartPhotoDataStore.edit { it[Keys.FACE_THRESHOLD] = threshold.coerceIn(0.38f, 0.76f) }
        }
    }

    suspend fun setChargingOnlyIndexing(enabled: Boolean) {
        runCatching {
            context.smartPhotoDataStore.edit { it[Keys.CHARGING_ONLY] = enabled }
        }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        runCatching {
            context.smartPhotoDataStore.edit { it[Keys.THEME_MODE] = mode.name }
        }
    }

    suspend fun setOnboardingCompleted(completed: Boolean) {
        runCatching {
            context.smartPhotoDataStore.edit { it[Keys.ONBOARDING_DONE] = completed }
        }
    }

    suspend fun addCustomFolderUri(uriString: String) {
        runCatching {
            context.smartPhotoDataStore.edit { prefs ->
                val current = prefs[Keys.CUSTOM_FOLDERS] ?: emptySet()
                prefs[Keys.CUSTOM_FOLDERS] = current + uriString
                prefs.remove(Keys.LAST_SYNCED_FINGERPRINT)
            }
        }
    }

    suspend fun removeCustomFolderUri(uriString: String) {
        runCatching {
            context.smartPhotoDataStore.edit { prefs ->
                val current = prefs[Keys.CUSTOM_FOLDERS] ?: emptySet()
                prefs[Keys.CUSTOM_FOLDERS] = current - uriString
                prefs.remove(Keys.LAST_SYNCED_FINGERPRINT)
            }
        }
    }

    suspend fun setGitHubRepoSlug(slug: String) {
        runCatching {
            context.smartPhotoDataStore.edit { prefs ->
                prefs[Keys.GITHUB_REPO_SLUG] = slug
                prefs[Keys.DISMISSED_UPDATE_TAG] = ""
            }
        }
    }

    suspend fun setAutoCheckUpdates(enabled: Boolean) {
        runCatching {
            context.smartPhotoDataStore.edit { it[Keys.AUTO_CHECK_UPDATES] = enabled }
        }
    }

    val recentSearchesFlow: Flow<List<String>> = safeData.map { prefs ->
        val raw = prefs[Keys.RECENT_SEARCHES].orEmpty()
        if (raw.isBlank()) emptyList()
        else raw.split("\u001F").map { it.trim() }.filter { it.isNotEmpty() }.take(8)
    }

    suspend fun addRecentSearch(query: String) {
        val clean = query.trim()
        if (clean.length < 2) return
        runCatching {
            context.smartPhotoDataStore.edit { prefs ->
                val current = prefs[Keys.RECENT_SEARCHES].orEmpty()
                    .split("\u001F")
                    .map { it.trim() }
                    .filter { it.isNotEmpty() && !it.equals(clean, ignoreCase = true) }
                val updated = (listOf(clean) + current).take(8)
                prefs[Keys.RECENT_SEARCHES] = updated.joinToString("\u001F")
            }
        }
    }

    suspend fun removeRecentSearch(query: String) {
        runCatching {
            context.smartPhotoDataStore.edit { prefs ->
                val current = prefs[Keys.RECENT_SEARCHES].orEmpty()
                    .split("\u001F")
                    .map { it.trim() }
                    .filter { it.isNotEmpty() && !it.equals(query.trim(), ignoreCase = true) }
                prefs[Keys.RECENT_SEARCHES] = current.joinToString("\u001F")
            }
        }
    }

    suspend fun clearRecentSearches() {
        runCatching {
            context.smartPhotoDataStore.edit { it.remove(Keys.RECENT_SEARCHES) }
        }
    }

    suspend fun setDismissedUpdateTag(tag: String) {
        runCatching {
            context.smartPhotoDataStore.edit { it[Keys.DISMISSED_UPDATE_TAG] = tag }
        }
    }

    val dismissedMergePairsFlow: Flow<Set<String>> = safeData.map { prefs ->
        prefs[Keys.DISMISSED_MERGE_PAIRS] ?: emptySet()
    }

    suspend fun addDismissedMergePair(pairKey: String) {
        runCatching {
            context.smartPhotoDataStore.edit { prefs ->
                val current = prefs[Keys.DISMISSED_MERGE_PAIRS] ?: emptySet()
                prefs[Keys.DISMISSED_MERGE_PAIRS] = current + pairKey
            }
        }
    }

    val skippedFacePairsFlow: Flow<Set<String>> = safeData.map { prefs ->
        prefs[Keys.SKIPPED_FACE_PAIRS] ?: emptySet()
    }

    suspend fun addSkippedFacePair(pairKey: String) {
        runCatching {
            context.smartPhotoDataStore.edit { prefs ->
                val current = prefs[Keys.SKIPPED_FACE_PAIRS] ?: emptySet()
                prefs[Keys.SKIPPED_FACE_PAIRS] = current + pairKey
            }
        }
    }

    suspend fun clearSkippedFacePairs() {
        runCatching {
            context.smartPhotoDataStore.edit { prefs ->
                prefs.remove(Keys.SKIPPED_FACE_PAIRS)
            }
        }
    }

    suspend fun setVaultPin(pin: String) {
        val clean = pin.trim()
        if (clean.length < 4) return
        val hashed = hashPin(clean)
        runCatching {
            context.smartPhotoDataStore.edit { it[Keys.VAULT_PIN_HASH] = hashed }
        }
    }

    suspend fun verifyVaultPin(pin: String): Boolean {
        val stored = safeData.map { it[Keys.VAULT_PIN_HASH].orEmpty() }.first()
        if (stored.isBlank()) return false
        return stored == hashPin(pin.trim())
    }

    private fun hashPin(pin: String): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest("spf_vault_salt_v1:$pin".toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}

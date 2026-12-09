package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import com.example.BuildConfig
import com.example.domain.model.AppSettings
import com.example.domain.model.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.smartPhotoDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "smart_photo_settings"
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
    }

    val settingsFlow: Flow<AppSettings> = context.smartPhotoDataStore.data.map { prefs ->
        val themeStr = prefs[Keys.THEME_MODE] ?: ThemeMode.DARK.name
        val themeMode = ThemeMode.entries.firstOrNull { it.name == themeStr } ?: ThemeMode.DARK
        AppSettings(
            faceMatchThreshold = prefs[Keys.FACE_THRESHOLD] ?: 0.62f,
            chargingOnlyIndexing = prefs[Keys.CHARGING_ONLY] ?: false,
            themeMode = themeMode,
            onboardingCompleted = prefs[Keys.ONBOARDING_DONE] ?: false,
            customFolderUris = prefs[Keys.CUSTOM_FOLDERS] ?: emptySet(),
            githubRepoSlug = prefs[Keys.GITHUB_REPO_SLUG] ?: BuildConfig.DEFAULT_GITHUB_REPO,
            autoCheckUpdates = prefs[Keys.AUTO_CHECK_UPDATES] ?: true,
            dismissedUpdateTag = prefs[Keys.DISMISSED_UPDATE_TAG] ?: ""
        )
    }

    suspend fun getFaceEngineVersion(): Int =
        context.smartPhotoDataStore.data.map { it[Keys.FACE_ENGINE_VERSION] ?: 0 }.first()

    suspend fun setFaceEngineVersion(version: Int) {
        context.smartPhotoDataStore.edit { it[Keys.FACE_ENGINE_VERSION] = version }
    }

    suspend fun setFaceMatchThreshold(threshold: Float) {
        context.smartPhotoDataStore.edit { it[Keys.FACE_THRESHOLD] = threshold.coerceIn(0.45f, 0.85f) }
    }

    suspend fun setChargingOnlyIndexing(enabled: Boolean) {
        context.smartPhotoDataStore.edit { it[Keys.CHARGING_ONLY] = enabled }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.smartPhotoDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setOnboardingCompleted(completed: Boolean) {
        context.smartPhotoDataStore.edit { it[Keys.ONBOARDING_DONE] = completed }
    }

    suspend fun addCustomFolderUri(uriString: String) {
        context.smartPhotoDataStore.edit { prefs ->
            val current = prefs[Keys.CUSTOM_FOLDERS] ?: emptySet()
            prefs[Keys.CUSTOM_FOLDERS] = current + uriString
        }
    }

    suspend fun removeCustomFolderUri(uriString: String) {
        context.smartPhotoDataStore.edit { prefs ->
            val current = prefs[Keys.CUSTOM_FOLDERS] ?: emptySet()
            prefs[Keys.CUSTOM_FOLDERS] = current - uriString
        }
    }

    suspend fun setGitHubRepoSlug(slug: String) {
        context.smartPhotoDataStore.edit { prefs ->
            prefs[Keys.GITHUB_REPO_SLUG] = slug
            prefs[Keys.DISMISSED_UPDATE_TAG] = ""
        }
    }

    suspend fun setAutoCheckUpdates(enabled: Boolean) {
        context.smartPhotoDataStore.edit { it[Keys.AUTO_CHECK_UPDATES] = enabled }
    }

    suspend fun setDismissedUpdateTag(tag: String) {
        context.smartPhotoDataStore.edit { it[Keys.DISMISSED_UPDATE_TAG] = tag }
    }
}

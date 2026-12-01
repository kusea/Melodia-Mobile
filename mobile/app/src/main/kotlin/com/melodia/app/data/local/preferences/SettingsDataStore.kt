package com.melodia.app.data.local.preferences

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray

interface RecentSearchLocalStore {
    fun observeRecentSearches(scopeKey: String): Flow<List<String>>
    suspend fun saveRecentSearch(scopeKey: String, term: String)
    suspend fun clearRecentSearches(scopeKey: String)
}

private val Context.dataStore by preferencesDataStore(name = "melodia_settings")

class SettingsDataStore(private val context: Context) : RecentSearchLocalStore {

    companion object {
        val KEY_THEME = stringPreferencesKey("theme_mode")
        val KEY_AUDIO_QUALITY = stringPreferencesKey("audio_quality")
        val KEY_WIFI_ONLY = booleanPreferencesKey("download_wifi_only")
        val KEY_OFFLINE_MODE = booleanPreferencesKey("offline_mode_only")
        val KEY_TEXT_SCALING = booleanPreferencesKey("text_scaling")
        val KEY_ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
    }

    val themeMode: Flow<String> = context.dataStore.data.map { preferences ->
        preferences[KEY_THEME] ?: "DARK"
    }

    val isOfflineModeOnly: Flow<Boolean> = context.dataStore.data.map { preferences ->
        preferences[KEY_OFFLINE_MODE] ?: false
    }

    val isWifiOnly: Flow<Boolean> = context.dataStore.data.map { preferences ->
        preferences[KEY_WIFI_ONLY] ?: true
    }

    val audioQuality: Flow<String> = context.dataStore.data.map { preferences ->
        preferences[KEY_AUDIO_QUALITY] ?: "320 kbps"
    }

    val isTextScalingEnabled: Flow<Boolean> = context.dataStore.data.map { preferences ->
        preferences[KEY_TEXT_SCALING] ?: false
    }

    val onboardingCompleted: Flow<Boolean> = context.dataStore.data.map { preferences ->
        preferences[KEY_ONBOARDING_COMPLETED] ?: false
    }

    suspend fun setThemeMode(mode: String) {
        context.dataStore.edit { preferences ->
            preferences[KEY_THEME] = mode
        }
    }

    suspend fun setOfflineModeOnly(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[KEY_OFFLINE_MODE] = enabled
        }
    }

    suspend fun setWifiOnly(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[KEY_WIFI_ONLY] = enabled
        }
    }

    suspend fun setAudioQuality(quality: String) {
        context.dataStore.edit { preferences ->
            preferences[KEY_AUDIO_QUALITY] = quality
        }
    }

    suspend fun setTextScalingEnabled(enabled: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[KEY_TEXT_SCALING] = enabled
        }
    }

    suspend fun setOnboardingCompleted(completed: Boolean) {
        context.dataStore.edit { preferences ->
            preferences[KEY_ONBOARDING_COMPLETED] = completed
        }
    }

    override fun observeRecentSearches(scopeKey: String): Flow<List<String>> {
        val key = recentSearchKey(scopeKey)
        return context.dataStore.data.map { preferences ->
            decodeTerms(preferences[key])
        }
    }

    override suspend fun saveRecentSearch(scopeKey: String, term: String) {
        val clean = term.trim().take(100)
        if (clean.length < 2) return
        val key = recentSearchKey(scopeKey)
        context.dataStore.edit { preferences ->
            val current = decodeTerms(preferences[key])
            val updated = (listOf(clean) + current.filterNot { it.equals(clean, ignoreCase = true) })
                .take(8)
            preferences[key] = encodeTerms(updated)
        }
    }

    override suspend fun clearRecentSearches(scopeKey: String) {
        val key = recentSearchKey(scopeKey)
        context.dataStore.edit { preferences ->
            preferences.remove(key)
        }
    }

    private fun recentSearchKey(scopeKey: String) =
        stringPreferencesKey("recent_searches_${scopeKey.ifBlank { "guest" }}")

    private fun decodeTerms(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val value = arr.optString(i).trim()
                    if (value.isNotEmpty()) add(value)
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun encodeTerms(terms: List<String>): String =
        JSONArray(terms).toString()
}

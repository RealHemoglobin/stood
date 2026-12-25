package com.quantizity.stoodKeyboard.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.quantizity.stoodKeyboard.domain.model.AppSettings
import com.quantizity.stoodKeyboard.domain.model.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

val Context.stoodSettingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "stood_settings",
)

class AppPreferencesDataSource(
    private val dataStore: DataStore<Preferences>,
) {
    val settings: Flow<AppSettings> = dataStore.data.map { preferences ->
        AppSettings(
            themeMode = ThemeMode.fromStorageKey(preferences[THEME_MODE_KEY]),
            activeVoiceProfileId = preferences[ACTIVE_VOICE_PROFILE_ID_KEY],
        )
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        dataStore.edit { preferences ->
            preferences[THEME_MODE_KEY] = mode.name
        }
    }

    suspend fun setActiveVoiceProfileId(profileId: String?) {
        dataStore.edit { preferences ->
            if (profileId.isNullOrBlank()) {
                preferences.remove(ACTIVE_VOICE_PROFILE_ID_KEY)
            } else {
                preferences[ACTIVE_VOICE_PROFILE_ID_KEY] = profileId
            }
        }
    }

    private companion object {
        val THEME_MODE_KEY = stringPreferencesKey("theme_mode")
        val ACTIVE_VOICE_PROFILE_ID_KEY = stringPreferencesKey("active_voice_profile_id")
    }
}

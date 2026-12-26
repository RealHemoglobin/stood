package com.quantizity.stoodKeyboard.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.quantizity.stoodKeyboard.domain.model.AppSettings
import com.quantizity.stoodKeyboard.domain.model.SupportedLanguage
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
            allowMobileDataForModels = preferences[ALLOW_MOBILE_DATA_FOR_MODELS_KEY] ?: false,
            sourceLanguageCode = preferences[SOURCE_LANGUAGE_CODE_KEY],
            targetLanguageCode = preferences[TARGET_LANGUAGE_CODE_KEY]
                ?: SupportedLanguage.EN.code,
            onboardingCompleted = preferences[ONBOARDING_COMPLETED_KEY] ?: false,
            swipeTypingEnabled = preferences[SWIPE_TYPING_ENABLED_KEY] ?: true,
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

    suspend fun setAllowMobileDataForModels(allow: Boolean) {
        dataStore.edit { preferences ->
            preferences[ALLOW_MOBILE_DATA_FOR_MODELS_KEY] = allow
        }
    }

    suspend fun setSourceLanguageCode(code: String?) {
        dataStore.edit { preferences ->
            if (code.isNullOrBlank()) {
                preferences.remove(SOURCE_LANGUAGE_CODE_KEY)
            } else {
                preferences[SOURCE_LANGUAGE_CODE_KEY] = code
            }
        }
    }

    suspend fun setTargetLanguageCode(code: String) {
        dataStore.edit { preferences ->
            preferences[TARGET_LANGUAGE_CODE_KEY] = code
        }
    }

    suspend fun setOnboardingCompleted(completed: Boolean) {
        dataStore.edit { preferences ->
            preferences[ONBOARDING_COMPLETED_KEY] = completed
        }
    }

    suspend fun setSwipeTypingEnabled(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[SWIPE_TYPING_ENABLED_KEY] = enabled
        }
    }

    private companion object {
        val THEME_MODE_KEY = stringPreferencesKey("theme_mode")
        val ACTIVE_VOICE_PROFILE_ID_KEY = stringPreferencesKey("active_voice_profile_id")
        val ALLOW_MOBILE_DATA_FOR_MODELS_KEY = booleanPreferencesKey("allow_mobile_data_for_models")
        val SOURCE_LANGUAGE_CODE_KEY = stringPreferencesKey("source_language_code")
        val TARGET_LANGUAGE_CODE_KEY = stringPreferencesKey("target_language_code")
        val ONBOARDING_COMPLETED_KEY = booleanPreferencesKey("onboarding_completed")
        val SWIPE_TYPING_ENABLED_KEY = booleanPreferencesKey("swipe_typing_enabled")
    }
}

package com.quantizity.stoodKeyboard.data.repository

import com.quantizity.stoodKeyboard.data.preferences.AppPreferencesDataSource
import com.quantizity.stoodKeyboard.domain.model.AppSettings
import com.quantizity.stoodKeyboard.domain.model.ThemeMode
import com.quantizity.stoodKeyboard.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.Flow

class DataStoreSettingsRepository(
    private val preferencesDataSource: AppPreferencesDataSource,
) : SettingsRepository {
    override val settings: Flow<AppSettings> = preferencesDataSource.settings

    override suspend fun setThemeMode(mode: ThemeMode) {
        preferencesDataSource.setThemeMode(mode)
    }

    override suspend fun setActiveVoiceProfileId(profileId: String?) {
        preferencesDataSource.setActiveVoiceProfileId(profileId)
    }

    override suspend fun setAllowMobileDataForModels(allow: Boolean) {
        preferencesDataSource.setAllowMobileDataForModels(allow)
    }

    override suspend fun setSourceLanguageCode(code: String?) {
        preferencesDataSource.setSourceLanguageCode(code)
    }

    override suspend fun setTargetLanguageCode(code: String) {
        preferencesDataSource.setTargetLanguageCode(code)
    }

    override suspend fun setOnboardingCompleted(completed: Boolean) {
        preferencesDataSource.setOnboardingCompleted(completed)
    }

    override suspend fun setSwipeTypingEnabled(enabled: Boolean) {
        preferencesDataSource.setSwipeTypingEnabled(enabled)
    }
}

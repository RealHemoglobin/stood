package com.quantizity.stoodKeyboard.domain.repository

import com.quantizity.stoodKeyboard.domain.model.AppSettings
import com.quantizity.stoodKeyboard.domain.model.ThemeMode
import kotlinx.coroutines.flow.Flow

interface SettingsRepository {
    val settings: Flow<AppSettings>
    suspend fun setThemeMode(mode: ThemeMode)
    suspend fun setActiveVoiceProfileId(profileId: String?)
    suspend fun setAllowMobileDataForModels(allow: Boolean)
    suspend fun setSourceLanguageCode(code: String?)
    suspend fun setTargetLanguageCode(code: String)
    suspend fun setOnboardingCompleted(completed: Boolean)
    suspend fun setSwipeTypingEnabled(enabled: Boolean)
}

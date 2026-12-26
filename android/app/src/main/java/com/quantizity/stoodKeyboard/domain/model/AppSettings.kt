package com.quantizity.stoodKeyboard.domain.model

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val activeVoiceProfileId: String? = null,
    val allowMobileDataForModels: Boolean = false,
    val sourceLanguageCode: String? = null,
    val targetLanguageCode: String = SupportedLanguage.EN.code,
    val onboardingCompleted: Boolean = false,
    val swipeTypingEnabled: Boolean = true,
)

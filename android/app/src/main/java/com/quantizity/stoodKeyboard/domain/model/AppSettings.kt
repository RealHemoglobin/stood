package com.quantizity.stoodKeyboard.domain.model

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val activeVoiceProfileId: String? = null,
    val allowMobileDataForModels: Boolean = false,
)

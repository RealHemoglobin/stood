package com.quantizity.stoodKeyboard.domain.translation

import com.quantizity.stoodKeyboard.domain.model.SupportedLanguage

data class LanguagePackInfo(
    val language: SupportedLanguage,
    val status: LanguagePackStatus,
    val estimatedSizeMb: Int = DEFAULT_ESTIMATED_SIZE_MB,
) {
    companion object {
        const val DEFAULT_ESTIMATED_SIZE_MB = 30
    }
}

package com.quantizity.stoodKeyboard.domain.translation

import com.quantizity.stoodKeyboard.domain.model.SupportedLanguage

data class TranslationResult(
    val translatedText: String,
    val sourceLanguage: SupportedLanguage,
    val targetLanguage: SupportedLanguage,
    val wasAutoDetected: Boolean,
    val translationTimeMs: Long,
)

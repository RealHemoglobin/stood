package com.quantizity.stoodKeyboard.domain.translation

import com.quantizity.stoodKeyboard.domain.model.SupportedLanguage

interface TranslationService {
    suspend fun detectLanguage(text: String): Result<SupportedLanguage>
    suspend fun translate(
        text: String,
        sourceLanguage: SupportedLanguage?,
        targetLanguage: SupportedLanguage,
    ): Result<TranslationResult>

    fun close()
}

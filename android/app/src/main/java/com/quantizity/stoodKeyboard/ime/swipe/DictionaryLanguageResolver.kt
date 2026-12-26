package com.quantizity.stoodKeyboard.ime.swipe

import com.quantizity.stoodKeyboard.domain.model.SupportedLanguage
import java.util.Locale

/**
 * Picks which local dictionary to use for swipe decoding and prefix suggestions:
 * 1. Explicit keyboard source language if a dictionary exists for it.
 * 2. Device locale language if a dictionary exists for it (`es`/`en`).
 * 3. Fallback to English (`en`).
 */
object DictionaryLanguageResolver {
    const val FALLBACK_LANGUAGE = "en"

    fun resolve(
        sourceLanguage: SupportedLanguage?,
        deviceLocale: Locale = Locale.getDefault(),
        supportedLanguages: Set<String> = LocalDictionaryRepository.DEFAULT_SUPPORTED_LANGUAGES,
    ): String {
        val explicitCode = sourceLanguage?.code?.lowercase()
        if (explicitCode != null && explicitCode in supportedLanguages) {
            return explicitCode
        }
        val localeCode = deviceLocale.language.lowercase()
        if (localeCode in supportedLanguages) {
            return localeCode
        }
        return if (FALLBACK_LANGUAGE in supportedLanguages) {
            FALLBACK_LANGUAGE
        } else {
            supportedLanguages.firstOrNull() ?: FALLBACK_LANGUAGE
        }
    }
}

package com.quantizity.stoodKeyboard.data.translation

import com.google.mlkit.nl.translate.TranslateLanguage
import com.quantizity.stoodKeyboard.domain.model.SupportedLanguage

object MlKitLanguageMapper {

    fun toMlKitCode(language: SupportedLanguage): String = when (language) {
        SupportedLanguage.EN -> TranslateLanguage.ENGLISH
        SupportedLanguage.ES -> TranslateLanguage.SPANISH
        SupportedLanguage.FR -> TranslateLanguage.FRENCH
        SupportedLanguage.DE -> TranslateLanguage.GERMAN
        SupportedLanguage.PT -> TranslateLanguage.PORTUGUESE
        SupportedLanguage.IT -> TranslateLanguage.ITALIAN
        SupportedLanguage.ZH -> TranslateLanguage.CHINESE
        SupportedLanguage.JA -> TranslateLanguage.JAPANESE
        SupportedLanguage.KO -> TranslateLanguage.KOREAN
    }

    /**
     * Convierte una etiqueta BCP-47 (ej. `"es"`, `"es-ES"`, `"pt-BR"`, `"zh-Hans"`, `"und"`)
     * al [SupportedLanguage] correspondiente, o `null` si no está soportado.
     */
    fun fromMlKitCode(code: String?): SupportedLanguage? {
        if (code.isNullOrBlank()) return null
        val normalized = code.trim().lowercase().replace('_', '-')
        if (normalized == UNDETERMINED_LANGUAGE_TAG) return null

        val primarySubtag = normalized.substringBefore('-')
        return when (primarySubtag) {
            TranslateLanguage.ENGLISH -> SupportedLanguage.EN
            TranslateLanguage.SPANISH -> SupportedLanguage.ES
            TranslateLanguage.FRENCH -> SupportedLanguage.FR
            TranslateLanguage.GERMAN -> SupportedLanguage.DE
            TranslateLanguage.PORTUGUESE -> SupportedLanguage.PT
            TranslateLanguage.ITALIAN -> SupportedLanguage.IT
            TranslateLanguage.CHINESE -> SupportedLanguage.ZH
            TranslateLanguage.JAPANESE -> SupportedLanguage.JA
            TranslateLanguage.KOREAN -> SupportedLanguage.KO
            else -> null
        }
    }

    const val UNDETERMINED_LANGUAGE_TAG = "und"
}

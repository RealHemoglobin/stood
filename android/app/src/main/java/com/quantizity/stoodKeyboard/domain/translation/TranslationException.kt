package com.quantizity.stoodKeyboard.domain.translation

import com.quantizity.stoodKeyboard.domain.model.SupportedLanguage

sealed class TranslationException(
    override val message: String,
    override val cause: Throwable? = null,
) : Exception(message, cause) {

    data class ModelsNotDownloaded(
        val missingLanguages: Set<SupportedLanguage>,
    ) : TranslationException(
        message = "Faltan paquetes de idioma por descargar: ${missingLanguages.joinToString { it.displayNameEs }}",
    )

    data object LanguageNotDetected : TranslationException(
        message = "No se pudo detectar el idioma del texto.",
    ) {
        private fun readResolve(): Any = LanguageNotDetected
    }

    data class UnsupportedDetectedLanguage(
        val languageTag: String,
    ) : TranslationException(
        message = "Idioma detectado no soportado: $languageTag",
    )

    data object EmptyText : TranslationException(
        message = "El texto está vacío.",
    ) {
        private fun readResolve(): Any = EmptyText
    }

    data class TranslationFailed(
        override val message: String,
        override val cause: Throwable? = null,
    ) : TranslationException(message = message, cause = cause)
}

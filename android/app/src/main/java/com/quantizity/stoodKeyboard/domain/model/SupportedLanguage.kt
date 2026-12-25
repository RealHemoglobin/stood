package com.quantizity.stoodKeyboard.domain.model

/**
 * Idiomas soportados por neuphonic/neutts-mini-1 según specs/tech-stack.md.
 */
enum class SupportedLanguage(
    val code: String,
    val displayNameEs: String,
    val nativeName: String,
) {
    EN("en", "Inglés", "English"),
    ES("es", "Español", "Español"),
    FR("fr", "Francés", "Français"),
    DE("de", "Alemán", "Deutsch"),
    PT("pt", "Portugués", "Português"),
    IT("it", "Italiano", "Italiano"),
    ZH("zh", "Chino", "中文"),
    JA("ja", "Japonés", "日本語"),
    KO("ko", "Coreano", "한국어");

    companion object {
        fun fromCode(code: String): SupportedLanguage? =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) }
    }
}

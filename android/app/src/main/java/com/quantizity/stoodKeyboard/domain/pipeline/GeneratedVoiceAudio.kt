package com.quantizity.stoodKeyboard.domain.pipeline

import com.quantizity.stoodKeyboard.domain.model.SupportedLanguage
import java.io.File

/**
 * Resultado completo de ejecutar el pipeline local `Texto → Traducción → Voz → .m4a`.
 */
data class GeneratedVoiceAudio(
    val originalText: String,
    val synthesizedText: String,
    val sourceLanguage: SupportedLanguage,
    val targetLanguage: SupportedLanguage,
    val wasAutoDetected: Boolean,
    val wasTranslated: Boolean,
    val voiceProfileName: String?,
    val audioFile: File,
    val fileSizeBytes: Long,
    val audioDurationMs: Long,
    val translationTimeMs: Long,
    val synthesisTimeMs: Long,
    val encodingTimeMs: Long,
) {
    val totalTimeMs: Long
        get() = translationTimeMs + synthesisTimeMs + encodingTimeMs

    val fileSizeKb: Long
        get() = (fileSizeBytes + 1_023L) / 1_024L
}

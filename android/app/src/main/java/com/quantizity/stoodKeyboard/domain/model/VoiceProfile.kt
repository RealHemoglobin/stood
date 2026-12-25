package com.quantizity.stoodKeyboard.domain.model

import com.quantizity.stoodKeyboard.domain.tts.VoiceQualityWarning
import com.quantizity.stoodKeyboard.domain.tts.VoiceReference

enum class VoiceProfileSource {
    RECORDED,
    IMPORTED,
    BUILT_IN,
    ;

    companion object {
        fun fromStorageKey(value: String?): VoiceProfileSource =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: RECORDED
    }
}

data class VoiceProfile(
    val id: String,
    val name: String,
    val mtvFilePath: String,
    val languageCode: String,
    val transcript: String,
    val durationMs: Long,
    val createdAtEpochMs: Long,
    val warnings: Set<VoiceQualityWarning> = emptySet(),
    val isBuiltIn: Boolean = false,
    val source: VoiceProfileSource = if (isBuiltIn) VoiceProfileSource.BUILT_IN else VoiceProfileSource.RECORDED,
) {
    fun toVoiceReference(): VoiceReference = VoiceReference(
        filePath = mtvFilePath,
        transcript = transcript,
        languageCode = languageCode,
    )
}

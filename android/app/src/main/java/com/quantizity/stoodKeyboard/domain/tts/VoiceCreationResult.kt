package com.quantizity.stoodKeyboard.domain.tts

data class VoiceCreationResult(
    val mtvFilePath: String,
    val warnings: Set<VoiceQualityWarning>,
    val creationTimeMs: Long,
)

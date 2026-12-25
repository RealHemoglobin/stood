package com.quantizity.stoodKeyboard.domain.tts

data class VoiceReference(
    val filePath: String,
    val transcript: String,
    val languageCode: String,
)

package com.quantizity.stoodKeyboard.domain.tts

import com.quantizity.stoodKeyboard.domain.model.SupportedLanguage
import kotlinx.coroutines.flow.StateFlow

interface TtsEngine {
    val state: StateFlow<TtsEngineState>

    suspend fun initialize()

    suspend fun synthesize(
        text: String,
        language: SupportedLanguage,
        voiceReference: VoiceReference? = null,
    ): Result<SynthesisResult>

    suspend fun createVoice(
        pcm16: ShortArray,
        sampleRateHz: Int,
        transcript: String,
        language: SupportedLanguage,
        outputFilePath: String,
    ): Result<VoiceCreationResult>

    fun isVoiceEncoderAvailable(): Boolean

    fun release()
}

package com.quantizity.stoodKeyboard.domain.tts

import com.quantizity.stoodKeyboard.domain.model.SupportedLanguage
import kotlinx.coroutines.flow.StateFlow

interface TtsEngine {
    val state: StateFlow<TtsEngineState>
    suspend fun initialize()
    suspend fun synthesize(text: String, language: SupportedLanguage): Result<SynthesisResult>
    fun release()
}

package com.quantizity.stoodKeyboard.domain.tts

sealed interface TtsEngineState {
    data object Uninitialized : TtsEngineState
    data object PreparingAssets : TtsEngineState
    data object LoadingModel : TtsEngineState
    data object Ready : TtsEngineState
    data object Synthesizing : TtsEngineState
    data class MissingAssets(
        val expectedDir: String,
        val missingFiles: List<String>,
    ) : TtsEngineState
    data class Error(val message: String) : TtsEngineState
}

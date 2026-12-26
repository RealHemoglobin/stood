package com.quantizity.stoodKeyboard.domain.tts

enum class TtsErrorKind {
    GENERIC,
    INSUFFICIENT_STORAGE,
    OUT_OF_MEMORY,
    CORRUPTED_MODEL,
}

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

    data class Error(
        val message: String,
        val kind: TtsErrorKind = TtsErrorKind.GENERIC,
        val requiredBytes: Long? = null,
        val availableBytes: Long? = null,
    ) : TtsEngineState
}

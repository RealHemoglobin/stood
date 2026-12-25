package com.quantizity.stoodKeyboard.domain.pipeline

/**
 * Etapas secuenciales del pipeline local de traducción y generación de audio.
 */
enum class PipelineStage {
    TRANSLATING,
    SYNTHESIZING,
    ENCODING,
}

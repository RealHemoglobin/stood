package com.quantizity.stoodKeyboard.audio

/**
 * Constantes base de audio PCM 16-bit mono para captura y procesamiento en fases posteriores
 * (Fases 2, 3 y 5).
 */
object AudioConfig {
    const val DEFAULT_SAMPLE_RATE_HZ: Int = 24_000
    const val REFERENCE_SAMPLE_RATE_HZ: Int = 16_000
    const val CHANNEL_COUNT: Int = 1
    const val BITS_PER_SAMPLE: Int = 16
}

/**
 * Contrato mínimo para futuros componentes de grabación de muestras de voz (Fase 3).
 */
interface AudioRecorder

/**
 * Contrato mínimo para futuros componentes de reproducción de audio (Fases 2 y 3).
 */
interface AudioPlayer

/**
 * Contrato mínimo para futuros codificadores de audio de salida (.m4a/.ogg) (Fase 5).
 */
interface AudioEncoder

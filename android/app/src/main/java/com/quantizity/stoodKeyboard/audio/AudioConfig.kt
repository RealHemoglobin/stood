package com.quantizity.stoodKeyboard.audio

import kotlinx.coroutines.flow.StateFlow

/**
 * Constantes base de audio PCM 16-bit mono para captura y procesamiento.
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
 * Contrato de reproducción local de audio PCM 16-bit mono.
 */
interface AudioPlayer {
    val isPlaying: StateFlow<Boolean>
    fun play(
        pcm16: ShortArray,
        sampleRateHz: Int = AudioConfig.DEFAULT_SAMPLE_RATE_HZ,
        onCompleted: () -> Unit = {},
    )
    fun stop()
}

/**
 * Contrato mínimo para futuros codificadores de audio de salida (.m4a/.ogg) (Fase 5).
 */
interface AudioEncoder

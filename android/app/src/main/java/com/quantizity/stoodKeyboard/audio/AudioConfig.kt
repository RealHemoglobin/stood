package com.quantizity.stoodKeyboard.audio

import android.net.Uri
import kotlinx.coroutines.flow.StateFlow
import java.io.File

/**
 * Constantes base de audio PCM 16-bit mono para captura y procesamiento.
 */
object AudioConfig {
    const val DEFAULT_SAMPLE_RATE_HZ: Int = 24_000
    const val REFERENCE_SAMPLE_RATE_HZ: Int = 16_000
    const val CHANNEL_COUNT: Int = 1
    const val BITS_PER_SAMPLE: Int = 16

    const val MIN_RECOMMENDED_DURATION_MS: Long = 5_000L
    const val MAX_RECOMMENDED_DURATION_MS: Long = 15_000L
    const val MAX_RECORDING_DURATION_MS: Long = 20_000L

    const val MIN_SUPPORTED_SAMPLE_RATE_HZ: Int = 8_000
    const val MAX_SUPPORTED_SAMPLE_RATE_HZ: Int = 192_000
}

data class RecordedAudio(
    val pcm16: ShortArray,
    val sampleRateHz: Int,
    val durationMs: Long,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false
        other as RecordedAudio
        return pcm16.contentEquals(other.pcm16) &&
            sampleRateHz == other.sampleRateHz &&
            durationMs == other.durationMs
    }

    override fun hashCode(): Int {
        var result = pcm16.contentHashCode()
        result = 31 * result + sampleRateHz
        result = 31 * result + durationMs.hashCode()
        return result
    }
}

data class DecodedAudio(
    val pcm16: ShortArray,
    val sampleRateHz: Int,
    val durationMs: Long,
    val displayName: String? = null,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false
        other as DecodedAudio
        return pcm16.contentEquals(other.pcm16) &&
            sampleRateHz == other.sampleRateHz &&
            durationMs == other.durationMs &&
            displayName == other.displayName
    }

    override fun hashCode(): Int {
        var result = pcm16.contentHashCode()
        result = 31 * result + sampleRateHz
        result = 31 * result + durationMs.hashCode()
        result = 31 * result + (displayName?.hashCode() ?: 0)
        return result
    }
}

/**
 * Contrato para grabación local de muestras de voz (PCM 16-bit mono).
 */
interface AudioRecorder {
    val isRecording: StateFlow<Boolean>
    val amplitudeLevel: StateFlow<Float>
    val elapsedMs: StateFlow<Long>

    fun start(
        maxDurationMs: Long = AudioConfig.MAX_RECORDING_DURATION_MS,
        onAutoStopped: (RecordedAudio?) -> Unit = {},
    ): Result<Unit>

    suspend fun stop(): RecordedAudio?
    fun cancel()
}

/**
 * Contrato para decodificación local de archivos de audio importados.
 */
interface AudioFileDecoder {
    suspend fun decode(uri: Uri): Result<DecodedAudio>
}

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
 * Metadatos del archivo de audio codificado listo para compartir.
 */
data class EncodedAudio(
    val file: File,
    val sizeBytes: Long,
    val durationMs: Long,
    val mimeType: String,
    val encodingTimeMs: Long,
)

/**
 * Contrato para codificadores locales de audio de salida (.m4a AAC-LC).
 */
interface AudioEncoder {
    suspend fun encodePcmToM4a(
        pcm16: ShortArray,
        sampleRateHz: Int,
        outputFile: File,
    ): Result<EncodedAudio>
}

package com.quantizity.stoodKeyboard.audio

/**
 * Utilidades puras (JVM) para codificación PCM 16-bit mono a AAC-LC (.m4a).
 */
object AacAudioEncodingUtils {
    const val DEFAULT_AAC_BITRATE_BPS: Int = 64_000
    const val BYTES_PER_SAMPLE_PCM16: Int = 2

    fun pcm16ToLittleEndianBytes(
        pcm16: ShortArray,
        offset: Int = 0,
        length: Int = pcm16.size - offset,
    ): ByteArray {
        require(offset >= 0 && length >= 0 && offset + length <= pcm16.size) {
            "Rango PCM inválido: offset=$offset, length=$length, size=${pcm16.size}"
        }
        val output = ByteArray(length * BYTES_PER_SAMPLE_PCM16)
        var outIndex = 0
        for (i in offset until offset + length) {
            val sample = pcm16[i].toInt()
            output[outIndex++] = (sample and 0xFF).toByte()
            output[outIndex++] = ((sample ushr 8) and 0xFF).toByte()
        }
        return output
    }

    fun samplesToDurationMs(sampleCount: Long, sampleRateHz: Int): Long {
        require(sampleRateHz > 0) { "sampleRateHz debe ser > 0." }
        if (sampleCount <= 0L) return 0L
        return (sampleCount * 1_000L) / sampleRateHz
    }

    fun samplesToPresentationTimeUs(sampleIndex: Long, sampleRateHz: Int): Long {
        require(sampleRateHz > 0) { "sampleRateHz debe ser > 0." }
        if (sampleIndex <= 0L) return 0L
        return (sampleIndex * 1_000_000L) / sampleRateHz
    }
}

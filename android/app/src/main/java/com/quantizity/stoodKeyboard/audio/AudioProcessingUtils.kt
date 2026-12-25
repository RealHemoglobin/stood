package com.quantizity.stoodKeyboard.audio

import kotlin.math.sqrt

/**
 * Utilidades puras de procesamiento PCM y WAV sin dependencias de Android.
 */
object AudioProcessingUtils {

    /**
     * Calcula el nivel RMS normalizado en [0f, 1f] para visualizar la intensidad de voz.
     */
    fun computeRmsLevel(samples: ShortArray, count: Int = samples.size): Float {
        val length = count.coerceIn(0, samples.size)
        if (length == 0) return 0f

        var sumSquares = 0.0
        for (i in 0 until length) {
            val normalized = samples[i].toDouble() / 32768.0
            sumSquares += normalized * normalized
        }
        val rms = sqrt(sumSquares / length.toDouble())
        // Factor perceptual suave para que el habla normal muestre un movimiento claro.
        return (rms * 3.5).toFloat().coerceIn(0f, 1f)
    }

    /**
     * Convierte audio PCM 16-bit intercalado (mono o multicanal) a mono promediando canales.
     */
    fun downmixToMono(interleaved: ShortArray, channelCount: Int): ShortArray {
        if (channelCount <= 1 || interleaved.isEmpty()) return interleaved
        val frameCount = interleaved.size / channelCount
        if (frameCount <= 0) return ShortArray(0)

        val mono = ShortArray(frameCount)
        for (frame in 0 until frameCount) {
            var acc = 0L
            val base = frame * channelCount
            for (ch in 0 until channelCount) {
                acc += interleaved[base + ch].toLong()
            }
            mono[frame] = (acc / channelCount).coerceIn(Short.MIN_VALUE.toLong(), Short.MAX_VALUE.toLong()).toShort()
        }
        return mono
    }

    /**
     * Convierte un bloque little-endian de bytes PCM 16-bit a ShortArray.
     */
    fun pcm16LeBytesToShorts(bytes: ByteArray, length: Int = bytes.size): ShortArray {
        val sampleCount = length.coerceIn(0, bytes.size) / 2
        val result = ShortArray(sampleCount)
        for (i in 0 until sampleCount) {
            val low = bytes[i * 2].toInt() and 0xFF
            val high = bytes[i * 2 + 1].toInt()
            result[i] = ((high shl 8) or low).toShort()
        }
        return result
    }

    fun computeDurationMs(sampleCount: Int, sampleRateHz: Int): Long {
        if (sampleCount <= 0 || sampleRateHz <= 0) return 0L
        return (sampleCount.toLong() * 1_000L) / sampleRateHz.toLong()
    }

    /**
     * Valida que la duración esté dentro del límite soportado por neutts_voice_create_ex.
     */
    fun validateReferenceDuration(durationMs: Long): String? = when {
        durationMs <= 0L -> "El audio no contiene muestras válidas."
        durationMs > AudioConfig.MAX_RECORDING_DURATION_MS ->
            "El audio dura ${durationMs / 1_000.0} s y supera el máximo permitido de ${AudioConfig.MAX_RECORDING_DURATION_MS / 1_000L} s."
        else -> null
    }

    /**
     * Parsea directamente un fichero WAV PCM 16-bit sin compresión.
     * Devuelve null si no es un WAV PCM16 estándar (permitiendo fallback a MediaExtractor/MediaCodec).
     */
    fun parseWavPcm16(bytes: ByteArray): DecodedAudio? {
        if (bytes.size < 44) return null
        if (!matchesAscii(bytes, 0, "RIFF") || !matchesAscii(bytes, 8, "WAVE")) return null

        var offset = 12
        var audioFormat = -1
        var numChannels = 0
        var sampleRate = 0
        var bitsPerSample = 0
        var dataOffset = -1
        var dataSize = 0

        while (offset + 8 <= bytes.size) {
            val chunkId = String(bytes, offset, 4, Charsets.US_ASCII)
            val chunkSize = readIntLe(bytes, offset + 4)
            if (chunkSize < 0) return null
            val contentStart = offset + 8
            val contentEnd = contentStart + chunkSize
            if (contentEnd > bytes.size) break

            when (chunkId) {
                "fmt " -> {
                    if (chunkSize < 16) return null
                    audioFormat = readShortLe(bytes, contentStart)
                    numChannels = readShortLe(bytes, contentStart + 2)
                    sampleRate = readIntLe(bytes, contentStart + 4)
                    bitsPerSample = readShortLe(bytes, contentStart + 14)
                }

                "data" -> {
                    dataOffset = contentStart
                    dataSize = chunkSize
                    break
                }
            }

            // Los chunks WAV se alinean a tamaño par.
            offset = contentEnd + (chunkSize and 1)
        }

        if (audioFormat != 1 || bitsPerSample != 16 || numChannels <= 0 || sampleRate <= 0 || dataOffset < 0 || dataSize <= 0) {
            return null
        }

        val endOffset = (dataOffset + dataSize).coerceAtMost(bytes.size)
        val rawLength = endOffset - dataOffset
        if (rawLength < 2) return null

        val rawBytes = bytes.copyOfRange(dataOffset, endOffset)
        val interleaved = pcm16LeBytesToShorts(rawBytes, rawLength)
        val mono = downmixToMono(interleaved, numChannels)
        val durationMs = computeDurationMs(mono.size, sampleRate)
        return DecodedAudio(
            pcm16 = mono,
            sampleRateHz = sampleRate,
            durationMs = durationMs,
        )
    }

    private fun matchesAscii(bytes: ByteArray, offset: Int, expected: String): Boolean {
        if (offset + expected.length > bytes.size) return false
        for (i in expected.indices) {
            if (bytes[offset + i] != expected[i].code.toByte()) return false
        }
        return true
    }

    private fun readShortLe(bytes: ByteArray, offset: Int): Int {
        val b0 = bytes[offset].toInt() and 0xFF
        val b1 = bytes[offset + 1].toInt() and 0xFF
        return b0 or (b1 shl 8)
    }

    private fun readIntLe(bytes: ByteArray, offset: Int): Int {
        val b0 = bytes[offset].toInt() and 0xFF
        val b1 = bytes[offset + 1].toInt() and 0xFF
        val b2 = bytes[offset + 2].toInt() and 0xFF
        val b3 = bytes[offset + 3].toInt() and 0xFF
        return b0 or (b1 shl 8) or (b2 shl 16) or (b3 shl 24)
    }
}

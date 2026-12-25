package com.quantizity.stoodKeyboard.audio

import android.content.ContentResolver
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.nio.ByteOrder

/**
 * Decodifica localmente archivos de audio (WAV PCM directo o M4A/MP3/OGG/FLAC vía MediaExtractor+MediaCodec)
 * a PCM 16-bit mono y valida que su duración sea apta para `neutts_voice_create_ex`.
 */
class AndroidAudioFileDecoder(
    private val contentResolver: ContentResolver,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : AudioFileDecoder {

    override suspend fun decode(uri: Uri): Result<DecodedAudio> = withContext(ioDispatcher) {
        runCatching {
            val displayName = resolveDisplayName(uri)
            val decoded = tryDecodeWavDirectly(uri) ?: decodeWithMediaCodec(uri)
            val validationError = AudioProcessingUtils.validateReferenceDuration(decoded.durationMs)
            if (validationError != null) {
                throw IllegalArgumentException(validationError)
            }
            if (decoded.sampleRateHz !in AudioConfig.MIN_SUPPORTED_SAMPLE_RATE_HZ..AudioConfig.MAX_SUPPORTED_SAMPLE_RATE_HZ) {
                throw IllegalArgumentException(
                    "Frecuencia de muestreo no soportada (${decoded.sampleRateHz} Hz). " +
                        "Debe estar entre ${AudioConfig.MIN_SUPPORTED_SAMPLE_RATE_HZ} y ${AudioConfig.MAX_SUPPORTED_SAMPLE_RATE_HZ} Hz.",
                )
            }
            decoded.copy(displayName = displayName)
        }
    }

    private fun tryDecodeWavDirectly(uri: Uri): DecodedAudio? {
        val bytes = try {
            contentResolver.openInputStream(uri)?.use { input ->
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(8 * 1024)
                var total = 0
                while (total <= MAX_DIRECT_WAV_BYTES) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    out.write(buffer, 0, read)
                    total += read
                }
                if (total > MAX_DIRECT_WAV_BYTES) return null
                out.toByteArray()
            } ?: return null
        } catch (_: Throwable) {
            return null
        }
        return AudioProcessingUtils.parseWavPcm16(bytes)
    }

    private fun decodeWithMediaCodec(uri: Uri): DecodedAudio {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            val afd = contentResolver.openAssetFileDescriptor(uri, "r")
                ?: throw IllegalStateException("No se pudo abrir el archivo de audio seleccionado.")
            afd.use { descriptor ->
                if (descriptor.declaredLength >= 0L) {
                    extractor.setDataSource(descriptor.fileDescriptor, descriptor.startOffset, descriptor.declaredLength)
                } else {
                    extractor.setDataSource(descriptor.fileDescriptor)
                }
            }

            var audioTrackIndex = -1
            var inputFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    inputFormat = format
                    break
                }
            }

            if (audioTrackIndex < 0 || inputFormat == null) {
                throw IllegalArgumentException("El archivo seleccionado no contiene ninguna pista de audio válida.")
            }

            val mime = inputFormat.getString(MediaFormat.KEY_MIME)
                ?: throw IllegalArgumentException("No se pudo determinar el formato de audio.")
            val durationUs = if (inputFormat.containsKey(MediaFormat.KEY_DURATION)) {
                inputFormat.getLong(MediaFormat.KEY_DURATION)
            } else {
                0L
            }
            if (durationUs > (AudioConfig.MAX_RECORDING_DURATION_MS + 1_000L) * 1_000L) {
                throw IllegalArgumentException(
                    "El archivo dura más de ${AudioConfig.MAX_RECORDING_DURATION_MS / 1_000L} s. Recorta un clip de 5 a 15 s.",
                )
            }

            extractor.selectTrack(audioTrackIndex)
            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(inputFormat, null, null, 0)
            codec.start()

            var sampleRateHz = if (inputFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else {
                AudioConfig.REFERENCE_SAMPLE_RATE_HZ
            }
            var channelCount = if (inputFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } else {
                1
            }
            var pcmEncoding = AudioFormat.ENCODING_PCM_16BIT

            val outputPcmBytes = ByteArrayOutputStream()
            val bufferInfo = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            val maxBytes = ((AudioConfig.MAX_RECORDING_DURATION_MS + 2_000L) *
                AudioConfig.MAX_SUPPORTED_SAMPLE_RATE_HZ * 2L).coerceAtMost(MAX_DECODED_BYTES)

            while (!outputDone) {
                if (!inputDone) {
                    val inputIndex = codec.dequeueInputBuffer(TIMEOUT_US)
                    if (inputIndex >= 0) {
                        val inputBuffer = codec.getInputBuffer(inputIndex)
                        if (inputBuffer != null) {
                            val sampleSize = extractor.readSampleData(inputBuffer, 0)
                            if (sampleSize < 0) {
                                codec.queueInputBuffer(
                                    inputIndex,
                                    0,
                                    0,
                                    0L,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                                )
                                inputDone = true
                            } else {
                                codec.queueInputBuffer(
                                    inputIndex,
                                    0,
                                    sampleSize,
                                    extractor.sampleTime.coerceAtLeast(0L),
                                    0,
                                )
                                extractor.advance()
                            }
                        }
                    }
                }

                val outputIndex = codec.dequeueOutputBuffer(bufferInfo, TIMEOUT_US)
                when {
                    outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outFormat = codec.outputFormat
                        if (outFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            sampleRateHz = outFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        }
                        if (outFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            channelCount = outFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        }
                        if (outFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                            pcmEncoding = outFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        }
                    }

                    outputIndex >= 0 -> {
                        val outputBuffer = codec.getOutputBuffer(outputIndex)
                        if (outputBuffer != null && bufferInfo.size > 0) {
                            outputBuffer.position(bufferInfo.offset)
                            outputBuffer.limit(bufferInfo.offset + bufferInfo.size)
                            val chunkBytes = ByteArray(bufferInfo.size)
                            outputBuffer.get(chunkBytes)

                            if (pcmEncoding == AudioFormat.ENCODING_PCM_FLOAT) {
                                val floatBuffer = java.nio.ByteBuffer.wrap(chunkBytes)
                                    .order(ByteOrder.LITTLE_ENDIAN)
                                    .asFloatBuffer()
                                val converted = ByteArray(floatBuffer.remaining() * 2)
                                val outBb = java.nio.ByteBuffer.wrap(converted).order(ByteOrder.LITTLE_ENDIAN)
                                while (floatBuffer.hasRemaining()) {
                                    val s = (floatBuffer.get().coerceIn(-1f, 1f) * 32767f).toInt().toShort()
                                    outBb.putShort(s)
                                }
                                outputPcmBytes.write(converted)
                            } else {
                                outputPcmBytes.write(chunkBytes)
                            }
                        }
                        codec.releaseOutputBuffer(outputIndex, false)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                        if (outputPcmBytes.size() > maxBytes) {
                            throw IllegalArgumentException(
                                "El audio decodificado supera la duración máxima permitida de ${AudioConfig.MAX_RECORDING_DURATION_MS / 1_000L} s.",
                            )
                        }
                    }
                }
            }

            val rawBytes = outputPcmBytes.toByteArray()
            val interleaved = AudioProcessingUtils.pcm16LeBytesToShorts(rawBytes)
            val mono = AudioProcessingUtils.downmixToMono(interleaved, channelCount)
            val durationMs = AudioProcessingUtils.computeDurationMs(mono.size, sampleRateHz)
            return DecodedAudio(
                pcm16 = mono,
                sampleRateHz = sampleRateHz,
                durationMs = durationMs,
            )
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun resolveDisplayName(uri: Uri): String? =
        try {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx) else null
                } else {
                    null
                }
            }
        } catch (_: Throwable) {
            null
        }

    private companion object {
        const val TIMEOUT_US = 10_000L
        const val MAX_DIRECT_WAV_BYTES = 16 * 1024 * 1024 // 16 MB
        const val MAX_DECODED_BYTES = 20L * 1024L * 1024L // 20 MB
    }
}

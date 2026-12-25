package com.quantizity.stoodKeyboard.audio

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.min

/**
 * Codifica audio PCM 16-bit mono a `.m4a` (AAC-LC en contenedor MPEG-4) usando únicamente
 * las APIs nativas de Android (`MediaCodec` + `MediaMuxer`), sin librerías externas.
 */
class AndroidAacAudioEncoder(
    private val bitRateBps: Int = AacAudioEncodingUtils.DEFAULT_AAC_BITRATE_BPS,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val clockMs: () -> Long = System::currentTimeMillis,
) : AudioEncoder {

    override suspend fun encodePcmToM4a(
        pcm16: ShortArray,
        sampleRateHz: Int,
        outputFile: File,
    ): Result<EncodedAudio> = withContext(dispatcher) {
        if (pcm16.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("No hay muestras PCM para codificar."))
        }
        if (sampleRateHz <= 0) {
            return@withContext Result.failure(
                IllegalArgumentException("Frecuencia de muestreo inválida: $sampleRateHz Hz."),
            )
        }

        val startMs = clockMs()
        var codec: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false

        try {
            outputFile.parentFile?.let { parent ->
                if (!parent.exists()) parent.mkdirs()
            }
            if (outputFile.exists()) {
                outputFile.delete()
            }

            val maxInputSize = maxOf(MIN_INPUT_BUFFER_BYTES, sampleRateHz * AacAudioEncodingUtils.BYTES_PER_SAMPLE_PCM16 / 5)
            val format = MediaFormat.createAudioFormat(
                MediaFormat.MIMETYPE_AUDIO_AAC,
                sampleRateHz,
                AudioConfig.CHANNEL_COUNT,
            ).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, bitRateBps)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, maxInputSize)
            }

            codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()

            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var trackIndex = -1
            val bufferInfo = MediaCodec.BufferInfo()

            var sampleOffset = 0
            var inputDone = false
            var outputDone = false
            var idleCycles = 0

            while (!outputDone) {
                currentCoroutineContext().ensureActive()

                if (!inputDone) {
                    val inputIndex = codec.dequeueInputBuffer(TIMEOUT_US)
                    if (inputIndex >= 0) {
                        idleCycles = 0
                        val inputBuffer = codec.getInputBuffer(inputIndex)
                            ?: error("El codificador AAC devolvió un buffer de entrada nulo.")
                        inputBuffer.clear()

                        val remainingSamples = pcm16.size - sampleOffset
                        val maxSamplesForBuffer = inputBuffer.capacity() / AacAudioEncodingUtils.BYTES_PER_SAMPLE_PCM16
                        if (remainingSamples > 0 && maxSamplesForBuffer > 0) {
                            val samplesToWrite = min(remainingSamples, maxSamplesForBuffer)
                            val chunkBytes = AacAudioEncodingUtils.pcm16ToLittleEndianBytes(
                                pcm16 = pcm16,
                                offset = sampleOffset,
                                length = samplesToWrite,
                            )
                            inputBuffer.put(chunkBytes)
                            val presentationTimeUs = AacAudioEncodingUtils.samplesToPresentationTimeUs(
                                sampleIndex = sampleOffset.toLong(),
                                sampleRateHz = sampleRateHz,
                            )
                            sampleOffset += samplesToWrite
                            codec.queueInputBuffer(
                                inputIndex,
                                0,
                                chunkBytes.size,
                                presentationTimeUs,
                                0,
                            )
                        } else {
                            val eosTimeUs = AacAudioEncodingUtils.samplesToPresentationTimeUs(
                                sampleIndex = sampleOffset.toLong(),
                                sampleRateHz = sampleRateHz,
                            )
                            codec.queueInputBuffer(
                                inputIndex,
                                0,
                                0,
                                eosTimeUs,
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                            )
                            inputDone = true
                        }
                    }
                }

                when (val outputIndex = codec.dequeueOutputBuffer(bufferInfo, TIMEOUT_US)) {
                    MediaCodec.INFO_TRY_AGAIN_LATER -> {
                        idleCycles++
                        if (idleCycles > MAX_IDLE_CYCLES) {
                            error("El codificador AAC excedió el tiempo de espera.")
                        }
                    }

                    MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        idleCycles = 0
                        if (muxerStarted) {
                            error("El formato de salida AAC cambió inesperadamente tras iniciar MediaMuxer.")
                        }
                        trackIndex = muxer.addTrack(codec.outputFormat)
                        muxer.start()
                        muxerStarted = true
                    }

                    else -> if (outputIndex >= 0) {
                        idleCycles = 0
                        val outputBuffer = codec.getOutputBuffer(outputIndex)
                            ?: error("El codificador AAC devolvió un buffer de salida nulo.")

                        val isCodecConfig = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                        if (!isCodecConfig && bufferInfo.size > 0 && muxerStarted) {
                            outputBuffer.position(bufferInfo.offset)
                            outputBuffer.limit(bufferInfo.offset + bufferInfo.size)
                            muxer.writeSampleData(trackIndex, outputBuffer, bufferInfo)
                        }

                        codec.releaseOutputBuffer(outputIndex, false)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }
                }
            }

            if (!muxerStarted) {
                error("No se generó ninguna pista AAC válida para el archivo .m4a.")
            }

            muxer.stop()
            muxerStarted = false

            val elapsedMs = (clockMs() - startMs).coerceAtLeast(0L)
            val durationMs = AacAudioEncodingUtils.samplesToDurationMs(pcm16.size.toLong(), sampleRateHz)
            Result.success(
                EncodedAudio(
                    file = outputFile,
                    sizeBytes = outputFile.length(),
                    durationMs = durationMs,
                    mimeType = AudioShareHelper.MIME_TYPE_AUDIO_MP4,
                    encodingTimeMs = elapsedMs,
                ),
            )
        } catch (cancel: CancellationException) {
            outputFile.delete()
            throw cancel
        } catch (error: Throwable) {
            outputFile.delete()
            Result.failure(error)
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            if (muxerStarted) {
                runCatching { muxer?.stop() }
            }
            runCatching { muxer?.release() }
        }
    }

    private companion object {
        const val TIMEOUT_US = 10_000L
        const val MIN_INPUT_BUFFER_BYTES = 16_384
        const val MAX_IDLE_CYCLES = 1_000
    }
}

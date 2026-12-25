package com.quantizity.stoodKeyboard.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Grabador local PCM 16-bit mono a 16 kHz basado en AudioRecord.
 */
class AndroidAudioRecorder(
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val sampleRateHz: Int = AudioConfig.REFERENCE_SAMPLE_RATE_HZ,
) : AudioRecorder {

    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)

    private val _isRecording = MutableStateFlow(false)
    override val isRecording: StateFlow<Boolean> = _isRecording.asStateFlow()

    private val _amplitudeLevel = MutableStateFlow(0f)
    override val amplitudeLevel: StateFlow<Float> = _amplitudeLevel.asStateFlow()

    private val _elapsedMs = MutableStateFlow(0L)
    override val elapsedMs: StateFlow<Long> = _elapsedMs.asStateFlow()

    private val keepRecording = AtomicBoolean(false)
    private var recordingJob: Job? = null
    @Volatile
    private var lastRecorded: RecordedAudio? = null
    @Volatile
    private var wasCancelled = false

    @SuppressLint("MissingPermission")
    override fun start(
        maxDurationMs: Long,
        onAutoStopped: (RecordedAudio?) -> Unit,
    ): Result<Unit> {
        if (_isRecording.value) {
            return Result.failure(IllegalStateException("Ya hay una grabación en curso."))
        }

        val minBufferSize = AudioRecord.getMinBufferSize(
            sampleRateHz,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBufferSize == AudioRecord.ERROR_BAD_VALUE || minBufferSize == AudioRecord.ERROR) {
            return Result.failure(IllegalStateException("El dispositivo no soporta grabación PCM 16-bit a $sampleRateHz Hz."))
        }
        val bufferSizeBytes = minBufferSize.coerceAtLeast(READ_CHUNK_SAMPLES * Short.SIZE_BYTES * 2)

        val audioRecord = createAudioRecord(bufferSizeBytes)
            ?: return Result.failure(IllegalStateException("No se pudo inicializar el micrófono. Verifica el permiso de audio."))

        lastRecorded = null
        wasCancelled = false
        keepRecording.set(true)
        _elapsedMs.value = 0L
        _amplitudeLevel.value = 0f
        _isRecording.value = true

        val maxSamples = ((maxDurationMs.coerceAtLeast(1_000L) * sampleRateHz.toLong()) / 1_000L).toInt()

        recordingJob = scope.launch {
            val output = ByteArrayOutputStream(maxSamples * Short.SIZE_BYTES)
            val chunk = ShortArray(READ_CHUNK_SAMPLES)
            val byteBuffer = ByteBuffer.allocate(READ_CHUNK_SAMPLES * Short.SIZE_BYTES)
                .order(ByteOrder.LITTLE_ENDIAN)
            var totalSamples = 0
            var reachedMax = false

            try {
                audioRecord.startRecording()
                if (audioRecord.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                    throw IllegalStateException("AudioRecord no pudo iniciar la captura.")
                }

                while (isActive && keepRecording.get() && totalSamples < maxSamples) {
                    val remaining = maxSamples - totalSamples
                    val toRead = chunk.size.coerceAtMost(remaining)
                    val read = audioRecord.read(chunk, 0, toRead)
                    if (read > 0) {
                        byteBuffer.clear()
                        for (i in 0 until read) {
                            byteBuffer.putShort(chunk[i])
                        }
                        output.write(byteBuffer.array(), 0, read * Short.SIZE_BYTES)
                        totalSamples += read

                        _amplitudeLevel.value = AudioProcessingUtils.computeRmsLevel(chunk, read)
                        _elapsedMs.value = AudioProcessingUtils.computeDurationMs(totalSamples, sampleRateHz)
                    } else if (read < 0) {
                        break
                    }
                }

                if (totalSamples >= maxSamples && keepRecording.get()) {
                    reachedMax = true
                }
            } catch (_: CancellationException) {
                wasCancelled = true
            } catch (_: Throwable) {
                // El bloque finally limpia el hardware y expone lo grabado si procede.
            } finally {
                keepRecording.set(false)
                runCatching {
                    if (audioRecord.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                        audioRecord.stop()
                    }
                }
                runCatching { audioRecord.release() }

                val result = if (!wasCancelled && totalSamples > 0) {
                    val bytes = output.toByteArray()
                    val pcm16 = AudioProcessingUtils.pcm16LeBytesToShorts(bytes)
                    RecordedAudio(
                        pcm16 = pcm16,
                        sampleRateHz = sampleRateHz,
                        durationMs = AudioProcessingUtils.computeDurationMs(pcm16.size, sampleRateHz),
                    )
                } else {
                    null
                }
                lastRecorded = result
                _amplitudeLevel.value = 0f
                _isRecording.value = false

                if (reachedMax) {
                    onAutoStopped(result)
                }
            }
        }

        return Result.success(Unit)
    }

    override suspend fun stop(): RecordedAudio? {
        val job = recordingJob ?: return lastRecorded
        keepRecording.set(false)
        withContext(ioDispatcher) {
            job.join()
        }
        recordingJob = null
        return lastRecorded
    }

    override fun cancel() {
        wasCancelled = true
        keepRecording.set(false)
        recordingJob?.cancel()
        recordingJob = null
        lastRecorded = null
        _amplitudeLevel.value = 0f
        _elapsedMs.value = 0L
        _isRecording.value = false
    }

    @SuppressLint("MissingPermission")
    private fun createAudioRecord(bufferSizeBytes: Int): AudioRecord? {
        val sources = listOf(MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.MIC)
        for (source in sources) {
            val record = runCatching {
                AudioRecord(
                    source,
                    sampleRateHz,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferSizeBytes,
                )
            }.getOrNull()
            if (record != null && record.state == AudioRecord.STATE_INITIALIZED) {
                return record
            }
            runCatching { record?.release() }
        }
        return null
    }

    private companion object {
        const val READ_CHUNK_SAMPLES = 512
    }
}

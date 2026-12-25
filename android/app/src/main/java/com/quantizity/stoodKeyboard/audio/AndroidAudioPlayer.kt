package com.quantizity.stoodKeyboard.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread

/**
 * Reproductor PCM 16-bit mono basado en AudioTrack sin dependencias externas.
 * Cancela limpiamente cualquier reproducción previa antes de iniciar un nuevo clip.
 */
class AndroidAudioPlayer : AudioPlayer {
    private val _isPlaying = MutableStateFlow(false)
    override val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val playbackGeneration = AtomicLong(0L)
    @Volatile
    private var activeTrack: AudioTrack? = null

    override fun play(
        pcm16: ShortArray,
        sampleRateHz: Int,
        onCompleted: () -> Unit,
    ) {
        stop()
        if (pcm16.isEmpty() || sampleRateHz <= 0) {
            onCompleted()
            return
        }

        val generation = playbackGeneration.incrementAndGet()
        val minBufferBytes = AudioTrack.getMinBufferSize(
            sampleRateHz,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(CHUNK_SAMPLES * Short.SIZE_BYTES)

        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()

        val format = AudioFormat.Builder()
            .setSampleRate(sampleRateHz)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .build()

        val track = AudioTrack.Builder()
            .setAudioAttributes(attributes)
            .setAudioFormat(format)
            .setBufferSizeInBytes(minBufferBytes)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        activeTrack = track
        _isPlaying.value = true

        thread(name = "stood-audio-player", isDaemon = true) {
            try {
                track.play()
                var offset = 0
                while (offset < pcm16.size && playbackGeneration.get() == generation) {
                    val toWrite = (pcm16.size - offset).coerceAtMost(CHUNK_SAMPLES)
                    val written = track.write(pcm16, offset, toWrite, AudioTrack.WRITE_BLOCKING)
                    if (written <= 0) break
                    offset += written
                }

                // En MODE_STREAM, stop() drena los frames pendientes; esperamos antes de release().
                if (playbackGeneration.get() == generation) {
                    runCatching { track.stop() }
                    val expectedDurationMs = (pcm16.size.toLong() * 1_000L) / sampleRateHz.toLong()
                    val deadlineMs = System.currentTimeMillis() + expectedDurationMs + 1_000L
                    while (
                        playbackGeneration.get() == generation &&
                        System.currentTimeMillis() < deadlineMs
                    ) {
                        val playedFrames = runCatching { track.playbackHeadPosition.toLong() and 0xFFFF_FFFFL }
                            .getOrDefault(pcm16.size.toLong())
                        if (playedFrames >= pcm16.size.toLong()) break
                        try {
                            Thread.sleep(POLL_INTERVAL_MS)
                        } catch (_: InterruptedException) {
                            break
                        }
                    }
                }
            } finally {
                if (activeTrack === track) {
                    activeTrack = null
                }
                releaseTrackSafely(track)
                if (playbackGeneration.get() == generation) {
                    _isPlaying.value = false
                    onCompleted()
                }
            }
        }
    }

    override fun stop() {
        playbackGeneration.incrementAndGet()
        val track = activeTrack
        activeTrack = null
        if (track != null) {
            synchronized(track) {
                runCatching { track.pause() }
                runCatching { track.flush() }
                runCatching { track.stop() }
                runCatching { track.release() }
            }
        }
        _isPlaying.value = false
    }

    private fun releaseTrackSafely(track: AudioTrack) {
        synchronized(track) {
            runCatching { track.stop() }
            runCatching { track.release() }
        }
    }

    private companion object {
        const val CHUNK_SAMPLES = 2_048
        const val POLL_INTERVAL_MS = 25L
    }
}

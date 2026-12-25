package com.quantizity.stoodKeyboard.audio

import android.media.AudioAttributes
import android.media.MediaPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

data class AudioPlaybackState(
    val filePath: String? = null,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
)

/**
 * Contrato de reproducción local de archivos de audio `.m4a` para vista previa fiel al archivo final.
 */
interface AudioFilePlayer {
    val playbackState: StateFlow<AudioPlaybackState>
    fun playOrResume(file: File): Result<Unit>
    fun pause()
    fun seekTo(positionMs: Long)
    fun stop()
    fun release()
}

/**
 * Implementación sobre `MediaPlayer` con seguimiento periódico del progreso.
 */
class AndroidAudioFilePlayer : AudioFilePlayer {

    private val _playbackState = MutableStateFlow(AudioPlaybackState())
    override val playbackState: StateFlow<AudioPlaybackState> = _playbackState.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var mediaPlayer: MediaPlayer? = null
    private var loadedFilePath: String? = null
    private var progressJob: Job? = null

    override fun playOrResume(file: File): Result<Unit> = runCatching {
        require(file.exists()) { "El archivo de audio no existe." }
        val targetPath = file.absolutePath

        if (mediaPlayer != null && loadedFilePath == targetPath) {
            val player = mediaPlayer!!
            if (!player.isPlaying) {
                player.start()
                startProgressUpdates()
                _playbackState.value = _playbackState.value.copy(isPlaying = true)
            }
            return@runCatching
        }

        stopInternal(resetFile = true)

        val player = MediaPlayer().apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            setDataSource(targetPath)
            prepare()
            setOnCompletionListener {
                stopProgressUpdates()
                val duration = _playbackState.value.durationMs
                runCatching { seekTo(0) }
                _playbackState.value = AudioPlaybackState(
                    filePath = targetPath,
                    isPlaying = false,
                    positionMs = 0L,
                    durationMs = duration,
                )
            }
        }

        mediaPlayer = player
        loadedFilePath = targetPath
        val durationMs = player.duration.toLong().coerceAtLeast(0L)
        player.start()
        _playbackState.value = AudioPlaybackState(
            filePath = targetPath,
            isPlaying = true,
            positionMs = 0L,
            durationMs = durationMs,
        )
        startProgressUpdates()
    }.onFailure {
        stopInternal(resetFile = true)
    }

    override fun pause() {
        val player = mediaPlayer ?: return
        stopProgressUpdates()
        if (runCatching { player.isPlaying }.getOrDefault(false)) {
            runCatching { player.pause() }
        }
        val currentPos = runCatching { player.currentPosition.toLong() }.getOrDefault(0L)
        _playbackState.value = _playbackState.value.copy(
            isPlaying = false,
            positionMs = currentPos.coerceAtLeast(0L),
        )
    }

    override fun seekTo(positionMs: Long) {
        val player = mediaPlayer ?: return
        val duration = _playbackState.value.durationMs
        val clamped = positionMs.coerceIn(0L, duration.coerceAtLeast(0L))
        runCatching { player.seekTo(clamped.toInt()) }
        _playbackState.value = _playbackState.value.copy(positionMs = clamped)
    }

    override fun stop() {
        stopInternal(resetFile = true)
    }

    override fun release() {
        stopInternal(resetFile = true)
        scope.cancel()
    }

    private fun startProgressUpdates() {
        stopProgressUpdates()
        progressJob = scope.launch {
            while (isActive) {
                val player = mediaPlayer ?: break
                val playing = runCatching { player.isPlaying }.getOrDefault(false)
                val pos = runCatching { player.currentPosition.toLong() }.getOrDefault(0L)
                val duration = runCatching { player.duration.toLong() }.getOrDefault(_playbackState.value.durationMs)
                _playbackState.value = _playbackState.value.copy(
                    isPlaying = playing,
                    positionMs = pos.coerceAtLeast(0L),
                    durationMs = duration.coerceAtLeast(0L),
                )
                if (!playing) break
                delay(PROGRESS_POLL_INTERVAL_MS)
            }
        }
    }

    private fun stopProgressUpdates() {
        progressJob?.cancel()
        progressJob = null
    }

    private fun stopInternal(resetFile: Boolean) {
        stopProgressUpdates()
        val player = mediaPlayer
        mediaPlayer = null
        if (player != null) {
            runCatching {
                if (player.isPlaying) player.stop()
            }
            runCatching { player.reset() }
            runCatching { player.release() }
        }
        if (resetFile) {
            loadedFilePath = null
            _playbackState.value = AudioPlaybackState()
        }
    }

    private companion object {
        const val PROGRESS_POLL_INTERVAL_MS = 100L
    }
}

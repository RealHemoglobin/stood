package com.quantizity.stoodKeyboard.data.tts

import android.content.ComponentCallbacks2
import com.quantizity.stoodKeyboard.audio.AudioFileStorage
import com.quantizity.stoodKeyboard.domain.tts.TtsEngine
import com.quantizity.stoodKeyboard.domain.tts.TtsEngineState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Coordina la vida del motor nativo `neutts-mini-1` entre la app principal (`MainActivity`)
 * y el teclado (`StoodInputMethodService`).
 *
 * - Libera el motor automáticamente tras [idleTimeoutMs] en segundo plano (cuando ni la app
 *   ni el IME están visibles/activos).
 * - Libera inmediatamente (o de forma diferida si hay síntesis en curso) ante eventos de
 *   presión de memoria del sistema (`onTrimMemory` / `onLowMemory`).
 * - Limpia archivos `.m4a` temporales antiguos en el momento de liberar memoria.
 */
class TtsEngineMemoryManager(
    private val ttsEngine: TtsEngine,
    private val scope: CoroutineScope,
    private val audioFileStorage: AudioFileStorage? = null,
    private val idleTimeoutMs: Long = DEFAULT_IDLE_TIMEOUT_MS,
    private val logger: (String) -> Unit = {},
) {
    private val lock = Any()
    private var appInForeground: Boolean = false
    private var imeVisible: Boolean = false
    private var idleReleaseJob: Job? = null

    fun setAppForeground(inForeground: Boolean) {
        synchronized(lock) {
            appInForeground = inForeground
            updateIdleTimerLocked()
        }
    }

    fun setImeVisible(visible: Boolean) {
        synchronized(lock) {
            imeVisible = visible
            updateIdleTimerLocked()
        }
    }

    /**
     * Reinicia o cancela el temporizador de inactividad cuando ocurre una interacción
     * o síntesis explícita con el motor.
     */
    fun notifyEngineActivity() {
        synchronized(lock) {
            cancelIdleTimerLocked()
            if (!appInForeground && !imeVisible) {
                scheduleIdleTimerLocked()
            }
        }
    }

    fun onTrimMemory(level: Int) {
        val shouldRelease = synchronized(lock) {
            when {
                level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND -> true
                level == LEGACY_TRIM_MEMORY_RUNNING_LOW -> true
                level == LEGACY_TRIM_MEMORY_RUNNING_CRITICAL -> true
                level == ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> !imeVisible
                else -> false
            }
        }
        if (shouldRelease) {
            releaseNow("onTrimMemory(level=$level)")
        }
    }

    fun onLowMemory() {
        releaseNow("onLowMemory()")
    }

    private fun updateIdleTimerLocked() {
        if (appInForeground || imeVisible) {
            cancelIdleTimerLocked()
        } else {
            scheduleIdleTimerLocked()
        }
    }

    private fun scheduleIdleTimerLocked() {
        cancelIdleTimerLocked()
        idleReleaseJob = scope.launch {
            delay(idleTimeoutMs)
            val stillIdle = synchronized(lock) { !appInForeground && !imeVisible }
            if (stillIdle) {
                releaseNow("idle_timeout_${idleTimeoutMs}ms")
            }
        }
    }

    private fun cancelIdleTimerLocked() {
        idleReleaseJob?.cancel()
        idleReleaseJob = null
    }

    private fun releaseNow(reason: String) {
        synchronized(lock) {
            cancelIdleTimerLocked()
        }
        val currentState = ttsEngine.state.value
        if (currentState !is TtsEngineState.Uninitialized) {
            logger("Motor NeuTTS liberado ($reason)")
            ttsEngine.release()
        }
        runCatching { audioFileStorage?.pruneOldFiles() }
    }

    companion object {
        const val DEFAULT_IDLE_TIMEOUT_MS: Long = 2L * 60L * 1_000L
        private const val LEGACY_TRIM_MEMORY_RUNNING_LOW = 10
        private const val LEGACY_TRIM_MEMORY_RUNNING_CRITICAL = 15
    }
}

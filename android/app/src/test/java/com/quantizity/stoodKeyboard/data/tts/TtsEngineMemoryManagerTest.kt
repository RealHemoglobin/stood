package com.quantizity.stoodKeyboard.data.tts

import android.content.ComponentCallbacks2
import com.quantizity.stoodKeyboard.audio.AudioFileStorage
import com.quantizity.stoodKeyboard.domain.tts.TtsEngine
import com.quantizity.stoodKeyboard.domain.tts.TtsEngineState
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TtsEngineMemoryManagerTest {

    @Test
    fun `releases engine after idle timeout when both app and IME are hidden`() = runTest {
        val state = MutableStateFlow<TtsEngineState>(TtsEngineState.Ready)
        val engine = mockk<TtsEngine>(relaxed = true)
        every { engine.state } returns state
        val storage = mockk<AudioFileStorage>(relaxed = true)

        val manager = TtsEngineMemoryManager(
            ttsEngine = engine,
            scope = backgroundScope,
            audioFileStorage = storage,
            idleTimeoutMs = 120_000L,
        )

        manager.setAppForeground(false)
        manager.setImeVisible(false)

        advanceTimeBy(119_999L)
        runCurrent()
        verify(exactly = 0) { engine.release() }

        advanceTimeBy(2L)
        runCurrent()
        verify(exactly = 1) { engine.release() }
        verify(exactly = 1) { storage.pruneOldFiles() }
    }

    @Test
    fun `cancels idle timer when IME becomes visible before timeout`() = runTest {
        val state = MutableStateFlow<TtsEngineState>(TtsEngineState.Ready)
        val engine = mockk<TtsEngine>(relaxed = true)
        every { engine.state } returns state

        val manager = TtsEngineMemoryManager(
            ttsEngine = engine,
            scope = backgroundScope,
            idleTimeoutMs = 120_000L,
        )

        manager.setAppForeground(false)
        manager.setImeVisible(false)
        advanceTimeBy(60_000L)
        runCurrent()

        manager.setImeVisible(true)
        advanceTimeBy(180_000L)
        runCurrent()

        verify(exactly = 0) { engine.release() }
    }

    @Test
    fun `onTrimMemory background releases engine immediately`() = runTest {
        val state = MutableStateFlow<TtsEngineState>(TtsEngineState.Ready)
        val engine = mockk<TtsEngine>(relaxed = true)
        every { engine.state } returns state

        val manager = TtsEngineMemoryManager(
            ttsEngine = engine,
            scope = backgroundScope,
        )

        manager.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND)
        verify(exactly = 1) { engine.release() }
    }

    @Test
    fun `onTrimMemory UI_HIDDEN does not release when IME is visible`() = runTest {
        val state = MutableStateFlow<TtsEngineState>(TtsEngineState.Ready)
        val engine = mockk<TtsEngine>(relaxed = true)
        every { engine.state } returns state

        val manager = TtsEngineMemoryManager(
            ttsEngine = engine,
            scope = backgroundScope,
        )

        manager.setImeVisible(true)
        manager.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
        verify(exactly = 0) { engine.release() }

        manager.setImeVisible(false)
        manager.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
        verify(exactly = 1) { engine.release() }
    }

    @Test
    fun `onLowMemory releases engine immediately`() = runTest {
        val state = MutableStateFlow<TtsEngineState>(TtsEngineState.Ready)
        val engine = mockk<TtsEngine>(relaxed = true)
        every { engine.state } returns state

        val manager = TtsEngineMemoryManager(
            ttsEngine = engine,
            scope = backgroundScope,
        )

        manager.onLowMemory()
        verify(exactly = 1) { engine.release() }
    }
}

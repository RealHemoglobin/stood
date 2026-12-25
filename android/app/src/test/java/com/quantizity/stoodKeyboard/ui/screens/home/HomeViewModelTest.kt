package com.quantizity.stoodKeyboard.ui.screens.home

import com.quantizity.stoodKeyboard.audio.AudioPlayer
import com.quantizity.stoodKeyboard.domain.model.SupportedLanguage
import com.quantizity.stoodKeyboard.domain.tts.SynthesisResult
import com.quantizity.stoodKeyboard.domain.tts.TtsEngine
import com.quantizity.stoodKeyboard.domain.tts.TtsEngineState
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @BeforeEach
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @AfterEach
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `initializeEngine delegates to TtsEngine`() = runTest {
        val engineState = MutableStateFlow<TtsEngineState>(TtsEngineState.Uninitialized)
        val playingState = MutableStateFlow(false)
        val engine = mockk<TtsEngine> {
            every { state } returns engineState
            coEvery { initialize() } just runs
        }
        val player = mockk<AudioPlayer> {
            every { isPlaying } returns playingState
            every { stop() } just runs
        }

        val viewModel = HomeViewModel(engine, player, autoInitialize = true)
        advanceUntilIdle()

        coVerify(exactly = 1) { engine.initialize() }
        viewModel.stopPlayback()
        verify(exactly = 1) { player.stop() }
    }

    @Test
    fun `synthesizeAndPlay updates latency metrics and plays audio on success`() = runTest {
        val engineState = MutableStateFlow<TtsEngineState>(TtsEngineState.Ready)
        val playingState = MutableStateFlow(false)
        val pcm = ShortArray(12_000) { 10 }
        val result = SynthesisResult(
            pcm16 = pcm,
            sampleRateHz = 24_000,
            synthesisTimeMs = 80L,
            audioDurationMs = 500L,
        )

        val engine = mockk<TtsEngine> {
            every { state } returns engineState
            coEvery { synthesize("Hello world", SupportedLanguage.EN) } returns Result.success(result)
        }
        val player = mockk<AudioPlayer> {
            every { isPlaying } returns playingState
            every { stop() } just runs
            every { play(pcm, 24_000, any()) } just runs
        }

        val viewModel = HomeViewModel(engine, player, autoInitialize = false)
        viewModel.onLanguageSelected(SupportedLanguage.EN)
        viewModel.onInputTextChanged("Hello world")
        viewModel.synthesizeAndPlay()
        advanceUntilIdle()

        assertEquals(80L, viewModel.uiState.value.lastSynthesisTimeMs)
        assertEquals(500L, viewModel.uiState.value.lastAudioDurationMs)
        assertNull(viewModel.uiState.value.errorMessage)
        verify(exactly = 1) { player.play(pcm, 24_000, any()) }
    }

    @Test
    fun `synthesizeAndPlay shows validation error for blank text`() = runTest {
        val engineState = MutableStateFlow<TtsEngineState>(TtsEngineState.Ready)
        val playingState = MutableStateFlow(false)
        val engine = mockk<TtsEngine> {
            every { state } returns engineState
        }
        val player = mockk<AudioPlayer> {
            every { isPlaying } returns playingState
            every { stop() } just runs
        }

        val viewModel = HomeViewModel(engine, player, autoInitialize = false)
        viewModel.onInputTextChanged("   ")
        viewModel.synthesizeAndPlay()
        advanceUntilIdle()

        assertNotNull(viewModel.uiState.value.errorMessage)
        coVerify(exactly = 0) { engine.synthesize(any(), any()) }
    }
}

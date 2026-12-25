package com.quantizity.stoodKeyboard.ui.screens.home

import com.quantizity.stoodKeyboard.audio.AudioFilePlayer
import com.quantizity.stoodKeyboard.audio.AudioPlaybackState
import com.quantizity.stoodKeyboard.domain.model.AppSettings
import com.quantizity.stoodKeyboard.domain.model.SupportedLanguage
import com.quantizity.stoodKeyboard.domain.model.VoiceProfile
import com.quantizity.stoodKeyboard.domain.pipeline.GeneratedVoiceAudio
import com.quantizity.stoodKeyboard.domain.pipeline.PipelineStage
import com.quantizity.stoodKeyboard.domain.pipeline.VoiceTranslationPipeline
import com.quantizity.stoodKeyboard.domain.repository.SettingsRepository
import com.quantizity.stoodKeyboard.domain.repository.VoiceProfileRepository
import com.quantizity.stoodKeyboard.domain.translation.TranslationException
import com.quantizity.stoodKeyboard.domain.tts.TtsEngine
import com.quantizity.stoodKeyboard.domain.tts.TtsEngineState
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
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
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.io.File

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

    private fun sampleAudio(file: File = File("/tmp/stood_en_1.m4a")) = GeneratedVoiceAudio(
        originalText = "Hola",
        synthesizedText = "Hello",
        sourceLanguage = SupportedLanguage.ES,
        targetLanguage = SupportedLanguage.EN,
        wasAutoDetected = false,
        wasTranslated = true,
        voiceProfileName = "Mi voz",
        audioFile = file,
        fileSizeBytes = 8_192L,
        audioDurationMs = 1_200L,
        translationTimeMs = 100L,
        synthesisTimeMs = 80L,
        encodingTimeMs = 25L,
    )

    @Test
    fun `initializeEngine delegates to TtsEngine`() = runTest {
        val engineState = MutableStateFlow<TtsEngineState>(TtsEngineState.Uninitialized)
        val playbackState = MutableStateFlow(AudioPlaybackState())
        val engine = mockk<TtsEngine> {
            every { state } returns engineState
            coEvery { initialize() } just runs
        }
        val player = mockk<AudioFilePlayer>(relaxed = true) {
            every { this@mockk.playbackState } returns playbackState
        }
        val pipeline = mockk<VoiceTranslationPipeline>(relaxed = true)

        val viewModel = HomeViewModel(engine, player, pipeline, autoInitialize = true)
        advanceUntilIdle()

        coVerify(exactly = 1) { engine.initialize() }
        viewModel.stopPlayback()
        verify(exactly = 1) { player.stop() }
    }

    @Test
    fun `generateAudio runs pipeline and stores generated audio on success`() = runTest {
        val generated = sampleAudio()
        val engineState = MutableStateFlow<TtsEngineState>(TtsEngineState.Ready)
        val playbackState = MutableStateFlow(AudioPlaybackState())
        val engine = mockk<TtsEngine> {
            every { state } returns engineState
        }
        val player = mockk<AudioFilePlayer>(relaxed = true) {
            every { this@mockk.playbackState } returns playbackState
        }
        val pipeline = mockk<VoiceTranslationPipeline> {
            coEvery {
                execute(
                    text = "Hola",
                    sourceLanguage = SupportedLanguage.ES,
                    targetLanguage = SupportedLanguage.EN,
                    voiceProfile = null,
                    onStageChanged = any(),
                )
            } coAnswers {
                val callback = arg<(PipelineStage) -> Unit>(4)
                callback(PipelineStage.TRANSLATING)
                callback(PipelineStage.SYNTHESIZING)
                callback(PipelineStage.ENCODING)
                Result.success(generated)
            }
        }

        val viewModel = HomeViewModel(engine, player, pipeline, autoInitialize = false)
        viewModel.onInputTextChanged("Hola")
        viewModel.generateAudio()
        advanceUntilIdle()

        assertEquals(generated, viewModel.uiState.value.generatedAudio)
        assertNull(viewModel.uiState.value.currentStage)
        assertNull(viewModel.uiState.value.errorMessage)
    }

    @Test
    fun `generateAudio exposes missingLanguagePacks when ModelsNotDownloaded is returned`() = runTest {
        val engineState = MutableStateFlow<TtsEngineState>(TtsEngineState.Ready)
        val playbackState = MutableStateFlow(AudioPlaybackState())
        val engine = mockk<TtsEngine> {
            every { state } returns engineState
        }
        val player = mockk<AudioFilePlayer>(relaxed = true) {
            every { this@mockk.playbackState } returns playbackState
        }
        val missingError = TranslationException.ModelsNotDownloaded(setOf(SupportedLanguage.JA))
        val pipeline = mockk<VoiceTranslationPipeline> {
            coEvery { execute(any(), any(), any(), any(), any()) } returns Result.failure(missingError)
        }

        val viewModel = HomeViewModel(engine, player, pipeline, autoInitialize = false)
        viewModel.onTargetLanguageSelected(SupportedLanguage.JA)
        viewModel.onInputTextChanged("Hola")
        viewModel.generateAudio()
        advanceUntilIdle()

        assertEquals(setOf(SupportedLanguage.JA), viewModel.uiState.value.missingLanguagePacks)
        assertNotNull(viewModel.uiState.value.errorMessage)
    }

    @Test
    fun `cancelGeneration stops in-flight job and clears currentStage`() = runTest {
        val gate = CompletableDeferred<Result<GeneratedVoiceAudio>>()
        val engineState = MutableStateFlow<TtsEngineState>(TtsEngineState.Ready)
        val playbackState = MutableStateFlow(AudioPlaybackState())
        val engine = mockk<TtsEngine> {
            every { state } returns engineState
        }
        val player = mockk<AudioFilePlayer>(relaxed = true) {
            every { this@mockk.playbackState } returns playbackState
        }
        val pipeline = mockk<VoiceTranslationPipeline> {
            coEvery { execute(any(), any(), any(), any(), any()) } coAnswers { gate.await() }
        }

        val viewModel = HomeViewModel(engine, player, pipeline, autoInitialize = false)
        viewModel.onInputTextChanged("Hola")
        viewModel.generateAudio()
        testScheduler.runCurrent()
        assertEquals(PipelineStage.TRANSLATING, viewModel.uiState.value.currentStage)

        viewModel.cancelGeneration()
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isGenerating)
        assertNull(viewModel.uiState.value.generatedAudio)
    }

    @Test
    fun `swapLanguages exchanges source and target when source is manual`() = runTest {
        val engineState = MutableStateFlow<TtsEngineState>(TtsEngineState.Ready)
        val playbackState = MutableStateFlow(AudioPlaybackState())
        val engine = mockk<TtsEngine> { every { state } returns engineState }
        val player = mockk<AudioFilePlayer>(relaxed = true) {
            every { this@mockk.playbackState } returns playbackState
        }
        val pipeline = mockk<VoiceTranslationPipeline>(relaxed = true)

        val viewModel = HomeViewModel(engine, player, pipeline, autoInitialize = false)
        viewModel.onSourceLanguageSelected(SupportedLanguage.ES)
        viewModel.onTargetLanguageSelected(SupportedLanguage.FR)
        viewModel.onSwapLanguages()

        assertEquals(SupportedLanguage.FR, viewModel.uiState.value.sourceLanguage)
        assertEquals(SupportedLanguage.ES, viewModel.uiState.value.targetLanguage)

        viewModel.onSourceLanguageSelected(null)
        viewModel.onSwapLanguages()
        assertNull(viewModel.uiState.value.sourceLanguage)
        assertEquals(SupportedLanguage.ES, viewModel.uiState.value.targetLanguage)
    }

    @Test
    fun `onVoiceProfileSelected updates state and persists active profile id`() = runTest {
        val profile = VoiceProfile(
            id = "u1",
            name = "Mi voz",
            mtvFilePath = "/tmp/u1.mtv",
            languageCode = "es",
            transcript = "Hola",
            durationMs = 6_000L,
            createdAtEpochMs = 1L,
        )
        val engineState = MutableStateFlow<TtsEngineState>(TtsEngineState.Ready)
        val playbackState = MutableStateFlow(AudioPlaybackState())
        val engine = mockk<TtsEngine> { every { state } returns engineState }
        val player = mockk<AudioFilePlayer>(relaxed = true) {
            every { this@mockk.playbackState } returns playbackState
        }
        val pipeline = mockk<VoiceTranslationPipeline>(relaxed = true)
        val profileRepo = mockk<VoiceProfileRepository> {
            every { profiles } returns MutableStateFlow(listOf(profile))
        }
        val settingsRepo = mockk<SettingsRepository> {
            every { settings } returns MutableStateFlow(AppSettings(activeVoiceProfileId = null))
            coEvery { setActiveVoiceProfileId("u1") } just runs
        }

        val viewModel = HomeViewModel(
            ttsEngine = engine,
            audioFilePlayer = player,
            voiceTranslationPipeline = pipeline,
            voiceProfileRepository = profileRepo,
            settingsRepository = settingsRepo,
            autoInitialize = false,
        )
        advanceUntilIdle()
        viewModel.onVoiceProfileSelected(profile)
        advanceUntilIdle()

        assertEquals(profile, viewModel.uiState.value.activeVoiceProfile)
        coVerify(exactly = 1) { settingsRepo.setActiveVoiceProfileId("u1") }
    }

    @Test
    fun `togglePlayback plays and pauses generated audio file`() = runTest {
        val generated = sampleAudio()
        val engineState = MutableStateFlow<TtsEngineState>(TtsEngineState.Ready)
        val playbackState = MutableStateFlow(AudioPlaybackState())
        val engine = mockk<TtsEngine> { every { state } returns engineState }
        val player = mockk<AudioFilePlayer>(relaxed = true) {
            every { this@mockk.playbackState } returns playbackState
            every { playOrResume(generated.audioFile) } returns Result.success(Unit)
        }
        val pipeline = mockk<VoiceTranslationPipeline> {
            coEvery { execute(any(), any(), any(), any(), any()) } returns Result.success(generated)
        }

        val viewModel = HomeViewModel(engine, player, pipeline, autoInitialize = false)
        viewModel.onInputTextChanged("Hola")
        viewModel.generateAudio()
        advanceUntilIdle()

        viewModel.togglePlayback()
        verify(exactly = 1) { player.playOrResume(generated.audioFile) }

        playbackState.value = AudioPlaybackState(
            filePath = generated.audioFile.absolutePath,
            isPlaying = true,
            positionMs = 200L,
            durationMs = 1_200L,
        )
        advanceUntilIdle()

        viewModel.togglePlayback()
        verify(exactly = 1) { player.pause() }
    }
}

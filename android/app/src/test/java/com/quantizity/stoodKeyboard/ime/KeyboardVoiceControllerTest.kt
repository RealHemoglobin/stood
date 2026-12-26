package com.quantizity.stoodKeyboard.ime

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
import com.quantizity.stoodKeyboard.domain.translation.LanguageModelManager
import com.quantizity.stoodKeyboard.domain.translation.TranslationException
import com.quantizity.stoodKeyboard.domain.tts.TtsEngine
import com.quantizity.stoodKeyboard.domain.tts.TtsEngineState
import com.quantizity.stoodKeyboard.ui.common.UiText
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class KeyboardVoiceControllerTest {

    private val sampleProfile = VoiceProfile(
        id = "user-1",
        name = "Mi voz",
        mtvFilePath = "/tmp/mi_voz.mtv",
        languageCode = "es",
        transcript = "Hola",
        durationMs = 6_000L,
        createdAtEpochMs = 1L,
    )

    private fun sampleAudio() = GeneratedVoiceAudio(
        originalText = "Hola mundo",
        synthesizedText = "Hello world",
        sourceLanguage = SupportedLanguage.ES,
        targetLanguage = SupportedLanguage.EN,
        wasAutoDetected = false,
        wasTranslated = true,
        voiceProfileName = "Mi voz",
        audioFile = File("/tmp/stood_en_1.m4a"),
        fileSizeBytes = 8_192L,
        audioDurationMs = 1_500L,
        translationTimeMs = 120L,
        synthesisTimeMs = 90L,
        encodingTimeMs = 30L,
    )

    private class TestFixture(
        val scope: CoroutineScope,
        initialSettings: AppSettings = AppSettings(
            sourceLanguageCode = "es",
            targetLanguageCode = "en",
            activeVoiceProfileId = "user-1",
        ),
        initialEngineState: TtsEngineState = TtsEngineState.Uninitialized,
    ) {
        val settingsFlow = MutableStateFlow(initialSettings)
        val profilesFlow = MutableStateFlow(emptyList<VoiceProfile>())
        val engineStateFlow = MutableStateFlow(initialEngineState)
        val playbackStateFlow = MutableStateFlow(AudioPlaybackState())

        val settingsRepository = mockk<SettingsRepository>(relaxed = true) {
            every { settings } returns settingsFlow
        }
        val voiceProfileRepository = mockk<VoiceProfileRepository> {
            every { profiles } returns profilesFlow
        }
        val languageModelManager = mockk<LanguageModelManager>(relaxed = true) {
            every { languagePacks } returns MutableStateFlow(emptyList())
        }
        val ttsEngine = mockk<TtsEngine> {
            every { state } returns engineStateFlow
            coEvery { initialize() } coAnswers {
                engineStateFlow.value = TtsEngineState.Ready
            }
        }
        val pipeline = mockk<VoiceTranslationPipeline>(relaxed = true)
        val audioFilePlayer = mockk<AudioFilePlayer>(relaxed = true) {
            every { playbackState } returns playbackStateFlow
            every { playOrResume(any()) } returns Result.success(Unit)
        }
        val imeConnection = mockk<ImeConnection>(relaxed = true)
        val audioSender = mockk<KeyboardAudioSender>(relaxed = true)

        val controller = KeyboardVoiceController(
            settingsRepository = settingsRepository,
            voiceProfileRepository = voiceProfileRepository,
            builtInVoicesProvider = { emptyList() },
            languageModelManager = languageModelManager,
            ttsEngine = ttsEngine,
            voiceTranslationPipeline = pipeline,
            audioFilePlayer = audioFilePlayer,
            imeConnection = imeConnection,
            keyboardAudioSender = audioSender,
            scope = scope,
        )
    }

    @Test
    fun `does not initialize TtsEngine when controller is created`() = runTest(UnconfinedTestDispatcher()) {
        val fixture = TestFixture(backgroundScope)
        advanceUntilIdle()

        coVerify(exactly = 0) { fixture.ttsEngine.initialize() }
        assertEquals(VoicePipelineUiStatus.Idle, fixture.controller.uiState.value.pipelineStatus)
    }

    @Test
    fun `generates audio lazily initializing TtsEngine and transitions to Ready`() = runTest(UnconfinedTestDispatcher()) {
        val audio = sampleAudio()
        val fixture = TestFixture(backgroundScope, initialEngineState = TtsEngineState.Uninitialized)
        fixture.profilesFlow.value = listOf(sampleProfile)
        every { fixture.imeConnection.readFullText(any()) } returns "Hola mundo"
        coEvery {
            fixture.pipeline.execute(
                text = "Hola mundo",
                sourceLanguage = SupportedLanguage.ES,
                targetLanguage = SupportedLanguage.EN,
                voiceProfile = sampleProfile,
                onStageChanged = any(),
            )
        } coAnswers {
            val onStage = arg<(PipelineStage) -> Unit>(4)
            onStage(PipelineStage.TRANSLATING)
            onStage(PipelineStage.SYNTHESIZING)
            onStage(PipelineStage.ENCODING)
            Result.success(audio)
        }

        advanceUntilIdle()
        fixture.controller.onGenerateVoiceAudio(isSensitiveField = false)
        advanceUntilIdle()

        coVerify(exactly = 1) { fixture.ttsEngine.initialize() }
        val status = fixture.controller.uiState.value.pipelineStatus
        assertTrue(status is VoicePipelineUiStatus.Ready)
        assertEquals(audio, (status as VoicePipelineUiStatus.Ready).audio)
    }

    @Test
    fun `returns error without touching text or engine on sensitive field`() = runTest(UnconfinedTestDispatcher()) {
        val fixture = TestFixture(backgroundScope)
        advanceUntilIdle()

        fixture.controller.onGenerateVoiceAudio(isSensitiveField = true)
        advanceUntilIdle()

        val status = fixture.controller.uiState.value.pipelineStatus
        assertTrue(status is VoicePipelineUiStatus.Error)
        verify(exactly = 0) { fixture.imeConnection.readFullText(any()) }
        coVerify(exactly = 0) { fixture.ttsEngine.initialize() }
    }

    @Test
    fun `returns error with canOpenApp true when language pack is missing`() = runTest(UnconfinedTestDispatcher()) {
        val fixture = TestFixture(backgroundScope, initialEngineState = TtsEngineState.Ready)
        every { fixture.imeConnection.readFullText(any()) } returns "Hola"
        coEvery { fixture.pipeline.execute(any(), any(), any(), any(), any()) } returns
            Result.failure(TranslationException.ModelsNotDownloaded(setOf(SupportedLanguage.JA)))

        advanceUntilIdle()
        fixture.controller.onGenerateVoiceAudio(isSensitiveField = false)
        advanceUntilIdle()

        val status = fixture.controller.uiState.value.pipelineStatus as VoicePipelineUiStatus.Error
        assertTrue(status.canOpenApp)
    }

    @Test
    fun `cancelling generation resets state to Idle and preserves text`() = runTest(StandardTestDispatcher()) {
        val gate = CompletableDeferred<Result<GeneratedVoiceAudio>>()
        val fixture = TestFixture(backgroundScope, initialEngineState = TtsEngineState.Ready)
        every { fixture.imeConnection.readFullText(any()) } returns "Hola"
        coEvery { fixture.pipeline.execute(any(), any(), any(), any(), any()) } coAnswers { gate.await() }

        advanceUntilIdle()
        fixture.controller.onGenerateVoiceAudio(isSensitiveField = false)
        testScheduler.runCurrent()
        assertTrue(fixture.controller.uiState.value.pipelineStatus is VoicePipelineUiStatus.Processing)

        fixture.controller.onCancelGeneration()
        advanceUntilIdle()

        assertEquals(VoicePipelineUiStatus.Idle, fixture.controller.uiState.value.pipelineStatus)
        verify(exactly = 0) { fixture.imeConnection.clearCurrentText() }
    }

    @Test
    fun `sending audio successfully clears text and resets to Idle`() = runTest(UnconfinedTestDispatcher()) {
        val audio = sampleAudio()
        val fixture = TestFixture(backgroundScope, initialEngineState = TtsEngineState.Ready)
        every { fixture.imeConnection.readFullText(any()) } returns "Hola mundo"
        coEvery { fixture.pipeline.execute(any(), any(), any(), any(), any()) } returns Result.success(audio)
        every {
            fixture.audioSender.send(audio.audioFile, any(), "com.whatsapp", null, any(), any())
        } returns AudioSendResult.SharedToActiveApp("com.whatsapp")

        advanceUntilIdle()
        fixture.controller.onGenerateVoiceAudio(isSensitiveField = false)
        advanceUntilIdle()

        var clearedCallbackInvoked = false
        val result = fixture.controller.onSendGeneratedAudio(
            targetPackageName = "com.whatsapp",
            editorInfo = null,
            onTextCleared = { clearedCallbackInvoked = true },
        )

        assertEquals(AudioSendResult.SharedToActiveApp("com.whatsapp"), result)
        assertTrue(clearedCallbackInvoked)
        verify(exactly = 1) { fixture.imeConnection.clearCurrentText() }
        assertEquals(VoicePipelineUiStatus.Idle, fixture.controller.uiState.value.pipelineStatus)
    }

    @Test
    fun `sending audio failure keeps generated audio and does not clear text`() = runTest(UnconfinedTestDispatcher()) {
        val audio = sampleAudio()
        val fixture = TestFixture(backgroundScope, initialEngineState = TtsEngineState.Ready)
        every { fixture.imeConnection.readFullText(any()) } returns "Hola mundo"
        coEvery { fixture.pipeline.execute(any(), any(), any(), any(), any()) } returns Result.success(audio)
        every {
            fixture.audioSender.send(any(), any(), any(), any(), any(), any())
        } returns AudioSendResult.Failed(UiText.DynamicString("Sin apps compatibles"))

        advanceUntilIdle()
        fixture.controller.onGenerateVoiceAudio(isSensitiveField = false)
        advanceUntilIdle()

        fixture.controller.onSendGeneratedAudio(
            targetPackageName = "com.example.chat",
            editorInfo = null,
        )

        verify(exactly = 0) { fixture.imeConnection.clearCurrentText() }
        val status = fixture.controller.uiState.value.pipelineStatus
        assertTrue(status is VoicePipelineUiStatus.Ready)
        assertEquals(UiText.DynamicString("Sin apps compatibles"), (status as VoicePipelineUiStatus.Ready).sendErrorMessage)
    }

    @Test
    fun `discarding generated audio stops preview and preserves text`() = runTest(UnconfinedTestDispatcher()) {
        val audio = sampleAudio()
        val fixture = TestFixture(backgroundScope, initialEngineState = TtsEngineState.Ready)
        every { fixture.imeConnection.readFullText(any()) } returns "Hola mundo"
        coEvery { fixture.pipeline.execute(any(), any(), any(), any(), any()) } returns Result.success(audio)

        advanceUntilIdle()
        fixture.controller.onGenerateVoiceAudio(isSensitiveField = false)
        advanceUntilIdle()

        fixture.controller.onTogglePreviewPlayback()
        verify(exactly = 1) { fixture.audioFilePlayer.playOrResume(audio.audioFile) }

        fixture.controller.onDiscardGeneratedAudio()
        assertEquals(VoicePipelineUiStatus.Idle, fixture.controller.uiState.value.pipelineStatus)
        verify(exactly = 0) { fixture.imeConnection.clearCurrentText() }
        verify(atLeast = 1) { fixture.audioFilePlayer.stop() }
    }

    @Test
    fun `selecting language pair and voice profile persists through SettingsRepository`() = runTest(UnconfinedTestDispatcher()) {
        val fixture = TestFixture(backgroundScope)
        advanceUntilIdle()

        fixture.controller.selectSourceLanguage(SupportedLanguage.FR)
        fixture.controller.selectTargetLanguage(SupportedLanguage.DE)
        fixture.controller.swapLanguages()
        fixture.controller.selectVoiceProfile(sampleProfile)
        advanceUntilIdle()

        coVerify { fixture.settingsRepository.setSourceLanguageCode("fr") }
        coVerify { fixture.settingsRepository.setTargetLanguageCode("de") }
        coVerify { fixture.settingsRepository.setSourceLanguageCode("de") }
        coVerify { fixture.settingsRepository.setTargetLanguageCode("fr") }
        coVerify { fixture.settingsRepository.setActiveVoiceProfileId("user-1") }
        assertEquals(KeyboardPanelMode.KEYBOARD, fixture.controller.uiState.value.panelMode)
    }

    @Test
    fun `onWindowHidden stops preview playback and closes inline panel`() = runTest(UnconfinedTestDispatcher()) {
        val fixture = TestFixture(backgroundScope)
        advanceUntilIdle()

        fixture.controller.openLanguagePicker()
        assertEquals(KeyboardPanelMode.LANGUAGE_PICKER, fixture.controller.uiState.value.panelMode)

        fixture.controller.onWindowHidden()
        assertEquals(KeyboardPanelMode.KEYBOARD, fixture.controller.uiState.value.panelMode)
        verify(atLeast = 1) { fixture.audioFilePlayer.stop() }
        assertFalse(fixture.controller.uiState.value.isSending)
    }
}

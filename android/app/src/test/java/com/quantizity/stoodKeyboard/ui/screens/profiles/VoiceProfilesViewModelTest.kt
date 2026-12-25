package com.quantizity.stoodKeyboard.ui.screens.profiles

import com.quantizity.stoodKeyboard.audio.AudioFileDecoder
import com.quantizity.stoodKeyboard.audio.AudioPlayer
import com.quantizity.stoodKeyboard.audio.AudioRecorder
import com.quantizity.stoodKeyboard.audio.RecordedAudio
import com.quantizity.stoodKeyboard.domain.model.AppSettings
import com.quantizity.stoodKeyboard.domain.model.SupportedLanguage
import com.quantizity.stoodKeyboard.domain.model.VoiceProfile
import com.quantizity.stoodKeyboard.domain.model.VoiceProfileSource
import com.quantizity.stoodKeyboard.domain.repository.SettingsRepository
import com.quantizity.stoodKeyboard.domain.repository.VoiceProfileRepository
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
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class VoiceProfilesViewModelTest {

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
    fun `saving recorded profile activates it and updates feedback`() = runTest {
        val profilesFlow = MutableStateFlow<List<VoiceProfile>>(emptyList())
        val settingsFlow = MutableStateFlow(AppSettings())
        val engineState = MutableStateFlow<TtsEngineState>(TtsEngineState.Ready)
        val recorded = RecordedAudio(ShortArray(16_000) { 10 }, 16_000, 1_000L)
        val createdProfile = VoiceProfile(
            id = "u1",
            name = "Mi voz",
            mtvFilePath = "/tmp/u1.mtv",
            languageCode = "es",
            transcript = "Hola",
            durationMs = 1_000L,
            createdAtEpochMs = 1L,
            source = VoiceProfileSource.RECORDED,
        )

        val profileRepo = mockk<VoiceProfileRepository> {
            every { profiles } returns profilesFlow
            coEvery {
                createProfile("Mi voz", recorded.pcm16, 16_000, 1_000L, any(), SupportedLanguage.ES, VoiceProfileSource.RECORDED)
            } returns Result.success(createdProfile)
        }
        val settingsRepo = mockk<SettingsRepository> {
            every { settings } returns settingsFlow
            coEvery { setActiveVoiceProfileId("u1") } just runs
        }
        val engine = mockk<TtsEngine> {
            every { state } returns engineState
            every { isVoiceEncoderAvailable() } returns true
        }
        val player = mockk<AudioPlayer> {
            every { isPlaying } returns MutableStateFlow(false)
            every { stop() } just runs
        }
        val recorder = mockk<AudioRecorder> {
            every { isRecording } returns MutableStateFlow(false)
            every { amplitudeLevel } returns MutableStateFlow(0f)
            every { elapsedMs } returns MutableStateFlow(0L)
            coEvery { stop() } returns recorded
        }
        val decoder = mockk<AudioFileDecoder>()

        val viewModel = VoiceProfilesViewModel(
            voiceProfileRepository = profileRepo,
            settingsRepository = settingsRepo,
            ttsEngine = engine,
            audioPlayer = player,
            audioRecorder = recorder,
            audioFileDecoder = decoder,
            builtInProfilesProvider = { emptyList() },
        )

        viewModel.openRecorder()
        viewModel.stopRecording()
        advanceUntilIdle()
        viewModel.onRecordingNameChanged("Mi voz")
        viewModel.saveRecordedProfile()
        advanceUntilIdle()

        coVerify(exactly = 1) { settingsRepo.setActiveVoiceProfileId("u1") }
        assertEquals("Mi voz", viewModel.uiState.value.lastCreatedProfileName)
    }

    @Test
    fun `deleting active profile reassigns to next user profile`() = runTest {
        val p1 = VoiceProfile("u1", "Uno", "/tmp/u1.mtv", "es", "a", 5_000L, 2L)
        val p2 = VoiceProfile("u2", "Dos", "/tmp/u2.mtv", "en", "b", 5_000L, 1L)
        val profilesFlow = MutableStateFlow(listOf(p1, p2))
        val settingsFlow = MutableStateFlow(AppSettings(activeVoiceProfileId = "u1"))

        val profileRepo = mockk<VoiceProfileRepository> {
            every { profiles } returns profilesFlow
            coEvery { deleteProfile("u1") } returns Result.success(Unit)
        }
        val settingsRepo = mockk<SettingsRepository> {
            every { settings } returns settingsFlow
            coEvery { setActiveVoiceProfileId("u2") } just runs
        }
        val engine = mockk<TtsEngine> {
            every { state } returns MutableStateFlow(TtsEngineState.Ready)
            every { isVoiceEncoderAvailable() } returns true
        }
        val player = mockk<AudioPlayer> {
            every { isPlaying } returns MutableStateFlow(false)
            every { stop() } just runs
        }
        val recorder = mockk<AudioRecorder> {
            every { isRecording } returns MutableStateFlow(false)
            every { amplitudeLevel } returns MutableStateFlow(0f)
            every { elapsedMs } returns MutableStateFlow(0L)
        }

        val viewModel = VoiceProfilesViewModel(
            voiceProfileRepository = profileRepo,
            settingsRepository = settingsRepo,
            ttsEngine = engine,
            audioPlayer = player,
            audioRecorder = recorder,
            audioFileDecoder = mockk(),
            builtInProfilesProvider = { emptyList() },
        )
        advanceUntilIdle()

        viewModel.requestDeleteProfile(p1)
        viewModel.confirmDeleteProfile()
        advanceUntilIdle()

        coVerify(exactly = 1) { profileRepo.deleteProfile("u1") }
        coVerify(exactly = 1) { settingsRepo.setActiveVoiceProfileId("u2") }
    }

    @Test
    fun `runQuickTest synthesizes with selected profile and plays audio`() = runTest {
        val profile = VoiceProfile("u1", "Mi voz", "/tmp/u1.mtv", "es", "Hola", 5_000L, 1L)
        val pcm = ShortArray(100) { 1 }
        val result = SynthesisResult(pcm, 24_000, 60L, 400L)

        val engine = mockk<TtsEngine> {
            every { state } returns MutableStateFlow(TtsEngineState.Ready)
            every { isVoiceEncoderAvailable() } returns true
            coEvery {
                synthesize(any(), SupportedLanguage.EN, profile.toVoiceReference())
            } returns Result.success(result)
        }
        val player = mockk<AudioPlayer> {
            every { isPlaying } returns MutableStateFlow(false)
            every { stop() } just runs
            every { play(pcm, 24_000, any()) } just runs
        }

        val viewModel = VoiceProfilesViewModel(
            voiceProfileRepository = mockk { every { profiles } returns MutableStateFlow(listOf(profile)) },
            settingsRepository = mockk { every { settings } returns MutableStateFlow(AppSettings(activeVoiceProfileId = "u1")) },
            ttsEngine = engine,
            audioPlayer = player,
            audioRecorder = mockk {
                every { isRecording } returns MutableStateFlow(false)
                every { amplitudeLevel } returns MutableStateFlow(0f)
                every { elapsedMs } returns MutableStateFlow(0L)
            },
            audioFileDecoder = mockk(),
            builtInProfilesProvider = { emptyList() },
        )
        advanceUntilIdle()

        viewModel.onQuickTestLanguageSelected(SupportedLanguage.EN)
        viewModel.runQuickTest()
        advanceUntilIdle()

        assertEquals(60L, viewModel.uiState.value.quickTest.lastSynthesisTimeMs)
        verify(exactly = 1) { player.play(pcm, 24_000, any()) }
    }
}

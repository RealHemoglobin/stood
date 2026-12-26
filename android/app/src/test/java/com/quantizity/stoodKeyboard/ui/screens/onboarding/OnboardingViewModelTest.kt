package com.quantizity.stoodKeyboard.ui.screens.onboarding

import com.quantizity.stoodKeyboard.data.tts.ModelAssetsResult
import com.quantizity.stoodKeyboard.data.tts.ModelIntegrityResult
import com.quantizity.stoodKeyboard.data.tts.NeuTtsModelPaths
import com.quantizity.stoodKeyboard.data.tts.NeuTtsModelStorage
import com.quantizity.stoodKeyboard.domain.model.AppSettings
import com.quantizity.stoodKeyboard.domain.model.VoiceProfile
import com.quantizity.stoodKeyboard.domain.repository.SettingsRepository
import com.quantizity.stoodKeyboard.domain.repository.VoiceProfileRepository
import com.quantizity.stoodKeyboard.domain.storage.StorageSpaceChecker
import com.quantizity.stoodKeyboard.domain.translation.LanguageModelManager
import com.quantizity.stoodKeyboard.domain.translation.LanguagePackInfo
import com.quantizity.stoodKeyboard.domain.tts.TtsEngine
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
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
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class OnboardingViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @BeforeEach
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @AfterEach
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createViewModel(
        modelStorage: NeuTtsModelStorage = mockk(relaxed = true),
        storageSpaceChecker: StorageSpaceChecker = object : StorageSpaceChecker {
            override fun getAvailableBytes(): Long = 1024L * 1024L * 1024L
        },
        settingsRepository: SettingsRepository = mockk(relaxed = true),
        onCompleted: () -> Unit = {},
    ): OnboardingViewModel {
        every { settingsRepository.settings } returns MutableStateFlow(AppSettings())
        coEvery { settingsRepository.setOnboardingCompleted(any()) } returns Unit
        val profileRepo = mockk<VoiceProfileRepository>(relaxed = true)
        every { profileRepo.profiles } returns MutableStateFlow(emptyList<VoiceProfile>())
        val langManager = mockk<LanguageModelManager>(relaxed = true)
        every { langManager.languagePacks } returns MutableStateFlow(emptyList<LanguagePackInfo>())
        val ttsEngine = mockk<TtsEngine>(relaxed = true)

        return OnboardingViewModel(
            settingsRepository = settingsRepository,
            modelStorage = modelStorage,
            storageSpaceChecker = storageSpaceChecker,
            voiceProfileRepository = profileRepo,
            builtInProfilesProvider = { emptyList() },
            languageModelManager = langManager,
            ttsEngine = ttsEngine,
            ioDispatcher = testDispatcher,
            onCompletedCallback = onCompleted,
        )
    }

    @Test
    fun `navigates through all 5 steps skipping optional ones and persists completion`() = runTest {
        val fakeRoot = File("/tmp/stood-onboard")
        val paths = NeuTtsModelPaths(
            rootDir = fakeRoot,
            backboneFile = File(fakeRoot, "b.gguf"),
            decoderFile = File(fakeRoot, "d.gguf"),
            dataDir = File(fakeRoot, "data"),
            voicesDir = File(fakeRoot, "voices"),
        )
        val modelStorage = mockk<NeuTtsModelStorage>()
        every { modelStorage.ensureAssets(verifyChecksums = false) } returns ModelAssetsResult.Ready(paths)
        every { modelStorage.verifyIntegrity() } returns ModelIntegrityResult.Verified(checkedFilesCount = 10)

        val settingsRepo = mockk<SettingsRepository>(relaxed = true)
        var completedCalled = false
        val viewModel = createViewModel(
            modelStorage = modelStorage,
            settingsRepository = settingsRepo,
            onCompleted = { completedCalled = true },
        )

        assertEquals(OnboardingStep.WELCOME, viewModel.uiState.value.currentStep)

        // Paso 1 -> Paso 2 (dispara verificación automática del modelo)
        viewModel.nextStep()
        assertEquals(OnboardingStep.MODEL_CHECK, viewModel.uiState.value.currentStep)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.modelStatus is OnboardingModelStatus.Ready)

        // Paso 2 -> Paso 3 (opcional)
        viewModel.nextStep()
        assertEquals(OnboardingStep.VOICE_PROFILE, viewModel.uiState.value.currentStep)

        // Omitir Paso 3 -> Paso 4 (opcional)
        viewModel.skipCurrentStep()
        assertEquals(OnboardingStep.LANGUAGES, viewModel.uiState.value.currentStep)

        // Omitir Paso 4 -> Paso 5 (Teclado)
        viewModel.skipCurrentStep()
        assertEquals(OnboardingStep.KEYBOARD_SETUP, viewModel.uiState.value.currentStep)

        // Finalizar
        viewModel.completeOnboarding()
        advanceUntilIdle()
        coVerify(exactly = 1) { settingsRepo.setOnboardingCompleted(true) }
        assertTrue(completedCalled)
    }

    @Test
    fun `blocks advancing from MODEL_CHECK when storage is insufficient`() = runTest {
        val modelStorage = mockk<NeuTtsModelStorage>()
        every { modelStorage.ensureAssets(verifyChecksums = false) } returns
            ModelAssetsResult.InsufficientStorage(
                requiredBytes = 200L * 1024L * 1024L,
                availableBytes = 40L * 1024L * 1024L,
            )

        val viewModel = createViewModel(modelStorage = modelStorage)
        viewModel.nextStep()
        advanceUntilIdle()

        assertEquals(OnboardingStep.MODEL_CHECK, viewModel.uiState.value.currentStep)
        assertTrue(viewModel.uiState.value.modelStatus is OnboardingModelStatus.InsufficientStorage)
        // Intentar avanzar no debe cambiar de paso
        viewModel.nextStep()
        assertEquals(OnboardingStep.MODEL_CHECK, viewModel.uiState.value.currentStep)
    }
}

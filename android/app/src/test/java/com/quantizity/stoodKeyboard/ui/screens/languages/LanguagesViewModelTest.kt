package com.quantizity.stoodKeyboard.ui.screens.languages

import com.quantizity.stoodKeyboard.R
import com.quantizity.stoodKeyboard.domain.model.AppSettings
import com.quantizity.stoodKeyboard.domain.model.SupportedLanguage
import com.quantizity.stoodKeyboard.domain.repository.SettingsRepository
import com.quantizity.stoodKeyboard.domain.translation.LanguageModelManager
import com.quantizity.stoodKeyboard.domain.translation.LanguagePackInfo
import com.quantizity.stoodKeyboard.domain.translation.LanguagePackStatus
import com.quantizity.stoodKeyboard.domain.translation.NetworkStatus
import com.quantizity.stoodKeyboard.domain.translation.NetworkStatusProvider
import com.quantizity.stoodKeyboard.domain.translation.TranslationException
import com.quantizity.stoodKeyboard.domain.translation.TranslationResult
import com.quantizity.stoodKeyboard.domain.translation.TranslationService
import com.quantizity.stoodKeyboard.ui.common.UiText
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
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LanguagesViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @BeforeEach
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @AfterEach
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createDeps(
        settingsFlow: MutableStateFlow<AppSettings> = MutableStateFlow(AppSettings()),
        packsFlow: MutableStateFlow<List<LanguagePackInfo>> = MutableStateFlow(
            SupportedLanguage.entries.map {
                LanguagePackInfo(it, LanguagePackStatus.NOT_DOWNLOADED)
            },
        ),
        storageFlow: MutableStateFlow<Long> = MutableStateFlow(0L),
    ): Triple<LanguageModelManager, TranslationService, SettingsRepository> {
        val modelManager = mockk<LanguageModelManager> {
            every { languagePacks } returns packsFlow
            every { totalStorageBytes } returns storageFlow
            coEvery { refreshDownloadedModels() } just runs
            coEvery { downloadModel(any(), any()) } returns Result.success(Unit)
            every { cancelDownload(any()) } just runs
            coEvery { deleteModel(any()) } returns Result.success(Unit)
        }
        val translationService = mockk<TranslationService>(relaxed = true)
        val settingsRepository = mockk<SettingsRepository> {
            every { settings } returns settingsFlow
            coEvery { setAllowMobileDataForModels(any()) } coAnswers {
                val allow = firstArg<Boolean>()
                settingsFlow.value = settingsFlow.value.copy(allowMobileDataForModels = allow)
            }
        }
        return Triple(modelManager, translationService, settingsRepository)
    }

    @Test
    fun `downloadLanguage respects allowMobileDataForModels setting`() = runTest {
        val settingsFlow = MutableStateFlow(AppSettings(allowMobileDataForModels = false))
        val (modelManager, translationService, settingsRepository) = createDeps(settingsFlow)
        val viewModel = LanguagesViewModel(modelManager, translationService, settingsRepository)
        advanceUntilIdle()

        viewModel.downloadLanguage(SupportedLanguage.ES)
        advanceUntilIdle()
        coVerify { modelManager.downloadModel(SupportedLanguage.ES, requireWifi = true) }

        viewModel.setAllowMobileData(true)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.allowMobileDataForModels)

        viewModel.downloadLanguage(SupportedLanguage.FR)
        advanceUntilIdle()
        coVerify { modelManager.downloadModel(SupportedLanguage.FR, requireWifi = false) }
    }

    @Test
    fun `request and confirm delete calls deleteModel`() = runTest {
        val (modelManager, translationService, settingsRepository) = createDeps()
        val viewModel = LanguagesViewModel(modelManager, translationService, settingsRepository)
        advanceUntilIdle()

        viewModel.requestDeleteLanguage(SupportedLanguage.IT)
        assertEquals(SupportedLanguage.IT, viewModel.uiState.value.pendingDeleteLanguage)

        viewModel.confirmDeleteLanguage()
        advanceUntilIdle()
        assertEquals(null, viewModel.uiState.value.pendingDeleteLanguage)
        coVerify { modelManager.deleteModel(SupportedLanguage.IT) }
    }

    @Test
    fun `translate click updates state with detected language and latency`() = runTest {
        val (modelManager, translationService, settingsRepository) = createDeps()
        coEvery {
            translationService.translate("Hola", null, SupportedLanguage.EN)
        } returns Result.success(
            TranslationResult(
                translatedText = "Hello",
                sourceLanguage = SupportedLanguage.ES,
                targetLanguage = SupportedLanguage.EN,
                wasAutoDetected = true,
                translationTimeMs = 85L,
            ),
        )
        val viewModel = LanguagesViewModel(modelManager, translationService, settingsRepository)
        advanceUntilIdle()

        viewModel.onInputTextChange("Hola")
        viewModel.onTranslateClick()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals("Hello", state.translatedText)
        assertEquals(SupportedLanguage.ES, state.detectedSourceLanguage)
        assertTrue(state.wasAutoDetected)
        assertEquals(85L, state.translationTimeMs)
        assertEquals(null, state.translationError)

        // Swapping after auto-detection uses detected source language
        viewModel.onSwapLanguages()
        assertEquals(SupportedLanguage.EN, viewModel.uiState.value.sourceLanguage)
        assertEquals(SupportedLanguage.ES, viewModel.uiState.value.targetLanguage)
    }

    @Test
    fun `translate click surfaces missing models error`() = runTest {
        val (modelManager, translationService, settingsRepository) = createDeps()
        coEvery {
            translationService.translate("Hola", SupportedLanguage.ES, SupportedLanguage.JA)
        } returns Result.failure(
            TranslationException.ModelsNotDownloaded(setOf(SupportedLanguage.JA)),
        )
        val viewModel = LanguagesViewModel(modelManager, translationService, settingsRepository)
        advanceUntilIdle()

        viewModel.onSourceLanguageSelect(SupportedLanguage.ES)
        viewModel.onTargetLanguageSelect(SupportedLanguage.JA)
        viewModel.onInputTextChange("Hola")
        viewModel.onTranslateClick()
        advanceUntilIdle()

        val error = viewModel.uiState.value.translationError
        assertTrue(error is TranslationErrorUi.ModelsNotDownloaded)
        assertEquals(
            setOf(SupportedLanguage.JA),
            (error as TranslationErrorUi.ModelsNotDownloaded).missingLanguages,
        )
    }

    @Test
    fun `downloadLanguage shows wifi error immediately on cellular when mobile data is disabled`() = runTest {
        val settingsFlow = MutableStateFlow(AppSettings(allowMobileDataForModels = false))
        val (modelManager, translationService, settingsRepository) = createDeps(settingsFlow)
        val viewModel = LanguagesViewModel(
            languageModelManager = modelManager,
            translationService = translationService,
            settingsRepository = settingsRepository,
            networkStatusProvider = NetworkStatusProvider { NetworkStatus.CELLULAR_ONLY },
        )
        advanceUntilIdle()

        viewModel.downloadLanguage(SupportedLanguage.FR)
        advanceUntilIdle()

        assertEquals(
            UiText.of(R.string.error_wifi_unavailable),
            viewModel.uiState.value.modelActionError,
        )
        coVerify(exactly = 0) { modelManager.downloadModel(any(), any()) }
    }

    @Test
    fun `downloadLanguage shows network error immediately when offline`() = runTest {
        val (modelManager, translationService, settingsRepository) = createDeps()
        val viewModel = LanguagesViewModel(
            languageModelManager = modelManager,
            translationService = translationService,
            settingsRepository = settingsRepository,
            networkStatusProvider = NetworkStatusProvider { NetworkStatus.NO_CONNECTION },
        )
        advanceUntilIdle()

        viewModel.downloadLanguage(SupportedLanguage.DE)
        advanceUntilIdle()

        assertEquals(
            UiText.of(R.string.error_network_unavailable),
            viewModel.uiState.value.modelActionError,
        )
        coVerify(exactly = 0) { modelManager.downloadModel(any(), any()) }
    }

    @Test
    fun `cancelDownload cancels in-flight job and clears error`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val (modelManager, translationService, settingsRepository) = createDeps()
        coEvery { modelManager.downloadModel(SupportedLanguage.IT, any()) } coAnswers {
            gate.await()
            Result.success(Unit)
        }
        val viewModel = LanguagesViewModel(modelManager, translationService, settingsRepository)
        advanceUntilIdle()

        viewModel.downloadLanguage(SupportedLanguage.IT)
        advanceUntilIdle()

        viewModel.cancelDownload(SupportedLanguage.IT)
        advanceUntilIdle()

        verify(atLeast = 1) { modelManager.cancelDownload(SupportedLanguage.IT) }
        assertEquals(null, viewModel.uiState.value.modelActionError)
    }

    @Test
    fun `enabling mobile data restarts in-flight wifi-only downloads without requireWifi`() = runTest {
        val wifiGate = CompletableDeferred<Unit>()
        val settingsFlow = MutableStateFlow(AppSettings(allowMobileDataForModels = false))
        val (modelManager, translationService, settingsRepository) = createDeps(settingsFlow)
        coEvery { modelManager.downloadModel(SupportedLanguage.PT, true) } coAnswers {
            wifiGate.await()
            Result.success(Unit)
        }
        coEvery { modelManager.downloadModel(SupportedLanguage.PT, false) } returns Result.success(Unit)

        val viewModel = LanguagesViewModel(modelManager, translationService, settingsRepository)
        advanceUntilIdle()

        viewModel.downloadLanguage(SupportedLanguage.PT)
        advanceUntilIdle()
        coVerify(exactly = 1) { modelManager.downloadModel(SupportedLanguage.PT, requireWifi = true) }

        viewModel.setAllowMobileData(true)
        advanceUntilIdle()
        coVerify(exactly = 1) { modelManager.downloadModel(SupportedLanguage.PT, requireWifi = false) }
    }
}

package com.quantizity.stoodKeyboard.ui.screens.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.quantizity.stoodKeyboard.R
import com.quantizity.stoodKeyboard.data.tts.ModelAssetsResult
import com.quantizity.stoodKeyboard.data.tts.ModelIntegrityResult
import com.quantizity.stoodKeyboard.data.tts.NeuTtsModelStorage
import com.quantizity.stoodKeyboard.domain.error.StoodErrorMapper
import com.quantizity.stoodKeyboard.domain.model.SupportedLanguage
import com.quantizity.stoodKeyboard.domain.model.VoiceProfile
import com.quantizity.stoodKeyboard.domain.repository.SettingsRepository
import com.quantizity.stoodKeyboard.domain.repository.VoiceProfileRepository
import com.quantizity.stoodKeyboard.domain.storage.InsufficientStorageException
import com.quantizity.stoodKeyboard.domain.storage.StorageRequirements
import com.quantizity.stoodKeyboard.domain.storage.StorageSpaceChecker
import com.quantizity.stoodKeyboard.domain.translation.LanguageModelManager
import com.quantizity.stoodKeyboard.domain.tts.TtsEngine
import com.quantizity.stoodKeyboard.ime.ImeStatus
import com.quantizity.stoodKeyboard.ui.common.UiText
import com.quantizity.stoodKeyboard.ui.common.displayNameUiText
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class OnboardingViewModel(
    private val settingsRepository: SettingsRepository,
    private val modelStorage: NeuTtsModelStorage,
    private val storageSpaceChecker: StorageSpaceChecker,
    private val voiceProfileRepository: VoiceProfileRepository,
    private val builtInProfilesProvider: () -> List<VoiceProfile>,
    private val languageModelManager: LanguageModelManager,
    private val ttsEngine: TtsEngine,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val onCompletedCallback: () -> Unit = {},
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        OnboardingUiState(
            availableStorageBytes = storageSpaceChecker.getAvailableBytes(),
            builtInProfiles = runCatching { builtInProfilesProvider() }.getOrDefault(emptyList()),
            languagePacks = languageModelManager.languagePacks.value,
        ),
    )
    val uiState: StateFlow<OnboardingUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            voiceProfileRepository.profiles.collect { profiles ->
                _uiState.update { it.copy(userProfiles = profiles) }
            }
        }
        viewModelScope.launch {
            languageModelManager.languagePacks.collect { packs ->
                _uiState.update { it.copy(languagePacks = packs) }
            }
        }
        viewModelScope.launch {
            settingsRepository.settings.collect { settings ->
                _uiState.update { it.copy(allowMobileDataForModels = settings.allowMobileDataForModels) }
            }
        }
    }

    fun nextStep() {
        val current = _uiState.value
        if (!current.canAdvanceFromCurrentStep) return
        if (current.isLastStep) {
            completeOnboarding()
            return
        }
        val next = OnboardingStep.fromIndex(current.currentStep.index + 1)
        _uiState.update { it.copy(currentStep = next, languageErrorMessage = null) }
        onEnteredStep(next)
    }

    fun previousStep() {
        val current = _uiState.value
        if (current.isFirstStep) return
        val prev = OnboardingStep.fromIndex(current.currentStep.index - 1)
        _uiState.update { it.copy(currentStep = prev, languageErrorMessage = null) }
    }

    fun skipCurrentStep() {
        val current = _uiState.value
        if (!current.currentStep.isOptional) return
        val next = OnboardingStep.fromIndex(current.currentStep.index + 1)
        _uiState.update { it.copy(currentStep = next, languageErrorMessage = null) }
        onEnteredStep(next)
    }

    private fun onEnteredStep(step: OnboardingStep) {
        when (step) {
            OnboardingStep.MODEL_CHECK -> {
                if (_uiState.value.modelStatus is OnboardingModelStatus.Idle) {
                    verifyAndPrepareModel()
                }
            }
            OnboardingStep.VOICE_PROFILE -> {
                _uiState.update {
                    it.copy(
                        builtInProfiles = runCatching { builtInProfilesProvider() }.getOrDefault(emptyList()),
                    )
                }
            }
            OnboardingStep.LANGUAGES -> {
                viewModelScope.launch {
                    runCatching { languageModelManager.refreshDownloadedModels() }
                }
            }
            else -> Unit
        }
    }

    fun verifyAndPrepareModel() {
        if (_uiState.value.modelStatus is OnboardingModelStatus.Checking) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    modelStatus = OnboardingModelStatus.Checking,
                    availableStorageBytes = storageSpaceChecker.getAvailableBytes(),
                )
            }

            val assetsResult = withContext(ioDispatcher) {
                modelStorage.ensureAssets(verifyChecksums = false)
            }

            when (assetsResult) {
                is ModelAssetsResult.InsufficientStorage -> {
                    _uiState.update {
                        it.copy(
                            modelStatus = OnboardingModelStatus.InsufficientStorage(
                                requiredBytes = assetsResult.requiredBytes,
                                availableBytes = assetsResult.availableBytes,
                            ),
                            availableStorageBytes = assetsResult.availableBytes,
                        )
                    }
                }
                is ModelAssetsResult.Missing -> {
                    _uiState.update {
                        it.copy(
                            modelStatus = OnboardingModelStatus.Error(
                                message = UiText.of(
                                    R.string.onboarding_model_missing_files,
                                    assetsResult.missingFiles.joinToString(", "),
                                    assetsResult.expectedDir.absolutePath,
                                ),
                            ),
                        )
                    }
                }
                is ModelAssetsResult.Ready -> {
                    val integrityResult = withContext(ioDispatcher) {
                        modelStorage.verifyIntegrity()
                    }
                    when (integrityResult) {
                        is ModelIntegrityResult.Verified -> {
                            _uiState.update {
                                it.copy(
                                    modelStatus = OnboardingModelStatus.Ready(
                                        checkedFilesCount = integrityResult.checkedFilesCount,
                                        repairedFiles = integrityResult.repairedFiles,
                                    ),
                                    availableStorageBytes = storageSpaceChecker.getAvailableBytes(),
                                    builtInProfiles = runCatching { builtInProfilesProvider() }.getOrDefault(emptyList()),
                                )
                            }
                            runCatching { ttsEngine.initialize() }
                        }
                        is ModelIntegrityResult.InsufficientStorage -> {
                            _uiState.update {
                                it.copy(
                                    modelStatus = OnboardingModelStatus.InsufficientStorage(
                                        requiredBytes = integrityResult.requiredBytes,
                                        availableBytes = integrityResult.availableBytes,
                                    ),
                                    availableStorageBytes = integrityResult.availableBytes,
                                )
                            }
                        }
                        is ModelIntegrityResult.Failed -> {
                            _uiState.update {
                                it.copy(
                                    modelStatus = OnboardingModelStatus.Error(
                                        UiText.DynamicString(integrityResult.message),
                                    ),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    fun onMicrophonePermissionResult(granted: Boolean, permanentlyDenied: Boolean = false) {
        _uiState.update {
            it.copy(
                hasMicrophonePermission = granted,
                microphonePermissionDeniedOnce = !granted,
                microphonePermissionPermanentlyDenied = !granted && permanentlyDenied,
            )
        }
    }

    fun downloadLanguage(language: SupportedLanguage) {
        val available = storageSpaceChecker.getAvailableBytes()
        if (available < StorageRequirements.LANGUAGE_MODEL_DOWNLOAD_BYTES) {
            val mapped = StoodErrorMapper.mapThrowable(
                InsufficientStorageException(StorageRequirements.LANGUAGE_MODEL_DOWNLOAD_BYTES, available),
            )
            _uiState.update { it.copy(languageErrorMessage = mapped.message) }
            return
        }

        val requireWifi = !_uiState.value.allowMobileDataForModels
        viewModelScope.launch {
            _uiState.update { it.copy(languageErrorMessage = null) }
            languageModelManager.downloadModel(
                language = language,
                requireWifi = requireWifi,
            ).onFailure { error ->
                val mapped = StoodErrorMapper.mapThrowable(
                    error = error,
                    requireWifi = requireWifi,
                    defaultMessage = UiText.of(
                        R.string.onboarding_languages_error_download,
                        language.displayNameUiText(),
                    ),
                )
                _uiState.update { it.copy(languageErrorMessage = mapped.message) }
            }
        }
    }

    fun setAllowMobileData(allow: Boolean) {
        viewModelScope.launch {
            settingsRepository.setAllowMobileDataForModels(allow)
        }
    }

    fun clearLanguageError() {
        _uiState.update { it.copy(languageErrorMessage = null) }
    }

    fun refreshImeStatus(status: ImeStatus) {
        _uiState.update { it.copy(imeStatus = status) }
    }

    fun completeOnboarding() {
        if (_uiState.value.isCompleting) return
        viewModelScope.launch {
            _uiState.update { it.copy(isCompleting = true) }
            settingsRepository.setOnboardingCompleted(true)
            _uiState.update { it.copy(isCompleting = false) }
            onCompletedCallback()
        }
    }

    companion object {
        fun factory(
            settingsRepository: SettingsRepository,
            modelStorage: NeuTtsModelStorage,
            storageSpaceChecker: StorageSpaceChecker,
            voiceProfileRepository: VoiceProfileRepository,
            builtInProfilesProvider: () -> List<VoiceProfile>,
            languageModelManager: LanguageModelManager,
            ttsEngine: TtsEngine,
            onCompletedCallback: () -> Unit = {},
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                require(modelClass.isAssignableFrom(OnboardingViewModel::class.java)) {
                    "Unknown ViewModel class: ${modelClass.name}"
                }
                return OnboardingViewModel(
                    settingsRepository = settingsRepository,
                    modelStorage = modelStorage,
                    storageSpaceChecker = storageSpaceChecker,
                    voiceProfileRepository = voiceProfileRepository,
                    builtInProfilesProvider = builtInProfilesProvider,
                    languageModelManager = languageModelManager,
                    ttsEngine = ttsEngine,
                    onCompletedCallback = onCompletedCallback,
                ) as T
            }
        }
    }
}

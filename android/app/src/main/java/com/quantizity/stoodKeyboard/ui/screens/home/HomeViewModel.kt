package com.quantizity.stoodKeyboard.ui.screens.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.quantizity.stoodKeyboard.R
import com.quantizity.stoodKeyboard.audio.AudioFilePlayer
import com.quantizity.stoodKeyboard.audio.AudioPlaybackState
import com.quantizity.stoodKeyboard.domain.error.StoodErrorMapper
import com.quantizity.stoodKeyboard.domain.model.SupportedLanguage
import com.quantizity.stoodKeyboard.domain.model.VoiceProfile
import com.quantizity.stoodKeyboard.domain.pipeline.GeneratedVoiceAudio
import com.quantizity.stoodKeyboard.domain.pipeline.PipelineStage
import com.quantizity.stoodKeyboard.domain.pipeline.VoiceTranslationPipeline
import com.quantizity.stoodKeyboard.domain.repository.SettingsRepository
import com.quantizity.stoodKeyboard.domain.repository.VoiceProfileRepository
import com.quantizity.stoodKeyboard.domain.storage.InsufficientStorageException
import com.quantizity.stoodKeyboard.domain.storage.StorageRequirements
import com.quantizity.stoodKeyboard.domain.storage.StorageSpaceChecker
import com.quantizity.stoodKeyboard.domain.translation.TranslationException
import com.quantizity.stoodKeyboard.domain.tts.TtsEngine
import com.quantizity.stoodKeyboard.domain.tts.TtsEngineState
import com.quantizity.stoodKeyboard.domain.tts.TtsErrorKind
import com.quantizity.stoodKeyboard.ui.common.UiText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class HomeUiState(
    val engineState: TtsEngineState = TtsEngineState.Uninitialized,
    val inputText: String = DEFAULT_SAMPLE_TEXT,
    val sourceLanguage: SupportedLanguage? = SupportedLanguage.ES,
    val targetLanguage: SupportedLanguage = SupportedLanguage.EN,
    val availableProfiles: List<VoiceProfile> = emptyList(),
    val activeVoiceProfile: VoiceProfile? = null,
    val currentStage: PipelineStage? = null,
    val generatedAudio: GeneratedVoiceAudio? = null,
    val playbackState: AudioPlaybackState = AudioPlaybackState(),
    val errorMessage: UiText? = null,
    val missingLanguagePacks: Set<SupportedLanguage> = emptySet(),
) {
    val isGenerating: Boolean
        get() = currentStage != null

    val requiresTranslation: Boolean
        get() = sourceLanguage == null || sourceLanguage != targetLanguage

    val canSwapLanguages: Boolean
        get() = sourceLanguage != null && sourceLanguage != targetLanguage && !isGenerating

    val canGenerate: Boolean
        get() = (
            engineState is TtsEngineState.Ready ||
                engineState is TtsEngineState.Uninitialized ||
                (engineState is TtsEngineState.Error && engineState.kind == TtsErrorKind.OUT_OF_MEMORY)
            ) && inputText.isNotBlank() && !isGenerating

    val isCurrentAudioPlaying: Boolean
        get() {
            val filePath = generatedAudio?.audioFile?.absolutePath ?: return false
            return playbackState.filePath == filePath && playbackState.isPlaying
        }

    companion object {
        const val DEFAULT_SAMPLE_TEXT = "Hello, this is a local offline test of Stood."
    }
}

class HomeViewModel(
    private val ttsEngine: TtsEngine,
    private val audioFilePlayer: AudioFilePlayer,
    private val voiceTranslationPipeline: VoiceTranslationPipeline,
    private val voiceProfileRepository: VoiceProfileRepository? = null,
    private val settingsRepository: SettingsRepository? = null,
    private val builtInProfilesProvider: () -> List<VoiceProfile> = { emptyList() },
    private val storageSpaceChecker: StorageSpaceChecker? = null,
    private val onEngineActivity: () -> Unit = {},
    autoInitialize: Boolean = true,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        HomeUiState(
            engineState = ttsEngine.state.value,
            playbackState = audioFilePlayer.playbackState.value,
        ),
    )
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    private var activeGenerationJob: Job? = null

    init {
        viewModelScope.launch {
            ttsEngine.state.collect { engineState ->
                _uiState.update { state ->
                    val builtIns = if (state.availableProfiles.isEmpty() && engineState is TtsEngineState.Ready) {
                        builtInProfilesProvider()
                    } else {
                        state.availableProfiles
                    }
                    state.copy(
                        engineState = engineState,
                        availableProfiles = builtIns,
                        activeVoiceProfile = state.activeVoiceProfile ?: builtIns.firstOrNull(),
                    )
                }
            }
        }
        viewModelScope.launch {
            audioFilePlayer.playbackState.collect { playbackState ->
                _uiState.update { it.copy(playbackState = playbackState) }
            }
        }
        if (voiceProfileRepository != null && settingsRepository != null) {
            viewModelScope.launch {
                combine(
                    voiceProfileRepository.profiles,
                    settingsRepository.settings,
                ) { userProfiles, settings ->
                    val builtIns = builtInProfilesProvider()
                    val all = userProfiles + builtIns
                    val resolved = all.firstOrNull { it.id == settings.activeVoiceProfileId }
                        ?: userProfiles.firstOrNull()
                        ?: builtIns.firstOrNull()
                    Triple(all, resolved, settings)
                }.collect { (allProfiles, resolvedProfile, settings) ->
                    val persistedSource = settings.sourceLanguageCode?.let(SupportedLanguage::fromCode)
                    val persistedTarget = SupportedLanguage.fromCode(settings.targetLanguageCode)
                        ?: SupportedLanguage.EN
                    _uiState.update {
                        it.copy(
                            availableProfiles = allProfiles,
                            activeVoiceProfile = resolvedProfile,
                            sourceLanguage = persistedSource,
                            targetLanguage = persistedTarget,
                        )
                    }
                }
            }
        }
        if (autoInitialize) {
            initializeEngine()
        }
    }

    fun initializeEngine() {
        viewModelScope.launch {
            _uiState.update { it.copy(errorMessage = null, missingLanguagePacks = emptySet()) }
            ttsEngine.initialize()
        }
    }

    fun onInputTextChanged(text: String) {
        _uiState.update {
            it.copy(
                inputText = text,
                errorMessage = null,
                missingLanguagePacks = emptySet(),
            )
        }
    }

    fun onSourceLanguageSelected(language: SupportedLanguage?) {
        _uiState.update {
            it.copy(
                sourceLanguage = language,
                errorMessage = null,
                missingLanguagePacks = emptySet(),
            )
        }
        val repo = settingsRepository ?: return
        viewModelScope.launch {
            repo.setSourceLanguageCode(language?.code)
        }
    }

    fun onTargetLanguageSelected(language: SupportedLanguage) {
        _uiState.update {
            it.copy(
                targetLanguage = language,
                errorMessage = null,
                missingLanguagePacks = emptySet(),
            )
        }
        val repo = settingsRepository ?: return
        viewModelScope.launch {
            repo.setTargetLanguageCode(language.code)
        }
    }

    fun onSwapLanguages() {
        val current = _uiState.value
        val source = current.sourceLanguage ?: return
        if (source == current.targetLanguage) return
        val newSource = current.targetLanguage
        val newTarget = source
        _uiState.update {
            it.copy(
                sourceLanguage = newSource,
                targetLanguage = newTarget,
                errorMessage = null,
                missingLanguagePacks = emptySet(),
            )
        }
        val repo = settingsRepository ?: return
        viewModelScope.launch {
            repo.setSourceLanguageCode(newSource.code)
            repo.setTargetLanguageCode(newTarget.code)
        }
    }

    fun onVoiceProfileSelected(profile: VoiceProfile) {
        _uiState.update { it.copy(activeVoiceProfile = profile) }
        val repo = settingsRepository ?: return
        viewModelScope.launch {
            repo.setActiveVoiceProfileId(profile.id)
        }
    }

    fun generateAudio() {
        val current = _uiState.value
        val text = current.inputText.trim()
        if (text.isEmpty()) {
            _uiState.update {
                it.copy(
                    errorMessage = UiText.of(R.string.home_error_empty_text),
                    missingLanguagePacks = emptySet(),
                )
            }
            return
        }
        val canAutoReload = current.engineState is TtsEngineState.Uninitialized ||
            (current.engineState is TtsEngineState.Error && current.engineState.kind == TtsErrorKind.OUT_OF_MEMORY)
        if ((current.engineState !is TtsEngineState.Ready && !canAutoReload) || current.isGenerating) {
            return
        }

        storageSpaceChecker?.let { checker ->
            val available = checker.getAvailableBytes()
            if (available < StorageRequirements.AUDIO_GENERATION_BYTES) {
                val mapped = StoodErrorMapper.mapThrowable(
                    InsufficientStorageException(StorageRequirements.AUDIO_GENERATION_BYTES, available),
                )
                _uiState.update {
                    it.copy(
                        errorMessage = mapped.message,
                        missingLanguagePacks = emptySet(),
                    )
                }
                return
            }
        }

        audioFilePlayer.stop()
        activeGenerationJob?.cancel()
        onEngineActivity()

        val initialStage = if (current.requiresTranslation) {
            PipelineStage.TRANSLATING
        } else {
            PipelineStage.SYNTHESIZING
        }

        activeGenerationJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    currentStage = initialStage,
                    generatedAudio = null,
                    errorMessage = null,
                    missingLanguagePacks = emptySet(),
                )
            }
            try {
                if (ttsEngine.state.value !is TtsEngineState.Ready) {
                    ttsEngine.initialize()
                    val postInit = ttsEngine.state.value
                    if (postInit !is TtsEngineState.Ready) {
                        val mapped = StoodErrorMapper.mapEngineState(postInit)
                        _uiState.update {
                            it.copy(
                                currentStage = null,
                                errorMessage = mapped.message,
                                missingLanguagePacks = emptySet(),
                            )
                        }
                        return@launch
                    }
                }
                voiceTranslationPipeline.execute(
                    text = text,
                    sourceLanguage = current.sourceLanguage,
                    targetLanguage = current.targetLanguage,
                    voiceProfile = current.activeVoiceProfile,
                    onStageChanged = { stage ->
                        _uiState.update { it.copy(currentStage = stage) }
                    },
                )
                    .onSuccess { result ->
                        _uiState.update {
                            it.copy(
                                currentStage = null,
                                generatedAudio = result,
                                errorMessage = null,
                                missingLanguagePacks = emptySet(),
                            )
                        }
                    }
                    .onFailure { error ->
                        val missingPacks = if (error is TranslationException.ModelsNotDownloaded) {
                            error.missingLanguages
                        } else {
                            emptySet()
                        }
                        val mapped = StoodErrorMapper.mapThrowable(
                            error = error,
                            defaultMessage = UiText.of(R.string.home_error_generate_failed),
                        )
                        _uiState.update {
                            it.copy(
                                currentStage = null,
                                errorMessage = mapped.message,
                                missingLanguagePacks = missingPacks,
                            )
                        }
                    }
            } catch (cancel: CancellationException) {
                _uiState.update { it.copy(currentStage = null) }
                throw cancel
            } finally {
                activeGenerationJob = null
            }
        }
    }

    fun cancelGeneration() {
        activeGenerationJob?.cancel()
        activeGenerationJob = null
        _uiState.update { it.copy(currentStage = null) }
    }

    fun togglePlayback() {
        val audio = _uiState.value.generatedAudio ?: return
        if (_uiState.value.isCurrentAudioPlaying) {
            audioFilePlayer.pause()
        } else {
            audioFilePlayer.playOrResume(audio.audioFile)
                .onFailure { error ->
                    _uiState.update {
                        it.copy(
                            errorMessage = error.message?.takeIf { m -> m.isNotBlank() }?.let(UiText::DynamicString)
                                ?: UiText.of(R.string.home_error_play_failed),
                        )
                    }
                }
        }
    }

    fun seekPlayback(positionMs: Long) {
        audioFilePlayer.seekTo(positionMs)
    }

    fun stopPlayback() {
        audioFilePlayer.stop()
    }

    fun reportShareError(message: UiText) {
        _uiState.update { it.copy(errorMessage = message) }
    }

    override fun onCleared() {
        activeGenerationJob?.cancel()
        audioFilePlayer.release()
        super.onCleared()
    }

    companion object {
        fun factory(
            ttsEngine: TtsEngine,
            audioFilePlayer: AudioFilePlayer,
            voiceTranslationPipeline: VoiceTranslationPipeline,
            voiceProfileRepository: VoiceProfileRepository? = null,
            settingsRepository: SettingsRepository? = null,
            builtInProfilesProvider: () -> List<VoiceProfile> = { emptyList() },
            storageSpaceChecker: StorageSpaceChecker? = null,
            onEngineActivity: () -> Unit = {},
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                require(modelClass.isAssignableFrom(HomeViewModel::class.java)) {
                    "Unknown ViewModel class: ${modelClass.name}"
                }
                return HomeViewModel(
                    ttsEngine = ttsEngine,
                    audioFilePlayer = audioFilePlayer,
                    voiceTranslationPipeline = voiceTranslationPipeline,
                    voiceProfileRepository = voiceProfileRepository,
                    settingsRepository = settingsRepository,
                    builtInProfilesProvider = builtInProfilesProvider,
                    storageSpaceChecker = storageSpaceChecker,
                    onEngineActivity = onEngineActivity,
                ) as T
            }
        }
    }
}

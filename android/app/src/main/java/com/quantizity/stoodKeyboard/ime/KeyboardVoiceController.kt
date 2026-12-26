package com.quantizity.stoodKeyboard.ime

import android.view.inputmethod.EditorInfo
import com.quantizity.stoodKeyboard.R
import com.quantizity.stoodKeyboard.audio.AudioFilePlayer
import com.quantizity.stoodKeyboard.domain.error.ErrorRecoveryAction
import com.quantizity.stoodKeyboard.domain.error.StoodErrorMapper
import com.quantizity.stoodKeyboard.domain.model.SupportedLanguage
import com.quantizity.stoodKeyboard.domain.model.VoiceProfile
import com.quantizity.stoodKeyboard.domain.pipeline.PipelineStage
import com.quantizity.stoodKeyboard.domain.pipeline.VoiceTranslationPipeline
import com.quantizity.stoodKeyboard.domain.repository.SettingsRepository
import com.quantizity.stoodKeyboard.domain.repository.VoiceProfileRepository
import com.quantizity.stoodKeyboard.domain.storage.InsufficientStorageException
import com.quantizity.stoodKeyboard.domain.storage.StorageRequirements
import com.quantizity.stoodKeyboard.domain.storage.StorageSpaceChecker
import com.quantizity.stoodKeyboard.domain.translation.LanguageModelManager
import com.quantizity.stoodKeyboard.domain.translation.LanguagePackStatus
import com.quantizity.stoodKeyboard.domain.translation.TranslationException
import com.quantizity.stoodKeyboard.domain.tts.TtsEngine
import com.quantizity.stoodKeyboard.domain.tts.TtsEngineState
import com.quantizity.stoodKeyboard.ui.common.UiText
import com.quantizity.stoodKeyboard.ui.common.displayNameUiText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Controlador desacoplado (Kotlin puro) que coordina la traducción, síntesis de voz bajo demanda,
 * preescucha local, envío en cascada y selectores rápidos inline dentro del teclado IME.
 */
class KeyboardVoiceController(
    private val settingsRepository: SettingsRepository,
    private val voiceProfileRepository: VoiceProfileRepository,
    private val builtInVoicesProvider: () -> List<VoiceProfile>,
    private val languageModelManager: LanguageModelManager,
    private val ttsEngine: TtsEngine,
    private val voiceTranslationPipeline: VoiceTranslationPipeline,
    private val audioFilePlayer: AudioFilePlayer,
    private val imeConnection: ImeConnection,
    private val keyboardAudioSender: KeyboardAudioSender,
    private val scope: CoroutineScope,
    private val storageSpaceChecker: StorageSpaceChecker? = null,
    private val onEngineActivity: () -> Unit = {},
) {
    private val _uiState = MutableStateFlow(KeyboardVoiceUiState())
    val uiState: StateFlow<KeyboardVoiceUiState> = _uiState.asStateFlow()

    private var generationJob: Job? = null
    private var observerJobs: List<Job> = emptyList()

    init {
        val settingsAndProfilesJob = scope.launch {
            combine(
                settingsRepository.settings,
                voiceProfileRepository.profiles,
            ) { settings, userProfiles ->
                val builtIns = runCatching { builtInVoicesProvider() }.getOrDefault(emptyList())
                val allProfiles = userProfiles + builtIns
                val resolvedProfile = allProfiles.firstOrNull { it.id == settings.activeVoiceProfileId }
                    ?: userProfiles.firstOrNull()
                    ?: builtIns.firstOrNull()
                val sourceLanguage = settings.sourceLanguageCode?.let(SupportedLanguage::fromCode)
                val targetLanguage = SupportedLanguage.fromCode(settings.targetLanguageCode)
                    ?: SupportedLanguage.EN
                Triple(sourceLanguage to targetLanguage, allProfiles, resolvedProfile)
            }.collect { (langPair, allProfiles, resolvedProfile) ->
                _uiState.update { current ->
                    current.copy(
                        sourceLanguage = langPair.first,
                        targetLanguage = langPair.second,
                        availableProfiles = allProfiles,
                        activeVoiceProfile = resolvedProfile,
                    )
                }
            }
        }

        val languagePacksJob = scope.launch {
            languageModelManager.languagePacks.collect { packs ->
                val downloaded = packs
                    .filter { it.status == LanguagePackStatus.DOWNLOADED }
                    .map { it.language }
                    .toSet()
                _uiState.update { it.copy(downloadedLanguages = downloaded) }
            }
        }

        val playbackJob = scope.launch {
            audioFilePlayer.playbackState.collect { playback ->
                _uiState.update { current ->
                    val status = current.pipelineStatus
                    if (status is VoicePipelineUiStatus.Ready) {
                        val isPlayingThis = playback.isPlaying &&
                            playback.filePath == status.audio.audioFile.absolutePath
                        if (status.isPlayingPreview != isPlayingThis) {
                            current.copy(pipelineStatus = status.copy(isPlayingPreview = isPlayingThis))
                        } else {
                            current
                        }
                    } else {
                        current
                    }
                }
            }
        }

        observerJobs = listOf(settingsAndProfilesJob, languagePacksJob, playbackJob)
    }

    fun openLanguagePicker() {
        _uiState.update { current ->
            val nextMode = if (current.panelMode == KeyboardPanelMode.LANGUAGE_PICKER) {
                KeyboardPanelMode.KEYBOARD
            } else {
                KeyboardPanelMode.LANGUAGE_PICKER
            }
            current.copy(panelMode = nextMode)
        }
        if (_uiState.value.panelMode == KeyboardPanelMode.LANGUAGE_PICKER) {
            scope.launch {
                runCatching { languageModelManager.refreshDownloadedModels() }
            }
        }
    }

    fun openVoiceProfilePicker() {
        _uiState.update { current ->
            val nextMode = if (current.panelMode == KeyboardPanelMode.VOICE_PROFILE_PICKER) {
                KeyboardPanelMode.KEYBOARD
            } else {
                KeyboardPanelMode.VOICE_PROFILE_PICKER
            }
            current.copy(panelMode = nextMode)
        }
    }

    fun closeInlinePanel() {
        _uiState.update { it.copy(panelMode = KeyboardPanelMode.KEYBOARD) }
    }

    fun selectSourceLanguage(language: SupportedLanguage?) {
        _uiState.update { it.copy(sourceLanguage = language) }
        scope.launch {
            settingsRepository.setSourceLanguageCode(language?.code)
        }
    }

    fun selectTargetLanguage(language: SupportedLanguage) {
        _uiState.update { it.copy(targetLanguage = language) }
        scope.launch {
            settingsRepository.setTargetLanguageCode(language.code)
        }
    }

    fun swapLanguages() {
        val current = _uiState.value
        val source = current.sourceLanguage ?: return
        if (source == current.targetLanguage) return
        val newSource = current.targetLanguage
        val newTarget = source
        _uiState.update {
            it.copy(
                sourceLanguage = newSource,
                targetLanguage = newTarget,
            )
        }
        scope.launch {
            settingsRepository.setSourceLanguageCode(newSource.code)
            settingsRepository.setTargetLanguageCode(newTarget.code)
        }
    }

    fun selectVoiceProfile(profile: VoiceProfile) {
        _uiState.update {
            it.copy(
                activeVoiceProfile = profile,
                panelMode = KeyboardPanelMode.KEYBOARD,
            )
        }
        scope.launch {
            settingsRepository.setActiveVoiceProfileId(profile.id)
        }
    }

    fun onGenerateVoiceAudio(isSensitiveField: Boolean) {
        val current = _uiState.value
        if (current.isBusy) return

        if (isSensitiveField) {
            _uiState.update {
                it.copy(
                    panelMode = KeyboardPanelMode.KEYBOARD,
                    pipelineStatus = VoicePipelineUiStatus.Error(
                        message = UiText.of(R.string.ime_error_sensitive_field),
                        canOpenApp = false,
                    ),
                )
            }
            return
        }

        val text = imeConnection.readFullText().trim()
        if (text.isEmpty()) {
            _uiState.update {
                it.copy(
                    panelMode = KeyboardPanelMode.KEYBOARD,
                    pipelineStatus = VoicePipelineUiStatus.Error(
                        message = UiText.of(R.string.ime_error_empty_text),
                        canOpenApp = false,
                    ),
                )
            }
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
                        panelMode = KeyboardPanelMode.KEYBOARD,
                        pipelineStatus = VoicePipelineUiStatus.Error(
                            message = mapped.message,
                            canOpenApp = false,
                        ),
                    )
                }
                return
            }
        }

        audioFilePlayer.stop()
        generationJob?.cancel()
        onEngineActivity()

        val sourceLanguage = current.sourceLanguage
        val targetLanguage = current.targetLanguage
        val activeProfile = current.activeVoiceProfile
        val initialStage = if (sourceLanguage != null && sourceLanguage == targetLanguage) {
            PipelineStage.SYNTHESIZING
        } else {
            PipelineStage.TRANSLATING
        }

        generationJob = scope.launch {
            _uiState.update { it.copy(panelMode = KeyboardPanelMode.KEYBOARD) }
            try {
                if (ttsEngine.state.value !is TtsEngineState.Ready) {
                    _uiState.update { it.copy(pipelineStatus = VoicePipelineUiStatus.LoadingEngine) }
                    ttsEngine.initialize()
                    val postInitState = ttsEngine.state.value
                    if (postInitState !is TtsEngineState.Ready) {
                        val (errorMsg, openApp) = mapEngineStateError(postInitState)
                        _uiState.update {
                            it.copy(
                                pipelineStatus = VoicePipelineUiStatus.Error(
                                    message = errorMsg,
                                    canOpenApp = openApp,
                                ),
                            )
                        }
                        return@launch
                    }
                }

                _uiState.update {
                    it.copy(pipelineStatus = VoicePipelineUiStatus.Processing(initialStage))
                }

                val result = voiceTranslationPipeline.execute(
                    text = text,
                    sourceLanguage = sourceLanguage,
                    targetLanguage = targetLanguage,
                    voiceProfile = activeProfile,
                    onStageChanged = { stage ->
                        _uiState.update {
                            it.copy(pipelineStatus = VoicePipelineUiStatus.Processing(stage))
                        }
                    },
                )

                result.onSuccess { audio ->
                    _uiState.update {
                        it.copy(
                            pipelineStatus = VoicePipelineUiStatus.Ready(
                                audio = audio,
                                isPlayingPreview = false,
                            ),
                        )
                    }
                }.onFailure { error ->
                    val (message, canOpenApp) = mapPipelineError(error)
                    _uiState.update {
                        it.copy(
                            pipelineStatus = VoicePipelineUiStatus.Error(
                                message = message,
                                canOpenApp = canOpenApp,
                            ),
                        )
                    }
                }
            } catch (cancel: CancellationException) {
                _uiState.update { it.copy(pipelineStatus = VoicePipelineUiStatus.Idle) }
                throw cancel
            } finally {
                generationJob = null
            }
        }
    }

    fun onCancelGeneration() {
        generationJob?.cancel()
        generationJob = null
        audioFilePlayer.stop()
        _uiState.update { it.copy(pipelineStatus = VoicePipelineUiStatus.Idle) }
    }

    fun onTogglePreviewPlayback() {
        val status = _uiState.value.pipelineStatus as? VoicePipelineUiStatus.Ready ?: return
        if (status.isPlayingPreview) {
            audioFilePlayer.stop()
            _uiState.update {
                it.copy(pipelineStatus = status.copy(isPlayingPreview = false, sendErrorMessage = null))
            }
        } else {
            audioFilePlayer.playOrResume(status.audio.audioFile)
                .onSuccess {
                    _uiState.update {
                        it.copy(pipelineStatus = status.copy(isPlayingPreview = true, sendErrorMessage = null))
                    }
                }
                .onFailure { error ->
                    _uiState.update {
                        it.copy(
                            pipelineStatus = status.copy(
                                isPlayingPreview = false,
                                sendErrorMessage = error.message?.takeIf { it.isNotBlank() }?.let(UiText::DynamicString)
                                    ?: UiText.of(R.string.ime_error_play_audio),
                            ),
                        )
                    }
                }
        }
    }

    fun onDiscardGeneratedAudio() {
        audioFilePlayer.stop()
        _uiState.update { it.copy(pipelineStatus = VoicePipelineUiStatus.Idle) }
    }

    fun onDismissError() {
        _uiState.update { current ->
            when (val status = current.pipelineStatus) {
                is VoicePipelineUiStatus.Error -> current.copy(pipelineStatus = VoicePipelineUiStatus.Idle)
                is VoicePipelineUiStatus.Ready -> current.copy(pipelineStatus = status.copy(sendErrorMessage = null))
                else -> current
            }
        }
    }

    fun onSendGeneratedAudio(
        targetPackageName: String?,
        editorInfo: EditorInfo?,
        chooserTitle: CharSequence = KeyboardAudioSender.DEFAULT_CHOOSER_TITLE,
        onTextCleared: () -> Unit = {},
    ): AudioSendResult? {
        val status = _uiState.value.pipelineStatus as? VoicePipelineUiStatus.Ready ?: return null
        if (_uiState.value.isSending) return null

        audioFilePlayer.stop()
        _uiState.update { it.copy(isSending = true) }

        val sendResult = keyboardAudioSender.send(
            audioFile = status.audio.audioFile,
            description = status.audio.synthesizedText.take(MAX_DESCRIPTION_CHARS),
            targetPackageName = targetPackageName,
            editorInfo = editorInfo,
            chooserTitle = chooserTitle,
        )

        if (sendResult.isSuccess) {
            imeConnection.clearCurrentText()
            onTextCleared()
            _uiState.update {
                it.copy(
                    isSending = false,
                    pipelineStatus = VoicePipelineUiStatus.Idle,
                )
            }
        } else {
            val failureReason = (sendResult as AudioSendResult.Failed).reason
            _uiState.update {
                it.copy(
                    isSending = false,
                    pipelineStatus = status.copy(
                        isPlayingPreview = false,
                        sendErrorMessage = failureReason,
                    ),
                )
            }
        }

        return sendResult
    }

    fun onWindowHidden() {
        audioFilePlayer.stop()
        _uiState.update { current ->
            val updatedStatus = if (current.pipelineStatus is VoicePipelineUiStatus.Ready) {
                current.pipelineStatus.copy(isPlayingPreview = false)
            } else {
                current.pipelineStatus
            }
            current.copy(
                panelMode = KeyboardPanelMode.KEYBOARD,
                pipelineStatus = updatedStatus,
            )
        }
    }

    fun onDestroy() {
        generationJob?.cancel()
        generationJob = null
        observerJobs.forEach { it.cancel() }
        observerJobs = emptyList()
        audioFilePlayer.stop()
    }

    private fun mapEngineStateError(state: TtsEngineState): Pair<UiText, Boolean> {
        val mapped = StoodErrorMapper.mapEngineState(state)
        val openApp = mapped.action == ErrorRecoveryAction.OPEN_APP ||
            mapped.action == ErrorRecoveryAction.REPAIR_MODEL ||
            mapped.action == ErrorRecoveryAction.OPEN_LANGUAGES
        return mapped.message to openApp
    }

    private fun mapPipelineError(error: Throwable): Pair<UiText, Boolean> {
        if (error is TranslationException.ModelsNotDownloaded) {
            val names = UiText.Joined(error.missingLanguages.map { it.displayNameUiText() })
            return UiText.of(R.string.ime_error_missing_language, names) to true
        }
        val mapped = StoodErrorMapper.mapThrowable(
            error = error,
            defaultMessage = UiText.of(R.string.home_error_generate_failed),
        )
        val openApp = mapped.action == ErrorRecoveryAction.OPEN_LANGUAGES ||
            mapped.action == ErrorRecoveryAction.OPEN_APP ||
            mapped.action == ErrorRecoveryAction.REPAIR_MODEL
        return mapped.message to openApp
    }

    private companion object {
        const val MAX_DESCRIPTION_CHARS = 80
    }
}

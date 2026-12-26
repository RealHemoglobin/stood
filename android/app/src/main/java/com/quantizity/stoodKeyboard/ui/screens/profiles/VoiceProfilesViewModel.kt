package com.quantizity.stoodKeyboard.ui.screens.profiles

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.quantizity.stoodKeyboard.R
import com.quantizity.stoodKeyboard.audio.AudioConfig
import com.quantizity.stoodKeyboard.audio.AudioFileDecoder
import com.quantizity.stoodKeyboard.audio.AudioPlayer
import com.quantizity.stoodKeyboard.audio.AudioRecorder
import com.quantizity.stoodKeyboard.audio.DecodedAudio
import com.quantizity.stoodKeyboard.audio.RecordedAudio
import com.quantizity.stoodKeyboard.domain.error.StoodErrorMapper
import com.quantizity.stoodKeyboard.domain.model.SupportedLanguage
import com.quantizity.stoodKeyboard.domain.model.VoiceProfile
import com.quantizity.stoodKeyboard.domain.model.VoiceProfileSource
import com.quantizity.stoodKeyboard.domain.repository.SettingsRepository
import com.quantizity.stoodKeyboard.domain.repository.VoiceProfileRepository
import com.quantizity.stoodKeyboard.domain.storage.InsufficientStorageException
import com.quantizity.stoodKeyboard.domain.storage.StorageRequirements
import com.quantizity.stoodKeyboard.domain.storage.StorageSpaceChecker
import com.quantizity.stoodKeyboard.domain.tts.TtsEngine
import com.quantizity.stoodKeyboard.domain.tts.TtsEngineState
import com.quantizity.stoodKeyboard.domain.tts.TtsErrorKind
import com.quantizity.stoodKeyboard.domain.tts.VoiceQualityWarning
import com.quantizity.stoodKeyboard.ui.common.UiText
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class RecordingDraftState(
    val isVisible: Boolean = false,
    val language: SupportedLanguage = SupportedLanguage.ES,
    val guideTranscript: String = VoiceProfileSamples.recordingGuideFor(SupportedLanguage.ES),
    val profileName: String = "",
    val isRecording: Boolean = false,
    val amplitudeLevel: Float = 0f,
    val elapsedMs: Long = 0L,
    val recordedAudio: RecordedAudio? = null,
    val isSaving: Boolean = false,
    val errorMessage: UiText? = null,
) {
    val canSave: Boolean
        get() = !isRecording &&
            !isSaving &&
            recordedAudio != null &&
            profileName.isNotBlank() &&
            guideTranscript.isNotBlank()
}

data class ImportDraftState(
    val isVisible: Boolean = false,
    val language: SupportedLanguage = SupportedLanguage.ES,
    val transcript: String = "",
    val profileName: String = "",
    val decodedAudio: DecodedAudio? = null,
    val isDecoding: Boolean = false,
    val isSaving: Boolean = false,
    val errorMessage: UiText? = null,
) {
    val canSave: Boolean
        get() = !isDecoding &&
            !isSaving &&
            decodedAudio != null &&
            profileName.isNotBlank() &&
            transcript.isNotBlank()
}

data class RenameDialogState(
    val profile: VoiceProfile,
    val draftName: String,
    val errorMessage: UiText? = null,
)

data class QuickTestState(
    val selectedProfileId: String? = null,
    val language: SupportedLanguage = SupportedLanguage.ES,
    val text: String = VoiceProfileSamples.quickTestPhraseFor(SupportedLanguage.ES),
    val lastSynthesisTimeMs: Long? = null,
    val lastAudioDurationMs: Long? = null,
    val errorMessage: UiText? = null,
)

data class VoiceProfilesUiState(
    val engineState: TtsEngineState = TtsEngineState.Uninitialized,
    val isEncoderAvailable: Boolean = false,
    val userProfiles: List<VoiceProfile> = emptyList(),
    val builtInProfiles: List<VoiceProfile> = emptyList(),
    val activeProfileId: String? = null,
    val isPlayingAudio: Boolean = false,
    val recording: RecordingDraftState = RecordingDraftState(),
    val importDraft: ImportDraftState = ImportDraftState(),
    val renameDialog: RenameDialogState? = null,
    val pendingDeleteProfile: VoiceProfile? = null,
    val quickTest: QuickTestState = QuickTestState(),
    val lastCreatedProfileName: String? = null,
    val lastCreatedWarnings: Set<VoiceQualityWarning> = emptySet(),
    val errorMessage: UiText? = null,
) {
    val allProfiles: List<VoiceProfile>
        get() = userProfiles + builtInProfiles

    val resolvedActiveProfile: VoiceProfile?
        get() = allProfiles.firstOrNull { it.id == activeProfileId }
            ?: userProfiles.firstOrNull()
            ?: builtInProfiles.firstOrNull()

    val resolvedQuickTestProfile: VoiceProfile?
        get() = allProfiles.firstOrNull { it.id == quickTest.selectedProfileId }
            ?: resolvedActiveProfile

    val canTestVoice: Boolean
        get() = (
            engineState is TtsEngineState.Ready ||
                engineState is TtsEngineState.Uninitialized ||
                (engineState is TtsEngineState.Error && engineState.kind == TtsErrorKind.OUT_OF_MEMORY)
            ) &&
            resolvedQuickTestProfile != null &&
            quickTest.text.isNotBlank()
}

class VoiceProfilesViewModel(
    private val voiceProfileRepository: VoiceProfileRepository,
    private val settingsRepository: SettingsRepository,
    private val ttsEngine: TtsEngine,
    private val audioPlayer: AudioPlayer,
    private val audioRecorder: AudioRecorder,
    private val audioFileDecoder: AudioFileDecoder,
    private val builtInProfilesProvider: () -> List<VoiceProfile>,
    private val storageSpaceChecker: StorageSpaceChecker? = null,
    private val onEngineActivity: () -> Unit = {},
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        VoiceProfilesUiState(
            engineState = ttsEngine.state.value,
            isEncoderAvailable = ttsEngine.isVoiceEncoderAvailable(),
            builtInProfiles = builtInProfilesProvider(),
        ),
    )
    val uiState: StateFlow<VoiceProfilesUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            ttsEngine.state.collect { engineState ->
                _uiState.update { state ->
                    state.copy(
                        engineState = engineState,
                        isEncoderAvailable = ttsEngine.isVoiceEncoderAvailable(),
                        builtInProfiles = if (engineState is TtsEngineState.Ready) {
                            builtInProfilesProvider()
                        } else {
                            state.builtInProfiles
                        },
                    )
                }
            }
        }
        viewModelScope.launch {
            voiceProfileRepository.profiles.collect { profiles ->
                _uiState.update { state ->
                    val currentQuickId = state.quickTest.selectedProfileId
                    val validQuickId = if (currentQuickId != null && (profiles + state.builtInProfiles).any { it.id == currentQuickId }) {
                        currentQuickId
                    } else {
                        null
                    }
                    state.copy(
                        userProfiles = profiles,
                        quickTest = state.quickTest.copy(selectedProfileId = validQuickId),
                    )
                }
            }
        }
        viewModelScope.launch {
            settingsRepository.settings.collect { settings ->
                _uiState.update { it.copy(activeProfileId = settings.activeVoiceProfileId) }
            }
        }
        viewModelScope.launch {
            audioPlayer.isPlaying.collect { playing ->
                _uiState.update { it.copy(isPlayingAudio = playing) }
            }
        }
        viewModelScope.launch {
            audioRecorder.isRecording.collect { recording ->
                _uiState.update { it.copy(recording = it.recording.copy(isRecording = recording)) }
            }
        }
        viewModelScope.launch {
            audioRecorder.amplitudeLevel.collect { level ->
                _uiState.update { it.copy(recording = it.recording.copy(amplitudeLevel = level)) }
            }
        }
        viewModelScope.launch {
            audioRecorder.elapsedMs.collect { elapsed ->
                _uiState.update { it.copy(recording = it.recording.copy(elapsedMs = elapsed)) }
            }
        }
    }

    fun refreshEncoderStatus() {
        _uiState.update {
            it.copy(
                isEncoderAvailable = ttsEngine.isVoiceEncoderAvailable(),
                builtInProfiles = builtInProfilesProvider(),
            )
        }
    }

    fun clearFeedback() {
        _uiState.update {
            it.copy(
                lastCreatedProfileName = null,
                lastCreatedWarnings = emptySet(),
                errorMessage = null,
            )
        }
    }

    // --- Grabación ---

    fun openRecorder() {
        audioPlayer.stop()
        val language = SupportedLanguage.ES
        _uiState.update {
            it.copy(
                isEncoderAvailable = ttsEngine.isVoiceEncoderAvailable(),
                errorMessage = null,
                recording = RecordingDraftState(
                    isVisible = true,
                    language = language,
                    guideTranscript = VoiceProfileSamples.recordingGuideFor(language),
                ),
            )
        }
    }

    fun dismissRecorder() {
        audioRecorder.cancel()
        audioPlayer.stop()
        _uiState.update { it.copy(recording = RecordingDraftState(isVisible = false)) }
    }

    fun onRecordingLanguageSelected(language: SupportedLanguage) {
        _uiState.update { state ->
            state.copy(
                recording = state.recording.copy(
                    language = language,
                    guideTranscript = VoiceProfileSamples.recordingGuideFor(language),
                    errorMessage = null,
                ),
            )
        }
    }

    fun onRecordingTranscriptChanged(text: String) {
        _uiState.update { it.copy(recording = it.recording.copy(guideTranscript = text, errorMessage = null)) }
    }

    fun onRecordingNameChanged(name: String) {
        _uiState.update { it.copy(recording = it.recording.copy(profileName = name, errorMessage = null)) }
    }

    fun startRecording() {
        storageSpaceChecker?.let { checker ->
            val available = checker.getAvailableBytes()
            if (available < StorageRequirements.VOICE_RECORDING_BYTES) {
                val mapped = StoodErrorMapper.mapThrowable(
                    InsufficientStorageException(StorageRequirements.VOICE_RECORDING_BYTES, available),
                )
                _uiState.update {
                    it.copy(recording = it.recording.copy(errorMessage = mapped.message))
                }
                return
            }
        }
        audioPlayer.stop()
        _uiState.update { it.copy(recording = it.recording.copy(recordedAudio = null, errorMessage = null)) }
        audioRecorder.start(
            maxDurationMs = AudioConfig.MAX_RECORDING_DURATION_MS,
            onAutoStopped = { recorded ->
                _uiState.update {
                    it.copy(
                        recording = it.recording.copy(
                            recordedAudio = recorded,
                            errorMessage = if (recorded == null) UiText.of(R.string.profiles_error_no_audio_captured) else null,
                        ),
                    )
                }
            },
        ).onFailure { error ->
            _uiState.update {
                it.copy(
                    recording = it.recording.copy(
                        errorMessage = error.message?.takeIf { it.isNotBlank() }?.let(UiText::DynamicString)
                            ?: UiText.of(R.string.profiles_error_start_recording),
                    ),
                )
            }
        }
    }

    fun stopRecording() {
        viewModelScope.launch {
            val recorded = audioRecorder.stop()
            _uiState.update {
                it.copy(
                    recording = it.recording.copy(
                        recordedAudio = recorded,
                        errorMessage = if (recorded == null) UiText.of(R.string.profiles_error_invalid_audio_captured) else null,
                    ),
                )
            }
        }
    }

    fun previewRecordedAudio() {
        val audio = _uiState.value.recording.recordedAudio ?: return
        audioPlayer.play(pcm16 = audio.pcm16, sampleRateHz = audio.sampleRateHz)
    }

    fun saveRecordedProfile() {
        val draft = _uiState.value.recording
        val audio = draft.recordedAudio ?: return
        if (draft.isSaving || draft.isRecording) return

        storageSpaceChecker?.let { checker ->
            val available = checker.getAvailableBytes()
            if (available < StorageRequirements.VOICE_RECORDING_BYTES) {
                val mapped = StoodErrorMapper.mapThrowable(
                    InsufficientStorageException(StorageRequirements.VOICE_RECORDING_BYTES, available),
                )
                _uiState.update {
                    it.copy(recording = it.recording.copy(errorMessage = mapped.message))
                }
                return
            }
        }

        audioPlayer.stop()
        onEngineActivity()
        viewModelScope.launch {
            _uiState.update { it.copy(recording = it.recording.copy(isSaving = true, errorMessage = null)) }
            if (ttsEngine.state.value !is TtsEngineState.Ready) {
                ttsEngine.initialize()
                val postInit = ttsEngine.state.value
                if (postInit !is TtsEngineState.Ready) {
                    val mapped = StoodErrorMapper.mapEngineState(postInit)
                    _uiState.update {
                        it.copy(recording = it.recording.copy(isSaving = false, errorMessage = mapped.message))
                    }
                    return@launch
                }
            }
            voiceProfileRepository.createProfile(
                name = draft.profileName,
                pcm16 = audio.pcm16,
                sampleRateHz = audio.sampleRateHz,
                durationMs = audio.durationMs,
                transcript = draft.guideTranscript,
                language = draft.language,
                source = VoiceProfileSource.RECORDED,
            ).onSuccess { created ->
                settingsRepository.setActiveVoiceProfileId(created.id)
                _uiState.update {
                    it.copy(
                        recording = RecordingDraftState(isVisible = false),
                        lastCreatedProfileName = created.name,
                        lastCreatedWarnings = created.warnings,
                        quickTest = it.quickTest.copy(selectedProfileId = created.id),
                        errorMessage = null,
                    )
                }
            }.onFailure { error ->
                _uiState.update {
                    it.copy(
                        recording = it.recording.copy(
                            isSaving = false,
                            errorMessage = error.message?.takeIf { it.isNotBlank() }?.let(UiText::DynamicString)
                                ?: UiText.of(R.string.profiles_error_save_profile),
                        ),
                    )
                }
            }
        }
    }

    // --- Importación ---

    fun onImportFileSelected(uri: Uri) {
        audioPlayer.stop()
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isEncoderAvailable = ttsEngine.isVoiceEncoderAvailable(),
                    importDraft = ImportDraftState(isVisible = true, isDecoding = true),
                    errorMessage = null,
                )
            }
            audioFileDecoder.decode(uri)
                .onSuccess { decoded ->
                    val suggestedName = decoded.displayName
                        ?.substringBeforeLast('.')
                        ?.take(40)
                        ?.trim()
                        .orEmpty()
                    _uiState.update {
                        it.copy(
                            importDraft = it.importDraft.copy(
                                isDecoding = false,
                                decodedAudio = decoded,
                                profileName = suggestedName,
                                errorMessage = null,
                            ),
                        )
                    }
                }
                .onFailure { error ->
                    _uiState.update {
                        it.copy(
                            importDraft = it.importDraft.copy(
                                isDecoding = false,
                                decodedAudio = null,
                                errorMessage = error.message?.takeIf { it.isNotBlank() }?.let(UiText::DynamicString)
                                    ?: UiText.of(R.string.profiles_error_decode_audio),
                            ),
                        )
                    }
                }
        }
    }

    fun dismissImportDialog() {
        audioPlayer.stop()
        _uiState.update { it.copy(importDraft = ImportDraftState(isVisible = false)) }
    }

    fun onImportLanguageSelected(language: SupportedLanguage) {
        _uiState.update { it.copy(importDraft = it.importDraft.copy(language = language, errorMessage = null)) }
    }

    fun onImportTranscriptChanged(transcript: String) {
        _uiState.update { it.copy(importDraft = it.importDraft.copy(transcript = transcript, errorMessage = null)) }
    }

    fun onImportNameChanged(name: String) {
        _uiState.update { it.copy(importDraft = it.importDraft.copy(profileName = name, errorMessage = null)) }
    }

    fun previewImportedAudio() {
        val audio = _uiState.value.importDraft.decodedAudio ?: return
        audioPlayer.play(pcm16 = audio.pcm16, sampleRateHz = audio.sampleRateHz)
    }

    fun saveImportedProfile() {
        val draft = _uiState.value.importDraft
        val audio = draft.decodedAudio ?: return
        if (draft.isSaving || draft.isDecoding) return

        storageSpaceChecker?.let { checker ->
            val available = checker.getAvailableBytes()
            if (available < StorageRequirements.VOICE_RECORDING_BYTES) {
                val mapped = StoodErrorMapper.mapThrowable(
                    InsufficientStorageException(StorageRequirements.VOICE_RECORDING_BYTES, available),
                )
                _uiState.update {
                    it.copy(importDraft = it.importDraft.copy(errorMessage = mapped.message))
                }
                return
            }
        }

        audioPlayer.stop()
        onEngineActivity()
        viewModelScope.launch {
            _uiState.update { it.copy(importDraft = it.importDraft.copy(isSaving = true, errorMessage = null)) }
            if (ttsEngine.state.value !is TtsEngineState.Ready) {
                ttsEngine.initialize()
                val postInit = ttsEngine.state.value
                if (postInit !is TtsEngineState.Ready) {
                    val mapped = StoodErrorMapper.mapEngineState(postInit)
                    _uiState.update {
                        it.copy(importDraft = it.importDraft.copy(isSaving = false, errorMessage = mapped.message))
                    }
                    return@launch
                }
            }
            voiceProfileRepository.createProfile(
                name = draft.profileName,
                pcm16 = audio.pcm16,
                sampleRateHz = audio.sampleRateHz,
                durationMs = audio.durationMs,
                transcript = draft.transcript,
                language = draft.language,
                source = VoiceProfileSource.IMPORTED,
            ).onSuccess { created ->
                settingsRepository.setActiveVoiceProfileId(created.id)
                _uiState.update {
                    it.copy(
                        importDraft = ImportDraftState(isVisible = false),
                        lastCreatedProfileName = created.name,
                        lastCreatedWarnings = created.warnings,
                        quickTest = it.quickTest.copy(selectedProfileId = created.id),
                        errorMessage = null,
                    )
                }
            }.onFailure { error ->
                _uiState.update {
                    it.copy(
                        importDraft = it.importDraft.copy(
                            isSaving = false,
                            errorMessage = error.message?.takeIf { it.isNotBlank() }?.let(UiText::DynamicString)
                                ?: UiText.of(R.string.profiles_error_create_from_file),
                        ),
                    )
                }
            }
        }
    }

    // --- Gestión de perfiles ---

    fun selectActiveProfile(profile: VoiceProfile) {
        viewModelScope.launch {
            settingsRepository.setActiveVoiceProfileId(if (profile.isBuiltIn) profile.id else profile.id)
            _uiState.update {
                it.copy(
                    quickTest = it.quickTest.copy(selectedProfileId = profile.id),
                    errorMessage = null,
                )
            }
        }
    }

    fun requestRenameProfile(profile: VoiceProfile) {
        if (profile.isBuiltIn) return
        _uiState.update { it.copy(renameDialog = RenameDialogState(profile = profile, draftName = profile.name)) }
    }

    fun onRenameDraftChanged(name: String) {
        _uiState.update { state ->
            state.copy(renameDialog = state.renameDialog?.copy(draftName = name, errorMessage = null))
        }
    }

    fun dismissRenameDialog() {
        _uiState.update { it.copy(renameDialog = null) }
    }

    fun confirmRenameProfile() {
        val dialog = _uiState.value.renameDialog ?: return
        viewModelScope.launch {
            voiceProfileRepository.renameProfile(dialog.profile.id, dialog.draftName)
                .onSuccess {
                    _uiState.update { it.copy(renameDialog = null) }
                }
                .onFailure { error ->
                    _uiState.update { state ->
                        state.copy(
                            renameDialog = state.renameDialog?.copy(
                                errorMessage = error.message?.takeIf { it.isNotBlank() }?.let(UiText::DynamicString)
                                    ?: UiText.of(R.string.profiles_error_rename_profile),
                            ),
                        )
                    }
                }
        }
    }

    fun requestDeleteProfile(profile: VoiceProfile) {
        if (profile.isBuiltIn) return
        _uiState.update { it.copy(pendingDeleteProfile = profile) }
    }

    fun dismissDeleteDialog() {
        _uiState.update { it.copy(pendingDeleteProfile = null) }
    }

    fun confirmDeleteProfile() {
        val target = _uiState.value.pendingDeleteProfile ?: return
        viewModelScope.launch {
            val wasActive = _uiState.value.activeProfileId == target.id
            voiceProfileRepository.deleteProfile(target.id)
                .onSuccess {
                    if (wasActive) {
                        val fallbackId = _uiState.value.userProfiles
                            .firstOrNull { it.id != target.id }
                            ?.id
                        settingsRepository.setActiveVoiceProfileId(fallbackId)
                    }
                    _uiState.update { it.copy(pendingDeleteProfile = null, errorMessage = null) }
                }
                .onFailure { error ->
                    _uiState.update {
                        it.copy(
                            pendingDeleteProfile = null,
                            errorMessage = error.message?.takeIf { it.isNotBlank() }?.let(UiText::DynamicString)
                                ?: UiText.of(R.string.profiles_error_delete_profile),
                        )
                    }
                }
        }
    }

    // --- Prueba rápida ---

    fun onQuickTestProfileSelected(profileId: String) {
        _uiState.update { it.copy(quickTest = it.quickTest.copy(selectedProfileId = profileId, errorMessage = null)) }
    }

    fun onQuickTestLanguageSelected(language: SupportedLanguage) {
        _uiState.update {
            it.copy(
                quickTest = it.quickTest.copy(
                    language = language,
                    text = VoiceProfileSamples.quickTestPhraseFor(language),
                    errorMessage = null,
                ),
            )
        }
    }

    fun onQuickTestTextChanged(text: String) {
        _uiState.update { it.copy(quickTest = it.quickTest.copy(text = text, errorMessage = null)) }
    }

    fun runQuickTest() {
        val state = _uiState.value
        val profile = state.resolvedQuickTestProfile ?: return
        val text = state.quickTest.text.trim()
        val canAutoReload = state.engineState is TtsEngineState.Uninitialized ||
            (state.engineState is TtsEngineState.Error && state.engineState.kind == TtsErrorKind.OUT_OF_MEMORY)
        if (text.isEmpty() || (state.engineState !is TtsEngineState.Ready && !canAutoReload)) return

        audioPlayer.stop()
        onEngineActivity()
        viewModelScope.launch {
            _uiState.update { it.copy(quickTest = it.quickTest.copy(errorMessage = null)) }
            if (ttsEngine.state.value !is TtsEngineState.Ready) {
                ttsEngine.initialize()
                val postInit = ttsEngine.state.value
                if (postInit !is TtsEngineState.Ready) {
                    val mapped = StoodErrorMapper.mapEngineState(postInit)
                    _uiState.update {
                        it.copy(quickTest = it.quickTest.copy(errorMessage = mapped.message))
                    }
                    return@launch
                }
            }
            ttsEngine.synthesize(
                text = text,
                language = state.quickTest.language,
                voiceReference = profile.toVoiceReference(),
            ).onSuccess { result ->
                _uiState.update {
                    it.copy(
                        quickTest = it.quickTest.copy(
                            lastSynthesisTimeMs = result.synthesisTimeMs,
                            lastAudioDurationMs = result.audioDurationMs,
                            errorMessage = null,
                        ),
                    )
                }
                audioPlayer.play(
                    pcm16 = result.pcm16,
                    sampleRateHz = result.sampleRateHz,
                )
            }.onFailure { error ->
                _uiState.update {
                    it.copy(
                        quickTest = it.quickTest.copy(
                            errorMessage = error.message?.takeIf { it.isNotBlank() }?.let(UiText::DynamicString)
                                ?: UiText.of(R.string.profiles_error_synthesize_test),
                        ),
                    )
                }
            }
        }
    }

    fun stopPlayback() {
        audioPlayer.stop()
    }

    override fun onCleared() {
        audioRecorder.cancel()
        audioPlayer.stop()
        super.onCleared()
    }

    companion object {
        fun factory(
            voiceProfileRepository: VoiceProfileRepository,
            settingsRepository: SettingsRepository,
            ttsEngine: TtsEngine,
            audioPlayer: AudioPlayer,
            audioRecorder: AudioRecorder,
            audioFileDecoder: AudioFileDecoder,
            builtInProfilesProvider: () -> List<VoiceProfile>,
            storageSpaceChecker: StorageSpaceChecker? = null,
            onEngineActivity: () -> Unit = {},
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                require(modelClass.isAssignableFrom(VoiceProfilesViewModel::class.java)) {
                    "Unknown ViewModel class: ${modelClass.name}"
                }
                return VoiceProfilesViewModel(
                    voiceProfileRepository = voiceProfileRepository,
                    settingsRepository = settingsRepository,
                    ttsEngine = ttsEngine,
                    audioPlayer = audioPlayer,
                    audioRecorder = audioRecorder,
                    audioFileDecoder = audioFileDecoder,
                    builtInProfilesProvider = builtInProfilesProvider,
                    storageSpaceChecker = storageSpaceChecker,
                    onEngineActivity = onEngineActivity,
                ) as T
            }
        }
    }
}

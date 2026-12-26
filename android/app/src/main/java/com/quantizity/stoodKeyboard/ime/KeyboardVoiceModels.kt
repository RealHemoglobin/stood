package com.quantizity.stoodKeyboard.ime

import com.quantizity.stoodKeyboard.domain.model.SupportedLanguage
import com.quantizity.stoodKeyboard.domain.model.VoiceProfile
import com.quantizity.stoodKeyboard.domain.pipeline.GeneratedVoiceAudio
import com.quantizity.stoodKeyboard.domain.pipeline.PipelineStage
import com.quantizity.stoodKeyboard.ui.common.UiText

enum class KeyboardPanelMode {
    KEYBOARD,
    LANGUAGE_PICKER,
    VOICE_PROFILE_PICKER,
}

sealed interface VoicePipelineUiStatus {
    data object Idle : VoicePipelineUiStatus

    data object LoadingEngine : VoicePipelineUiStatus

    data class Processing(
        val stage: PipelineStage,
    ) : VoicePipelineUiStatus

    data class Ready(
        val audio: GeneratedVoiceAudio,
        val isPlayingPreview: Boolean = false,
        val sendErrorMessage: UiText? = null,
    ) : VoicePipelineUiStatus

    data class Error(
        val message: UiText,
        val canOpenApp: Boolean = false,
    ) : VoicePipelineUiStatus
}

sealed interface AudioSendResult {
    data object CommittedInline : AudioSendResult
    data class SharedToActiveApp(val packageName: String) : AudioSendResult
    data object SharedViaChooser : AudioSendResult
    data class Failed(val reason: UiText) : AudioSendResult

    val isSuccess: Boolean
        get() = this !is Failed
}

data class KeyboardVoiceUiState(
    val sourceLanguage: SupportedLanguage? = null,
    val targetLanguage: SupportedLanguage = SupportedLanguage.EN,
    val downloadedLanguages: Set<SupportedLanguage> = emptySet(),
    val availableProfiles: List<VoiceProfile> = emptyList(),
    val activeVoiceProfile: VoiceProfile? = null,
    val panelMode: KeyboardPanelMode = KeyboardPanelMode.KEYBOARD,
    val pipelineStatus: VoicePipelineUiStatus = VoicePipelineUiStatus.Idle,
    val isSending: Boolean = false,
) {
    val canSwapLanguages: Boolean
        get() = sourceLanguage != null && sourceLanguage != targetLanguage

    val isBusy: Boolean
        get() = pipelineStatus is VoicePipelineUiStatus.LoadingEngine ||
            pipelineStatus is VoicePipelineUiStatus.Processing ||
            isSending
}

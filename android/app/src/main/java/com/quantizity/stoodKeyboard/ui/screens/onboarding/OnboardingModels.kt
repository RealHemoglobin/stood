package com.quantizity.stoodKeyboard.ui.screens.onboarding

import com.quantizity.stoodKeyboard.domain.model.SupportedLanguage
import com.quantizity.stoodKeyboard.domain.model.VoiceProfile
import com.quantizity.stoodKeyboard.domain.translation.LanguagePackInfo
import com.quantizity.stoodKeyboard.domain.translation.LanguagePackStatus
import com.quantizity.stoodKeyboard.ime.ImeStatus
import com.quantizity.stoodKeyboard.ui.common.UiText

enum class OnboardingStep(val index: Int) {
    WELCOME(0),
    MODEL_CHECK(1),
    VOICE_PROFILE(2),
    LANGUAGES(3),
    KEYBOARD_SETUP(4),
    ;

    val stepNumber: Int
        get() = index + 1

    val isOptional: Boolean
        get() = this == VOICE_PROFILE || this == LANGUAGES

    companion object {
        val totalSteps: Int = entries.size

        fun fromIndex(index: Int): OnboardingStep =
            entries.getOrNull(index.coerceIn(0, entries.lastIndex)) ?: WELCOME
    }
}

sealed interface OnboardingModelStatus {
    data object Idle : OnboardingModelStatus
    data object Checking : OnboardingModelStatus
    data class Ready(
        val checkedFilesCount: Int = 0,
        val repairedFiles: List<String> = emptyList(),
    ) : OnboardingModelStatus

    data class InsufficientStorage(
        val requiredBytes: Long,
        val availableBytes: Long,
    ) : OnboardingModelStatus

    data class Error(val message: UiText) : OnboardingModelStatus
}

data class OnboardingUiState(
    val currentStep: OnboardingStep = OnboardingStep.WELCOME,
    val modelStatus: OnboardingModelStatus = OnboardingModelStatus.Idle,
    val availableStorageBytes: Long = Long.MAX_VALUE,
    val hasMicrophonePermission: Boolean = false,
    val microphonePermissionDeniedOnce: Boolean = false,
    val microphonePermissionPermanentlyDenied: Boolean = false,
    val userProfiles: List<VoiceProfile> = emptyList(),
    val builtInProfiles: List<VoiceProfile> = emptyList(),
    val languagePacks: List<LanguagePackInfo> = SupportedLanguage.entries.map {
        LanguagePackInfo(language = it, status = LanguagePackStatus.NOT_DOWNLOADED)
    },
    val allowMobileDataForModels: Boolean = false,
    val languageErrorMessage: UiText? = null,
    val imeStatus: ImeStatus = ImeStatus(isEnabled = false, isSelected = false),
    val isCompleting: Boolean = false,
) {
    val canAdvanceFromCurrentStep: Boolean
        get() = when (currentStep) {
            OnboardingStep.WELCOME -> true
            OnboardingStep.MODEL_CHECK -> modelStatus is OnboardingModelStatus.Ready
            OnboardingStep.VOICE_PROFILE -> true
            OnboardingStep.LANGUAGES -> true
            OnboardingStep.KEYBOARD_SETUP -> true
        }

    val isFirstStep: Boolean
        get() = currentStep == OnboardingStep.WELCOME

    val isLastStep: Boolean
        get() = currentStep == OnboardingStep.KEYBOARD_SETUP

    val recommendedLanguages: List<SupportedLanguage>
        get() = listOf(SupportedLanguage.ES, SupportedLanguage.EN)
}

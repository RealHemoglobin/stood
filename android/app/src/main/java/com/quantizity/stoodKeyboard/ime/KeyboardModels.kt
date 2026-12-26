package com.quantizity.stoodKeyboard.ime

import com.quantizity.stoodKeyboard.ime.swipe.WordSuggestion

enum class KeyboardLayoutMode {
    ALPHABET,
    SYMBOLS_PRIMARY,
    SYMBOLS_SECONDARY,
}

enum class ShiftState {
    LOWERCASE,
    SHIFTED,
    CAPS_LOCK,
}

enum class ImeEnterAction {
    NEWLINE,
    SEND,
    SEARCH,
    GO,
    DONE,
    NEXT,
}

sealed interface KeySpec {
    val weight: Float

    data class CharacterKey(
        val label: String,
        val longPressVariants: List<String> = emptyList(),
        override val weight: Float = 1f,
    ) : KeySpec

    data class ShiftKey(
        override val weight: Float = 1.5f,
    ) : KeySpec

    data class BackspaceKey(
        override val weight: Float = 1.5f,
    ) : KeySpec

    data class LayoutSwitchKey(
        val target: KeyboardLayoutMode,
        val label: String,
        override val weight: Float = 1.4f,
    ) : KeySpec

    data class LanguageSwitchKey(
        override val weight: Float = 1.1f,
    ) : KeySpec

    data class SpaceKey(
        override val weight: Float = 4.2f,
    ) : KeySpec

    data class EnterKey(
        override val weight: Float = 1.6f,
    ) : KeySpec
}

data class CompositionState(
    val textPreview: String = "",
    val characterCount: Int = 0,
    val isSensitiveField: Boolean = false,
    val isReadyForVoice: Boolean = false,
)

data class KeyboardUiState(
    val layoutMode: KeyboardLayoutMode = KeyboardLayoutMode.ALPHABET,
    val shiftState: ShiftState = ShiftState.LOWERCASE,
    val enterAction: ImeEnterAction = ImeEnterAction.NEWLINE,
    val compositionState: CompositionState = CompositionState(),
    val activePopupKey: String? = null,
    val suggestions: List<WordSuggestion> = emptyList(),
    val swipeTypingEnabled: Boolean = true,
)

package com.quantizity.stoodKeyboard.ime

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.Locale

class KeyboardInputController(
    private val connection: ImeConnection,
    private val localeProvider: () -> Locale = { Locale.getDefault() },
) {
    private val _uiState = MutableStateFlow(KeyboardUiState())
    val uiState: StateFlow<KeyboardUiState> = _uiState.asStateFlow()

    private var lastShiftTapTimeMs: Long = 0L

    fun onStartInput(
        imeOptions: Int,
        inputType: Int,
    ) {
        lastShiftTapTimeMs = 0L
        val isSensitive = isSensitiveInputType(inputType)
        val isMultiline = (inputType and TYPE_TEXT_FLAG_MULTI_LINE) != 0
        val enterAction = resolveEnterAction(imeOptions, isMultiline)
        val snapshot = if (isSensitive) "" else connection.readCurrentTextSnapshot()
        val shouldAutoCap = !isSensitive &&
            snapshot.isEmpty() &&
            hasAutoCapitalizationFlag(inputType)

        _uiState.value = KeyboardUiState(
            layoutMode = KeyboardLayoutMode.ALPHABET,
            shiftState = if (shouldAutoCap) ShiftState.SHIFTED else ShiftState.LOWERCASE,
            enterAction = enterAction,
            compositionState = buildCompositionState(snapshot, isSensitive),
            activePopupKey = null,
        )
    }

    fun onCharacterPressed(rawLabel: String) {
        val currentState = _uiState.value
        val textToCommit = if (
            currentState.layoutMode == KeyboardLayoutMode.ALPHABET &&
            currentState.shiftState != ShiftState.LOWERCASE
        ) {
            rawLabel.uppercase(localeProvider())
        } else {
            rawLabel
        }

        connection.commitText(textToCommit)

        val nextShift = if (currentState.shiftState == ShiftState.SHIFTED) {
            ShiftState.LOWERCASE
        } else {
            currentState.shiftState
        }

        _uiState.update { state ->
            state.copy(
                shiftState = nextShift,
                activePopupKey = null,
            )
        }
        refreshCompositionState()
    }

    fun onShiftPressed(nowMs: Long = System.currentTimeMillis()) {
        _uiState.update { state ->
            val nextShift = when (state.shiftState) {
                ShiftState.CAPS_LOCK -> {
                    lastShiftTapTimeMs = 0L
                    ShiftState.LOWERCASE
                }
                ShiftState.SHIFTED -> {
                    if (lastShiftTapTimeMs > 0L && (nowMs - lastShiftTapTimeMs) <= DOUBLE_TAP_WINDOW_MS) {
                        lastShiftTapTimeMs = 0L
                        ShiftState.CAPS_LOCK
                    } else {
                        lastShiftTapTimeMs = nowMs
                        ShiftState.LOWERCASE
                    }
                }
                ShiftState.LOWERCASE -> {
                    lastShiftTapTimeMs = nowMs
                    ShiftState.SHIFTED
                }
            }
            state.copy(shiftState = nextShift, activePopupKey = null)
        }
    }

    fun onShiftLongPressed() {
        lastShiftTapTimeMs = 0L
        _uiState.update { state ->
            state.copy(
                shiftState = ShiftState.CAPS_LOCK,
                activePopupKey = null,
            )
        }
    }

    fun onBackspacePressed() {
        connection.deleteSelectedOrBackward()
        _uiState.update { it.copy(activePopupKey = null) }
        refreshCompositionState()
    }

    fun onSpacePressed() {
        connection.commitText(" ")
        _uiState.update { it.copy(activePopupKey = null) }
        refreshCompositionState()
    }

    fun onEnterPressed() {
        val action = _uiState.value.enterAction
        connection.performEnter(action)
        _uiState.update { it.copy(activePopupKey = null) }
        refreshCompositionState()
    }

    fun onLayoutSwitchPressed(target: KeyboardLayoutMode) {
        _uiState.update { state ->
            state.copy(
                layoutMode = target,
                activePopupKey = null,
            )
        }
    }

    fun onShowPopup(keyLabel: String?) {
        _uiState.update { it.copy(activePopupKey = keyLabel) }
    }

    fun onSelectionChanged() {
        refreshCompositionState()
    }

    fun onFinishInput() {
        lastShiftTapTimeMs = 0L
        _uiState.update { state ->
            state.copy(
                activePopupKey = null,
                compositionState = CompositionState(),
            )
        }
    }

    private fun refreshCompositionState() {
        val isSensitive = _uiState.value.compositionState.isSensitiveField
        val snapshot = if (isSensitive) "" else connection.readCurrentTextSnapshot()
        _uiState.update { state ->
            state.copy(compositionState = buildCompositionState(snapshot, isSensitive))
        }
    }

    private fun buildCompositionState(
        snapshot: String,
        isSensitive: Boolean,
    ): CompositionState {
        if (isSensitive) {
            return CompositionState(
                textPreview = "",
                characterCount = 0,
                isSensitiveField = true,
                isReadyForVoice = false,
            )
        }
        val trimmed = snapshot.trim()
        return CompositionState(
            textPreview = if (snapshot.length > MAX_PREVIEW_CHARS) {
                snapshot.takeLast(MAX_PREVIEW_CHARS)
            } else {
                snapshot
            },
            characterCount = snapshot.length,
            isSensitiveField = false,
            isReadyForVoice = trimmed.isNotEmpty(),
        )
    }

    companion object {
        const val DOUBLE_TAP_WINDOW_MS = 350L
        private const val MAX_PREVIEW_CHARS = 80

        // Standard Android InputType / EditorInfo bitmasks kept as constants for pure JVM testability.
        const val TYPE_MASK_CLASS = 0x0000000F
        const val TYPE_MASK_VARIATION = 0x00000FF0
        const val TYPE_CLASS_TEXT = 0x00000001
        const val TYPE_CLASS_NUMBER = 0x00000002

        const val TYPE_TEXT_FLAG_CAP_SENTENCES = 0x00004000
        const val TYPE_TEXT_FLAG_CAP_WORDS = 0x00002000
        const val TYPE_TEXT_FLAG_CAP_CHARACTERS = 0x00001000
        const val TYPE_TEXT_FLAG_MULTI_LINE = 0x00020000

        const val TYPE_TEXT_VARIATION_PASSWORD = 0x00000080
        const val TYPE_TEXT_VARIATION_VISIBLE_PASSWORD = 0x00000090
        const val TYPE_TEXT_VARIATION_WEB_PASSWORD = 0x000000E0
        const val TYPE_NUMBER_VARIATION_PASSWORD = 0x00000010

        const val IME_MASK_ACTION = 0x000000FF
        const val IME_FLAG_NO_ENTER_ACTION = 0x40000000
        const val IME_ACTION_NONE = 0x00000001
        const val IME_ACTION_GO = 0x00000002
        const val IME_ACTION_SEARCH = 0x00000003
        const val IME_ACTION_SEND = 0x00000004
        const val IME_ACTION_NEXT = 0x00000005
        const val IME_ACTION_DONE = 0x00000006

        fun isSensitiveInputType(inputType: Int): Boolean {
            val clazz = inputType and TYPE_MASK_CLASS
            val variation = inputType and TYPE_MASK_VARIATION
            return when (clazz) {
                TYPE_CLASS_TEXT -> variation == TYPE_TEXT_VARIATION_PASSWORD ||
                    variation == TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                    variation == TYPE_TEXT_VARIATION_WEB_PASSWORD
                TYPE_CLASS_NUMBER -> variation == TYPE_NUMBER_VARIATION_PASSWORD
                else -> false
            }
        }

        fun hasAutoCapitalizationFlag(inputType: Int): Boolean {
            if ((inputType and TYPE_MASK_CLASS) != TYPE_CLASS_TEXT) return false
            return (inputType and TYPE_TEXT_FLAG_CAP_SENTENCES) != 0 ||
                (inputType and TYPE_TEXT_FLAG_CAP_WORDS) != 0 ||
                (inputType and TYPE_TEXT_FLAG_CAP_CHARACTERS) != 0
        }

        fun resolveEnterAction(imeOptions: Int, isMultiline: Boolean): ImeEnterAction {
            if ((imeOptions and IME_FLAG_NO_ENTER_ACTION) != 0) {
                return ImeEnterAction.NEWLINE
            }
            return when (imeOptions and IME_MASK_ACTION) {
                IME_ACTION_SEND -> ImeEnterAction.SEND
                IME_ACTION_SEARCH -> ImeEnterAction.SEARCH
                IME_ACTION_GO -> ImeEnterAction.GO
                IME_ACTION_DONE -> ImeEnterAction.DONE
                IME_ACTION_NEXT -> ImeEnterAction.NEXT
                IME_ACTION_NONE -> ImeEnterAction.NEWLINE
                else -> if (isMultiline) ImeEnterAction.NEWLINE else ImeEnterAction.NEWLINE
            }
        }
    }
}

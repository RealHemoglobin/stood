package com.quantizity.stoodKeyboard.ime

import com.quantizity.stoodKeyboard.ime.swipe.LastSwipeCommit
import com.quantizity.stoodKeyboard.ime.swipe.LocalDictionary
import com.quantizity.stoodKeyboard.ime.swipe.SuggestionSource
import com.quantizity.stoodKeyboard.ime.swipe.TextNormalizer
import com.quantizity.stoodKeyboard.ime.swipe.WordSuggestion
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.Locale

class KeyboardInputController(
    private val connection: ImeConnection,
    private val localeProvider: () -> Locale = { Locale.getDefault() },
    private val dictionaryProvider: () -> LocalDictionary? = { null },
) {
    private val _uiState = MutableStateFlow(KeyboardUiState())
    val uiState: StateFlow<KeyboardUiState> = _uiState.asStateFlow()

    private var lastShiftTapTimeMs: Long = 0L
    private var lastSwipeCommit: LastSwipeCommit? = null

    fun setSwipeTypingEnabled(enabled: Boolean) {
        _uiState.update { state ->
            state.copy(
                swipeTypingEnabled = enabled,
                suggestions = if (!enabled && lastSwipeCommit != null) emptyList() else state.suggestions,
            )
        }
        if (!enabled) {
            lastSwipeCommit = null
        }
    }

    fun onStartInput(
        imeOptions: Int,
        inputType: Int,
    ) {
        lastShiftTapTimeMs = 0L
        lastSwipeCommit = null
        val isSensitive = isSensitiveInputType(inputType)
        val isMultiline = (inputType and TYPE_TEXT_FLAG_MULTI_LINE) != 0
        val enterAction = resolveEnterAction(imeOptions, isMultiline)
        val snapshot = if (isSensitive) "" else connection.readCurrentTextSnapshot()
        val shouldAutoCap = !isSensitive &&
            snapshot.isEmpty() &&
            hasAutoCapitalizationFlag(inputType)

        _uiState.update { current ->
            KeyboardUiState(
                layoutMode = KeyboardLayoutMode.ALPHABET,
                shiftState = if (shouldAutoCap) ShiftState.SHIFTED else ShiftState.LOWERCASE,
                enterAction = enterAction,
                compositionState = buildCompositionState(snapshot, isSensitive),
                activePopupKey = null,
                suggestions = emptyList(),
                swipeTypingEnabled = current.swipeTypingEnabled,
            )
        }
    }

    fun onCharacterPressed(rawLabel: String) {
        val currentState = _uiState.value
        lastSwipeCommit = null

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

        val isWordChar = rawLabel.length == 1 && TextNormalizer.isWordChar(rawLabel[0])
        val nextSuggestions = if (
            !currentState.compositionState.isSensitiveField &&
            currentState.layoutMode == KeyboardLayoutMode.ALPHABET &&
            isWordChar
        ) {
            computePrefixSuggestions()
        } else {
            emptyList()
        }

        _uiState.update { state ->
            state.copy(
                shiftState = nextShift,
                activePopupKey = null,
                suggestions = nextSuggestions,
            )
        }
        refreshCompositionState()
    }

    fun onSwipeCompleted(rawCandidates: List<WordSuggestion>) {
        val currentState = _uiState.value
        if (currentState.compositionState.isSensitiveField ||
            !currentState.swipeTypingEnabled ||
            rawCandidates.isEmpty()
        ) {
            return
        }

        val locale = localeProvider()
        val transformedCandidates = rawCandidates.map { candidate ->
            candidate.copy(
                word = applyShiftState(candidate.word, currentState.shiftState, locale),
                source = SuggestionSource.SWIPE,
            )
        }
        val bestWord = transformedCandidates.first().word

        val charBefore = connection.readTextBeforeCursor(1)
        val needsLeadingSpace = shouldInsertLeadingSpace(charBefore)
        val committedText = if (needsLeadingSpace) " $bestWord" else bestWord

        connection.commitText(committedText)
        lastSwipeCommit = LastSwipeCommit(
            word = bestWord,
            insertedLeadingSpace = needsLeadingSpace,
            totalInsertedLength = committedText.length,
        )

        val nextShift = if (currentState.shiftState == ShiftState.SHIFTED) {
            ShiftState.LOWERCASE
        } else {
            currentState.shiftState
        }

        _uiState.update { state ->
            state.copy(
                shiftState = nextShift,
                activePopupKey = null,
                suggestions = transformedCandidates,
            )
        }
        refreshCompositionState()
    }

    fun onSuggestionSelected(suggestion: WordSuggestion) {
        val currentState = _uiState.value
        if (currentState.compositionState.isSensitiveField) return

        val swipeCommit = lastSwipeCommit
        if (swipeCommit != null && suggestion.source == SuggestionSource.SWIPE) {
            val newWord = suggestion.word
            connection.replaceCharsBeforeCursor(
                deleteCount = swipeCommit.word.length,
                replacement = newWord,
            )
            val newTotalLen = newWord.length + if (swipeCommit.insertedLeadingSpace) 1 else 0
            lastSwipeCommit = swipeCommit.copy(
                word = newWord,
                totalInsertedLength = newTotalLen,
            )
            _uiState.update { state ->
                state.copy(activePopupKey = null)
            }
            refreshCompositionState()
            return
        }

        // Prefix suggestion replacement during normal typing.
        lastSwipeCommit = null
        val textBefore = connection.readTextBeforeCursor(MAX_WORD_LOOKUP_CHARS)
        val trailingWord = TextNormalizer.extractTrailingWord(textBefore)
        val casedWord = applyTypedWordCasing(suggestion.word, trailingWord, localeProvider())
        connection.replaceCharsBeforeCursor(
            deleteCount = trailingWord.length,
            replacement = "$casedWord ",
        )
        _uiState.update { state ->
            state.copy(
                activePopupKey = null,
                suggestions = emptyList(),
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
        val swipeCommit = lastSwipeCommit
        if (swipeCommit != null) {
            lastSwipeCommit = null
            connection.replaceCharsBeforeCursor(
                deleteCount = swipeCommit.totalInsertedLength,
                replacement = "",
            )
            _uiState.update {
                it.copy(
                    activePopupKey = null,
                    suggestions = emptyList(),
                )
            }
            refreshCompositionState()
            return
        }

        connection.deleteSelectedOrBackward()
        val nextSuggestions = if (!_uiState.value.compositionState.isSensitiveField) {
            computePrefixSuggestions()
        } else {
            emptyList()
        }
        _uiState.update {
            it.copy(
                activePopupKey = null,
                suggestions = nextSuggestions,
            )
        }
        refreshCompositionState()
    }

    fun onSpacePressed() {
        lastSwipeCommit = null
        connection.commitText(" ")
        _uiState.update {
            it.copy(
                activePopupKey = null,
                suggestions = emptyList(),
            )
        }
        refreshCompositionState()
    }

    fun onEnterPressed() {
        lastSwipeCommit = null
        val action = _uiState.value.enterAction
        connection.performEnter(action)
        _uiState.update {
            it.copy(
                activePopupKey = null,
                suggestions = emptyList(),
            )
        }
        refreshCompositionState()
    }

    fun onLayoutSwitchPressed(target: KeyboardLayoutMode) {
        _uiState.update { state ->
            state.copy(
                layoutMode = target,
                activePopupKey = null,
                suggestions = if (target == KeyboardLayoutMode.ALPHABET) state.suggestions else emptyList(),
            )
        }
    }

    fun onShowPopup(keyLabel: String?) {
        _uiState.update { it.copy(activePopupKey = keyLabel) }
    }

    fun onSelectionChanged() {
        val swipeCommit = lastSwipeCommit
        if (swipeCommit != null) {
            val expectedTail = if (swipeCommit.insertedLeadingSpace) {
                " ${swipeCommit.word}"
            } else {
                swipeCommit.word
            }
            val actualTail = connection.readTextBeforeCursor(expectedTail.length)
            if (actualTail != expectedTail) {
                lastSwipeCommit = null
                _uiState.update { it.copy(suggestions = emptyList()) }
            }
        }
        refreshCompositionState()
    }

    fun onFinishInput() {
        lastShiftTapTimeMs = 0L
        lastSwipeCommit = null
        _uiState.update { state ->
            state.copy(
                activePopupKey = null,
                compositionState = CompositionState(),
                suggestions = emptyList(),
            )
        }
    }

    private fun computePrefixSuggestions(): List<WordSuggestion> {
        val dictionary = dictionaryProvider() ?: return emptyList()
        val beforeCursor = connection.readTextBeforeCursor(MAX_WORD_LOOKUP_CHARS)
        val trailingWord = TextNormalizer.extractTrailingWord(beforeCursor)
        if (trailingWord.isEmpty()) return emptyList()
        val locale = localeProvider()
        return dictionary.suggestByPrefix(trailingWord, MAX_SUGGESTIONS).map { suggestion ->
            suggestion.copy(word = applyTypedWordCasing(suggestion.word, trailingWord, locale))
        }
    }

    private fun shouldInsertLeadingSpace(textBeforeCursor: String): Boolean {
        if (textBeforeCursor.isEmpty()) return false
        val ch = textBeforeCursor.last()
        if (ch.isWhitespace()) return false
        return ch !in NO_SPACE_AFTER_CHARS
    }

    private fun applyShiftState(word: String, shiftState: ShiftState, locale: Locale): String {
        if (word.isEmpty()) return word
        return when (shiftState) {
            ShiftState.LOWERCASE -> word
            ShiftState.CAPS_LOCK -> word.uppercase(locale)
            ShiftState.SHIFTED -> word.replaceFirstChar {
                if (it.isLowerCase()) it.titlecase(locale) else it.toString()
            }
        }
    }

    private fun applyTypedWordCasing(word: String, typedPrefix: String, locale: Locale): String {
        if (word.isEmpty() || typedPrefix.isEmpty()) return word
        val allUpper = typedPrefix.length > 1 && typedPrefix.all { it.isUpperCase() }
        if (allUpper) return word.uppercase(locale)
        return if (typedPrefix[0].isUpperCase()) {
            word.replaceFirstChar { if (it.isLowerCase()) it.titlecase(locale) else it.toString() }
        } else {
            word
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
        const val MAX_SUGGESTIONS = 4
        private const val MAX_PREVIEW_CHARS = 80
        private const val MAX_WORD_LOOKUP_CHARS = 64
        private val NO_SPACE_AFTER_CHARS = setOf('(', '[', '{', '"', '\'', '¿', '¡', '/')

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

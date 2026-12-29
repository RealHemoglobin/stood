package com.quantizity.stoodKeyboard.ime.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.quantizity.stoodKeyboard.R
import com.quantizity.stoodKeyboard.domain.model.SupportedLanguage
import com.quantizity.stoodKeyboard.domain.model.ThemeMode
import com.quantizity.stoodKeyboard.domain.model.VoiceProfile
import com.quantizity.stoodKeyboard.ime.ImeEnterAction
import com.quantizity.stoodKeyboard.ime.KeySpec
import com.quantizity.stoodKeyboard.ime.KeyboardLayoutMode
import com.quantizity.stoodKeyboard.ime.KeyboardLayouts
import com.quantizity.stoodKeyboard.ime.KeyboardPanelMode
import com.quantizity.stoodKeyboard.ime.KeyboardUiState
import com.quantizity.stoodKeyboard.ime.KeyboardVoiceUiState
import com.quantizity.stoodKeyboard.ime.ShiftState
import com.quantizity.stoodKeyboard.ime.swipe.KeyBounds
import com.quantizity.stoodKeyboard.ime.swipe.KeyboardGeometry
import com.quantizity.stoodKeyboard.ime.swipe.SwipePoint
import com.quantizity.stoodKeyboard.ime.swipe.WordSuggestion
import com.quantizity.stoodKeyboard.ui.theme.StoodTheme
import java.util.Locale
import kotlin.math.hypot

internal val KEYBOARD_ROW_HEIGHT = 52.dp
internal val KEYBOARD_BODY_HEIGHT = KEYBOARD_ROW_HEIGHT * 4 + 4.dp
internal val INLINE_PANEL_HEIGHT = KEYBOARD_BODY_HEIGHT + SUGGESTION_STRIP_HEIGHT

internal fun resolveVisibleSuggestions(
    suggestions: List<WordSuggestion>,
    isSensitiveField: Boolean,
    layoutMode: KeyboardLayoutMode,
): List<WordSuggestion> =
    if (!isSensitiveField && layoutMode == KeyboardLayoutMode.ALPHABET) {
        suggestions
    } else {
        emptyList()
    }

@Composable
fun KeyboardView(
    uiState: KeyboardUiState,
    voiceUiState: KeyboardVoiceUiState,
    themeMode: ThemeMode,
    onCharacterPressed: (String) -> Unit,
    onShiftPressed: () -> Unit,
    onShiftLongPressed: () -> Unit,
    onBackspacePressed: () -> Unit,
    onSpacePressed: () -> Unit,
    onEnterPressed: () -> Unit,
    onLayoutSwitchPressed: (KeyboardLayoutMode) -> Unit,
    onShowPopup: (String?) -> Unit,
    onSwitchToPreviousKeyboard: () -> Unit,
    onShowInputMethodPicker: () -> Unit,
    onLanguageChipClick: () -> Unit,
    onProfileChipClick: () -> Unit,
    onGenerateVoiceClick: () -> Unit,
    onCancelVoiceClick: () -> Unit,
    onTogglePreviewClick: () -> Unit,
    onSendVoiceClick: () -> Unit,
    onDiscardVoiceClick: () -> Unit,
    onDismissErrorClick: () -> Unit,
    onSelectSourceLanguage: (SupportedLanguage?) -> Unit,
    onSelectTargetLanguage: (SupportedLanguage) -> Unit,
    onSwapLanguages: () -> Unit,
    onSelectVoiceProfile: (VoiceProfile) -> Unit,
    onCloseInlinePanel: () -> Unit,
    onOpenApp: () -> Unit,
    onSwipeGestureCompleted: (List<SwipePoint>, KeyboardGeometry) -> Unit = { _, _ -> },
    onSuggestionSelected: (WordSuggestion) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    StoodTheme(themeMode = themeMode) {
        val colorScheme = MaterialTheme.colorScheme
        val keyContainerColor = colorScheme.surfaceContainerHigh
        val specialKeyColor = colorScheme.surfaceContainerHighest
        val accentKeyColor = colorScheme.primaryContainer
        val keyContentColor = colorScheme.onSurface
        val accentContentColor = colorScheme.onPrimaryContainer
        val trailColor = colorScheme.primary

        val rows = KeyboardLayouts.rowsFor(uiState.layoutMode)
        val locale = Locale.getDefault()
        val isUppercase = uiState.layoutMode == KeyboardLayoutMode.ALPHABET &&
            uiState.shiftState != ShiftState.LOWERCASE

        val swipeEnabledNow by rememberUpdatedState(
            uiState.layoutMode == KeyboardLayoutMode.ALPHABET &&
                uiState.swipeTypingEnabled &&
                !uiState.compositionState.isSensitiveField &&
                uiState.activePopupKey == null,
        )
        val latestOnSwipeCompleted by rememberUpdatedState(onSwipeGestureCompleted)
        val latestOnShowPopup by rememberUpdatedState(onShowPopup)

        val measuredKeys = remember { mutableStateMapOf<String, KeyBounds>() }
        val trailPoints = remember { mutableStateListOf<SwipePoint>() }
        var alphabetGridCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }

        val alphabetRows = rows.take(3)
        val bottomRow = rows.getOrNull(3)

        Column(
            modifier = modifier
                .fillMaxWidth()
                .background(colorScheme.surfaceContainerLow)
                .navigationBarsPadding()
                .padding(bottom = 4.dp),
        ) {
            KeyboardTopBar(
                compositionState = uiState.compositionState,
                voiceUiState = voiceUiState,
                onLanguageChipClick = onLanguageChipClick,
                onProfileChipClick = onProfileChipClick,
                onGenerateClick = onGenerateVoiceClick,
                onCancelClick = onCancelVoiceClick,
                onTogglePreviewClick = onTogglePreviewClick,
                onSendClick = onSendVoiceClick,
                onDiscardClick = onDiscardVoiceClick,
                onDismissErrorClick = onDismissErrorClick,
                onOpenApp = onOpenApp,
            )

            if (voiceUiState.panelMode == KeyboardPanelMode.KEYBOARD) {
                KeyboardSuggestionStrip(
                    suggestions = resolveVisibleSuggestions(
                        suggestions = uiState.suggestions,
                        isSensitiveField = uiState.compositionState.isSensitiveField,
                        layoutMode = uiState.layoutMode,
                    ),
                    onSuggestionSelected = onSuggestionSelected,
                )
            }

            when (voiceUiState.panelMode) {
                KeyboardPanelMode.LANGUAGE_PICKER -> LanguagePickerPanel(
                    sourceLanguage = voiceUiState.sourceLanguage,
                    targetLanguage = voiceUiState.targetLanguage,
                    downloadedLanguages = voiceUiState.downloadedLanguages,
                    canSwap = voiceUiState.canSwapLanguages,
                    height = INLINE_PANEL_HEIGHT,
                    onSelectSource = onSelectSourceLanguage,
                    onSelectTarget = onSelectTargetLanguage,
                    onSwap = onSwapLanguages,
                    onClose = onCloseInlinePanel,
                    onOpenApp = onOpenApp,
                )

                KeyboardPanelMode.VOICE_PROFILE_PICKER -> VoiceProfilePickerPanel(
                    profiles = voiceUiState.availableProfiles,
                    activeProfile = voiceUiState.activeVoiceProfile,
                    height = INLINE_PANEL_HEIGHT,
                    onSelectProfile = onSelectVoiceProfile,
                    onClose = onCloseInlinePanel,
                    onOpenApp = onOpenApp,
                )

                KeyboardPanelMode.KEYBOARD -> Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 3.dp, vertical = 2.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .onGloballyPositioned { alphabetGridCoords = it }
                            .pointerInput(uiState.layoutMode) {
                                awaitEachGesture {
                                    val down = awaitFirstDown(
                                        requireUnconsumed = false,
                                        pass = PointerEventPass.Initial,
                                    )
                                    if (!swipeEnabledNow) return@awaitEachGesture

                                    val geometrySnapshot = KeyboardGeometry.fromMeasuredKeys(measuredKeys.toMap())
                                    val startKeyHit = measuredKeys.values.any { bounds ->
                                        bounds.contains(down.position.x, down.position.y)
                                    }
                                    if (!startKeyHit) return@awaitEachGesture

                                    val touchSlop = maxOf(
                                        viewConfiguration.touchSlop * 1.4f,
                                        geometrySnapshot.averageKeyWidth * 0.42f,
                                    )
                                    val startPos = down.position
                                    val strokePoints = ArrayList<SwipePoint>(48)
                                    strokePoints.add(SwipePoint(startPos.x, startPos.y))
                                    var isSwiping = false
                                    var pointerId = down.id

                                    while (true) {
                                        val event = awaitPointerEvent(pass = PointerEventPass.Initial)
                                        val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                                        val pos = change.position
                                        val distFromStart = hypot(pos.x - startPos.x, pos.y - startPos.y)

                                        if (!change.pressed) {
                                            if (isSwiping) {
                                                change.consume()
                                                if (strokePoints.size >= 2) {
                                                    latestOnSwipeCompleted(strokePoints.toList(), geometrySnapshot)
                                                }
                                                trailPoints.clear()
                                            }
                                            break
                                        }

                                        if (!isSwiping && distFromStart > touchSlop) {
                                            isSwiping = true
                                            latestOnShowPopup(null)
                                            trailPoints.clear()
                                            trailPoints.add(SwipePoint(startPos.x, startPos.y))
                                        }

                                        if (isSwiping) {
                                            change.consume()
                                            val last = strokePoints.last()
                                            if (hypot(pos.x - last.x, pos.y - last.y) >= 4f) {
                                                val pt = SwipePoint(pos.x, pos.y)
                                                strokePoints.add(pt)
                                                trailPoints.add(pt)
                                                if (trailPoints.size > MAX_TRAIL_POINTS) {
                                                    trailPoints.removeAt(0)
                                                }
                                            }
                                        }
                                    }
                                }
                            },
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            alphabetRows.forEach { row ->
                                KeyboardRowContent(
                                    row = row,
                                    uiState = uiState,
                                    locale = locale,
                                    isUppercase = isUppercase,
                                    keyContainerColor = keyContainerColor,
                                    specialKeyColor = specialKeyColor,
                                    accentKeyColor = accentKeyColor,
                                    keyContentColor = keyContentColor,
                                    accentContentColor = accentContentColor,
                                    onCharacterPressed = onCharacterPressed,
                                    onShiftPressed = onShiftPressed,
                                    onShiftLongPressed = onShiftLongPressed,
                                    onBackspacePressed = onBackspacePressed,
                                    onSpacePressed = onSpacePressed,
                                    onEnterPressed = onEnterPressed,
                                    onLayoutSwitchPressed = onLayoutSwitchPressed,
                                    onShowPopup = onShowPopup,
                                    onSwitchToPreviousKeyboard = onSwitchToPreviousKeyboard,
                                    onShowInputMethodPicker = onShowInputMethodPicker,
                                    onMeasureLetterKey = if (uiState.layoutMode == KeyboardLayoutMode.ALPHABET) {
                                        { label, coords ->
                                            val parent = alphabetGridCoords ?: return@KeyboardRowContent
                                            val localTopLeft = parent.localPositionOf(coords, Offset.Zero)
                                            val w = coords.size.width.toFloat()
                                            val h = coords.size.height.toFloat()
                                            measuredKeys[label] = KeyBounds(
                                                label = label,
                                                centerX = localTopLeft.x + w * 0.5f,
                                                centerY = localTopLeft.y + h * 0.5f,
                                                left = localTopLeft.x,
                                                top = localTopLeft.y,
                                                right = localTopLeft.x + w,
                                                bottom = localTopLeft.y + h,
                                            )
                                        }
                                    } else {
                                        null
                                    },
                                )
                            }
                        }

                        if (trailPoints.size >= 2) {
                            Canvas(modifier = Modifier.matchParentSize()) {
                                val lastIdx = (trailPoints.size - 1).coerceAtLeast(1)
                                for (i in 1 until trailPoints.size) {
                                    val t = i.toFloat() / lastIdx.toFloat()
                                    val p0 = trailPoints[i - 1]
                                    val p1 = trailPoints[i]
                                    drawLine(
                                        color = trailColor.copy(alpha = 0.18f + 0.52f * t),
                                        start = Offset(p0.x, p0.y),
                                        end = Offset(p1.x, p1.y),
                                        strokeWidth = 4f + 12f * t,
                                        cap = StrokeCap.Round,
                                    )
                                }
                            }
                        }
                    }

                    if (bottomRow != null) {
                        KeyboardRowContent(
                            row = bottomRow,
                            uiState = uiState,
                            locale = locale,
                            isUppercase = isUppercase,
                            keyContainerColor = keyContainerColor,
                            specialKeyColor = specialKeyColor,
                            accentKeyColor = accentKeyColor,
                            keyContentColor = keyContentColor,
                            accentContentColor = accentContentColor,
                            onCharacterPressed = onCharacterPressed,
                            onShiftPressed = onShiftPressed,
                            onShiftLongPressed = onShiftLongPressed,
                            onBackspacePressed = onBackspacePressed,
                            onSpacePressed = onSpacePressed,
                            onEnterPressed = onEnterPressed,
                            onLayoutSwitchPressed = onLayoutSwitchPressed,
                            onShowPopup = onShowPopup,
                            onSwitchToPreviousKeyboard = onSwitchToPreviousKeyboard,
                            onShowInputMethodPicker = onShowInputMethodPicker,
                            onMeasureLetterKey = null,
                        )
                    }
                }
            }
        }
    }
}

private const val MAX_TRAIL_POINTS = 48

@Composable
private fun KeyboardRowContent(
    row: List<KeySpec>,
    uiState: KeyboardUiState,
    locale: Locale,
    isUppercase: Boolean,
    keyContainerColor: androidx.compose.ui.graphics.Color,
    specialKeyColor: androidx.compose.ui.graphics.Color,
    accentKeyColor: androidx.compose.ui.graphics.Color,
    keyContentColor: androidx.compose.ui.graphics.Color,
    accentContentColor: androidx.compose.ui.graphics.Color,
    onCharacterPressed: (String) -> Unit,
    onShiftPressed: () -> Unit,
    onShiftLongPressed: () -> Unit,
    onBackspacePressed: () -> Unit,
    onSpacePressed: () -> Unit,
    onEnterPressed: () -> Unit,
    onLayoutSwitchPressed: (KeyboardLayoutMode) -> Unit,
    onShowPopup: (String?) -> Unit,
    onSwitchToPreviousKeyboard: () -> Unit,
    onShowInputMethodPicker: () -> Unit,
    onMeasureLetterKey: ((String, LayoutCoordinates) -> Unit)?,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(KEYBOARD_ROW_HEIGHT),
    ) {
        row.forEach { key ->
            val keyModifier = Modifier.weight(key.weight)
            when (key) {
                is KeySpec.CharacterKey -> {
                    val displayLabel = if (isUppercase) {
                        key.label.uppercase(locale)
                    } else {
                        key.label
                    }
                    val variants = if (isUppercase) {
                        key.longPressVariants.map { it.uppercase(locale) }
                    } else {
                        key.longPressVariants
                    }
                    val measuredModifier = if (onMeasureLetterKey != null && key.label.length == 1) {
                        keyModifier.onGloballyPositioned { coords ->
                            onMeasureLetterKey(key.label, coords)
                        }
                    } else {
                        keyModifier
                    }
                    KeyboardKeySurface(
                        label = displayLabel,
                        containerColor = keyContainerColor,
                        contentColor = keyContentColor,
                        onClick = { onCharacterPressed(key.label) },
                        onLongClick = if (variants.isNotEmpty()) {
                            { onShowPopup(key.label) }
                        } else {
                            null
                        },
                        popupVariants = variants,
                        showPopup = uiState.activePopupKey == key.label,
                        onVariantSelected = { selected ->
                            onCharacterPressed(selected)
                        },
                        onDismissPopup = { onShowPopup(null) },
                        modifier = measuredModifier,
                    )
                }

                is KeySpec.ShiftKey -> {
                    val isShiftActive = uiState.shiftState != ShiftState.LOWERCASE
                    val glyph = when (uiState.shiftState) {
                        ShiftState.CAPS_LOCK -> "⇪"
                        ShiftState.SHIFTED -> "⇧"
                        ShiftState.LOWERCASE -> "⇧"
                    }
                    KeyboardKeySurface(
                        label = glyph,
                        containerColor = if (isShiftActive) accentKeyColor else specialKeyColor,
                        contentColor = if (isShiftActive) accentContentColor else keyContentColor,
                        onClick = onShiftPressed,
                        onLongClick = onShiftLongPressed,
                        contentDescriptionText = stringResource(R.string.ime_key_shift),
                        fontWeight = if (isShiftActive) FontWeight.Bold else FontWeight.Medium,
                        modifier = keyModifier,
                    )
                }

                is KeySpec.BackspaceKey -> {
                    RepeatingBackspaceKey(
                        label = "⌫",
                        containerColor = specialKeyColor,
                        contentColor = keyContentColor,
                        contentDescriptionText = stringResource(R.string.ime_key_backspace),
                        onDelete = onBackspacePressed,
                        modifier = keyModifier,
                    )
                }

                is KeySpec.LayoutSwitchKey -> {
                    KeyboardKeySurface(
                        label = key.label,
                        containerColor = specialKeyColor,
                        contentColor = keyContentColor,
                        onClick = { onLayoutSwitchPressed(key.target) },
                        fontSizeSp = 15f,
                        fontWeight = FontWeight.Medium,
                        modifier = keyModifier,
                    )
                }

                is KeySpec.LanguageSwitchKey -> {
                    KeyboardKeySurface(
                        label = "🌐",
                        containerColor = specialKeyColor,
                        contentColor = keyContentColor,
                        onClick = onSwitchToPreviousKeyboard,
                        onLongClick = onShowInputMethodPicker,
                        contentDescriptionText = stringResource(R.string.ime_key_language_switch),
                        fontSizeSp = 18f,
                        modifier = keyModifier,
                    )
                }

                is KeySpec.SpaceKey -> {
                    KeyboardKeySurface(
                        label = stringResource(R.string.ime_space_label),
                        containerColor = keyContainerColor,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        onClick = onSpacePressed,
                        fontSizeSp = 14f,
                        fontWeight = FontWeight.Medium,
                        modifier = keyModifier,
                    )
                }

                is KeySpec.EnterKey -> {
                    val enterLabel = when (uiState.enterAction) {
                        ImeEnterAction.NEWLINE -> "↵"
                        ImeEnterAction.SEND -> stringResource(R.string.ime_enter_send)
                        ImeEnterAction.SEARCH -> stringResource(R.string.ime_enter_search)
                        ImeEnterAction.GO -> stringResource(R.string.ime_enter_go)
                        ImeEnterAction.DONE -> stringResource(R.string.ime_enter_done)
                        ImeEnterAction.NEXT -> stringResource(R.string.ime_enter_next)
                    }
                    val isActionText = uiState.enterAction != ImeEnterAction.NEWLINE
                    KeyboardKeySurface(
                        label = enterLabel,
                        containerColor = accentKeyColor,
                        contentColor = accentContentColor,
                        onClick = onEnterPressed,
                        fontSizeSp = if (isActionText) 13f else 20f,
                        fontWeight = FontWeight.SemiBold,
                        modifier = keyModifier,
                    )
                }
            }
        }
    }
}

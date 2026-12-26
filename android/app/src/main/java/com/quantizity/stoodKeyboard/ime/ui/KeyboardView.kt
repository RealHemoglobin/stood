package com.quantizity.stoodKeyboard.ime.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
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
import com.quantizity.stoodKeyboard.ui.theme.StoodTheme
import java.util.Locale

private val KEYBOARD_ROW_HEIGHT = 52.dp
private val KEYBOARD_BODY_HEIGHT = KEYBOARD_ROW_HEIGHT * 4 + 4.dp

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
    modifier: Modifier = Modifier,
) {
    StoodTheme(themeMode = themeMode) {
        val colorScheme = MaterialTheme.colorScheme
        val keyContainerColor = colorScheme.surfaceContainerHigh
        val specialKeyColor = colorScheme.surfaceContainerHighest
        val accentKeyColor = colorScheme.primaryContainer
        val keyContentColor = colorScheme.onSurface
        val accentContentColor = colorScheme.onPrimaryContainer

        val rows = KeyboardLayouts.rowsFor(uiState.layoutMode)
        val locale = Locale.getDefault()
        val isUppercase = uiState.layoutMode == KeyboardLayoutMode.ALPHABET &&
            uiState.shiftState != ShiftState.LOWERCASE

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

            when (voiceUiState.panelMode) {
                KeyboardPanelMode.LANGUAGE_PICKER -> LanguagePickerPanel(
                    sourceLanguage = voiceUiState.sourceLanguage,
                    targetLanguage = voiceUiState.targetLanguage,
                    downloadedLanguages = voiceUiState.downloadedLanguages,
                    canSwap = voiceUiState.canSwapLanguages,
                    height = KEYBOARD_BODY_HEIGHT,
                    onSelectSource = onSelectSourceLanguage,
                    onSelectTarget = onSelectTargetLanguage,
                    onSwap = onSwapLanguages,
                    onClose = onCloseInlinePanel,
                    onOpenApp = onOpenApp,
                )

                KeyboardPanelMode.VOICE_PROFILE_PICKER -> VoiceProfilePickerPanel(
                    profiles = voiceUiState.availableProfiles,
                    activeProfile = voiceUiState.activeVoiceProfile,
                    height = KEYBOARD_BODY_HEIGHT,
                    onSelectProfile = onSelectVoiceProfile,
                    onClose = onCloseInlinePanel,
                    onOpenApp = onOpenApp,
                )

                KeyboardPanelMode.KEYBOARD -> Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 3.dp, vertical = 2.dp),
                ) {
                rows.forEach { row ->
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
                                        modifier = keyModifier,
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
                                        contentColor = colorScheme.onSurfaceVariant,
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
                }
            }
        }
    }
}

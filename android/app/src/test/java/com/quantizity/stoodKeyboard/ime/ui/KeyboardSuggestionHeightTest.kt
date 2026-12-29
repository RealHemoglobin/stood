package com.quantizity.stoodKeyboard.ime.ui

import androidx.compose.ui.unit.dp
import com.quantizity.stoodKeyboard.ime.KeyboardLayoutMode
import com.quantizity.stoodKeyboard.ime.swipe.SuggestionSource
import com.quantizity.stoodKeyboard.ime.swipe.WordSuggestion
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class KeyboardSuggestionHeightTest {

    @Test
    fun `inline panel height equals keyboard body plus fixed suggestion strip height`() {
        assertEquals(36.dp, SUGGESTION_STRIP_HEIGHT)
        assertEquals(KEYBOARD_BODY_HEIGHT + SUGGESTION_STRIP_HEIGHT, INLINE_PANEL_HEIGHT)
    }

    @Test
    fun `resolveVisibleSuggestions hides suggestions in sensitive fields and symbol layouts`() {
        val sample = listOf(
            WordSuggestion("hola", 1f, SuggestionSource.TYPING_PREFIX),
            WordSuggestion("holanda", 0.5f, SuggestionSource.TYPING_PREFIX),
        )

        assertEquals(
            sample,
            resolveVisibleSuggestions(
                suggestions = sample,
                isSensitiveField = false,
                layoutMode = KeyboardLayoutMode.ALPHABET,
            ),
        )
        assertTrue(
            resolveVisibleSuggestions(
                suggestions = sample,
                isSensitiveField = true,
                layoutMode = KeyboardLayoutMode.ALPHABET,
            ).isEmpty(),
        )
        assertTrue(
            resolveVisibleSuggestions(
                suggestions = sample,
                isSensitiveField = false,
                layoutMode = KeyboardLayoutMode.SYMBOLS_PRIMARY,
            ).isEmpty(),
        )
        assertTrue(
            resolveVisibleSuggestions(
                suggestions = sample,
                isSensitiveField = false,
                layoutMode = KeyboardLayoutMode.SYMBOLS_SECONDARY,
            ).isEmpty(),
        )
    }
}

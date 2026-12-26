package com.quantizity.stoodKeyboard.ime

import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.Locale

class KeyboardInputControllerTest {

    private fun createController(
        initialSnapshot: String = "",
    ): Pair<KeyboardInputController, ImeConnection> {
        val connection = mockk<ImeConnection>(relaxed = true)
        every { connection.readCurrentTextSnapshot(any()) } returns initialSnapshot
        return KeyboardInputController(
            connection = connection,
            localeProvider = { Locale.forLanguageTag("es") },
        ) to connection
    }

    @Test
    fun `lowercase typing commits lowercase character and updates composition state`() {
        val (controller, connection) = createController(initialSnapshot = "a")
        controller.onStartInput(
            imeOptions = KeyboardInputController.IME_ACTION_NONE,
            inputType = KeyboardInputController.TYPE_CLASS_TEXT,
        )

        controller.onCharacterPressed("a")

        verify(exactly = 1) { connection.commitText("a") }
        assertEquals(ShiftState.LOWERCASE, controller.uiState.value.shiftState)
        assertEquals(1, controller.uiState.value.compositionState.characterCount)
        assertTrue(controller.uiState.value.compositionState.isReadyForVoice)
    }

    @Test
    fun `shift commits single uppercase letter then returns to lowercase`() {
        val (controller, connection) = createController()
        controller.onShiftPressed(nowMs = 1_000L)
        assertEquals(ShiftState.SHIFTED, controller.uiState.value.shiftState)

        controller.onCharacterPressed("h")

        verify(exactly = 1) { connection.commitText("H") }
        assertEquals(ShiftState.LOWERCASE, controller.uiState.value.shiftState)
    }

    @Test
    fun `double tap and long press activate caps lock until shift is pressed again`() {
        val (controller, connection) = createController()

        controller.onShiftPressed(nowMs = 1_000L)
        controller.onShiftPressed(nowMs = 1_200L)
        assertEquals(ShiftState.CAPS_LOCK, controller.uiState.value.shiftState)

        controller.onCharacterPressed("a")
        controller.onCharacterPressed("b")
        verify(exactly = 1) { connection.commitText("A") }
        verify(exactly = 1) { connection.commitText("B") }
        assertEquals(ShiftState.CAPS_LOCK, controller.uiState.value.shiftState)

        controller.onShiftPressed(nowMs = 2_000L)
        assertEquals(ShiftState.LOWERCASE, controller.uiState.value.shiftState)

        controller.onShiftLongPressed()
        assertEquals(ShiftState.CAPS_LOCK, controller.uiState.value.shiftState)
    }

    @Test
    fun `auto capitalization activates only on empty non-sensitive text with cap flag`() {
        val (emptyCapController, _) = createController(initialSnapshot = "")
        emptyCapController.onStartInput(
            imeOptions = KeyboardInputController.IME_ACTION_SEND,
            inputType = KeyboardInputController.TYPE_CLASS_TEXT or
                KeyboardInputController.TYPE_TEXT_FLAG_CAP_SENTENCES,
        )
        assertEquals(ShiftState.SHIFTED, emptyCapController.uiState.value.shiftState)

        val (filledCapController, _) = createController(initialSnapshot = "Hola")
        filledCapController.onStartInput(
            imeOptions = KeyboardInputController.IME_ACTION_SEND,
            inputType = KeyboardInputController.TYPE_CLASS_TEXT or
                KeyboardInputController.TYPE_TEXT_FLAG_CAP_SENTENCES,
        )
        assertEquals(ShiftState.LOWERCASE, filledCapController.uiState.value.shiftState)

        val (noFlagController, _) = createController(initialSnapshot = "")
        noFlagController.onStartInput(
            imeOptions = KeyboardInputController.IME_ACTION_SEND,
            inputType = KeyboardInputController.TYPE_CLASS_TEXT,
        )
        assertEquals(ShiftState.LOWERCASE, noFlagController.uiState.value.shiftState)
    }

    @Test
    fun `sensitive password field hides preview and does not read snapshot`() {
        val (controller, connection) = createController(initialSnapshot = "secret123")
        controller.onStartInput(
            imeOptions = KeyboardInputController.IME_ACTION_DONE,
            inputType = KeyboardInputController.TYPE_CLASS_TEXT or
                KeyboardInputController.TYPE_TEXT_VARIATION_PASSWORD,
        )

        val state = controller.uiState.value
        assertTrue(state.compositionState.isSensitiveField)
        assertEquals("", state.compositionState.textPreview)
        assertEquals(0, state.compositionState.characterCount)
        assertFalse(state.compositionState.isReadyForVoice)
        verify(exactly = 0) { connection.readCurrentTextSnapshot(any()) }

        controller.onCharacterPressed("x")
        verify(exactly = 0) { connection.readCurrentTextSnapshot(any()) }
    }

    @Test
    fun `resolve enter action maps imeOptions and multiline flag correctly`() {
        assertEquals(
            ImeEnterAction.SEND,
            KeyboardInputController.resolveEnterAction(KeyboardInputController.IME_ACTION_SEND, false),
        )
        assertEquals(
            ImeEnterAction.SEARCH,
            KeyboardInputController.resolveEnterAction(KeyboardInputController.IME_ACTION_SEARCH, false),
        )
        assertEquals(
            ImeEnterAction.GO,
            KeyboardInputController.resolveEnterAction(KeyboardInputController.IME_ACTION_GO, false),
        )
        assertEquals(
            ImeEnterAction.DONE,
            KeyboardInputController.resolveEnterAction(KeyboardInputController.IME_ACTION_DONE, false),
        )
        assertEquals(
            ImeEnterAction.NEXT,
            KeyboardInputController.resolveEnterAction(KeyboardInputController.IME_ACTION_NEXT, false),
        )
        assertEquals(
            ImeEnterAction.NEWLINE,
            KeyboardInputController.resolveEnterAction(
                KeyboardInputController.IME_ACTION_SEND or KeyboardInputController.IME_FLAG_NO_ENTER_ACTION,
                true,
            ),
        )
    }

    @Test
    fun `backspace space enter and layout switch delegate properly and clear popup`() {
        val (controller, connection) = createController()
        controller.onStartInput(
            imeOptions = KeyboardInputController.IME_ACTION_SEARCH,
            inputType = KeyboardInputController.TYPE_CLASS_TEXT,
        )
        controller.onShowPopup("a")

        controller.onSpacePressed()
        verify(exactly = 1) { connection.commitText(" ") }
        assertNull(controller.uiState.value.activePopupKey)

        controller.onBackspacePressed()
        verify(exactly = 1) { connection.deleteSelectedOrBackward() }

        controller.onEnterPressed()
        verify(exactly = 1) { connection.performEnter(ImeEnterAction.SEARCH) }

        controller.onLayoutSwitchPressed(KeyboardLayoutMode.SYMBOLS_PRIMARY)
        assertEquals(KeyboardLayoutMode.SYMBOLS_PRIMARY, controller.uiState.value.layoutMode)
        controller.onLayoutSwitchPressed(KeyboardLayoutMode.SYMBOLS_SECONDARY)
        assertEquals(KeyboardLayoutMode.SYMBOLS_SECONDARY, controller.uiState.value.layoutMode)
        controller.onLayoutSwitchPressed(KeyboardLayoutMode.ALPHABET)
        assertEquals(KeyboardLayoutMode.ALPHABET, controller.uiState.value.layoutMode)
    }
}

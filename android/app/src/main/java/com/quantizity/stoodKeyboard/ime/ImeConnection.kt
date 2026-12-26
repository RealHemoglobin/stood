package com.quantizity.stoodKeyboard.ime

import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection

interface ImeConnection {
    fun commitText(text: String)
    fun deleteSelectedOrBackward()
    fun performEnter(action: ImeEnterAction)
    fun readCurrentTextSnapshot(maxChars: Int = DEFAULT_MAX_SNAPSHOT_CHARS): String

    companion object {
        const val DEFAULT_MAX_SNAPSHOT_CHARS = 200
    }
}

class AndroidImeConnection(
    private val inputConnectionProvider: () -> InputConnection?,
) : ImeConnection {

    override fun commitText(text: String) {
        val ic = inputConnectionProvider() ?: return
        ic.commitText(text, 1)
    }

    override fun deleteSelectedOrBackward() {
        val ic = inputConnectionProvider() ?: return
        val selected = ic.getSelectedText(0)
        if (!selected.isNullOrEmpty()) {
            ic.commitText("", 1)
            return
        }

        val deletedCodePoints = runCatching {
            ic.deleteSurroundingTextInCodePoints(1, 0)
        }.getOrDefault(false)

        if (!deletedCodePoints) {
            ic.deleteSurroundingText(1, 0)
        }
    }

    override fun performEnter(action: ImeEnterAction) {
        val ic = inputConnectionProvider() ?: return
        if (action == ImeEnterAction.NEWLINE) {
            ic.commitText("\n", 1)
            return
        }

        val actionId = when (action) {
            ImeEnterAction.SEND -> EditorInfo.IME_ACTION_SEND
            ImeEnterAction.SEARCH -> EditorInfo.IME_ACTION_SEARCH
            ImeEnterAction.GO -> EditorInfo.IME_ACTION_GO
            ImeEnterAction.DONE -> EditorInfo.IME_ACTION_DONE
            ImeEnterAction.NEXT -> EditorInfo.IME_ACTION_NEXT
            ImeEnterAction.NEWLINE -> EditorInfo.IME_ACTION_NONE
        }

        val handled = ic.performEditorAction(actionId)
        if (!handled) {
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
        }
    }

    override fun readCurrentTextSnapshot(maxChars: Int): String {
        val ic = inputConnectionProvider() ?: return ""
        val before = ic.getTextBeforeCursor(maxChars, 0)?.toString().orEmpty()
        val after = ic.getTextAfterCursor(maxChars, 0)?.toString().orEmpty()
        val combined = before + after
        return if (combined.length > maxChars) {
            combined.take(maxChars)
        } else {
            combined
        }
    }
}

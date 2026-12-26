package com.quantizity.stoodKeyboard.ime

import android.content.ClipDescription
import android.net.Uri
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.core.view.inputmethod.EditorInfoCompat
import androidx.core.view.inputmethod.InputConnectionCompat
import androidx.core.view.inputmethod.InputContentInfoCompat

interface ImeConnection {
    fun commitText(text: String)
    fun deleteSelectedOrBackward()
    fun performEnter(action: ImeEnterAction)
    fun readCurrentTextSnapshot(maxChars: Int = DEFAULT_MAX_SNAPSHOT_CHARS): String
    fun readFullText(maxChars: Int = DEFAULT_MAX_FULL_TEXT_CHARS): String
    fun readTextBeforeCursor(maxChars: Int): String = ""
    fun replaceCharsBeforeCursor(deleteCount: Int, replacement: String) {
        if (replacement.isNotEmpty()) commitText(replacement)
    }
    fun clearCurrentText()
    fun commitAudioContent(
        contentUri: Uri,
        description: String,
        mimeType: String,
        editorInfo: EditorInfo?,
    ): Boolean

    companion object {
        const val DEFAULT_MAX_SNAPSHOT_CHARS = 200
        const val DEFAULT_MAX_FULL_TEXT_CHARS = 2000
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
        return readCombinedText(maxChars)
    }

    override fun readFullText(maxChars: Int): String {
        return readCombinedText(maxChars)
    }

    override fun readTextBeforeCursor(maxChars: Int): String {
        if (maxChars <= 0) return ""
        val ic = inputConnectionProvider() ?: return ""
        return runCatching {
            ic.getTextBeforeCursor(maxChars, 0)?.toString().orEmpty()
        }.getOrDefault("")
    }

    override fun replaceCharsBeforeCursor(deleteCount: Int, replacement: String) {
        val ic = inputConnectionProvider() ?: return
        runCatching {
            ic.beginBatchEdit()
            try {
                if (deleteCount > 0) {
                    val deletedCodePoints = runCatching {
                        ic.deleteSurroundingTextInCodePoints(deleteCount, 0)
                    }.getOrDefault(false)
                    if (!deletedCodePoints) {
                        ic.deleteSurroundingText(deleteCount, 0)
                    }
                }
                if (replacement.isNotEmpty()) {
                    ic.commitText(replacement, 1)
                }
            } finally {
                ic.endBatchEdit()
            }
        }
    }

    override fun clearCurrentText() {
        val ic = inputConnectionProvider() ?: return
        runCatching {
            ic.beginBatchEdit()
            try {
                val maxChars = ImeConnection.DEFAULT_MAX_FULL_TEXT_CHARS
                val selected = ic.getSelectedText(0)
                if (!selected.isNullOrEmpty()) {
                    ic.commitText("", 1)
                }
                val beforeLen = ic.getTextBeforeCursor(maxChars, 0)?.length ?: 0
                val afterLen = ic.getTextAfterCursor(maxChars, 0)?.length ?: 0
                if (beforeLen > 0 || afterLen > 0) {
                    ic.deleteSurroundingText(beforeLen, afterLen)
                }
            } finally {
                ic.endBatchEdit()
            }
        }
    }

    override fun commitAudioContent(
        contentUri: Uri,
        description: String,
        mimeType: String,
        editorInfo: EditorInfo?,
    ): Boolean {
        val ic = inputConnectionProvider() ?: return false
        val info = editorInfo ?: return false
        if (!supportsAudioMimeType(EditorInfoCompat.getContentMimeTypes(info), mimeType)) {
            return false
        }
        return runCatching {
            val contentInfo = InputContentInfoCompat(
                contentUri,
                ClipDescription(description, arrayOf(mimeType)),
                null,
            )
            InputConnectionCompat.commitContent(
                ic,
                info,
                contentInfo,
                InputConnectionCompat.INPUT_CONTENT_GRANT_READ_URI_PERMISSION,
                null,
            )
        }.getOrDefault(false)
    }

    private fun readCombinedText(maxChars: Int): String {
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

    companion object {
        fun supportsAudioMimeType(
            acceptedMimeTypes: Array<out String>?,
            targetMimeType: String,
        ): Boolean {
            if (acceptedMimeTypes.isNullOrEmpty()) return false
            return acceptedMimeTypes.any { accepted ->
                accepted.equals(targetMimeType, ignoreCase = true) ||
                    accepted.equals("audio/*", ignoreCase = true) ||
                    accepted.equals("*/*", ignoreCase = true)
            }
        }
    }
}

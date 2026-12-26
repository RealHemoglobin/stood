package com.quantizity.stoodKeyboard.ime

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ImeStatusCheckerTest {

    private val fullId = "com.quantizity.stoodKeyboard/com.quantizity.stoodKeyboard.ime.StoodInputMethodService"
    private val shortId = "com.quantizity.stoodKeyboard/.ime.StoodInputMethodService"

    @Test
    fun `normalizeId converts full component name to short form`() {
        assertEquals(shortId, ImeStatusChecker.normalizeId(fullId))
        assertEquals(shortId, ImeStatusChecker.normalizeId(shortId))
    }

    @Test
    fun `isServiceEnabled matches both full and short component ids`() {
        val enabled = listOf(
            "com.google.android.inputmethod.latin/com.android.inputmethod.latin.LatinIME",
            fullId,
        )
        assertTrue(ImeStatusChecker.isServiceEnabled(shortId, enabled))
        assertTrue(ImeStatusChecker.isServiceEnabled(fullId, enabled))
        assertFalse(ImeStatusChecker.isServiceEnabled("other.pkg/.OtherIme", enabled))
    }

    @Test
    fun `isServiceSelected compares normalized default id and handles null or blank`() {
        assertTrue(ImeStatusChecker.isServiceSelected(shortId, fullId))
        assertTrue(ImeStatusChecker.isServiceSelected(fullId, shortId))
        assertFalse(ImeStatusChecker.isServiceSelected(shortId, "other.pkg/.OtherIme"))
        assertFalse(ImeStatusChecker.isServiceSelected(shortId, null))
        assertFalse(ImeStatusChecker.isServiceSelected(shortId, "   "))
    }
}

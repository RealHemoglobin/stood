package com.quantizity.stoodKeyboard.ime

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class KeyboardLayoutsTest {

    @Test
    fun `alphabet layout has 4 rows including n-tilde and required functional keys`() {
        val rows = KeyboardLayouts.rowsFor(KeyboardLayoutMode.ALPHABET)
        assertEquals(4, rows.size)

        val charLabels = rows.flatten().filterIsInstance<KeySpec.CharacterKey>().map { it.label }
        assertTrue(charLabels.contains("ñ"))
        assertTrue(charLabels.contains("q"))
        assertTrue(charLabels.contains("m"))
        assertTrue(charLabels.contains(","))
        assertTrue(charLabels.contains("."))

        val allKeys = rows.flatten()
        assertTrue(allKeys.any { it is KeySpec.ShiftKey })
        assertTrue(allKeys.any { it is KeySpec.BackspaceKey })
        assertTrue(allKeys.any { it is KeySpec.LanguageSwitchKey })
        assertTrue(allKeys.any { it is KeySpec.SpaceKey })
        assertTrue(allKeys.any { it is KeySpec.EnterKey })
        assertTrue(allKeys.any { it is KeySpec.LayoutSwitchKey && it.target == KeyboardLayoutMode.SYMBOLS_PRIMARY })
    }

    @Test
    fun `vowels n and c expose accented long press variants`() {
        val charKeys = KeyboardLayouts.alphabetRows.flatten()
            .filterIsInstance<KeySpec.CharacterKey>()
            .associateBy { it.label }

        listOf("a", "e", "i", "o", "u").forEach { vowel ->
            val variants = charKeys.getValue(vowel).longPressVariants
            assertTrue(variants.size >= 4, "Expected at least 4 variants for '$vowel'")
        }
        assertEquals(listOf("ñ"), charKeys.getValue("n").longPressVariants)
        assertEquals(listOf("ç"), charKeys.getValue("c").longPressVariants)
    }

    @Test
    fun `symbols primary and secondary layouts switch cleanly and include expected keys`() {
        val primary = KeyboardLayouts.rowsFor(KeyboardLayoutMode.SYMBOLS_PRIMARY)
        val secondary = KeyboardLayouts.rowsFor(KeyboardLayoutMode.SYMBOLS_SECONDARY)

        assertEquals(4, primary.size)
        assertEquals(4, secondary.size)

        val primaryChars = primary.flatten().filterIsInstance<KeySpec.CharacterKey>().map { it.label }
        assertTrue((0..9).all { primaryChars.contains(it.toString()) })
        assertTrue(primaryChars.containsAll(listOf("@", "#", "€", "¿", "¡", "!", "?")))

        val secondaryChars = secondary.flatten().filterIsInstance<KeySpec.CharacterKey>().map { it.label }
        assertTrue(secondaryChars.containsAll(listOf("~", "√", "π", "£", "¥", "©", "®", "✓")))

        assertTrue(primary.flatten().any { it is KeySpec.LayoutSwitchKey && it.target == KeyboardLayoutMode.SYMBOLS_SECONDARY })
        assertTrue(primary.flatten().any { it is KeySpec.LayoutSwitchKey && it.target == KeyboardLayoutMode.ALPHABET })
        assertTrue(secondary.flatten().any { it is KeySpec.LayoutSwitchKey && it.target == KeyboardLayoutMode.SYMBOLS_PRIMARY })
        assertTrue(secondary.flatten().any { it is KeySpec.LayoutSwitchKey && it.target == KeyboardLayoutMode.ALPHABET })
        assertFalse(primary.flatten().any { it is KeySpec.ShiftKey })
    }
}

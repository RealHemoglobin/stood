package com.quantizity.stoodKeyboard.ime

object KeyboardLayouts {

    val accentVariants: Map<String, List<String>> = mapOf(
        "a" to listOf("á", "à", "ä", "â"),
        "e" to listOf("é", "è", "ë", "ê"),
        "i" to listOf("í", "ì", "ï", "î"),
        "o" to listOf("ó", "ò", "ö", "ô"),
        "u" to listOf("ú", "ù", "ü", "û"),
        "n" to listOf("ñ"),
        "c" to listOf("ç"),
        "!" to listOf("¡"),
        "?" to listOf("¿"),
    )

    private fun charKey(
        label: String,
        weight: Float = 1f,
    ): KeySpec.CharacterKey = KeySpec.CharacterKey(
        label = label,
        longPressVariants = accentVariants[label].orEmpty(),
        weight = weight,
    )

    private fun bottomRow(switchKey: KeySpec.LayoutSwitchKey): List<KeySpec> = listOf(
        switchKey,
        KeySpec.LanguageSwitchKey(weight = 1.1f),
        charKey(",", weight = 1f),
        KeySpec.SpaceKey(weight = 4.2f),
        charKey(".", weight = 1f),
        KeySpec.EnterKey(weight = 1.6f),
    )

    val alphabetRows: List<List<KeySpec>> = listOf(
        listOf("q", "w", "e", "r", "t", "y", "u", "i", "o", "p").map { charKey(it) },
        listOf("a", "s", "d", "f", "g", "h", "j", "k", "l", "ñ").map { charKey(it) },
        buildList {
            add(KeySpec.ShiftKey(weight = 1.5f))
            listOf("z", "x", "c", "v", "b", "n", "m").forEach { add(charKey(it)) }
            add(KeySpec.BackspaceKey(weight = 1.5f))
        },
        bottomRow(KeySpec.LayoutSwitchKey(target = KeyboardLayoutMode.SYMBOLS_PRIMARY, label = "?123", weight = 1.4f)),
    )

    val symbolsPrimaryRows: List<List<KeySpec>> = listOf(
        listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0").map { charKey(it) },
        listOf("@", "#", "€", "_", "&", "-", "+", "(", ")", "/").map { charKey(it) },
        buildList {
            add(KeySpec.LayoutSwitchKey(target = KeyboardLayoutMode.SYMBOLS_SECONDARY, label = "=\\<", weight = 1.3f))
            listOf("*", "\"", "'", ":", ";", "!", "?", "¿", "¡").forEach { add(charKey(it, weight = 0.9f)) }
            add(KeySpec.BackspaceKey(weight = 1.3f))
        },
        bottomRow(KeySpec.LayoutSwitchKey(target = KeyboardLayoutMode.ALPHABET, label = "ABC", weight = 1.4f)),
    )

    val symbolsSecondaryRows: List<List<KeySpec>> = listOf(
        listOf("~", "`", "|", "•", "√", "π", "÷", "×", "§", "∆").map { charKey(it) },
        listOf("£", "¥", "$", "¢", "^", "°", "=", "{", "}", "\\").map { charKey(it) },
        buildList {
            add(KeySpec.LayoutSwitchKey(target = KeyboardLayoutMode.SYMBOLS_PRIMARY, label = "?123", weight = 1.3f))
            listOf("%", "©", "®", "™", "✓", "[", "]", "<", ">").forEach { add(charKey(it, weight = 0.9f)) }
            add(KeySpec.BackspaceKey(weight = 1.3f))
        },
        bottomRow(KeySpec.LayoutSwitchKey(target = KeyboardLayoutMode.ALPHABET, label = "ABC", weight = 1.4f)),
    )

    fun rowsFor(mode: KeyboardLayoutMode): List<List<KeySpec>> = when (mode) {
        KeyboardLayoutMode.ALPHABET -> alphabetRows
        KeyboardLayoutMode.SYMBOLS_PRIMARY -> symbolsPrimaryRows
        KeyboardLayoutMode.SYMBOLS_SECONDARY -> symbolsSecondaryRows
    }
}

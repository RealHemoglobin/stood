package com.quantizity.stoodKeyboard.ime.swipe

/**
 * Normalizes accented Latin letters to their base keyboard key while preserving `ñ`
 * because Stood Keyboard's QWERTY layout has a dedicated `ñ` key.
 */
object TextNormalizer {

    fun normalizeChar(ch: Char): Char = when (val lower = ch.lowercaseChar()) {
        'á', 'à', 'ä', 'â', 'ã', 'å' -> 'a'
        'é', 'è', 'ë', 'ê' -> 'e'
        'í', 'ì', 'ï', 'î' -> 'i'
        'ó', 'ò', 'ö', 'ô', 'õ' -> 'o'
        'ú', 'ù', 'ü', 'û' -> 'u'
        'ç' -> 'c'
        'ñ' -> 'ñ'
        else -> lower
    }

    fun normalize(word: String): String {
        if (word.isEmpty()) return ""
        val sb = StringBuilder(word.length)
        for (i in word.indices) {
            sb.append(normalizeChar(word[i]))
        }
        return sb.toString()
    }

    /**
     * Collapses consecutive identical characters (e.g. `hello` -> `helo`),
     * matching how continuous swipe paths traverse repeated letters.
     */
    fun collapseRepeats(normalized: String): String {
        if (normalized.length <= 1) return normalized
        val sb = StringBuilder(normalized.length)
        var prev = '\u0000'
        for (i in normalized.indices) {
            val ch = normalized[i]
            if (ch != prev) {
                sb.append(ch)
                prev = ch
            }
        }
        return sb.toString()
    }

    fun isWordChar(ch: Char): Boolean {
        val lower = ch.lowercaseChar()
        return lower in 'a'..'z' || lower in SPANISH_DIACRITICS
    }

    fun extractTrailingWord(textBeforeCursor: String): String {
        if (textBeforeCursor.isEmpty()) return ""
        var start = textBeforeCursor.length
        while (start > 0 && isWordChar(textBeforeCursor[start - 1])) {
            start--
        }
        return textBeforeCursor.substring(start)
    }

    private val SPANISH_DIACRITICS = charArrayOf(
        'á', 'à', 'ä', 'â', 'ã', 'å',
        'é', 'è', 'ë', 'ê',
        'í', 'ì', 'ï', 'î',
        'ó', 'ò', 'ö', 'ô', 'õ',
        'ú', 'ù', 'ü', 'û',
        'ñ', 'ç',
    )
}

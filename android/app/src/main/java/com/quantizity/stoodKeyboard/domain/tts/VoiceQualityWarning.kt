package com.quantizity.stoodKeyboard.domain.tts

/**
 * Advertencias de calidad devueltas por `neutts_voice_create_ex` (`NEUTTS_VOICE_WARN_*`).
 */
enum class VoiceQualityWarning(val bitMask: Int) {
    SHORT(1 shl 0),
    LONG(1 shl 1),
    EDGE_NOISE(1 shl 2),
    TIMING(1 shl 3),
    TRANSCRIPT(1 shl 4),
    NOISY(1 shl 5),
    PHONE(1 shl 6),
    ECHO(1 shl 7),
    ;

    companion object {
        fun fromBitmask(mask: Int): Set<VoiceQualityWarning> =
            entries.filterTo(linkedSetOf()) { (mask and it.bitMask) != 0 }

        fun toBitmask(warnings: Set<VoiceQualityWarning>): Int =
            warnings.fold(0) { acc, warning -> acc or warning.bitMask }
    }
}

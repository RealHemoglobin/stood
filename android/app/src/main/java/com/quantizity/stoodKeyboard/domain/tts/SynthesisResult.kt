package com.quantizity.stoodKeyboard.domain.tts

data class SynthesisResult(
    val pcm16: ShortArray,
    val sampleRateHz: Int,
    val synthesisTimeMs: Long,
    val audioDurationMs: Long,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false
        other as SynthesisResult
        return pcm16.contentEquals(other.pcm16) &&
            sampleRateHz == other.sampleRateHz &&
            synthesisTimeMs == other.synthesisTimeMs &&
            audioDurationMs == other.audioDurationMs
    }

    override fun hashCode(): Int {
        var result = pcm16.contentHashCode()
        result = 31 * result + sampleRateHz
        result = 31 * result + synthesisTimeMs.hashCode()
        result = 31 * result + audioDurationMs.hashCode()
        return result
    }
}

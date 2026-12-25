package com.quantizity.stoodKeyboard.audio

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class AacAudioEncodingUtilsTest {

    @Test
    fun `pcm16ToLittleEndianBytes encodes signed 16-bit samples in little-endian order`() {
        val samples = shortArrayOf(0, 1, -1, 0x1234, Short.MIN_VALUE, Short.MAX_VALUE)

        val bytes = AacAudioEncodingUtils.pcm16ToLittleEndianBytes(samples)

        val expected = byteArrayOf(
            0x00, 0x00,
            0x01, 0x00,
            0xFF.toByte(), 0xFF.toByte(),
            0x34, 0x12,
            0x00, 0x80.toByte(),
            0xFF.toByte(), 0x7F,
        )
        assertArrayEquals(expected, bytes)
    }

    @Test
    fun `pcm16ToLittleEndianBytes respects offset and length`() {
        val samples = shortArrayOf(10, 0x0102, 0x0304, 20)

        val bytes = AacAudioEncodingUtils.pcm16ToLittleEndianBytes(samples, offset = 1, length = 2)

        assertArrayEquals(byteArrayOf(0x02, 0x01, 0x04, 0x03), bytes)
    }

    @Test
    fun `samplesToDurationMs and samplesToPresentationTimeUs calculate exact values`() {
        assertEquals(0L, AacAudioEncodingUtils.samplesToDurationMs(0L, 24_000))
        assertEquals(500L, AacAudioEncodingUtils.samplesToDurationMs(12_000L, 24_000))
        assertEquals(1_000L, AacAudioEncodingUtils.samplesToDurationMs(24_000L, 24_000))

        assertEquals(0L, AacAudioEncodingUtils.samplesToPresentationTimeUs(0L, 24_000))
        assertEquals(500_000L, AacAudioEncodingUtils.samplesToPresentationTimeUs(12_000L, 24_000))
        assertEquals(1_000_000L, AacAudioEncodingUtils.samplesToPresentationTimeUs(24_000L, 24_000))
    }
}

package com.quantizity.stoodKeyboard.audio

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class AudioProcessingUtilsTest {

    @Test
    fun `downmixToMono averages stereo channels accurately`() {
        val stereo = shortArrayOf(1000, -1000, 4000, 2000, -3000, -1000)
        val mono = AudioProcessingUtils.downmixToMono(stereo, 2)
        assertArrayEquals(shortArrayOf(0, 3000, -2000), mono)
    }

    @Test
    fun `computeRmsLevel returns 0 for silence and bounded positive value for signal`() {
        assertEquals(0f, AudioProcessingUtils.computeRmsLevel(ShortArray(100)))
        val loud = ShortArray(100) { 16_000 }
        val level = AudioProcessingUtils.computeRmsLevel(loud)
        assertTrue(level in 0.1f..1f)
    }

    @Test
    fun `validateReferenceDuration enforces 0 and 20s limits`() {
        assertNotNull(AudioProcessingUtils.validateReferenceDuration(0L))
        assertNull(AudioProcessingUtils.validateReferenceDuration(8_000L))
        assertNull(AudioProcessingUtils.validateReferenceDuration(20_000L))
        assertNotNull(AudioProcessingUtils.validateReferenceDuration(20_500L))
    }

    @Test
    fun `parseWavPcm16 decodes mono PCM16 WAV bytes`() {
        val samples = shortArrayOf(100, -200, 300, -400)
        val dataBytes = samples.size * 2
        val bb = ByteBuffer.allocate(44 + dataBytes).order(ByteOrder.LITTLE_ENDIAN)
        bb.put("RIFF".toByteArray(Charsets.US_ASCII))
        bb.putInt(36 + dataBytes)
        bb.put("WAVE".toByteArray(Charsets.US_ASCII))
        bb.put("fmt ".toByteArray(Charsets.US_ASCII))
        bb.putInt(16)
        bb.putShort(1) // PCM
        bb.putShort(1) // mono
        bb.putInt(16_000)
        bb.putInt(32_000)
        bb.putShort(2)
        bb.putShort(16)
        bb.put("data".toByteArray(Charsets.US_ASCII))
        bb.putInt(dataBytes)
        samples.forEach { bb.putShort(it) }

        val decoded = AudioProcessingUtils.parseWavPcm16(bb.array())
        assertNotNull(decoded)
        assertEquals(16_000, decoded!!.sampleRateHz)
        assertArrayEquals(samples, decoded.pcm16)
    }
}

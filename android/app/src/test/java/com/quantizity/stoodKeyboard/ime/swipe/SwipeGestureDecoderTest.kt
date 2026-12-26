package com.quantizity.stoodKeyboard.ime.swipe

import java.io.File
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random
import kotlin.system.measureNanoTime
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SwipeGestureDecoderTest {

    private val geometry = KeyboardGeometry.defaultAlphabetGeometry(width = 1080f, height = 468f)
    private val decoder = SwipeGestureDecoder()

    private fun loadDictionary(code: String): LocalDictionary {
        val candidates = listOf(
            File("src/main/assets/dictionaries/$code.txt"),
            File("android/app/src/main/assets/dictionaries/$code.txt"),
        )
        val file = candidates.firstOrNull { it.exists() }
            ?: error("Dictionary asset not found: $code.txt")
        return file.inputStream().use { LocalDictionary.fromInputStream(code, it) }
    }

    private fun simulateSwipe(
        word: String,
        jitterRatio: Float = 0f,
        stepsPerSegment: Int = 5,
        seed: Int = 42,
    ): List<SwipePoint> {
        val random = Random(seed)
        val collapsed = TextNormalizer.collapseRepeats(TextNormalizer.normalize(word))
        val centers = collapsed.mapNotNull { geometry.centerOf(it) }
        val points = ArrayList<SwipePoint>()
        val maxJitter = geometry.averageKeyWidth * jitterRatio

        for (i in 0 until centers.size - 1) {
            val a = centers[i]
            val b = centers[i + 1]
            for (s in 0 until stepsPerSegment) {
                val t = s.toFloat() / stepsPerSegment.toFloat()
                val angle = random.nextFloat() * (2f * Math.PI.toFloat())
                val radius = random.nextFloat() * maxJitter
                val jx = if (jitterRatio > 0f) cos(angle) * radius else 0f
                val jy = if (jitterRatio > 0f) sin(angle) * radius else 0f
                points.add(SwipePoint(a.x + (b.x - a.x) * t + jx, a.y + (b.y - a.y) * t + jy))
            }
        }
        if (centers.isNotEmpty()) {
            points.add(centers.last())
        }
        return points
    }

    @Test
    fun `decodes frequent Spanish words including accents and enye in top 3`() {
        val esDict = loadDictionary("es")
        val targetWords = listOf(
            "hola",
            "gracias",
            "mañana",
            "canción",
            "teléfono",
            "buenos",
            "tiempo",
        )

        var top1Hits = 0
        for (word in targetWords) {
            val clean = decoder.decode(simulateSwipe(word), geometry, esDict, maxResults = 4)
            val noisy = decoder.decode(simulateSwipe(word, jitterRatio = 0.20f, seed = 7), geometry, esDict, maxResults = 4)

            assertTrue(
                clean.take(3).any { it.word == word },
                "Clean swipe for '$word' expected in top-3, got: ${clean.map { it.word }}",
            )
            assertTrue(
                noisy.take(3).any { it.word == word },
                "Noisy swipe for '$word' expected in top-3, got: ${noisy.map { it.word }}",
            )
            if (clean.firstOrNull()?.word == word) top1Hits++
        }
        assertTrue(top1Hits >= 5, "Expected >=5/7 top-1 Spanish hits, got $top1Hits")
    }

    @Test
    fun `decodes frequent English words in top 3`() {
        val enDict = loadDictionary("en")
        val targetWords = listOf(
            "hello",
            "thanks",
            "keyboard",
            "voice",
            "translate",
            "message",
            "world",
        )

        var top1Hits = 0
        for (word in targetWords) {
            val clean = decoder.decode(simulateSwipe(word), geometry, enDict, maxResults = 4)
            val noisy = decoder.decode(simulateSwipe(word, jitterRatio = 0.20f, seed = 11), geometry, enDict, maxResults = 4)

            assertTrue(
                clean.take(3).any { it.word == word },
                "Clean swipe for '$word' expected in top-3, got: ${clean.map { it.word }}",
            )
            assertTrue(
                noisy.take(3).any { it.word == word },
                "Noisy swipe for '$word' expected in top-3, got: ${noisy.map { it.word }}",
            )
            if (clean.firstOrNull()?.word == word) top1Hits++
        }
        assertTrue(top1Hits >= 5, "Expected >=5/7 top-1 English hits, got $top1Hits")
    }

    @Test
    fun `decoding latency stays well under 100ms per gesture`() {
        val esDict = loadDictionary("es")
        val words = listOf("hola", "gracias", "mañana", "canción", "teléfono", "buenos", "tiempo")
        val strokes = words.map { simulateSwipe(it, jitterRatio = 0.15f) }

        // Warm up JVM.
        strokes.forEach { decoder.decode(it, geometry, esDict) }

        val timingsMs = strokes.map { stroke ->
            measureNanoTime { decoder.decode(stroke, geometry, esDict) } / 1_000_000.0
        }
        val maxMs = timingsMs.maxOrNull() ?: 0.0
        val avgMs = timingsMs.average()

        println("SwipeDecoder benchmark (ES, ${esDict.size} words): avg=%.2f ms, max=%.2f ms".format(avgMs, maxMs))
        assertTrue(maxMs < 100.0, "Expected max decode time < 100 ms, got $maxMs ms ($timingsMs)")
    }

    @Test
    fun `short tap gesture returns empty list`() {
        val enDict = loadDictionary("en")
        val center = geometry.centerOf('a')!!
        val tinyMove = listOf(center, SwipePoint(center.x + 5f, center.y + 3f))
        assertTrue(decoder.decode(tinyMove, geometry, enDict).isEmpty())
    }
}

package com.quantizity.stoodKeyboard.ime.swipe

import com.quantizity.stoodKeyboard.ime.KeySpec
import com.quantizity.stoodKeyboard.ime.KeyboardLayouts
import kotlin.math.hypot

data class SwipePoint(
    val x: Float,
    val y: Float,
)

data class KeyBounds(
    val label: String,
    val centerX: Float,
    val centerY: Float,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val width: Float get() = (right - left).coerceAtLeast(1e-4f)
    val height: Float get() = (bottom - top).coerceAtLeast(1e-4f)

    fun contains(x: Float, y: Float): Boolean =
        x >= left && x <= right && y >= top && y <= bottom
}

enum class SuggestionSource {
    SWIPE,
    TYPING_PREFIX,
}

data class WordSuggestion(
    val word: String,
    val score: Float,
    val source: SuggestionSource,
)

data class LastSwipeCommit(
    val word: String,
    val insertedLeadingSpace: Boolean,
    val totalInsertedLength: Int,
)

/**
 * Normalized QWERTY geometry over [0..1, 0..1] for fast, resolution-independent gesture matching.
 */
class KeyboardGeometry(
    keys: Map<Char, KeyBounds>,
    val averageKeyWidth: Float,
    val averageKeyHeight: Float,
    val width: Float = 1f,
    val height: Float = 1f,
) {
    private val keyMap: Map<Char, KeyBounds> = keys
    private val neighborMap: Map<Char, Set<Char>> = computeNeighbors(keys, averageKeyWidth, averageKeyHeight)

    val allKeys: Collection<KeyBounds> get() = keyMap.values

    fun keyFor(ch: Char): KeyBounds? = keyMap[ch]

    fun centerOf(ch: Char): SwipePoint? = keyMap[ch]?.let { SwipePoint(it.centerX, it.centerY) }

    fun neighborsOf(ch: Char): Set<Char> = neighborMap[ch].orEmpty()

    fun nearestKey(x: Float, y: Float): Char? {
        var bestChar: Char? = null
        var bestDistSq = Float.MAX_VALUE
        for ((ch, bounds) in keyMap) {
            val dx = x - bounds.centerX
            val dy = y - bounds.centerY
            val distSq = dx * dx + dy * dy
            if (distSq < bestDistSq) {
                bestDistSq = distSq
                bestChar = ch
            }
        }
        return bestChar
    }

    fun nearestKeys(x: Float, y: Float, maxCount: Int = 3): List<Char> {
        return keyMap.entries
            .map { (ch, bounds) ->
                val dx = x - bounds.centerX
                val dy = y - bounds.centerY
                ch to (dx * dx + dy * dy)
            }
            .sortedBy { it.second }
            .take(maxCount)
            .map { it.first }
    }

    fun isEmpty(): Boolean = keyMap.isEmpty()

    companion object {
        private fun computeNeighbors(
            keys: Map<Char, KeyBounds>,
            avgW: Float,
            avgH: Float,
        ): Map<Char, Set<Char>> {
            val maxDist = hypot(avgW * 1.45f, avgH * 1.35f)
            val result = HashMap<Char, Set<Char>>(keys.size)
            for ((ch, bounds) in keys) {
                val neighbors = LinkedHashSet<Char>()
                neighbors.add(ch)
                for ((otherCh, other) in keys) {
                    if (otherCh == ch) continue
                    val dist = hypot(bounds.centerX - other.centerX, bounds.centerY - other.centerY)
                    if (dist <= maxDist) {
                        neighbors.add(otherCh)
                    }
                }
                result[ch] = neighbors
            }
            return result
        }

        /**
         * Builds a canonical normalized geometry directly from [KeyboardLayouts.alphabetRows].
         * Useful for JVM tests and as a fallback before `onGloballyPositioned` reports bounds.
         */
        fun defaultAlphabetGeometry(
            width: Float = 1000f,
            height: Float = 450f,
        ): KeyboardGeometry {
            val rows = KeyboardLayouts.alphabetRows.take(3)
            val rowHeight = height / rows.size
            val map = LinkedHashMap<Char, KeyBounds>()
            var keyWidthSum = 0f
            var keyCount = 0

            rows.forEachIndexed { rowIndex, row ->
                val totalWeight = row.sumOf { it.weight.toDouble() }.toFloat().coerceAtLeast(1f)
                var xCursor = 0f
                val top = rowIndex * rowHeight
                val bottom = top + rowHeight
                row.forEach { spec ->
                    val keyW = (spec.weight / totalWeight) * width
                    val left = xCursor
                    val right = left + keyW
                    if (spec is KeySpec.CharacterKey && spec.label.length == 1) {
                        val ch = spec.label[0].lowercaseChar()
                        map[ch] = KeyBounds(
                            label = spec.label,
                            centerX = (left + right) * 0.5f,
                            centerY = (top + bottom) * 0.5f,
                            left = left,
                            top = top,
                            right = right,
                            bottom = bottom,
                        )
                        keyWidthSum += keyW
                        keyCount++
                    }
                    xCursor = right
                }
            }

            val avgW = if (keyCount > 0) keyWidthSum / keyCount else width / 10f
            return KeyboardGeometry(
                keys = map,
                averageKeyWidth = avgW,
                averageKeyHeight = rowHeight,
                width = width,
                height = height,
            )
        }

        fun fromMeasuredKeys(measuredKeys: Map<String, KeyBounds>): KeyboardGeometry {
            if (measuredKeys.isEmpty()) return defaultAlphabetGeometry()
            val map = LinkedHashMap<Char, KeyBounds>(measuredKeys.size)
            var widthSum = 0f
            var heightSum = 0f
            var maxRight = 0f
            var maxBottom = 0f
            measuredKeys.forEach { (label, bounds) ->
                if (label.length == 1) {
                    val ch = label[0].lowercaseChar()
                    map[ch] = bounds
                    widthSum += bounds.width
                    heightSum += bounds.height
                    if (bounds.right > maxRight) maxRight = bounds.right
                    if (bounds.bottom > maxBottom) maxBottom = bounds.bottom
                }
            }
            if (map.isEmpty()) return defaultAlphabetGeometry()
            val avgW = widthSum / map.size
            val avgH = heightSum / map.size
            return KeyboardGeometry(
                keys = map,
                averageKeyWidth = avgW.coerceAtLeast(1f),
                averageKeyHeight = avgH.coerceAtLeast(1f),
                width = maxRight.coerceAtLeast(avgW),
                height = maxBottom.coerceAtLeast(avgH),
            )
        }
    }
}

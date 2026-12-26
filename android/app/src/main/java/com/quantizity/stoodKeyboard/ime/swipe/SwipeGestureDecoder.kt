package com.quantizity.stoodKeyboard.ime.swipe

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Pure Kotlin geometric swipe gesture decoder.
 *
 * Strategy:
 * 1. Resample the user's touch polyline into [SAMPLE_COUNT] equidistant points.
 * 2. Filter dictionary candidates by start/end keys (including immediate keyboard neighbors)
 *    and plausible word length relative to the stroke path length.
 * 3. Compare each candidate's ideal QWERTY trajectory (collapsed consecutive repeats)
 *    using a blend of:
 *    - absolute position distance (in key-width units),
 *    - centroid-aligned shape distance (tolerating shifted/scaled thumbs),
 *    - start/end endpoint distance,
 *    - smooth dictionary frequency bias.
 */
class SwipeGestureDecoder(
    private val sampleCount: Int = SAMPLE_COUNT,
) {
    fun decode(
        points: List<SwipePoint>,
        geometry: KeyboardGeometry,
        dictionary: LocalDictionary,
        maxResults: Int = DEFAULT_MAX_RESULTS,
    ): List<WordSuggestion> {
        if (points.size < 2 || geometry.isEmpty() || dictionary.size == 0 || maxResults <= 0) {
            return emptyList()
        }

        val pathLength = polylineLength(points)
        val minSwipeLength = geometry.averageKeyWidth * 0.45f
        if (pathLength < minSwipeLength) {
            return emptyList()
        }

        val keyScale = max(geometry.averageKeyWidth, 1f)
        val userResampled = resample(points, sampleCount)
        val userStart = userResampled.first()
        val userEnd = userResampled.last()
        val userShape = normalizeShape(userResampled)

        val startKey = geometry.nearestKey(userStart.x, userStart.y) ?: return emptyList()
        val endKey = geometry.nearestKey(userEnd.x, userEnd.y) ?: return emptyList()

        // Use immediate neighbors around the closest start/end keys to tolerate imprecise taps.
        val startCandidates = LinkedHashSet<Char>()
        startCandidates.addAll(geometry.neighborsOf(startKey))
        if (startCandidates.isEmpty()) startCandidates.add(startKey)

        val endCandidates = LinkedHashSet<Char>()
        endCandidates.addAll(geometry.neighborsOf(endKey))
        if (endCandidates.isEmpty()) endCandidates.add(endKey)

        // Keep minLen low because short words can span wide back-and-forth paths (e.g. `mañana`, `thanks`).
        val approxKeysTraversed = pathLength / keyScale
        val minLen = 2
        val maxLen = min(22, max(8, (approxKeysTraversed * 2.2f + 4f).toInt()))

        val candidates = dictionary.candidatesForEdges(
            startChars = startCandidates,
            endChars = endCandidates,
            minLength = minLen,
            maxLength = maxLen,
        )
        if (candidates.isEmpty()) return emptyList()

        val scored = ArrayList<WordSuggestion>(min(candidates.size, 64))
        val idealBuffer = ArrayList<SwipePoint>(24)
        val resampledX = FloatArray(sampleCount)
        val resampledY = FloatArray(sampleCount)
        val shapeX = FloatArray(sampleCount)
        val shapeY = FloatArray(sampleCount)

        for (entry in candidates) {
            val collapsed = entry.collapsed
            if (collapsed.length < 2) continue

            idealBuffer.clear()
            var validWord = true
            for (i in collapsed.indices) {
                val center = geometry.centerOf(collapsed[i])
                if (center == null) {
                    validWord = false
                    break
                }
                idealBuffer.add(center)
            }
            if (!validWord || idealBuffer.size < 2) continue

            val idealLength = polylineLength(idealBuffer)
            // Fast rejection for wildly mismatched trajectory lengths.
            val lengthRatio = idealLength / max(pathLength, 1e-4f)
            if (lengthRatio < 0.32f || lengthRatio > 3.1f) continue

            resampleInto(idealBuffer, resampledX, resampledY)

            // Absolute position distance normalized by key width.
            var posDistSum = 0f
            for (i in 0 until sampleCount) {
                val dx = userResampled[i].x - resampledX[i]
                val dy = userResampled[i].y - resampledY[i]
                posDistSum += hypot(dx, dy)
            }
            val posDist = (posDistSum / sampleCount) / keyScale

            // Shape distance after centering and scaling to unit RMS radius.
            normalizeShapeInto(resampledX, resampledY, shapeX, shapeY)
            var shapeDistSum = 0f
            for (i in 0 until sampleCount) {
                val dx = userShape[i].x - shapeX[i]
                val dy = userShape[i].y - shapeY[i]
                shapeDistSum += hypot(dx, dy)
            }
            val shapeDist = shapeDistSum / sampleCount

            // Endpoint accuracy bonus/penalty.
            val startDist = hypot(userStart.x - resampledX[0], userStart.y - resampledY[0]) / keyScale
            val endDist = hypot(userEnd.x - resampledX[sampleCount - 1], userEnd.y - resampledY[sampleCount - 1]) / keyScale
            val edgeDist = (startDist + endDist) * 0.5f

            // Length mismatch penalty (subtle).
            val lengthPenalty = abs(1f - lengthRatio) * 0.25f

            // Lower combined cost is better; subtract mild frequency bonus.
            val frequencyBonus = entry.frequencyWeight * FREQUENCY_WEIGHT
            val combinedCost = (posDist * POSITION_WEIGHT) +
                (shapeDist * SHAPE_WEIGHT) +
                (edgeDist * EDGE_WEIGHT) +
                lengthPenalty -
                frequencyBonus

            // Reject garbage gestures that don't match any word well.
            if (posDist > MAX_ALLOWED_POS_DIST) continue

            scored.add(
                WordSuggestion(
                    word = entry.word,
                    score = -combinedCost,
                    source = SuggestionSource.SWIPE,
                ),
            )
        }

        if (scored.isEmpty()) return emptyList()

        scored.sortByDescending { it.score }
        val result = ArrayList<WordSuggestion>(maxResults)
        val seenWords = HashSet<String>(maxResults * 2)
        for (candidate in scored) {
            if (seenWords.add(candidate.word)) {
                result.add(candidate)
                if (result.size >= maxResults) break
            }
        }
        return result
    }

    private fun polylineLength(points: List<SwipePoint>): Float {
        var total = 0f
        for (i in 1 until points.size) {
            total += hypot(points[i].x - points[i - 1].x, points[i].y - points[i - 1].y)
        }
        return total
    }

    private fun resample(points: List<SwipePoint>, count: Int): Array<SwipePoint> {
        val outX = FloatArray(count)
        val outY = FloatArray(count)
        resampleInto(points, outX, outY)
        return Array(count) { i -> SwipePoint(outX[i], outY[i]) }
    }

    private fun resampleInto(points: List<SwipePoint>, outX: FloatArray, outY: FloatArray) {
        val count = outX.size
        val totalLen = polylineLength(points)
        if (totalLen <= 1e-5f) {
            val p = points.first()
            for (i in 0 until count) {
                outX[i] = p.x
                outY[i] = p.y
            }
            return
        }

        val step = totalLen / (count - 1)
        outX[0] = points[0].x
        outY[0] = points[0].y

        var segIndex = 0
        var segAccum = 0f
        var prevX = points[0].x
        var prevY = points[0].y

        for (i in 1 until count - 1) {
            val targetDist = i * step
            while (segIndex < points.size - 1) {
                val nextP = points[segIndex + 1]
                val segLen = hypot(nextP.x - prevX, nextP.y - prevY)
                if (segAccum + segLen >= targetDist && segLen > 1e-5f) {
                    val t = (targetDist - segAccum) / segLen
                    prevX += (nextP.x - prevX) * t
                    prevY += (nextP.y - prevY) * t
                    segAccum = targetDist
                    break
                } else {
                    segAccum += segLen
                    prevX = nextP.x
                    prevY = nextP.y
                    segIndex++
                }
            }
            outX[i] = prevX
            outY[i] = prevY
        }

        val last = points.last()
        outX[count - 1] = last.x
        outY[count - 1] = last.y
    }

    private fun normalizeShape(points: Array<SwipePoint>): Array<SwipePoint> {
        val n = points.size
        val inX = FloatArray(n) { points[it].x }
        val inY = FloatArray(n) { points[it].y }
        val outX = FloatArray(n)
        val outY = FloatArray(n)
        normalizeShapeInto(inX, inY, outX, outY)
        return Array(n) { i -> SwipePoint(outX[i], outY[i]) }
    }

    private fun normalizeShapeInto(
        inX: FloatArray,
        inY: FloatArray,
        outX: FloatArray,
        outY: FloatArray,
    ) {
        val n = inX.size
        var sumX = 0f
        var sumY = 0f
        for (i in 0 until n) {
            sumX += inX[i]
            sumY += inY[i]
        }
        val meanX = sumX / n
        val meanY = sumY / n

        var sumSq = 0f
        for (i in 0 until n) {
            val dx = inX[i] - meanX
            val dy = inY[i] - meanY
            sumSq += dx * dx + dy * dy
        }
        val rms = kotlin.math.sqrt((sumSq / n).coerceAtLeast(1e-6f))
        val invRms = 1f / rms

        for (i in 0 until n) {
            outX[i] = (inX[i] - meanX) * invRms
            outY[i] = (inY[i] - meanY) * invRms
        }
    }

    companion object {
        const val SAMPLE_COUNT = 28
        const val DEFAULT_MAX_RESULTS = 4

        private const val POSITION_WEIGHT = 1.0f
        private const val SHAPE_WEIGHT = 0.55f
        private const val EDGE_WEIGHT = 0.65f
        private const val FREQUENCY_WEIGHT = 0.60f
        private const val MAX_ALLOWED_POS_DIST = 2.6f
    }
}

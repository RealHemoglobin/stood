package com.quantizity.stoodKeyboard.ime.swipe

import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import kotlin.math.ln

data class DictionaryEntry(
    val word: String,
    val normalized: String,
    val collapsed: String,
    val rank: Int,
    val frequencyWeight: Float,
)

/**
 * Immutable in-memory dictionary indexed for fast swipe candidate filtering
 * and prefix autocompletion.
 */
class LocalDictionary(
    val languageCode: String,
    val entries: List<DictionaryEntry>,
) {
    private val byStartEnd: Map<Int, List<DictionaryEntry>>
    private val byPrefix2: Map<String, List<DictionaryEntry>>
    private val byPrefix1: Map<Char, List<DictionaryEntry>>

    init {
        val startEndMap = HashMap<Int, MutableList<DictionaryEntry>>(512)
        val prefix1Map = HashMap<Char, MutableList<DictionaryEntry>>(32)
        val prefix2Map = HashMap<String, MutableList<DictionaryEntry>>(512)

        for (entry in entries) {
            val norm = entry.normalized
            if (norm.isEmpty()) continue
            val first = norm[0]
            val last = norm[norm.length - 1]
            startEndMap.getOrPut(pairKey(first, last)) { ArrayList() }.add(entry)
            prefix1Map.getOrPut(first) { ArrayList() }.add(entry)
            if (norm.length >= 2) {
                prefix2Map.getOrPut(norm.substring(0, 2)) { ArrayList() }.add(entry)
            }
        }

        byStartEnd = startEndMap
        byPrefix1 = prefix1Map
        byPrefix2 = prefix2Map
    }

    val size: Int get() = entries.size

    fun candidatesForEdges(
        startChars: Set<Char>,
        endChars: Set<Char>,
        minLength: Int,
        maxLength: Int,
    ): List<DictionaryEntry> {
        val result = ArrayList<DictionaryEntry>(256)
        for (start in startChars) {
            for (end in endChars) {
                val bucket = byStartEnd[pairKey(start, end)] ?: continue
                for (entry in bucket) {
                    val len = entry.normalized.length
                    if (len in minLength..maxLength) {
                        result.add(entry)
                    }
                }
            }
        }
        return result
    }

    fun suggestByPrefix(
        rawPrefix: String,
        maxResults: Int = 4,
    ): List<WordSuggestion> {
        val normalizedPrefix = TextNormalizer.normalize(rawPrefix)
        if (normalizedPrefix.isEmpty() || maxResults <= 0) return emptyList()

        val bucket = if (normalizedPrefix.length >= 2) {
            byPrefix2[normalizedPrefix.substring(0, 2)].orEmpty()
        } else {
            byPrefix1[normalizedPrefix[0]].orEmpty()
        }
        if (bucket.isEmpty()) return emptyList()

        val results = ArrayList<WordSuggestion>(maxResults)
        val seenNormalized = HashSet<String>(maxResults * 2)
        val exactLower = rawPrefix.lowercase()

        for (entry in bucket) {
            if (!entry.normalized.startsWith(normalizedPrefix)) continue
            // Skip repeating the exact word already typed unless it offers an accented form.
            if (entry.word == exactLower && entry.normalized.length == normalizedPrefix.length) {
                continue
            }
            if (seenNormalized.add(entry.word)) {
                val score = entry.frequencyWeight +
                    if (entry.normalized.length == normalizedPrefix.length) 0.15f else 0f
                results.add(
                    WordSuggestion(
                        word = entry.word,
                        score = score,
                        source = SuggestionSource.TYPING_PREFIX,
                    ),
                )
                if (results.size >= maxResults) break
            }
        }
        return results
    }

    companion object {
        private fun pairKey(first: Char, last: Char): Int = (first.code shl 16) or (last.code and 0xFFFF)

        fun fromInputStream(
            languageCode: String,
            inputStream: InputStream,
            maxWords: Int = 20_000,
        ): LocalDictionary {
            val entries = ArrayList<DictionaryEntry>(minOf(maxWords, 20_000))
            val seen = HashSet<String>(minOf(maxWords, 20_000))
            BufferedReader(InputStreamReader(inputStream, Charsets.UTF_8)).use { reader ->
                var rank = 0
                while (rank < maxWords) {
                    val line = reader.readLine() ?: break
                    val word = line.trim().lowercase()
                    if (word.isEmpty() || !seen.add(word)) continue
                    val normalized = TextNormalizer.normalize(word)
                    if (normalized.isEmpty()) continue
                    val collapsed = TextNormalizer.collapseRepeats(normalized)
                    // Smoothly decaying weight in [0..1] favoring higher-frequency words.
                    val freqWeight = 1f / (1f + ln(1.0 + rank.toDouble()).toFloat() * 0.35f)
                    entries.add(
                        DictionaryEntry(
                            word = word,
                            normalized = normalized,
                            collapsed = collapsed,
                            rank = rank,
                            frequencyWeight = freqWeight,
                        ),
                    )
                    rank++
                }
            }
            return LocalDictionary(
                languageCode = languageCode,
                entries = entries,
            )
        }
    }
}

package com.quantizity.stoodKeyboard.ime.swipe

import android.content.res.AssetManager
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap

interface DictionaryRepository {
    val supportedLanguageCodes: Set<String>
    fun getCached(languageCode: String): LocalDictionary?
    suspend fun load(languageCode: String): LocalDictionary?
}

/**
 * Lazy, thread-safe repository for compact offline dictionaries stored in `assets/dictionaries/`.
 * Adding a new language only requires adding `<code>.txt` to `assets/dictionaries/` and listing
 * the code in [supportedLanguageCodes] (or injecting a custom stream provider).
 */
class LocalDictionaryRepository(
    private val streamProvider: (String) -> InputStream?,
    override val supportedLanguageCodes: Set<String> = DEFAULT_SUPPORTED_LANGUAGES,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : DictionaryRepository {

    private val cache = ConcurrentHashMap<String, LocalDictionary>()
    private val loadMutex = Mutex()

    override fun getCached(languageCode: String): LocalDictionary? = cache[languageCode]

    override suspend fun load(languageCode: String): LocalDictionary? {
        val code = languageCode.lowercase()
        cache[code]?.let { return it }
        if (code !in supportedLanguageCodes) return null

        return loadMutex.withLock {
            cache[code]?.let { return@withLock it }
            val loaded = withContext(ioDispatcher) {
                streamProvider(code)?.use { stream ->
                    LocalDictionary.fromInputStream(languageCode = code, inputStream = stream)
                }
            }
            if (loaded != null) {
                cache[code] = loaded
            }
            loaded
        }
    }

    companion object {
        const val ASSETS_DIR = "dictionaries"
        val DEFAULT_SUPPORTED_LANGUAGES: Set<String> = setOf("es", "en")

        fun fromAssets(
            assetManager: AssetManager,
            ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
        ): LocalDictionaryRepository {
            val available = runCatching {
                assetManager.list(ASSETS_DIR)
                    ?.filter { it.endsWith(".txt") }
                    ?.map { it.removeSuffix(".txt").lowercase() }
                    ?.toSet()
            }.getOrNull()
                ?.takeIf { it.isNotEmpty() }
                ?: DEFAULT_SUPPORTED_LANGUAGES

            return LocalDictionaryRepository(
                streamProvider = { code ->
                    runCatching { assetManager.open("$ASSETS_DIR/$code.txt") }.getOrNull()
                },
                supportedLanguageCodes = available,
                ioDispatcher = ioDispatcher,
            )
        }
    }
}

package com.quantizity.stoodKeyboard.data.translation

import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.languageid.LanguageIdentifier
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import com.quantizity.stoodKeyboard.domain.model.SupportedLanguage
import com.quantizity.stoodKeyboard.domain.translation.LanguageModelManager
import com.quantizity.stoodKeyboard.domain.translation.TranslationException
import com.quantizity.stoodKeyboard.domain.translation.TranslationResult
import com.quantizity.stoodKeyboard.domain.translation.TranslationService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Abstracción ligera sobre [LanguageIdentifier] para permitir tests unitarios JVM.
 */
interface MlKitLanguageIdentifierClient {
    suspend fun identifyLanguage(text: String): String
    fun close()
}

class DefaultMlKitLanguageIdentifierClient(
    private val client: LanguageIdentifier = LanguageIdentification.getClient(),
) : MlKitLanguageIdentifierClient {
    override suspend fun identifyLanguage(text: String): String =
        client.identifyLanguage(text).awaitTask()

    override fun close() {
        client.close()
    }
}

/**
 * Abstracción ligera sobre [Translator] para permitir tests unitarios JVM.
 */
interface MlKitTranslatorClient {
    suspend fun translate(text: String): String
    fun close()
}

fun interface MlKitTranslatorFactory {
    fun create(source: SupportedLanguage, target: SupportedLanguage): MlKitTranslatorClient
}

class DefaultMlKitTranslatorFactory : MlKitTranslatorFactory {
    override fun create(
        source: SupportedLanguage,
        target: SupportedLanguage,
    ): MlKitTranslatorClient {
        val options = TranslatorOptions.Builder()
            .setSourceLanguage(MlKitLanguageMapper.toMlKitCode(source))
            .setTargetLanguage(MlKitLanguageMapper.toMlKitCode(target))
            .build()
        val translator: Translator = Translation.getClient(options)
        return object : MlKitTranslatorClient {
            override suspend fun translate(text: String): String =
                translator.translate(text).awaitTask()

            override fun close() {
                translator.close()
            }
        }
    }
}

class MlKitTranslationService(
    private val languageModelManager: LanguageModelManager,
    private val languageIdentifierClient: MlKitLanguageIdentifierClient = DefaultMlKitLanguageIdentifierClient(),
    private val translatorFactory: MlKitTranslatorFactory = DefaultMlKitTranslatorFactory(),
    private val defaultDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val elapsedMsProvider: () -> Long = { System.nanoTime() / 1_000_000L },
) : TranslationService {

    private val translatorMutex = Mutex()
    private val translators = mutableMapOf<Pair<SupportedLanguage, SupportedLanguage>, MlKitTranslatorClient>()

    override suspend fun detectLanguage(text: String): Result<SupportedLanguage> {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) {
            return Result.failure(TranslationException.EmptyText)
        }

        val detectedTag = try {
            withContext(defaultDispatcher) {
                languageIdentifierClient.identifyLanguage(trimmed)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            return Result.failure(
                TranslationException.TranslationFailed(
                    message = t.message ?: "Error al detectar el idioma.",
                    cause = t,
                ),
            )
        }

        if (detectedTag.isBlank() || detectedTag.equals(MlKitLanguageMapper.UNDETERMINED_LANGUAGE_TAG, ignoreCase = true)) {
            return Result.failure(TranslationException.LanguageNotDetected)
        }

        val mapped = MlKitLanguageMapper.fromMlKitCode(detectedTag)
            ?: return Result.failure(TranslationException.UnsupportedDetectedLanguage(detectedTag))

        return Result.success(mapped)
    }

    override suspend fun translate(
        text: String,
        sourceLanguage: SupportedLanguage?,
        targetLanguage: SupportedLanguage,
    ): Result<TranslationResult> {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) {
            return Result.failure(TranslationException.EmptyText)
        }

        val wasAutoDetected = sourceLanguage == null
        val resolvedSource = sourceLanguage ?: detectLanguage(trimmed).getOrElse { error ->
            return Result.failure(error)
        }

        if (resolvedSource == targetLanguage) {
            return Result.success(
                TranslationResult(
                    translatedText = trimmed,
                    sourceLanguage = resolvedSource,
                    targetLanguage = targetLanguage,
                    wasAutoDetected = wasAutoDetected,
                    translationTimeMs = 0L,
                ),
            )
        }

        val downloaded = languageModelManager.getDownloadedLanguages()
        val missing = buildSet {
            if (resolvedSource !in downloaded) add(resolvedSource)
            if (targetLanguage !in downloaded) add(targetLanguage)
        }
        if (missing.isNotEmpty()) {
            return Result.failure(TranslationException.ModelsNotDownloaded(missing))
        }

        return try {
            val translator = getOrCreateTranslator(resolvedSource, targetLanguage)
            val startMs = elapsedMsProvider()
            val translatedText = withContext(defaultDispatcher) {
                translator.translate(trimmed)
            }
            val elapsedMs = (elapsedMsProvider() - startMs).coerceAtLeast(0L)
            Result.success(
                TranslationResult(
                    translatedText = translatedText,
                    sourceLanguage = resolvedSource,
                    targetLanguage = targetLanguage,
                    wasAutoDetected = wasAutoDetected,
                    translationTimeMs = elapsedMs,
                ),
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Result.failure(
                TranslationException.TranslationFailed(
                    message = t.message ?: "Error al traducir el texto.",
                    cause = t,
                ),
            )
        }
    }

    override fun close() {
        translators.values.forEach { client ->
            runCatching { client.close() }
        }
        translators.clear()
        runCatching { languageIdentifierClient.close() }
    }

    private suspend fun getOrCreateTranslator(
        source: SupportedLanguage,
        target: SupportedLanguage,
    ): MlKitTranslatorClient = translatorMutex.withLock {
        val key = source to target
        translators.getOrPut(key) {
            translatorFactory.create(source, target)
        }
    }
}

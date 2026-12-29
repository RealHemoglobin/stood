package com.quantizity.stoodKeyboard.domain.pipeline

import com.quantizity.stoodKeyboard.audio.AudioEncoder
import com.quantizity.stoodKeyboard.audio.AudioFileStorage
import com.quantizity.stoodKeyboard.domain.model.SupportedLanguage
import com.quantizity.stoodKeyboard.domain.model.VoiceProfile
import com.quantizity.stoodKeyboard.domain.translation.TranslationException
import com.quantizity.stoodKeyboard.domain.translation.TranslationService
import com.quantizity.stoodKeyboard.domain.tts.TtsEngine
import com.quantizity.stoodKeyboard.domain.tts.TtsEngineState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File

/**
 * Orquesta de forma local, secuencial y cancelable el pipeline completo:
 * `Texto → (Traducción ML Kit) → Síntesis NeuTTS Mini 1 → Codificación .m4a (AAC-LC)`.
 */
class VoiceTranslationPipeline(
    private val translationService: TranslationService,
    private val ttsEngine: TtsEngine,
    private val audioEncoder: AudioEncoder,
    private val audioFileStorage: AudioFileStorage,
) {
    suspend fun execute(
        text: String,
        sourceLanguage: SupportedLanguage?,
        targetLanguage: SupportedLanguage,
        voiceProfile: VoiceProfile?,
        onStageChanged: (PipelineStage) -> Unit = {},
    ): Result<GeneratedVoiceAudio> {
        val trimmedText = text.trim()
        if (trimmedText.isEmpty()) {
            return Result.failure(TranslationException.EmptyText)
        }
        if (ttsEngine.state.value !is TtsEngineState.Ready) {
            return Result.failure(
                IllegalStateException("El motor de voz aún no está listo."),
            )
        }

        var outputFile: File? = null
        return try {
            val effectiveSource: SupportedLanguage
            val textToSpeak: String
            val wasAutoDetected: Boolean
            val wasTranslated: Boolean
            val translationTimeMs: Long

            if (sourceLanguage != null && sourceLanguage == targetLanguage) {
                effectiveSource = sourceLanguage
                textToSpeak = trimmedText
                wasAutoDetected = false
                wasTranslated = false
                translationTimeMs = 0L
            } else {
                onStageChanged(PipelineStage.TRANSLATING)
                val translationResult = translationService.translate(
                    text = trimmedText,
                    sourceLanguage = sourceLanguage,
                    targetLanguage = targetLanguage,
                ).getOrElse { error ->
                    if (error is CancellationException) throw error
                    return Result.failure(error)
                }

                effectiveSource = translationResult.sourceLanguage
                textToSpeak = translationResult.translatedText
                wasAutoDetected = translationResult.wasAutoDetected
                wasTranslated = effectiveSource != targetLanguage
                translationTimeMs = translationResult.translationTimeMs
            }

            currentCoroutineContext().ensureActive()

            onStageChanged(PipelineStage.SYNTHESIZING)
            val synthesisResult = ttsEngine.synthesize(
                text = textToSpeak,
                language = targetLanguage,
                voiceReference = voiceProfile?.toVoiceReference(),
            ).getOrElse { error ->
                if (error is CancellationException) throw error
                return Result.failure(error)
            }

            currentCoroutineContext().ensureActive()

            onStageChanged(PipelineStage.ENCODING)
            val targetFile = audioFileStorage.createOutputFile(
                targetLanguageCode = targetLanguage.code,
                suggestedText = textToSpeak,
            )
            outputFile = targetFile

            val encodedAudio = audioEncoder.encodePcmToM4a(
                pcm16 = synthesisResult.pcm16,
                sampleRateHz = synthesisResult.sampleRateHz,
                outputFile = targetFile,
            ).getOrElse { error ->
                audioFileStorage.deleteFile(targetFile)
                if (error is CancellationException) throw error
                return Result.failure(error)
            }

            audioFileStorage.pruneOldFiles(excludeFile = encodedAudio.file)

            Result.success(
                GeneratedVoiceAudio(
                    originalText = trimmedText,
                    synthesizedText = textToSpeak,
                    sourceLanguage = effectiveSource,
                    targetLanguage = targetLanguage,
                    wasAutoDetected = wasAutoDetected,
                    wasTranslated = wasTranslated,
                    voiceProfileName = voiceProfile?.name,
                    audioFile = encodedAudio.file,
                    fileSizeBytes = encodedAudio.sizeBytes,
                    audioDurationMs = if (encodedAudio.durationMs > 0L) {
                        encodedAudio.durationMs
                    } else {
                        synthesisResult.audioDurationMs
                    },
                    translationTimeMs = translationTimeMs,
                    synthesisTimeMs = synthesisResult.synthesisTimeMs,
                    encodingTimeMs = encodedAudio.encodingTimeMs,
                ),
            )
        } catch (cancel: CancellationException) {
            outputFile?.let(audioFileStorage::deleteFile)
            throw cancel
        } catch (error: Throwable) {
            outputFile?.let(audioFileStorage::deleteFile)
            Result.failure(error)
        }
    }
}

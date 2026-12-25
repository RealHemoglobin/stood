package com.quantizity.stoodKeyboard.data.tts

import com.quantizity.stoodKeyboard.domain.model.SupportedLanguage
import com.quantizity.stoodKeyboard.domain.tts.SynthesisResult
import com.quantizity.stoodKeyboard.domain.tts.TtsEngine
import com.quantizity.stoodKeyboard.domain.tts.TtsEngineState
import com.quantizity.stoodKeyboard.domain.tts.VoiceCreationResult
import com.quantizity.stoodKeyboard.domain.tts.VoiceQualityWarning
import com.quantizity.stoodKeyboard.domain.tts.VoiceReference
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max

class NeuTtsEngine(
    private val modelStorage: NeuTtsModelStorage,
    private val bridgeFactory: () -> NeuTtsNativeBridge = { JniNeuTtsNativeBridge() },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val computeDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val nanoTimeProvider: () -> Long = System::nanoTime,
    private val threadCount: Int = defaultThreadCount(),
) : TtsEngine {

    private val mutex = Mutex()
    private val _state = MutableStateFlow<TtsEngineState>(TtsEngineState.Uninitialized)
    override val state: StateFlow<TtsEngineState> = _state.asStateFlow()

    private var bridge: NeuTtsNativeBridge? = null
    private var nativeHandle: Long = 0L
    private var modelPaths: NeuTtsModelPaths? = null
    private var activeVoiceKey: String? = null

    override suspend fun initialize() {
        mutex.withLock {
            if (nativeHandle != 0L && _state.value is TtsEngineState.Ready) return

            _state.value = TtsEngineState.PreparingAssets
            val assetsResult = withContext(ioDispatcher) {
                modelStorage.ensureAssets()
            }

            when (assetsResult) {
                is ModelAssetsResult.Missing -> {
                    _state.value = TtsEngineState.MissingAssets(
                        expectedDir = assetsResult.expectedDir.absolutePath,
                        missingFiles = assetsResult.missingFiles,
                    )
                    return
                }

                is ModelAssetsResult.Ready -> {
                    _state.value = TtsEngineState.LoadingModel
                    runCatching {
                        withContext(computeDispatcher) {
                            val activeBridge = bridge ?: bridgeFactory().also { bridge = it }
                            val handle = activeBridge.create(
                                backbonePath = assetsResult.paths.backboneFile.absolutePath,
                                decoderPath = assetsResult.paths.decoderFile.absolutePath,
                                dataDir = assetsResult.paths.dataDir.absolutePath,
                                threads = threadCount,
                            )
                            if (handle == 0L) {
                                throw IllegalStateException("El motor nativo devolvió un handle nulo.")
                            }
                            nativeHandle = handle
                            modelPaths = assetsResult.paths
                            activeVoiceKey = null
                        }
                    }.onSuccess {
                        _state.value = TtsEngineState.Ready
                    }.onFailure { error ->
                        releaseInternal()
                        _state.value = TtsEngineState.Error(
                            error.message ?: "Error desconocido al cargar neutts-mini-1.",
                        )
                    }
                }
            }
        }
    }

    override suspend fun synthesize(
        text: String,
        language: SupportedLanguage,
        voiceReference: VoiceReference?,
    ): Result<SynthesisResult> = mutex.withLock {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) {
            return Result.failure(IllegalArgumentException("El texto a sintetizar no puede estar vacío."))
        }

        val currentBridge = bridge
        val paths = modelPaths
        val handle = nativeHandle
        if (currentBridge == null || paths == null || handle == 0L) {
            return Result.failure(IllegalStateException("El motor TTS no está inicializado."))
        }

        val resolvedReference = voiceReference ?: paths.resolveVoice(language.code)?.let { (file, spec) ->
            VoiceReference(
                filePath = file.absolutePath,
                transcript = spec.transcript,
                languageCode = spec.languageCode,
            )
        } ?: return Result.failure(
            IllegalStateException("No se encontró ninguna voz de referencia (.mtv) en ${paths.voicesDir.absolutePath}."),
        )

        val voiceKey = "${resolvedReference.filePath}|${resolvedReference.languageCode}|${resolvedReference.transcript}"

        _state.value = TtsEngineState.Synthesizing
        return try {
            val result = withContext(computeDispatcher) {
                if (activeVoiceKey != voiceKey) {
                    currentBridge.openVoice(
                        handle = handle,
                        voicePath = resolvedReference.filePath,
                        transcript = resolvedReference.transcript,
                        language = resolvedReference.languageCode,
                    )
                    activeVoiceKey = voiceKey
                }

                val startNs = nanoTimeProvider()
                val pcm16 = currentBridge.synthesize(
                    handle = handle,
                    text = cleaned,
                    language = language.code,
                )
                val elapsedMs = max(0L, (nanoTimeProvider() - startNs) / 1_000_000L)
                val sampleRateHz = currentBridge.getSampleRate(handle).takeIf { it > 0 } ?: DEFAULT_SAMPLE_RATE_HZ
                val durationMs = (pcm16.size.toLong() * 1_000L) / sampleRateHz.toLong()

                SynthesisResult(
                    pcm16 = pcm16,
                    sampleRateHz = sampleRateHz,
                    synthesisTimeMs = elapsedMs,
                    audioDurationMs = durationMs,
                )
            }
            _state.value = TtsEngineState.Ready
            Result.success(result)
        } catch (t: Throwable) {
            _state.value = TtsEngineState.Ready
            Result.failure(t)
        }
    }

    override suspend fun createVoice(
        pcm16: ShortArray,
        sampleRateHz: Int,
        transcript: String,
        language: SupportedLanguage,
        outputFilePath: String,
    ): Result<VoiceCreationResult> = mutex.withLock {
        val cleanedTranscript = transcript.trim()
        if (pcm16.isEmpty()) {
            return Result.failure(IllegalArgumentException("El audio de referencia está vacío."))
        }
        if (cleanedTranscript.isEmpty()) {
            return Result.failure(IllegalArgumentException("La transcripción de referencia no puede estar vacía."))
        }

        val currentBridge = bridge
        val handle = nativeHandle
        if (currentBridge == null || handle == 0L) {
            return Result.failure(IllegalStateException("El motor TTS no está inicializado."))
        }

        val encoderFile = withContext(ioDispatcher) {
            modelPaths?.encoderFile?.takeIf { it.isFile && it.length() > 0L }
                ?: modelStorage.resolveEncoderFile()
        } ?: return Result.failure(
            IllegalStateException(
                "Falta ${NeuTtsModelStorage.VOICE_ENCODER_FILE_NAME} en ${modelStorage.modelDir.absolutePath}. " +
                    "Colócalo en assets/neutts/ o envíalo vía adb push para crear perfiles de voz.",
            ),
        )

        return try {
            val result = withContext(computeDispatcher) {
                File(outputFilePath).parentFile?.mkdirs()
                val startNs = nanoTimeProvider()
                val warningsMask = currentBridge.createVoice(
                    handle = handle,
                    encoderPath = encoderFile.absolutePath,
                    pcm16 = pcm16,
                    sampleRateHz = sampleRateHz,
                    transcript = cleanedTranscript,
                    language = language.code,
                    outputPath = outputFilePath,
                )
                val elapsedMs = max(0L, (nanoTimeProvider() - startNs) / 1_000_000L)
                VoiceCreationResult(
                    mtvFilePath = outputFilePath,
                    warnings = VoiceQualityWarning.fromBitmask(warningsMask),
                    creationTimeMs = elapsedMs,
                )
            }
            Result.success(result)
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    override fun isVoiceEncoderAvailable(): Boolean =
        modelPaths?.encoderFile?.let { it.isFile && it.length() > 0L }
            ?: modelStorage.resolveEncoderFile()?.let { it.isFile && it.length() > 0L }
            ?: false

    override fun release() {
        releaseInternal()
        _state.value = TtsEngineState.Uninitialized
    }

    private fun releaseInternal() {
        val handle = nativeHandle
        nativeHandle = 0L
        activeVoiceKey = null
        modelPaths = null
        if (handle != 0L) {
            runCatching { bridge?.destroy(handle) }
        }
    }

    companion object {
        const val DEFAULT_SAMPLE_RATE_HZ = 24_000

        fun defaultThreadCount(): Int =
            Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
    }
}

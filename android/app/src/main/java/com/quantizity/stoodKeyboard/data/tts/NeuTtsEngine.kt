package com.quantizity.stoodKeyboard.data.tts

import com.quantizity.stoodKeyboard.domain.model.SupportedLanguage
import com.quantizity.stoodKeyboard.domain.tts.SynthesisResult
import com.quantizity.stoodKeyboard.domain.tts.TtsEngine
import com.quantizity.stoodKeyboard.domain.tts.TtsEngineState
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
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
    private var activeVoicePath: String? = null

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
                            activeVoicePath = null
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

        val voiceEntry = paths.resolveVoice(language.code)
            ?: return Result.failure(
                IllegalStateException("No se encontró ninguna voz de referencia (.mtv) en ${paths.voicesDir.absolutePath}."),
            )

        _state.value = TtsEngineState.Synthesizing
        return try {
            val result = withContext(computeDispatcher) {
                val (voiceFile, voiceSpec) = voiceEntry
                if (activeVoicePath != voiceFile.absolutePath) {
                    currentBridge.openVoice(
                        handle = handle,
                        voicePath = voiceFile.absolutePath,
                        transcript = voiceSpec.transcript,
                        language = voiceSpec.languageCode,
                    )
                    activeVoicePath = voiceFile.absolutePath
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

    override fun release() {
        releaseInternal()
        _state.value = TtsEngineState.Uninitialized
    }

    private fun releaseInternal() {
        val handle = nativeHandle
        nativeHandle = 0L
        activeVoicePath = null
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

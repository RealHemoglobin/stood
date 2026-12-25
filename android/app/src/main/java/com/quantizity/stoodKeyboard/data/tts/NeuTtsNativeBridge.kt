package com.quantizity.stoodKeyboard.data.tts

/**
 * Abstracción del puente JNI hacia libneutts.so para permitir tests unitarios con MockK.
 */
interface NeuTtsNativeBridge {
    fun create(
        backbonePath: String,
        decoderPath: String,
        dataDir: String,
        threads: Int,
    ): Long

    fun openVoice(
        handle: Long,
        voicePath: String,
        transcript: String,
        language: String,
    )

    fun createVoice(
        handle: Long,
        encoderPath: String,
        pcm16: ShortArray,
        sampleRateHz: Int,
        transcript: String,
        language: String,
        outputPath: String,
    ): Int

    fun synthesize(
        handle: Long,
        text: String,
        language: String,
    ): ShortArray

    fun getSampleRate(handle: Long): Int

    fun destroy(handle: Long)
}

/**
 * Implementación real que carga libstood_tts_jni.so y delega en la API C de neutts.h.
 */
class JniNeuTtsNativeBridge : NeuTtsNativeBridge {
    init {
        System.loadLibrary("stood_tts_jni")
    }

    override fun create(
        backbonePath: String,
        decoderPath: String,
        dataDir: String,
        threads: Int,
    ): Long = nativeCreate(backbonePath, decoderPath, dataDir, threads)

    override fun openVoice(
        handle: Long,
        voicePath: String,
        transcript: String,
        language: String,
    ) = nativeOpenVoice(handle, voicePath, transcript, language)

    override fun createVoice(
        handle: Long,
        encoderPath: String,
        pcm16: ShortArray,
        sampleRateHz: Int,
        transcript: String,
        language: String,
        outputPath: String,
    ): Int = nativeCreateVoice(
        handle = handle,
        encoderPath = encoderPath,
        pcm16 = pcm16,
        sampleRate = sampleRateHz,
        transcript = transcript,
        language = language,
        outPath = outputPath,
    )

    override fun synthesize(
        handle: Long,
        text: String,
        language: String,
    ): ShortArray = nativeSynthesize(handle, text, language)

    override fun getSampleRate(handle: Long): Int = nativeGetSampleRate(handle)

    override fun destroy(handle: Long) = nativeDestroy(handle)

    private external fun nativeCreate(
        backbonePath: String,
        decoderPath: String,
        dataDir: String,
        threads: Int,
    ): Long

    private external fun nativeOpenVoice(
        handle: Long,
        voicePath: String,
        transcript: String,
        language: String,
    )

    private external fun nativeCreateVoice(
        handle: Long,
        encoderPath: String,
        pcm16: ShortArray,
        sampleRate: Int,
        transcript: String,
        language: String,
        outPath: String,
    ): Int

    private external fun nativeSynthesize(
        handle: Long,
        text: String,
        language: String,
    ): ShortArray

    private external fun nativeGetSampleRate(handle: Long): Int

    private external fun nativeDestroy(handle: Long)
}

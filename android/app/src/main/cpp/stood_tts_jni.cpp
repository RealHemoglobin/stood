#include <android/log.h>
#include <jni.h>
#include <neutts.h>

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <memory>
#include <string>
#include <vector>

#define LOG_TAG "StoodTtsJni"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)

namespace {

struct StoodTtsContext {
    neutts_model * model = nullptr;
    neutts_voice * voice = nullptr;

    ~StoodTtsContext() {
        if (voice != nullptr) {
            neutts_voice_close(voice);
            voice = nullptr;
        }
        if (model != nullptr) {
            neutts_model_close(model);
            model = nullptr;
        }
    }
};

std::string fromJString(JNIEnv * env, jstring value) {
    if (value == nullptr) {
        return {};
    }
    const char * chars = env->GetStringUTFChars(value, nullptr);
    if (chars == nullptr) {
        return {};
    }
    std::string result(chars);
    env->ReleaseStringUTFChars(value, chars);
    return result;
}

void throwIllegalState(JNIEnv * env, const std::string & message) {
    LOGE("%s", message.c_str());
    jclass exClass = env->FindClass("java/lang/IllegalStateException");
    if (exClass != nullptr) {
        env->ThrowNew(exClass, message.c_str());
        env->DeleteLocalRef(exClass);
    }
}

StoodTtsContext * asContext(jlong handle) {
    return reinterpret_cast<StoodTtsContext *>(handle);
}

std::string formatNeuttsError(const char * prefix, neutts_status status) {
    const char * detail = neutts_last_error();
    std::string msg = prefix;
    msg += " (status=" + std::to_string(static_cast<int>(status)) + ")";
    if (detail != nullptr && detail[0] != '\0') {
        msg += ": ";
        msg += detail;
    }
    return msg;
}

} // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_quantizity_stoodKeyboard_data_tts_JniNeuTtsNativeBridge_nativeCreate(
        JNIEnv * env,
        jobject /* thiz */,
        jstring backbonePath,
        jstring decoderPath,
        jstring dataDir,
        jint threads) {
    const std::string backbone = fromJString(env, backbonePath);
    const std::string decoder = fromJString(env, decoderPath);
    const std::string data = fromJString(env, dataDir);

    if (backbone.empty() || decoder.empty()) {
        throwIllegalState(env, "Las rutas de backbone y decoder no pueden estar vacías.");
        return 0;
    }

    neutts_options options = neutts_options_default();
    options.n_threads = threads > 0 ? threads : 0;
    options.data_dir = data.empty() ? nullptr : data.c_str();
    options.neural_engine = NEUTTS_NEURAL_ENGINE_OFF;
    options.telemetry = 0;

    auto ctx = std::make_unique<StoodTtsContext>();
    const neutts_status status = neutts_model_open(
            backbone.c_str(),
            decoder.c_str(),
            &options,
            &ctx->model);
    if (status != NEUTTS_OK || ctx->model == nullptr) {
        throwIllegalState(env, formatNeuttsError("No se pudo abrir el modelo NeuTTS", status));
        return 0;
    }

    LOGI("Modelo NeuTTS abierto (version=%s, threads=%d)", neutts_version(), options.n_threads);
    return reinterpret_cast<jlong>(ctx.release());
}

JNIEXPORT void JNICALL
Java_com_quantizity_stoodKeyboard_data_tts_JniNeuTtsNativeBridge_nativeOpenVoice(
        JNIEnv * env,
        jobject /* thiz */,
        jlong handle,
        jstring voicePath,
        jstring transcript,
        jstring language) {
    StoodTtsContext * ctx = asContext(handle);
    if (ctx == nullptr || ctx->model == nullptr) {
        throwIllegalState(env, "Motor NeuTTS no inicializado.");
        return;
    }

    const std::string path = fromJString(env, voicePath);
    const std::string text = fromJString(env, transcript);
    const std::string lang = fromJString(env, language);
    if (path.empty() || text.empty() || lang.empty()) {
        throwIllegalState(env, "Ruta de voz, transcripción o idioma vacíos.");
        return;
    }

    neutts_voice * nextVoice = nullptr;
    const neutts_status status = neutts_voice_open(
            ctx->model,
            path.c_str(),
            text.c_str(),
            lang.c_str(),
            &nextVoice);
    if (status != NEUTTS_OK || nextVoice == nullptr) {
        throwIllegalState(env, formatNeuttsError("No se pudo abrir la voz de referencia", status));
        return;
    }

    if (ctx->voice != nullptr) {
        neutts_voice_close(ctx->voice);
    }
    ctx->voice = nextVoice;
}

JNIEXPORT jint JNICALL
Java_com_quantizity_stoodKeyboard_data_tts_JniNeuTtsNativeBridge_nativeCreateVoice(
        JNIEnv * env,
        jobject /* thiz */,
        jlong handle,
        jstring encoderPath,
        jshortArray pcm16Array,
        jint sampleRate,
        jstring transcript,
        jstring language,
        jstring outPath) {
    StoodTtsContext * ctx = asContext(handle);
    if (ctx == nullptr || ctx->model == nullptr) {
        throwIllegalState(env, "Motor NeuTTS no inicializado.");
        return 0;
    }

    const std::string encoder = fromJString(env, encoderPath);
    const std::string text = fromJString(env, transcript);
    const std::string lang = fromJString(env, language);
    const std::string out = fromJString(env, outPath);

    if (encoder.empty() || text.empty() || lang.empty() || out.empty()) {
        throwIllegalState(env, "Ruta de encoder, transcripción, idioma o salida vacíos.");
        return 0;
    }
    if (pcm16Array == nullptr) {
        throwIllegalState(env, "El buffer de audio PCM está vacío.");
        return 0;
    }
    const jsize nSamples = env->GetArrayLength(pcm16Array);
    if (nSamples <= 0) {
        throwIllegalState(env, "El buffer de audio PCM no contiene muestras.");
        return 0;
    }
    if (sampleRate < 8000 || sampleRate > 192000) {
        throwIllegalState(env, "Frecuencia de muestreo fuera de rango (8000-192000 Hz).");
        return 0;
    }

    std::vector<jshort> pcm16(static_cast<size_t>(nSamples));
    env->GetShortArrayRegion(pcm16Array, 0, nSamples, pcm16.data());
    if (env->ExceptionCheck()) {
        return 0;
    }

    std::vector<float> samples(static_cast<size_t>(nSamples));
    for (size_t i = 0; i < samples.size(); ++i) {
        samples[i] = static_cast<float>(pcm16[i]) / 32768.0f;
    }

    uint32_t warnings = 0;
    const neutts_status status = neutts_voice_create_ex(
            ctx->model,
            encoder.c_str(),
            samples.data(),
            samples.size(),
            static_cast<int>(sampleRate),
            text.c_str(),
            lang.c_str(),
            out.c_str(),
            &warnings);
    if (status != NEUTTS_OK) {
        throwIllegalState(env, formatNeuttsError("No se pudo crear la voz clonada", status));
        return 0;
    }

    LOGI("Perfil de voz creado en %s (warnings=0x%x)", out.c_str(), warnings);
    return static_cast<jint>(warnings);
}

JNIEXPORT jshortArray JNICALL
Java_com_quantizity_stoodKeyboard_data_tts_JniNeuTtsNativeBridge_nativeSynthesize(
        JNIEnv * env,
        jobject /* thiz */,
        jlong handle,
        jstring text,
        jstring language) {
    StoodTtsContext * ctx = asContext(handle);
    if (ctx == nullptr || ctx->model == nullptr) {
        throwIllegalState(env, "Motor NeuTTS no inicializado.");
        return nullptr;
    }
    if (ctx->voice == nullptr) {
        throwIllegalState(env, "No hay ninguna voz de referencia cargada.");
        return nullptr;
    }

    const std::string inputText = fromJString(env, text);
    const std::string lang = fromJString(env, language);
    if (inputText.empty()) {
        throwIllegalState(env, "El texto a sintetizar está vacío.");
        return nullptr;
    }

    neutts_audio * audio = nullptr;
    const neutts_status status = neutts_synthesize(
            ctx->model,
            ctx->voice,
            inputText.c_str(),
            lang.empty() ? "en" : lang.c_str(),
            0,
            &audio);
    if (status != NEUTTS_OK || audio == nullptr) {
        if (audio != nullptr) {
            neutts_audio_free(audio);
        }
        throwIllegalState(env, formatNeuttsError("Error al sintetizar audio", status));
        return nullptr;
    }

    size_t sampleCount = 0;
    const float * samples = neutts_audio_samples(audio, &sampleCount);
    if (samples == nullptr || sampleCount == 0) {
        neutts_audio_free(audio);
        throwIllegalState(env, "El motor no devolvió muestras de audio.");
        return nullptr;
    }

    std::vector<jshort> pcm16(sampleCount);
    for (size_t i = 0; i < sampleCount; ++i) {
        const float clamped = std::clamp(samples[i], -1.0f, 1.0f);
        pcm16[i] = static_cast<jshort>(std::lrintf(clamped * 32767.0f));
    }

    neutts_audio_free(audio);

    jshortArray result = env->NewShortArray(static_cast<jsize>(sampleCount));
    if (result == nullptr) {
        throwIllegalState(env, "No se pudo reservar memoria para el buffer PCM.");
        return nullptr;
    }
    env->SetShortArrayRegion(result, 0, static_cast<jsize>(sampleCount), pcm16.data());
    return result;
}

JNIEXPORT jint JNICALL
Java_com_quantizity_stoodKeyboard_data_tts_JniNeuTtsNativeBridge_nativeGetSampleRate(
        JNIEnv * /* env */,
        jobject /* thiz */,
        jlong /* handle */) {
    return NEUTTS_SAMPLE_RATE;
}

JNIEXPORT void JNICALL
Java_com_quantizity_stoodKeyboard_data_tts_JniNeuTtsNativeBridge_nativeDestroy(
        JNIEnv * /* env */,
        jobject /* thiz */,
        jlong handle) {
    StoodTtsContext * ctx = asContext(handle);
    if (ctx != nullptr) {
        delete ctx;
        LOGI("Motor NeuTTS liberado.");
    }
}

} // extern "C"

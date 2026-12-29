package com.quantizity.stoodKeyboard.di

import android.content.Context
import android.util.Log
import com.quantizity.stoodKeyboard.audio.AndroidAacAudioEncoder
import com.quantizity.stoodKeyboard.audio.AndroidAudioFileDecoder
import com.quantizity.stoodKeyboard.audio.AndroidAudioFilePlayer
import com.quantizity.stoodKeyboard.audio.AndroidAudioPlayer
import com.quantizity.stoodKeyboard.audio.AndroidAudioRecorder
import com.quantizity.stoodKeyboard.audio.AudioEncoder
import com.quantizity.stoodKeyboard.audio.AudioFileDecoder
import com.quantizity.stoodKeyboard.audio.AudioFilePlayer
import com.quantizity.stoodKeyboard.audio.AudioFileStorage
import com.quantizity.stoodKeyboard.audio.AudioPlayer
import com.quantizity.stoodKeyboard.audio.AudioRecorder
import com.quantizity.stoodKeyboard.audio.SharedAudioStorage
import com.quantizity.stoodKeyboard.data.preferences.AppPreferencesDataSource
import com.quantizity.stoodKeyboard.data.preferences.stoodSettingsDataStore
import com.quantizity.stoodKeyboard.data.repository.DataStoreSettingsRepository
import com.quantizity.stoodKeyboard.data.repository.LocalVoiceProfileRepository
import com.quantizity.stoodKeyboard.data.translation.DefaultMlKitRemoteModelGateway
import com.quantizity.stoodKeyboard.data.translation.DirectoryModelStorageCalculator
import com.quantizity.stoodKeyboard.data.translation.MlKitLanguageModelManager
import com.quantizity.stoodKeyboard.data.translation.MlKitTranslationService
import com.quantizity.stoodKeyboard.data.storage.AndroidStorageSpaceChecker
import com.quantizity.stoodKeyboard.data.tts.AndroidAssetSource
import com.quantizity.stoodKeyboard.data.tts.NeuTtsEngine
import com.quantizity.stoodKeyboard.data.tts.NeuTtsModelStorage
import com.quantizity.stoodKeyboard.data.tts.TtsEngineMemoryManager
import com.quantizity.stoodKeyboard.domain.model.VoiceProfile
import com.quantizity.stoodKeyboard.domain.model.VoiceProfileSource
import com.quantizity.stoodKeyboard.domain.pipeline.VoiceTranslationPipeline
import com.quantizity.stoodKeyboard.domain.repository.SettingsRepository
import com.quantizity.stoodKeyboard.domain.repository.VoiceProfileRepository
import com.quantizity.stoodKeyboard.domain.storage.StorageSpaceChecker
import com.quantizity.stoodKeyboard.domain.translation.AndroidNetworkStatusProvider
import com.quantizity.stoodKeyboard.domain.translation.LanguageModelManager
import com.quantizity.stoodKeyboard.domain.translation.NetworkStatusProvider
import com.quantizity.stoodKeyboard.domain.translation.TranslationService
import com.quantizity.stoodKeyboard.domain.tts.TtsEngine
import com.quantizity.stoodKeyboard.ime.swipe.DictionaryRepository
import com.quantizity.stoodKeyboard.ime.swipe.LocalDictionaryRepository
import com.quantizity.stoodKeyboard.ime.swipe.SwipeGestureDecoder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * Contenedor de inyección de dependencias manual de la aplicación.
 */
interface AppContainer {
    val settingsRepository: SettingsRepository
    val storageSpaceChecker: StorageSpaceChecker
    val networkStatusProvider: NetworkStatusProvider
    val modelStorage: NeuTtsModelStorage
    val ttsEngine: TtsEngine
    val ttsEngineMemoryManager: TtsEngineMemoryManager
    val audioPlayer: AudioPlayer
    val audioFilePlayer: AudioFilePlayer
    val audioRecorder: AudioRecorder
    val audioFileDecoder: AudioFileDecoder
    val audioFileStorage: AudioFileStorage
    val audioEncoder: AudioEncoder
    val voiceProfileRepository: VoiceProfileRepository
    val languageModelManager: LanguageModelManager
    val translationService: TranslationService
    val voiceTranslationPipeline: VoiceTranslationPipeline
    val dictionaryRepository: DictionaryRepository
    val swipeGestureDecoder: SwipeGestureDecoder
    fun loadBuiltInVoiceProfiles(): List<VoiceProfile>
}

class DefaultAppContainer(context: Context) : AppContainer {
    private val appContext = context.applicationContext

    private val preferencesDataSource: AppPreferencesDataSource by lazy {
        AppPreferencesDataSource(appContext.stoodSettingsDataStore)
    }

    override val settingsRepository: SettingsRepository by lazy {
        DataStoreSettingsRepository(preferencesDataSource)
    }

    override val storageSpaceChecker: StorageSpaceChecker by lazy {
        AndroidStorageSpaceChecker(appContext.filesDir)
    }

    override val networkStatusProvider: NetworkStatusProvider by lazy {
        AndroidNetworkStatusProvider(appContext)
    }

    override val modelStorage: NeuTtsModelStorage by lazy {
        NeuTtsModelStorage(
            baseFilesDir = appContext.filesDir,
            assetSource = AndroidAssetSource(appContext.assets),
            storageSpaceChecker = storageSpaceChecker,
        )
    }

    override val ttsEngine: TtsEngine by lazy {
        NeuTtsEngine(modelStorage = modelStorage)
    }

    private val appScope: CoroutineScope by lazy {
        CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }

    override val ttsEngineMemoryManager: TtsEngineMemoryManager by lazy {
        TtsEngineMemoryManager(
            ttsEngine = ttsEngine,
            scope = appScope,
            audioFileStorage = audioFileStorage,
            logger = { message -> Log.i("NeuTtsEngine", message) },
        )
    }

    override val audioPlayer: AudioPlayer by lazy {
        AndroidAudioPlayer()
    }

    override val audioFilePlayer: AudioFilePlayer by lazy {
        AndroidAudioFilePlayer()
    }

    override val audioRecorder: AudioRecorder by lazy {
        AndroidAudioRecorder()
    }

    override val audioFileDecoder: AudioFileDecoder by lazy {
        AndroidAudioFileDecoder(appContext.contentResolver)
    }

    override val audioFileStorage: AudioFileStorage by lazy {
        SharedAudioStorage(baseCacheDir = appContext.cacheDir)
    }

    override val audioEncoder: AudioEncoder by lazy {
        AndroidAacAudioEncoder()
    }

    override val voiceProfileRepository: VoiceProfileRepository by lazy {
        LocalVoiceProfileRepository(
            baseFilesDir = appContext.filesDir,
            ttsEngine = ttsEngine,
        )
    }

    override val languageModelManager: LanguageModelManager by lazy {
        MlKitLanguageModelManager(
            gateway = DefaultMlKitRemoteModelGateway(),
            storageCalculator = DirectoryModelStorageCalculator.defaultForAppDirs(
                noBackupFilesDir = appContext.noBackupFilesDir,
                filesDir = appContext.filesDir,
            ),
        )
    }

    override val translationService: TranslationService by lazy {
        MlKitTranslationService(
            languageModelManager = languageModelManager,
        )
    }

    override val voiceTranslationPipeline: VoiceTranslationPipeline by lazy {
        VoiceTranslationPipeline(
            translationService = translationService,
            ttsEngine = ttsEngine,
            audioEncoder = audioEncoder,
            audioFileStorage = audioFileStorage,
        )
    }

    override val dictionaryRepository: DictionaryRepository by lazy {
        LocalDictionaryRepository.fromAssets(
            assetManager = appContext.assets,
            ioDispatcher = Dispatchers.IO,
        )
    }

    override val swipeGestureDecoder: SwipeGestureDecoder by lazy {
        SwipeGestureDecoder()
    }

    override fun loadBuiltInVoiceProfiles(): List<VoiceProfile> =
        modelStorage.listBuiltInVoices().map { (file, spec) ->
            VoiceProfile(
                id = BUILT_IN_ID_PREFIX + spec.fileName.substringBeforeLast('.'),
                name = spec.displayName,
                mtvFilePath = file.absolutePath,
                languageCode = spec.languageCode,
                transcript = spec.transcript,
                durationMs = 0L,
                createdAtEpochMs = 0L,
                isBuiltIn = true,
                source = VoiceProfileSource.BUILT_IN,
            )
        }

    companion object {
        const val BUILT_IN_ID_PREFIX = "builtin:"
    }
}

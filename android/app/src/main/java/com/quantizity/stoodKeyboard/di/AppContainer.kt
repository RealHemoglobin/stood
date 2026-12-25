package com.quantizity.stoodKeyboard.di

import android.content.Context
import com.quantizity.stoodKeyboard.audio.AndroidAudioFileDecoder
import com.quantizity.stoodKeyboard.audio.AndroidAudioPlayer
import com.quantizity.stoodKeyboard.audio.AndroidAudioRecorder
import com.quantizity.stoodKeyboard.audio.AudioFileDecoder
import com.quantizity.stoodKeyboard.audio.AudioPlayer
import com.quantizity.stoodKeyboard.audio.AudioRecorder
import com.quantizity.stoodKeyboard.data.preferences.AppPreferencesDataSource
import com.quantizity.stoodKeyboard.data.preferences.stoodSettingsDataStore
import com.quantizity.stoodKeyboard.data.repository.DataStoreSettingsRepository
import com.quantizity.stoodKeyboard.data.repository.LocalVoiceProfileRepository
import com.quantizity.stoodKeyboard.data.translation.DefaultMlKitRemoteModelGateway
import com.quantizity.stoodKeyboard.data.translation.DirectoryModelStorageCalculator
import com.quantizity.stoodKeyboard.data.translation.MlKitLanguageModelManager
import com.quantizity.stoodKeyboard.data.translation.MlKitTranslationService
import com.quantizity.stoodKeyboard.data.tts.AndroidAssetSource
import com.quantizity.stoodKeyboard.data.tts.NeuTtsEngine
import com.quantizity.stoodKeyboard.data.tts.NeuTtsModelStorage
import com.quantizity.stoodKeyboard.domain.model.VoiceProfile
import com.quantizity.stoodKeyboard.domain.model.VoiceProfileSource
import com.quantizity.stoodKeyboard.domain.repository.SettingsRepository
import com.quantizity.stoodKeyboard.domain.repository.VoiceProfileRepository
import com.quantizity.stoodKeyboard.domain.translation.LanguageModelManager
import com.quantizity.stoodKeyboard.domain.translation.TranslationService
import com.quantizity.stoodKeyboard.domain.tts.TtsEngine

/**
 * Contenedor de inyección de dependencias manual de la aplicación.
 */
interface AppContainer {
    val settingsRepository: SettingsRepository
    val ttsEngine: TtsEngine
    val audioPlayer: AudioPlayer
    val audioRecorder: AudioRecorder
    val audioFileDecoder: AudioFileDecoder
    val voiceProfileRepository: VoiceProfileRepository
    val languageModelManager: LanguageModelManager
    val translationService: TranslationService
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

    private val modelStorage: NeuTtsModelStorage by lazy {
        NeuTtsModelStorage(
            baseFilesDir = appContext.filesDir,
            assetSource = AndroidAssetSource(appContext.assets),
        )
    }

    override val ttsEngine: TtsEngine by lazy {
        NeuTtsEngine(modelStorage = modelStorage)
    }

    override val audioPlayer: AudioPlayer by lazy {
        AndroidAudioPlayer()
    }

    override val audioRecorder: AudioRecorder by lazy {
        AndroidAudioRecorder()
    }

    override val audioFileDecoder: AudioFileDecoder by lazy {
        AndroidAudioFileDecoder(appContext.contentResolver)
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

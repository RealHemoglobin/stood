package com.quantizity.stoodKeyboard.data.translation

import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.quantizity.stoodKeyboard.domain.model.SupportedLanguage
import com.quantizity.stoodKeyboard.domain.translation.LanguageModelManager
import com.quantizity.stoodKeyboard.domain.translation.LanguagePackInfo
import com.quantizity.stoodKeyboard.domain.translation.LanguagePackStatus
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/**
 * Abstracción ligera sobre [RemoteModelManager] para permitir tests unitarios JVM.
 */
interface MlKitRemoteModelGateway {
    suspend fun getDownloadedLanguageCodes(): Set<String>
    suspend fun downloadLanguage(languageCode: String, requireWifi: Boolean)
    suspend fun deleteLanguage(languageCode: String)
}

class DefaultMlKitRemoteModelGateway(
    private val remoteModelManager: RemoteModelManager = RemoteModelManager.getInstance(),
) : MlKitRemoteModelGateway {

    override suspend fun getDownloadedLanguageCodes(): Set<String> {
        val models = remoteModelManager
            .getDownloadedModels(TranslateRemoteModel::class.java)
            .awaitTask()
        return models.mapTo(mutableSetOf()) { it.language }
    }

    override suspend fun downloadLanguage(languageCode: String, requireWifi: Boolean) {
        val model = TranslateRemoteModel.Builder(languageCode).build()
        val conditionsBuilder = DownloadConditions.Builder()
        if (requireWifi) {
            conditionsBuilder.requireWifi()
        }
        remoteModelManager.download(model, conditionsBuilder.build()).awaitTask()
    }

    override suspend fun deleteLanguage(languageCode: String) {
        val model = TranslateRemoteModel.Builder(languageCode).build()
        remoteModelManager.deleteDownloadedModel(model).awaitTask()
    }
}

/**
 * Calcula el espacio total ocupado por modelos de traducción ML Kit en los directorios
 * internos de la app.
 */
fun interface ModelStorageCalculator {
    fun calculateStorageBytes(downloadedLanguages: Set<SupportedLanguage>): Long
}

class DirectoryModelStorageCalculator(
    private val candidateDirsProvider: () -> List<File>,
) : ModelStorageCalculator {

    override fun calculateStorageBytes(downloadedLanguages: Set<SupportedLanguage>): Long {
        if (downloadedLanguages.isEmpty()) return 0L
        val dirs = candidateDirsProvider()
        var total = 0L
        val visited = mutableSetOf<String>()
        for (dir in dirs) {
            if (!dir.exists()) continue
            val canonical = runCatching { dir.canonicalPath }.getOrDefault(dir.absolutePath)
            if (!visited.add(canonical)) continue
            total += dir.walkTopDown()
                .filter { it.isFile }
                .sumOf { it.length() }
        }
        return total
    }

    companion object {
        fun defaultForAppDirs(noBackupFilesDir: File, filesDir: File): DirectoryModelStorageCalculator =
            DirectoryModelStorageCalculator {
                listOf(
                    File(noBackupFilesDir, "com.google.mlkit.translate.models"),
                    File(filesDir, "com.google.mlkit.translate.models"),
                    File(noBackupFilesDir, "translate"),
                )
            }
    }
}

class MlKitLanguageModelManager(
    private val gateway: MlKitRemoteModelGateway,
    private val storageCalculator: ModelStorageCalculator,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : LanguageModelManager {

    private val stateLock = Any()
    private val downloadingLanguages = mutableSetOf<SupportedLanguage>()
    private var cachedDownloadedLanguages: Set<SupportedLanguage> = emptySet()

    private val _languagePacks = MutableStateFlow(buildPackList(emptySet(), emptySet()))
    override val languagePacks: StateFlow<List<LanguagePackInfo>> = _languagePacks.asStateFlow()

    private val _totalStorageBytes = MutableStateFlow(0L)
    override val totalStorageBytes: StateFlow<Long> = _totalStorageBytes.asStateFlow()

    override suspend fun refreshDownloadedModels() {
        val codes = try {
            withContext(ioDispatcher) {
                gateway.getDownloadedLanguageCodes()
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            return
        }

        val downloaded = codes.mapNotNullTo(mutableSetOf()) { MlKitLanguageMapper.fromMlKitCode(it) }
        val storageBytes = withContext(ioDispatcher) {
            storageCalculator.calculateStorageBytes(downloaded)
        }

        synchronized(stateLock) {
            cachedDownloadedLanguages = downloaded
            _languagePacks.value = buildPackList(downloaded, downloadingLanguages)
            _totalStorageBytes.value = storageBytes
        }
    }

    override suspend fun downloadModel(
        language: SupportedLanguage,
        requireWifi: Boolean,
    ): Result<Unit> {
        val alreadyBusy = synchronized(stateLock) {
            if (language in downloadingLanguages || language in cachedDownloadedLanguages) {
                true
            } else {
                downloadingLanguages.add(language)
                _languagePacks.value = buildPackList(cachedDownloadedLanguages, downloadingLanguages)
                false
            }
        }
        if (alreadyBusy) {
            return Result.success(Unit)
        }

        return try {
            withContext(ioDispatcher) {
                gateway.downloadLanguage(
                    languageCode = MlKitLanguageMapper.toMlKitCode(language),
                    requireWifi = requireWifi,
                )
            }
            synchronized(stateLock) {
                downloadingLanguages.remove(language)
                cachedDownloadedLanguages = cachedDownloadedLanguages + language
                _languagePacks.value = buildPackList(cachedDownloadedLanguages, downloadingLanguages)
            }
            refreshDownloadedModels()
            Result.success(Unit)
        } catch (ce: CancellationException) {
            synchronized(stateLock) {
                downloadingLanguages.remove(language)
                _languagePacks.value = buildPackList(cachedDownloadedLanguages, downloadingLanguages)
            }
            throw ce
        } catch (t: Throwable) {
            synchronized(stateLock) {
                downloadingLanguages.remove(language)
                _languagePacks.value = buildPackList(cachedDownloadedLanguages, downloadingLanguages)
            }
            Result.failure(t)
        }
    }

    override fun cancelDownload(language: SupportedLanguage) {
        synchronized(stateLock) {
            if (downloadingLanguages.remove(language)) {
                _languagePacks.value = buildPackList(cachedDownloadedLanguages, downloadingLanguages)
            }
        }
    }

    override suspend fun deleteModel(language: SupportedLanguage): Result<Unit> {
        return try {
            withContext(ioDispatcher) {
                gateway.deleteLanguage(MlKitLanguageMapper.toMlKitCode(language))
            }
            synchronized(stateLock) {
                downloadingLanguages.remove(language)
                cachedDownloadedLanguages = cachedDownloadedLanguages - language
                _languagePacks.value = buildPackList(cachedDownloadedLanguages, downloadingLanguages)
            }
            refreshDownloadedModels()
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    override suspend fun getDownloadedLanguages(): Set<SupportedLanguage> {
        val codes = try {
            withContext(ioDispatcher) {
                gateway.getDownloadedLanguageCodes()
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            return synchronized(stateLock) { cachedDownloadedLanguages }
        }

        val downloaded = codes.mapNotNullTo(mutableSetOf()) { MlKitLanguageMapper.fromMlKitCode(it) }
        val storageBytes = withContext(ioDispatcher) {
            storageCalculator.calculateStorageBytes(downloaded)
        }
        synchronized(stateLock) {
            cachedDownloadedLanguages = downloaded
            _languagePacks.value = buildPackList(downloaded, downloadingLanguages)
            _totalStorageBytes.value = storageBytes
        }
        return downloaded
    }

    private fun buildPackList(
        downloaded: Set<SupportedLanguage>,
        downloading: Set<SupportedLanguage>,
    ): List<LanguagePackInfo> = SupportedLanguage.entries.map { language ->
        val status = when {
            language in downloading -> LanguagePackStatus.DOWNLOADING
            language in downloaded -> LanguagePackStatus.DOWNLOADED
            else -> LanguagePackStatus.NOT_DOWNLOADED
        }
        LanguagePackInfo(language = language, status = status)
    }
}

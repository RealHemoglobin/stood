package com.quantizity.stoodKeyboard.data.repository

import com.quantizity.stoodKeyboard.domain.model.SupportedLanguage
import com.quantizity.stoodKeyboard.domain.model.VoiceProfile
import com.quantizity.stoodKeyboard.domain.model.VoiceProfileSource
import com.quantizity.stoodKeyboard.domain.repository.VoiceProfileRepository
import com.quantizity.stoodKeyboard.domain.tts.TtsEngine
import com.quantizity.stoodKeyboard.domain.tts.VoiceQualityWarning
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * Representación persistida en `filesDir/profiles/profiles.json` (solo nombres de archivo relativos).
 */
data class StoredVoiceProfileRecord(
    val id: String,
    val name: String,
    val mtvFileName: String,
    val languageCode: String,
    val transcript: String,
    val durationMs: Long,
    val createdAtEpochMs: Long,
    val warningsMask: Int,
    val source: String,
)

/**
 * Contrato de serialización JSON para desacoplar `org.json` en pruebas unitarias JVM.
 */
interface VoiceProfileSerializer {
    fun encode(records: List<StoredVoiceProfileRecord>): String
    fun decode(json: String): List<StoredVoiceProfileRecord>
}

class OrgJsonVoiceProfileSerializer : VoiceProfileSerializer {
    override fun encode(records: List<StoredVoiceProfileRecord>): String {
        val array = JSONArray()
        for (record in records) {
            val obj = JSONObject()
                .put(KEY_ID, record.id)
                .put(KEY_NAME, record.name)
                .put(KEY_MTV_FILE_NAME, record.mtvFileName)
                .put(KEY_LANGUAGE_CODE, record.languageCode)
                .put(KEY_TRANSCRIPT, record.transcript)
                .put(KEY_DURATION_MS, record.durationMs)
                .put(KEY_CREATED_AT, record.createdAtEpochMs)
                .put(KEY_WARNINGS_MASK, record.warningsMask)
                .put(KEY_SOURCE, record.source)
            array.put(obj)
        }
        return array.toString(2)
    }

    override fun decode(json: String): List<StoredVoiceProfileRecord> {
        val trimmed = json.trim()
        if (trimmed.isEmpty()) return emptyList()
        val array = JSONArray(trimmed)
        val result = ArrayList<StoredVoiceProfileRecord>(array.length())
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val id = obj.optString(KEY_ID).takeIf { it.isNotBlank() } ?: continue
            val name = obj.optString(KEY_NAME).takeIf { it.isNotBlank() } ?: continue
            val mtvFileName = obj.optString(KEY_MTV_FILE_NAME).takeIf { it.isNotBlank() } ?: continue
            val languageCode = obj.optString(KEY_LANGUAGE_CODE).takeIf { it.isNotBlank() } ?: "es"
            val transcript = obj.optString(KEY_TRANSCRIPT).takeIf { it.isNotBlank() } ?: continue
            result += StoredVoiceProfileRecord(
                id = id,
                name = name,
                mtvFileName = mtvFileName,
                languageCode = languageCode,
                transcript = transcript,
                durationMs = obj.optLong(KEY_DURATION_MS, 0L),
                createdAtEpochMs = obj.optLong(KEY_CREATED_AT, 0L),
                warningsMask = obj.optInt(KEY_WARNINGS_MASK, 0),
                source = obj.optString(KEY_SOURCE, VoiceProfileSource.RECORDED.name),
            )
        }
        return result
    }

    private companion object {
        const val KEY_ID = "id"
        const val KEY_NAME = "name"
        const val KEY_MTV_FILE_NAME = "mtvFileName"
        const val KEY_LANGUAGE_CODE = "languageCode"
        const val KEY_TRANSCRIPT = "transcript"
        const val KEY_DURATION_MS = "durationMs"
        const val KEY_CREATED_AT = "createdAtEpochMs"
        const val KEY_WARNINGS_MASK = "warningsMask"
        const val KEY_SOURCE = "source"
    }
}

/**
 * Repositorio local de perfiles de voz en `filesDir/profiles/`.
 * Persiste los `.mtv` individuales y un índice `profiles.json` escrito de forma atómica.
 */
class LocalVoiceProfileRepository(
    baseFilesDir: File,
    private val ttsEngine: TtsEngine,
    private val serializer: VoiceProfileSerializer = OrgJsonVoiceProfileSerializer(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val idGenerator: () -> String = { UUID.randomUUID().toString() },
    private val clockMs: () -> Long = System::currentTimeMillis,
) : VoiceProfileRepository {

    val profilesDir: File = File(baseFilesDir, PROFILES_DIR_NAME)
    private val metadataFile: File = File(profilesDir, METADATA_FILE_NAME)
    private val mutex = Mutex()

    private val _profiles = MutableStateFlow(loadProfilesSync())
    override val profiles: Flow<List<VoiceProfile>> = _profiles.asStateFlow()

    override suspend fun createProfile(
        name: String,
        pcm16: ShortArray,
        sampleRateHz: Int,
        durationMs: Long,
        transcript: String,
        language: SupportedLanguage,
        source: VoiceProfileSource,
    ): Result<VoiceProfile> {
        val cleanedName = name.trim()
        val cleanedTranscript = transcript.trim()
        if (cleanedName.isEmpty()) {
            return Result.failure(IllegalArgumentException("El nombre del perfil no puede estar vacío."))
        }
        if (cleanedTranscript.isEmpty()) {
            return Result.failure(IllegalArgumentException("La transcripción no puede estar vacía."))
        }
        if (pcm16.isEmpty()) {
            return Result.failure(IllegalArgumentException("El audio de referencia está vacío."))
        }

        val profileId = idGenerator()
        val mtvFileName = "$profileId.mtv"
        val mtvFile = File(profilesDir, mtvFileName)

        withContext(ioDispatcher) {
            profilesDir.mkdirs()
        }

        val creationResult = ttsEngine.createVoice(
            pcm16 = pcm16,
            sampleRateHz = sampleRateHz,
            transcript = cleanedTranscript,
            language = language,
            outputFilePath = mtvFile.absolutePath,
        ).getOrElse { error ->
            withContext(ioDispatcher) {
                runCatching { if (mtvFile.exists()) mtvFile.delete() }
            }
            return Result.failure(error)
        }

        val newProfile = VoiceProfile(
            id = profileId,
            name = cleanedName,
            mtvFilePath = creationResult.mtvFilePath,
            languageCode = language.code,
            transcript = cleanedTranscript,
            durationMs = durationMs,
            createdAtEpochMs = clockMs(),
            warnings = creationResult.warnings,
            isBuiltIn = false,
            source = source,
        )

        return try {
            mutex.withLock {
                withContext(ioDispatcher) {
                    val updated = listOf(newProfile) + _profiles.value
                    saveProfilesSync(updated)
                    _profiles.value = updated
                }
            }
            Result.success(newProfile)
        } catch (t: Throwable) {
            withContext(ioDispatcher) {
                runCatching { if (mtvFile.exists()) mtvFile.delete() }
            }
            Result.failure(t)
        }
    }

    override suspend fun renameProfile(id: String, newName: String): Result<Unit> {
        val cleanedName = newName.trim()
        if (cleanedName.isEmpty()) {
            return Result.failure(IllegalArgumentException("El nombre del perfil no puede estar vacío."))
        }
        return mutex.withLock {
            withContext(ioDispatcher) {
                val current = _profiles.value
                if (current.none { it.id == id }) {
                    return@withContext Result.failure(IllegalArgumentException("No se encontró el perfil seleccionado."))
                }
                val updated = current.map { profile ->
                    if (profile.id == id) profile.copy(name = cleanedName) else profile
                }
                saveProfilesSync(updated)
                _profiles.value = updated
                Result.success(Unit)
            }
        }
    }

    override suspend fun deleteProfile(id: String): Result<Unit> = mutex.withLock {
        withContext(ioDispatcher) {
            val current = _profiles.value
            val target = current.firstOrNull { it.id == id }
                ?: return@withContext Result.failure(IllegalArgumentException("No se encontró el perfil a eliminar."))
            val updated = current.filterNot { it.id == id }
            saveProfilesSync(updated)
            _profiles.value = updated
            runCatching {
                val mtvFile = File(target.mtvFilePath)
                if (mtvFile.exists()) mtvFile.delete()
            }
            Result.success(Unit)
        }
    }

    private fun loadProfilesSync(): List<VoiceProfile> {
        if (!metadataFile.isFile) return emptyList()
        return try {
            val raw = metadataFile.readText(Charsets.UTF_8)
            serializer.decode(raw)
                .mapNotNull { record ->
                    val mtvFile = File(profilesDir, record.mtvFileName)
                    if (!mtvFile.isFile || mtvFile.length() <= 0L) return@mapNotNull null
                    VoiceProfile(
                        id = record.id,
                        name = record.name,
                        mtvFilePath = mtvFile.absolutePath,
                        languageCode = record.languageCode,
                        transcript = record.transcript,
                        durationMs = record.durationMs,
                        createdAtEpochMs = record.createdAtEpochMs,
                        warnings = VoiceQualityWarning.fromBitmask(record.warningsMask),
                        isBuiltIn = false,
                        source = VoiceProfileSource.fromStorageKey(record.source),
                    )
                }
                .sortedByDescending { it.createdAtEpochMs }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun saveProfilesSync(profiles: List<VoiceProfile>) {
        profilesDir.mkdirs()
        val records = profiles.map { profile ->
            StoredVoiceProfileRecord(
                id = profile.id,
                name = profile.name,
                mtvFileName = File(profile.mtvFilePath).name,
                languageCode = profile.languageCode,
                transcript = profile.transcript,
                durationMs = profile.durationMs,
                createdAtEpochMs = profile.createdAtEpochMs,
                warningsMask = VoiceQualityWarning.toBitmask(profile.warnings),
                source = profile.source.name,
            )
        }
        val encoded = serializer.encode(records)
        val tempFile = File(profilesDir, "$METADATA_FILE_NAME.tmp")
        tempFile.writeText(encoded, Charsets.UTF_8)
        if (metadataFile.exists()) {
            metadataFile.delete()
        }
        if (!tempFile.renameTo(metadataFile)) {
            tempFile.copyTo(metadataFile, overwrite = true)
            tempFile.delete()
        }
    }

    companion object {
        const val PROFILES_DIR_NAME = "profiles"
        const val METADATA_FILE_NAME = "profiles.json"
    }
}

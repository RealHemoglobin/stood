package com.quantizity.stoodKeyboard.domain.repository

import com.quantizity.stoodKeyboard.domain.model.SupportedLanguage
import com.quantizity.stoodKeyboard.domain.model.VoiceProfile
import com.quantizity.stoodKeyboard.domain.model.VoiceProfileSource
import kotlinx.coroutines.flow.Flow

interface VoiceProfileRepository {
    val profiles: Flow<List<VoiceProfile>>

    suspend fun createProfile(
        name: String,
        pcm16: ShortArray,
        sampleRateHz: Int,
        durationMs: Long,
        transcript: String,
        language: SupportedLanguage,
        source: VoiceProfileSource,
    ): Result<VoiceProfile>

    suspend fun renameProfile(
        id: String,
        newName: String,
    ): Result<Unit>

    suspend fun deleteProfile(id: String): Result<Unit>
}

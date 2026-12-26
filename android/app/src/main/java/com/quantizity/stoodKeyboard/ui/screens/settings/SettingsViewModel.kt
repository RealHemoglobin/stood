package com.quantizity.stoodKeyboard.ui.screens.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.quantizity.stoodKeyboard.data.tts.ModelAssetsResult
import com.quantizity.stoodKeyboard.data.tts.ModelIntegrityResult
import com.quantizity.stoodKeyboard.data.tts.NeuTtsModelStorage
import com.quantizity.stoodKeyboard.domain.model.AppSettings
import com.quantizity.stoodKeyboard.domain.model.ThemeMode
import com.quantizity.stoodKeyboard.domain.repository.SettingsRepository
import com.quantizity.stoodKeyboard.domain.storage.InsufficientStorageException
import com.quantizity.stoodKeyboard.domain.tts.TtsEngine
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface ModelCheckUiState {
    data object Idle : ModelCheckUiState
    data object Checking : ModelCheckUiState
    data class Verified(val checkedFilesCount: Int, val repairedFilesCount: Int) : ModelCheckUiState
    data class Error(val message: String) : ModelCheckUiState
}

class SettingsViewModel(
    private val settingsRepository: SettingsRepository,
    private val modelStorage: NeuTtsModelStorage? = null,
    private val ttsEngine: TtsEngine? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    val uiState: StateFlow<AppSettings> = settingsRepository.settings.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = AppSettings(),
    )

    private val _modelCheckState = MutableStateFlow<ModelCheckUiState>(ModelCheckUiState.Idle)
    val modelCheckState: StateFlow<ModelCheckUiState> = _modelCheckState.asStateFlow()

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch {
            settingsRepository.setThemeMode(mode)
        }
    }

    fun verifyModelIntegrity() {
        val storage = modelStorage ?: return
        if (_modelCheckState.value is ModelCheckUiState.Checking) return
        viewModelScope.launch {
            _modelCheckState.value = ModelCheckUiState.Checking
            val result = withContext(ioDispatcher) {
                when (val ensured = storage.ensureAssets(verifyChecksums = false)) {
                    is ModelAssetsResult.InsufficientStorage -> ModelIntegrityResult.InsufficientStorage(
                        requiredBytes = ensured.requiredBytes,
                        availableBytes = ensured.availableBytes,
                    )
                    is ModelAssetsResult.Missing -> ModelIntegrityResult.Failed(
                        message = "Faltan archivos: ${ensured.missingFiles.joinToString(", ")}.",
                        failedFiles = ensured.missingFiles,
                    )
                    is ModelAssetsResult.Ready -> storage.verifyIntegrity()
                }
            }
            _modelCheckState.value = when (result) {
                is ModelIntegrityResult.Verified -> {
                    if (result.repairedFiles.isNotEmpty()) {
                        runCatching {
                            ttsEngine?.release()
                            ttsEngine?.initialize()
                        }
                    }
                    ModelCheckUiState.Verified(
                        checkedFilesCount = result.checkedFilesCount,
                        repairedFilesCount = result.repairedFiles.size,
                    )
                }
                is ModelIntegrityResult.InsufficientStorage -> ModelCheckUiState.Error(
                    "Espacio insuficiente (${InsufficientStorageException.formatMb(result.availableBytes)} MB libres de ${InsufficientStorageException.formatMb(result.requiredBytes)} MB requeridos).",
                )
                is ModelIntegrityResult.Failed -> ModelCheckUiState.Error(result.message)
            }
        }
    }

    companion object {
        fun factory(
            settingsRepository: SettingsRepository,
            modelStorage: NeuTtsModelStorage? = null,
            ttsEngine: TtsEngine? = null,
        ): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    require(modelClass.isAssignableFrom(SettingsViewModel::class.java)) {
                        "Unknown ViewModel class: ${modelClass.name}"
                    }
                    return SettingsViewModel(
                        settingsRepository = settingsRepository,
                        modelStorage = modelStorage,
                        ttsEngine = ttsEngine,
                    ) as T
                }
            }
    }
}

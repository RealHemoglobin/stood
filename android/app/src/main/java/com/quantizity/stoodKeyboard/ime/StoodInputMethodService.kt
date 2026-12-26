package com.quantizity.stoodKeyboard.ime

import android.content.Intent
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.quantizity.stoodKeyboard.MainActivity
import com.quantizity.stoodKeyboard.R
import com.quantizity.stoodKeyboard.StoodApplication
import com.quantizity.stoodKeyboard.domain.model.AppSettings
import com.quantizity.stoodKeyboard.ime.swipe.DictionaryLanguageResolver
import com.quantizity.stoodKeyboard.ime.swipe.DictionaryRepository
import com.quantizity.stoodKeyboard.ime.swipe.KeyboardGeometry
import com.quantizity.stoodKeyboard.ime.swipe.SwipeGestureDecoder
import com.quantizity.stoodKeyboard.ime.swipe.SwipePoint
import com.quantizity.stoodKeyboard.ime.ui.KeyboardView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

class StoodInputMethodService :
    InputMethodService(),
    LifecycleOwner,
    ViewModelStoreOwner,
    SavedStateRegistryOwner {

    private val lifecycleRegistry = LifecycleRegistry(this)
    private val store = ViewModelStore()
    private val savedStateRegistryController = SavedStateRegistryController.create(this)
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private lateinit var controller: KeyboardInputController
    private lateinit var voiceController: KeyboardVoiceController
    private lateinit var settingsFlow: StateFlow<AppSettings>
    private lateinit var dictionaryRepository: DictionaryRepository
    private lateinit var swipeGestureDecoder: SwipeGestureDecoder
    @Volatile
    private var activeDictionaryLanguage: String = DictionaryLanguageResolver.FALLBACK_LANGUAGE
    private var activeEditorInfo: EditorInfo? = null

    override val lifecycle: Lifecycle
        get() = lifecycleRegistry

    override val viewModelStore: ViewModelStore
        get() = store

    override val savedStateRegistry: SavedStateRegistry
        get() = savedStateRegistryController.savedStateRegistry

    override fun onCreate() {
        super.onCreate()
        savedStateRegistryController.performRestore(null)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)

        val container = (application as StoodApplication).container
        val settingsRepository = container.settingsRepository
        dictionaryRepository = container.dictionaryRepository
        swipeGestureDecoder = container.swipeGestureDecoder
        settingsFlow = settingsRepository.settings.stateIn(
            scope = serviceScope,
            started = SharingStarted.Eagerly,
            initialValue = AppSettings(),
        )

        val imeConnection = AndroidImeConnection { currentInputConnection }
        controller = KeyboardInputController(
            connection = imeConnection,
            dictionaryProvider = {
                dictionaryRepository.getCached(activeDictionaryLanguage)
            },
        )

        val audioSender = KeyboardAudioSender(
            imeConnection = imeConnection,
            shareLauncher = AndroidAudioShareLauncher(this),
        )
        voiceController = KeyboardVoiceController(
            settingsRepository = settingsRepository,
            voiceProfileRepository = container.voiceProfileRepository,
            builtInVoicesProvider = container::loadBuiltInVoiceProfiles,
            languageModelManager = container.languageModelManager,
            ttsEngine = container.ttsEngine,
            voiceTranslationPipeline = container.voiceTranslationPipeline,
            audioFilePlayer = container.audioFilePlayer,
            imeConnection = imeConnection,
            keyboardAudioSender = audioSender,
            scope = serviceScope,
            storageSpaceChecker = container.storageSpaceChecker,
            onEngineActivity = container.ttsEngineMemoryManager::notifyEngineActivity,
        )

        serviceScope.launch {
            settingsFlow
                .map { it.swipeTypingEnabled }
                .distinctUntilChanged()
                .collectLatest { enabled ->
                    controller.setSwipeTypingEnabled(enabled)
                }
        }

        serviceScope.launch {
            voiceController.uiState
                .map { it.sourceLanguage }
                .distinctUntilChanged()
                .collectLatest { sourceLanguage ->
                    val resolved = DictionaryLanguageResolver.resolve(
                        sourceLanguage = sourceLanguage,
                        deviceLocale = Locale.getDefault(),
                        supportedLanguages = dictionaryRepository.supportedLanguageCodes,
                    )
                    activeDictionaryLanguage = resolved
                    dictionaryRepository.load(resolved)
                }
        }
    }

    override fun onCreateInputView(): View {
        val decorView = window?.window?.decorView
        if (decorView != null) {
            attachViewTreeOwners(decorView)
        }

        return ComposeView(this).apply {
            attachViewTreeOwners(this)
            setViewCompositionStrategy(
                ViewCompositionStrategy.DisposeOnLifecycleDestroyed(this@StoodInputMethodService),
            )
            setContent {
                val keyboardState by controller.uiState.collectAsStateWithLifecycle()
                val voiceState by voiceController.uiState.collectAsStateWithLifecycle()
                val settings by settingsFlow.collectAsStateWithLifecycle()

                KeyboardView(
                    uiState = keyboardState,
                    voiceUiState = voiceState,
                    themeMode = settings.themeMode,
                    onCharacterPressed = controller::onCharacterPressed,
                    onShiftPressed = controller::onShiftPressed,
                    onShiftLongPressed = controller::onShiftLongPressed,
                    onBackspacePressed = controller::onBackspacePressed,
                    onSpacePressed = controller::onSpacePressed,
                    onEnterPressed = controller::onEnterPressed,
                    onLayoutSwitchPressed = controller::onLayoutSwitchPressed,
                    onShowPopup = controller::onShowPopup,
                    onSwitchToPreviousKeyboard = ::switchToPreviousKeyboard,
                    onShowInputMethodPicker = ::showInputMethodPicker,
                    onLanguageChipClick = voiceController::openLanguagePicker,
                    onProfileChipClick = voiceController::openVoiceProfilePicker,
                    onGenerateVoiceClick = {
                        voiceController.onGenerateVoiceAudio(
                            isSensitiveField = keyboardState.compositionState.isSensitiveField,
                        )
                    },
                    onCancelVoiceClick = voiceController::onCancelGeneration,
                    onTogglePreviewClick = voiceController::onTogglePreviewPlayback,
                    onSendVoiceClick = ::sendGeneratedAudio,
                    onDiscardVoiceClick = voiceController::onDiscardGeneratedAudio,
                    onDismissErrorClick = voiceController::onDismissError,
                    onSelectSourceLanguage = voiceController::selectSourceLanguage,
                    onSelectTargetLanguage = voiceController::selectTargetLanguage,
                    onSwapLanguages = voiceController::swapLanguages,
                    onSelectVoiceProfile = voiceController::selectVoiceProfile,
                    onCloseInlinePanel = voiceController::closeInlinePanel,
                    onOpenApp = ::openMainApp,
                    onSwipeGestureCompleted = ::handleSwipeGesture,
                    onSuggestionSelected = controller::onSuggestionSelected,
                )
            }
        }
    }

    override fun onWindowShown() {
        super.onWindowShown()
        (application as StoodApplication).container.ttsEngineMemoryManager.setImeVisible(true)
        window?.window?.decorView?.let(::attachViewTreeOwners)
        if (lifecycleRegistry.currentState < Lifecycle.State.STARTED) {
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        }
        if (lifecycleRegistry.currentState < Lifecycle.State.RESUMED) {
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        }
    }

    override fun onWindowHidden() {
        super.onWindowHidden()
        (application as StoodApplication).container.ttsEngineMemoryManager.setImeVisible(false)
        voiceController.onWindowHidden()
        if (lifecycleRegistry.currentState == Lifecycle.State.RESUMED) {
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        }
        if (lifecycleRegistry.currentState == Lifecycle.State.STARTED) {
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        }
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        activeEditorInfo = info
        val imeOptions = info?.imeOptions ?: 0
        val inputType = info?.inputType ?: 0
        controller.onStartInput(
            imeOptions = imeOptions,
            inputType = inputType,
        )
    }

    override fun onUpdateSelection(
        oldSelStart: Int,
        oldSelEnd: Int,
        newSelStart: Int,
        newSelEnd: Int,
        candidatesStart: Int,
        candidatesEnd: Int,
    ) {
        super.onUpdateSelection(
            oldSelStart,
            oldSelEnd,
            newSelStart,
            newSelEnd,
            candidatesStart,
            candidatesEnd,
        )
        controller.onSelectionChanged()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        activeEditorInfo = null
        voiceController.onWindowHidden()
        controller.onFinishInput()
    }

    override fun onDestroy() {
        (application as StoodApplication).container.ttsEngineMemoryManager.setImeVisible(false)
        voiceController.onDestroy()
        super.onDestroy()
        if (lifecycleRegistry.currentState.isAtLeast(Lifecycle.State.CREATED)) {
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        }
        store.clear()
        serviceScope.cancel()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        (application as StoodApplication).container.ttsEngineMemoryManager.onTrimMemory(level)
    }

    override fun onLowMemory() {
        super.onLowMemory()
        (application as StoodApplication).container.ttsEngineMemoryManager.onLowMemory()
    }

    private fun sendGeneratedAudio() {
        val editorInfo = activeEditorInfo ?: currentInputEditorInfo
        voiceController.onSendGeneratedAudio(
            targetPackageName = editorInfo?.packageName,
            editorInfo = editorInfo,
            chooserTitle = getString(R.string.ime_voice_chooser_title),
            onTextCleared = controller::onSelectionChanged,
        )
    }

    private fun attachViewTreeOwners(view: View) {
        view.setViewTreeLifecycleOwner(this)
        view.setViewTreeViewModelStoreOwner(this)
        view.setViewTreeSavedStateRegistryOwner(this)
    }

    private fun switchToPreviousKeyboard() {
        val switched = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            switchToPreviousInputMethod()
        } else {
            val token = window?.window?.attributes?.token
            val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager
            if (token != null && imm != null) {
                @Suppress("DEPRECATION")
                imm.switchToLastInputMethod(token)
            } else {
                false
            }
        }
        if (!switched) {
            showInputMethodPicker()
        }
    }

    private fun showInputMethodPicker() {
        ImeStatusChecker.showInputMethodPicker(this)
    }

    private fun handleSwipeGesture(
        points: List<SwipePoint>,
        geometry: KeyboardGeometry,
    ) {
        if (!settingsFlow.value.swipeTypingEnabled) return
        if (controller.uiState.value.compositionState.isSensitiveField) return
        val langCode = activeDictionaryLanguage
        serviceScope.launch {
            val dictionary = dictionaryRepository.getCached(langCode)
                ?: dictionaryRepository.load(langCode)
                ?: return@launch
            val candidates = withContext(Dispatchers.Default) {
                swipeGestureDecoder.decode(
                    points = points,
                    geometry = geometry,
                    dictionary = dictionary,
                    maxResults = KeyboardInputController.MAX_SUGGESTIONS,
                )
            }
            if (candidates.isNotEmpty()) {
                controller.onSwipeCompleted(candidates)
            }
        }
    }

    private fun openMainApp() {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        startActivity(intent)
    }
}

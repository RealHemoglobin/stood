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
import com.quantizity.stoodKeyboard.StoodApplication
import com.quantizity.stoodKeyboard.domain.model.AppSettings
import com.quantizity.stoodKeyboard.ime.ui.KeyboardView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn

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
    private lateinit var settingsFlow: StateFlow<AppSettings>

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

        val settingsRepository = (application as StoodApplication).container.settingsRepository
        settingsFlow = settingsRepository.settings.stateIn(
            scope = serviceScope,
            started = SharingStarted.Eagerly,
            initialValue = AppSettings(),
        )

        val imeConnection = AndroidImeConnection { currentInputConnection }
        controller = KeyboardInputController(connection = imeConnection)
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
                val settings by settingsFlow.collectAsStateWithLifecycle()

                KeyboardView(
                    uiState = keyboardState,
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
                    onOpenApp = ::openMainApp,
                )
            }
        }
    }

    override fun onWindowShown() {
        super.onWindowShown()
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
        if (lifecycleRegistry.currentState == Lifecycle.State.RESUMED) {
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        }
        if (lifecycleRegistry.currentState == Lifecycle.State.STARTED) {
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        }
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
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
        controller.onFinishInput()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (lifecycleRegistry.currentState.isAtLeast(Lifecycle.State.CREATED)) {
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        }
        store.clear()
        serviceScope.cancel()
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

    private fun openMainApp() {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        startActivity(intent)
    }
}

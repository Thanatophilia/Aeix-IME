package com.aeix.ime.lab

import android.inputmethodservice.InputMethodService
import android.view.View
import android.view.inputmethod.EditorInfo
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.setViewTreeSavedStateRegistryOwner

/** Minimal real-IME host for measuring Compose lifecycle and window/insets behavior. */
class LabInputMethodService : InputMethodService(),
    LifecycleOwner,
    ViewModelStoreOwner,
    SavedStateRegistryOwner {

    private val lifecycleRegistry = LifecycleRegistry(this)
    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val viewModelStore = ViewModelStore()
    private val savedStateController = SavedStateRegistryController.create(this)
    override val savedStateRegistry: SavedStateRegistry
        get() = savedStateController.savedStateRegistry

    private var pressCount = 0
    private var status = "Service created; waiting for IME view."
    private var composeView: ComposeView? = null

    override fun onCreate() {
        super.onCreate()
        savedStateController.performAttach()
        savedStateController.performRestore(null)
        lifecycleRegistry.currentState = Lifecycle.State.CREATED
        status = "Service created; waiting for IME view."
    }

    override fun onCreateInputView(): View {
        status = "Input view created."
        return ComposeView(this).also { view ->
            composeView = view
            view.setViewTreeLifecycleOwner(this)
            view.setViewTreeSavedStateRegistryOwner(this)
            view.setViewTreeViewModelStoreOwner(this)
            view.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
            render(view)
        }
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        status = "Input view started (restarting=$restarting)."
        lifecycleRegistry.currentState = Lifecycle.State.RESUMED
        renderCurrentView()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        status = "Input view finished (finishingInput=$finishingInput)."
        lifecycleRegistry.currentState = Lifecycle.State.STARTED
        renderCurrentView()
        super.onFinishInputView(finishingInput)
    }

    override fun onDestroy() {
        composeView = null
        lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
        viewModelStore.clear()
        super.onDestroy()
    }

    private fun renderCurrentView() {
        composeView?.let(::render)
    }

    private fun render(view: ComposeView) {
        view.setContent {
            ImeLabScreen(
                status = status,
                pressCount = pressCount,
                onKeyPress = {
                    pressCount += 1
                    status = "Key event #$pressCount delivered in the active IME view."
                    renderCurrentView()
                }
            )
        }
    }
}

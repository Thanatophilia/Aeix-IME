package org.aeix.ime

import android.inputmethodservice.InputMethodService
import android.view.View
import android.view.inputmethod.InputMethodManager

class AeixInputMethodService : InputMethodService() {
    override fun onCreateInputView(): View = AeixKeyboardView(this)

    fun switchSystemInputMethod() {
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
    }
}

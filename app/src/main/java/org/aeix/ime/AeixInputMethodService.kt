package org.aeix.ime

import android.inputmethodservice.InputMethodService
import android.os.Build
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.FrameLayout
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager

class AeixInputMethodService : InputMethodService() {
    private var keyboard: AeixKeyboardView? = null

    // Keep the application editor visible in landscape, too.
    override fun onEvaluateFullscreenMode() = false

    override fun onCreateInputView(): View {
        val view = AeixKeyboardView(this).also {
            keyboard = it
            it.onKey = ::handleKey
        }
        return FrameLayout(this).apply {
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            setBackgroundColor(0xFFE5E9EF.toInt())
            // Android 15 draws IME windows edge to edge. Keep the last key row
            // above the system navigation controls, including in landscape.
            setOnApplyWindowInsetsListener { root, insets ->
                if (Build.VERSION.SDK_INT >= 30) {
                    val nav = insets.getInsets(WindowInsets.Type.navigationBars())
                    root.setPadding(nav.left, 0, nav.right, nav.bottom)
                } else {
                    root.setPadding(insets.systemWindowInsetLeft, 0, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
                }
                insets
            }
            addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
    }

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        val label = if (info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0) "↵" else when (info.imeOptions and EditorInfo.IME_MASK_ACTION) {
            EditorInfo.IME_ACTION_SEARCH -> "搜索"
            EditorInfo.IME_ACTION_GO -> "前往"
            EditorInfo.IME_ACTION_SEND -> "发送"
            EditorInfo.IME_ACTION_NEXT -> "下一项"
            EditorInfo.IME_ACTION_DONE -> "完成"
            else -> "↵"
        }
        keyboard?.resetForEditor(label)
    }

    private fun handleKey(action: KeyAction, text: String) {
        if (action == KeyAction.LANGUAGE && text == "picker") {
            (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
            return
        }
        val connection = currentInputConnection ?: return
        when (action) {
            KeyAction.TEXT -> connection.commitText(text, 1)
            KeyAction.COMMA -> connection.commitText(",", 1)
            KeyAction.PERIOD -> connection.commitText(".", 1)
            KeyAction.SPACE -> connection.commitText(" ", 1)
            KeyAction.DELETE -> {
                if (!connection.getSelectedText(0).isNullOrEmpty()) {
                    connection.commitText("", 1)
                } else if (Build.VERSION.SDK_INT >= 24) {
                    connection.deleteSurroundingTextInCodePoints(1, 0)
                } else {
                    val before = connection.getTextBeforeCursor(2, 0)
                    val count = if (before != null && before.length == 2 && Character.isSurrogatePair(before[0], before[1])) 2 else 1
                    connection.deleteSurroundingText(count, 0)
                }
            }
            KeyAction.ENTER -> if (!sendDefaultEditorAction(true)) sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
            else -> Unit
        }
    }
}

package org.aeix.ime

import android.inputmethodservice.InputMethodService
import android.os.Build
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowManager
import android.content.SharedPreferences
import android.graphics.Point
import android.widget.LinearLayout
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager

class AeixInputMethodService : InputMethodService() {
    private var keyboard: AeixKeyboardView? = null
    private var spacingPreferences: SharedPreferences? = null
    private var spacingListener: SharedPreferences.OnSharedPreferenceChangeListener? = null

    // Keep the application editor visible in landscape, too.
    override fun onEvaluateFullscreenMode() = false

    override fun onCreateInputView(): View {
        val view = AeixKeyboardView(this).also {
            keyboard = it
            it.onKey = ::handleKey
        }
        val inputArea = InputAreaView(this, view)
        val spacing = View(this).apply {
            isClickable = true
            contentDescription = "Keyboard bottom spacing"
            setOnTouchListener { _, _ -> true }
        }
        val prefs = getSharedPreferences("keyboard-layout", MODE_PRIVATE)
        fun updateSpacing() {
            // Keep the system bottom margin when the user changes only height.
            val params = spacing.layoutParams as? LinearLayout.LayoutParams
                ?: LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0)
            params.height = (BottomSpacingPrefs.get(this) * resources.displayMetrics.density + .5f).toInt()
            spacing.layoutParams = params
        }
        updateSpacing()
        spacingPreferences?.let { old -> spacingListener?.let(old::unregisterOnSharedPreferenceChangeListener) }
        spacingPreferences = prefs
        spacingListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "bottom_spacing_portrait_dp" || key == "bottom_spacing_landscape_dp") updateSpacing()
            if (key == "height_percent_portrait" || key == "height_percent_landscape") inputArea.requestLayout()
        }.also(prefs::registerOnSharedPreferenceChangeListener)

        return LinearLayout(this).apply {
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFFE5E9EF.toInt())
            addView(inputArea, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(spacing)
            // Android 15 draws IME windows edge to edge. Keep the last key row
            // above the system navigation controls, independently from user spacing.
            var requestedBottom = 0
            var horizontalInsets = BottomSpacingPrefs.Insets(0, 0, 0)
            fun applyNavigationSpacing(root: View) {
                val location = IntArray(2)
                root.getLocationOnScreen(location)
                val windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
                val displayBottom = if (Build.VERSION.SDK_INT >= 30) {
                    windowManager.currentWindowMetrics.bounds.bottom
                } else {
                    @Suppress("DEPRECATION")
                    Point().also { windowManager.defaultDisplay.getRealSize(it) }.y
                }
                val windowGap = (displayBottom - (location[1] + root.height)).coerceAtLeast(0)
                val bottom = BottomSpacingPrefs.remainingSystemInset(requestedBottom, windowGap, requestedBottom)
                val params = spacing.layoutParams as? LinearLayout.LayoutParams ?: return
                if (params.bottomMargin != bottom) {
                    params.bottomMargin = bottom
                    spacing.layoutParams = params
                }
                if (root.paddingLeft != horizontalInsets.left || root.paddingRight != horizontalInsets.right || root.paddingBottom != 0) {
                    root.setPadding(horizontalInsets.left, 0, horizontalInsets.right, 0)
                }
            }
            val globalLayoutListener = ViewTreeObserver.OnGlobalLayoutListener {
                if (isShown) {
                    rootWindowInsets?.let {
                        horizontalInsets = BottomSpacingPrefs.navigationInsets(it, this@AeixInputMethodService)
                        requestedBottom = horizontalInsets.bottom
                    }
                    applyNavigationSpacing(this)
                }
            }
            addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) {
                    v.viewTreeObserver.addOnGlobalLayoutListener(globalLayoutListener)
                    v.requestApplyInsets()
                }
                override fun onViewDetachedFromWindow(v: View) {
                    v.viewTreeObserver.removeOnGlobalLayoutListener(globalLayoutListener)
                }
            })
            setOnApplyWindowInsetsListener { root, insets ->
                horizontalInsets = BottomSpacingPrefs.navigationInsets(insets, this@AeixInputMethodService)
                requestedBottom = horizontalInsets.bottom
                if (root.isLaidOut) applyNavigationSpacing(root)
                insets
            }
        }
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        keyboard?.cancelPendingInputEvents()
        super.onFinishInputView(finishingInput)
    }

    override fun onDestroy() {
        spacingPreferences?.let { prefs -> spacingListener?.let(prefs::unregisterOnSharedPreferenceChangeListener) }
        spacingPreferences = null
        spacingListener = null
        super.onDestroy()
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

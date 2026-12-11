package org.aeix.ime

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Handler
import android.os.Looper
import android.text.SpannableString
import android.text.Spanned
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

/** Compact editor pad: clipboard actions above a cursor/select pad. */
internal class TextEditingPanel(context: Context) : LinearLayout(context) {
    var onAction: (String, Boolean) -> Unit = { _, _ -> }
    var onRepeatStopped: () -> Unit = {}
    private val controls = mutableMapOf<String, EditorActionKey>()
    private var selectionMode = false
    private var hasSelection = false

    init {
        orientation = VERTICAL
        contentDescription = "文本编辑面板"
        setPadding(dp(6), dp(4), dp(6), dp(6))
        addView(actionRow(), LayoutParams(LayoutParams.MATCH_PARENT, dp(48)))
        addView(View(context), LayoutParams(LayoutParams.MATCH_PARENT, dp(4)))
        listOf(
            listOf(null, "全文首" to "cursor_home", "↑" to "cursor_up", "全文尾" to "cursor_end", null),
            listOf("行首" to "cursor_line_home", "←" to "cursor_left", "选择" to "selection_toggle",
                "→" to "cursor_right", "行尾" to "cursor_line_end"),
            listOf(null, "⌫" to "delete_backward", "↓" to "cursor_down", "⌦" to "delete_forward", null),
        ).forEachIndexed { rowIndex, row ->
            val line = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = android.view.Gravity.CENTER
            }
            row.forEachIndexed { columnIndex, cell ->
                if (cell == null) {
                    line.addView(View(context), LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
                } else {
                    val (label, action) = cell
                    val repeating = action.startsWith("cursor_") || action.startsWith("delete_")
                    val key = key(label, action, repeating)
                    line.addView(key, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply {
                        val left = if (columnIndex == 0) 0 else 1
                        val right = if (columnIndex == row.lastIndex) 0 else 1
                        setMargins(dp(left), dp(2), dp(right), dp(2))
                    })
                }
            }
            addView(line, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f).apply {
                if (rowIndex == 2) topMargin = dp(1)
            })
        }
        updateSelectionAppearance()
    }

    fun setSelectionState(mode: Boolean, active: Boolean) {
        selectionMode = mode
        hasSelection = active
        updateSelectionAppearance()
    }

    fun cancelRepeatingInput() {
        controls.values.forEach(EditorActionKey::cancelRepeat)
    }

    override fun onDetachedFromWindow() {
        cancelRepeatingInput()
        super.onDetachedFromWindow()
    }

    private fun actionRow() = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = android.view.Gravity.CENTER
        listOf("全选" to "select_all", "剪切" to "cut", "复制" to "copy", "粘贴" to "paste")
            .forEachIndexed { index, (label, action) ->
                addView(key(label, action, repeatable = false),
                    LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply {
                        val left = if (index == 0) 0 else 2
                        val right = if (index == 3) 0 else 2
                        setMargins(dp(left), dp(2), dp(right), dp(2))
                    })
            }
    }

    private fun key(label: String, action: String, repeatable: Boolean): EditorActionKey {
        val description = when (action) {
            "cursor_up" -> "光标向上"
            "cursor_down" -> "光标向下"
            "cursor_left" -> "光标向左"
            "cursor_right" -> "光标向右"
            "cursor_home" -> "移到全文开头"
            "cursor_end" -> "移到全文末尾"
            "cursor_line_home" -> "移到行首"
            "cursor_line_end" -> "移到行尾"
            "selection_toggle" -> "选择模式"
            "delete_backward" -> "退格"
            "delete_forward" -> "删除光标后的字符"
            "select_all" -> "全选"
            else -> label
        }
        val button = EditorActionKey(context, label, description, action, repeatable)
        controls[action] = button
        button.setOnClickListener {
            when (action) {
                "selection_toggle" -> selectionMode = if (hasSelection) false else !selectionMode
                "select_all" -> selectionMode = true
                "copy", "cut", "paste" -> selectionMode = false
            }
            updateSelectionAppearance()
            onAction(action, false)
        }
        button.setRepeatListener { onAction(action, true) }
        button.setOnRepeatStoppedListener { onRepeatStopped() }
        return button
    }

    private fun updateSelectionAppearance() {
        controls["selection_toggle"]?.apply {
            val active = selectionMode || hasSelection
            isSelected = active
            text = if (selectionMode) "取消\n选择" else "选择"
            contentDescription = if (selectionMode) "退出选择模式" else if (hasSelection) "结束文本选择" else "选择模式"
        }
        controls.values.filter { it.action != "selection_toggle" }.forEach { it.isSelected = false }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + .5f).toInt()

    private class EditorActionKey(
        context: Context,
        label: String,
        description: String,
        internal val action: String,
        private val repeatable: Boolean,
    ) : TextView(context) {
        private val handler = Handler(Looper.getMainLooper())
        private var repeating = false
        private var cancelledTouch = false
        private var repeatListener: (() -> Unit)? = null
        private var repeatStoppedListener: (() -> Unit)? = null
        private val repeatRunnable = object : Runnable {
            override fun run() {
                if (!isPressed || !repeatable) return
                repeating = true
                repeatListener?.invoke()
                handler.postDelayed(this, REPEAT_INTERVAL_MS)
            }
        }

        init {
            text = styledLabel(label)
            contentDescription = description
            gravity = android.view.Gravity.CENTER
            includeFontPadding = false
            setTextColor(0xFF263240.toInt())
            textSize = if (label.length == 1 && label[0] in "↑↓←→⌫⌦") 16f else 13f
            isClickable = true
            isFocusable = false
            minHeight = dp(42)
            background = buttonBackground(selected = false)
        }

        override fun setSelected(selected: Boolean) {
            super.setSelected(selected)
            background = buttonBackground(selected)
            setTextColor(if (selected) 0xFF174F7F.toInt() else 0xFF263240.toInt())
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    isPressed = true
                    repeating = false
                    cancelledTouch = false
                    if (repeatable) handler.postDelayed(repeatRunnable, REPEAT_START_MS)
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (event.x < 0 || event.x >= width || event.y < 0 || event.y >= height) {
                        stopRepeating()
                        cancelledTouch = true
                        isPressed = false
                        return true
                    }
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    handler.removeCallbacks(repeatRunnable)
                    val wasRepeating = repeating
                    repeating = false
                    isPressed = false
                    if (!wasRepeating && !cancelledTouch) performClick()
                    cancelledTouch = false
                    repeatStoppedListener?.invoke()
                    return true
                }
                MotionEvent.ACTION_CANCEL -> {
                    stopRepeating()
                    isPressed = false
                    return true
                }
            }
            return true
        }

        override fun performClick(): Boolean {
            super.performClick()
            return true
        }

        fun setRepeatListener(listener: () -> Unit) { repeatListener = listener }
        fun setOnRepeatStoppedListener(listener: () -> Unit) { repeatStoppedListener = listener }
        fun cancelRepeat() { stopRepeating() }

        private fun stopRepeating() {
            handler.removeCallbacks(repeatRunnable)
            repeating = false
            isPressed = false
            repeatStoppedListener?.invoke()
        }

        private fun buttonBackground(selected: Boolean) = RippleDrawable(
            ColorStateList.valueOf(0x263F688C),
            GradientDrawable().apply {
                setColor(if (selected) 0xFFD1E2F4.toInt() else 0xFFF7F8FA.toInt())
                cornerRadius = dp(9).toFloat()
                setStroke(dp(1), if (selected) 0xFF80A9CE.toInt() else 0xFFD4DCE5.toInt())
            }, null,
        )

        private fun styledLabel(value: String): CharSequence {
            if (value.length != 1 || value[0] !in "↑↓←→⌫⌦") return value
            return SpannableString("$value\n${when (value) {
                "↑" -> "上移"
                "↓" -> "下移"
                "←" -> "左移"
                "→" -> "右移"
                "⌫" -> "退格"
                else -> "后删"
            }}").apply {
                setSpan(RelativeSizeSpan(1.35f), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                setSpan(StyleSpan(Typeface.BOLD), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }

        private fun dp(value: Int) = (value * resources.displayMetrics.density + .5f).toInt()

        private companion object {
            const val REPEAT_START_MS = 380L
            const val REPEAT_INTERVAL_MS = 75L
        }
    }
}

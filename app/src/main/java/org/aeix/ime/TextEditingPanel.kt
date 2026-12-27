package org.aeix.ime

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Handler
import android.os.Looper
import android.os.Build
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/** Gboard-style editor: a large direction area, a right action column and a bottom row. */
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

        val upper = LinearLayout(context).apply { orientation = HORIZONTAL }
        val directions = LinearLayout(context).apply { orientation = HORIZONTAL }
        directions.addView(key("‹", "cursor_left", true), cellParams(3f))
        val middle = LinearLayout(context).apply {
            orientation = VERTICAL
            addView(key("⌃", "cursor_up", true), rowParams())
            addView(key("选择", "selection_toggle", false), rowParams())
            addView(key("⌄", "cursor_down", true), rowParams())
        }
        directions.addView(middle, LayoutParams(0, LayoutParams.MATCH_PARENT, 4f))
        directions.addView(key("›", "cursor_right", true), cellParams(3f))
        upper.addView(directions, LayoutParams(0, LayoutParams.MATCH_PARENT, 7f))

        val actions = LinearLayout(context).apply {
            orientation = VERTICAL
            val selectionAction = FrameLayout(context).apply {
                addView(key("全选", "select_all", false), FrameLayout.LayoutParams(
                    LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
                addView(key("剪切", "cut", false), FrameLayout.LayoutParams(
                    LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            }
            addView(selectionAction, rowParams())
            addView(key("复制", "copy", false), rowParams())
            addView(key("粘贴", "paste", false), rowParams())
        }
        upper.addView(actions, LayoutParams(0, LayoutParams.MATCH_PARENT, 3f))
        addView(upper, LayoutParams(LayoutParams.MATCH_PARENT, 0, 3f))

        val bottom = LinearLayout(context).apply {
            orientation = HORIZONTAL
            addView(key("首", "cursor_home", false), cellParams(3.5f))
            addView(key("尾", "cursor_end", false), cellParams(3.5f))
            addView(key("退格", "delete_backward", true), cellParams(3f))
        }
        addView(bottom, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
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

    private fun cellParams(weight: Float) = LayoutParams(0, LayoutParams.MATCH_PARENT, weight)
    private fun rowParams() = LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f)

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
            text = when {
                selectionMode -> "取消选择"
                hasSelection -> "取消选区"
                else -> "选择"
            }
            contentDescription = if (selectionMode) "退出选择模式" else if (hasSelection) "结束文本选择" else "选择模式"
        }
        controls["select_all"]?.visibility = if (hasSelection) GONE else VISIBLE
        controls["cut"]?.visibility = if (hasSelection) VISIBLE else GONE
        controls["copy"]?.isEnabled = hasSelection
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
        private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val drawsIcon = action.startsWith("cursor_") || action == "delete_backward"

        init {
            text = if (drawsIcon) "" else label
            contentDescription = description
            gravity = android.view.Gravity.CENTER
            includeFontPadding = false
            setTextColor(ColorStateList(
                arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf(android.R.attr.state_selected), intArrayOf()),
                intArrayOf(AeixUi.color(0xFF9CA5B0.toInt()), AeixUi.color(0xFF174F7F.toInt()), AeixUi.color(0xFF263240.toInt()))
            ))
            val maxTextSize = 16
            textSize = maxTextSize.toFloat()
            maxLines = 1
            if (Build.VERSION.SDK_INT >= 26) {
                setAutoSizeTextTypeUniformWithConfiguration(14, maxTextSize, 1, TypedValue.COMPLEX_UNIT_SP)
            }
            isClickable = true
            isFocusable = false
            minHeight = 0
            setPadding(dp(2), dp(2), dp(2), dp(2))
            background = buttonBackground(selected = false)
        }

        override fun setSelected(selected: Boolean) {
            if (isSelected == selected && background != null) return
            super.setSelected(selected)
            background = buttonBackground(selected)
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (!isEnabled) return false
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
            if (!isEnabled) return false
            super.performClick()
            return true
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            if (!drawsIcon) return
            val side = minOf(dp(28).toFloat(), width * .5f, height * .5f)
            val saved = canvas.save()
            canvas.translate((width - side) / 2, (height - side) / 2)
            canvas.scale(side / 24f, side / 24f)
            iconPaint.color = if (isEnabled) AeixUi.color(0xFF404958.toInt()) else AeixUi.color(0xFF9CA5B0.toInt())
            iconPaint.strokeWidth = 2f
            fun line(x1: Float, y1: Float, x2: Float, y2: Float) = canvas.drawLine(x1, y1, x2, y2, iconPaint)
            when (action) {
                "cursor_up", "cursor_down", "cursor_left", "cursor_right" -> {
                    canvas.save()
                    canvas.rotate(when (action) {
                        "cursor_right" -> 90f
                        "cursor_down" -> 180f
                        "cursor_left" -> 270f
                        else -> 0f
                    }, 12f, 12f)
                    line(6f, 15f, 12f, 9f)
                    line(12f, 9f, 18f, 15f)
                    canvas.restore()
                }
                "cursor_home", "cursor_end" -> {
                    if (action == "cursor_end") { canvas.translate(24f, 0f); canvas.scale(-1f, 1f) }
                    line(5f, 5f, 5f, 19f)
                    line(17f, 6f, 11f, 12f)
                    line(11f, 12f, 17f, 18f)
                }
                "delete_backward" -> {
                    val path = android.graphics.Path().apply {
                        moveTo(9f, 5f); lineTo(21f, 5f); lineTo(21f, 19f)
                        lineTo(9f, 19f); lineTo(3f, 12f); close()
                    }
                    canvas.drawPath(path, iconPaint)
                    line(12f, 9f, 18f, 15f)
                    line(18f, 9f, 12f, 15f)
                }
            }
            canvas.restoreToCount(saved)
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
            ColorStateList.valueOf(AeixUi.color(0x263F688C)),
            GradientDrawable().apply {
                setColor(if (selected) AeixUi.color(0xFFD1E2F4.toInt()) else Color.TRANSPARENT)
                cornerRadius = dp(3).toFloat()
                setStroke(dp(1), AeixUi.color(0xFFD4DCE5.toInt()))
            }, null,
        )

        private fun dp(value: Int) = (value * resources.displayMetrics.density + .5f).toInt()

        private companion object {
            const val REPEAT_START_MS = 380L
            const val REPEAT_INTERVAL_MS = 75L
        }
    }
}

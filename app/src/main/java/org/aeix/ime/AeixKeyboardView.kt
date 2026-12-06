package org.aeix.ime

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.accessibility.AccessibilityNodeInfo

private enum class KeyAction {
    LETTER, SHIFT, DELETE, SYMBOLS, COMMA, LANGUAGE, SPACE, PERIOD, ENTER
}

private data class KeySpec(val label: String, val action: KeyAction, val weight: Float = 1f)
private data class KeyBounds(val spec: KeySpec, val rect: RectF)

class AeixKeyboardView(context: Context) : View(context) {
    private val letterRows = listOf(
        listOf("q", "w", "e", "r", "t", "y", "u", "i", "o", "p").map { KeySpec(it, KeyAction.LETTER) },
        listOf(KeySpec("a", KeyAction.LETTER), KeySpec("s", KeyAction.LETTER), KeySpec("d", KeyAction.LETTER), KeySpec("f", KeyAction.LETTER), KeySpec("g", KeyAction.LETTER), KeySpec("h", KeyAction.LETTER), KeySpec("j", KeyAction.LETTER), KeySpec("k", KeyAction.LETTER), KeySpec("l", KeyAction.LETTER)),
        listOf(
            KeySpec("⇧", KeyAction.SHIFT, 1.45f),
            *listOf("z", "x", "c", "v", "b", "n", "m").map { KeySpec(it, KeyAction.LETTER) }.toTypedArray(),
            KeySpec("⌫", KeyAction.DELETE, 1.45f)
        )
    )
    private val symbolRows = listOf(
        listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0").map { KeySpec(it, KeyAction.LETTER) },
        listOf("@", "#", "₩", "%", "&", "-", "+", "(", ")", "/").map { KeySpec(it, KeyAction.LETTER) },
        listOf("=", "*", "\"", "'", ":", ";", "!", "?").map { KeySpec(it, KeyAction.LETTER) } + KeySpec("⌫", KeyAction.DELETE, 1.45f),
    )
    private val bottomRow = listOf(
        KeySpec("?123", KeyAction.SYMBOLS, 1.35f),
        KeySpec(",", KeyAction.COMMA, .8f),
        KeySpec("🌐", KeyAction.LANGUAGE, 1f),
        KeySpec("English", KeyAction.SPACE, 4.3f),
        KeySpec(".", KeyAction.PERIOD, .8f),
        KeySpec("↵", KeyAction.ENTER, 1.35f)
    )
    private val rows: List<List<KeySpec>>
        get() = (if (symbols) symbolRows else letterRows) + listOf(
            bottomRow.map { if (it.action == KeyAction.SYMBOLS) it.copy(label = if (symbols) "ABC" else "?123") else it }
        )

    private val keyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }
    private val specialPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFD5D9E0.toInt() }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF20242A.toInt()
        textAlign = Paint.Align.CENTER
        textSize = dp(20f)
        typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
    }
    private val bounds = mutableListOf<KeyBounds>()
    private var caps = false
    private var capsLocked = false
    private var symbols = false
    private var chineseMode = false
    private var pressed: KeyBounds? = null
    private var shiftTapAt = 0L
    private var longPressTriggered = false
    private var downX = 0f
    private var downY = 0f
    private val longPressAction = Runnable {
        if (pressed?.spec?.action == KeyAction.LANGUAGE && !longPressTriggered) {
            longPressTriggered = true
            (context as? AeixInputMethodService)?.switchSystemInputMethod()
            pressed = null
            invalidate()
        }
    }

    init {
        isFocusable = true
        contentDescription = "Aeix keyboard"
        setBackgroundColor(0xFFE9ECF1.toInt())
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        bounds.clear()
        val gap = dp(5f)
        val pad = dp(5f)
        val rowHeight = (height - pad * 2 - gap * (rows.size - 1)) / rows.size
        val availableWidth = width - pad * 2
        rows.forEachIndexed { rowIndex, row ->
            val totalWeight = row.sumOf { it.weight.toDouble() }.toFloat()
            val unitWidth = if (!symbols && rowIndex == 1) {
                (availableWidth - gap * 9) / 10f
            } else {
                (availableWidth - gap * (row.size - 1)) / totalWeight
            }
            val rowWidth = unitWidth * totalWeight + gap * (row.size - 1)
            var x = pad + if (!symbols && rowIndex == 1) (availableWidth - rowWidth) / 2f else 0f
            val y = pad + rowIndex * (rowHeight + gap)
            row.forEach { spec ->
                val rect = RectF(x, y, x + unitWidth * spec.weight, y + rowHeight)
                bounds += KeyBounds(spec, rect)
                val isPressed = pressed?.spec == spec
                val paint = if (spec.action == KeyAction.LETTER && !isPressed) keyPaint else specialPaint
                canvas.drawRoundRect(rect, dp(6f), dp(6f), paint)
                if (isPressed) canvas.drawRoundRect(rect, dp(6f), dp(6f), specialPaint)
                val label = displayLabel(spec)
                textPaint.textSize = when (spec.action) {
                    KeyAction.SPACE -> dp(14f)
                    KeyAction.SYMBOLS, KeyAction.LANGUAGE -> dp(14f)
                    else -> dp(20f)
                }
                val baseline = rect.centerY() - (textPaint.ascent() + textPaint.descent()) / 2
                canvas.drawText(label, rect.centerX(), baseline, textPaint)
            }
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                longPressTriggered = false
                pressed = bounds.firstOrNull { it.rect.contains(event.x, event.y) }
                pressed?.let { key ->
                    if (key.spec.action == KeyAction.LANGUAGE) postDelayed(longPressAction, ViewConfigurationCompat.longPressTimeout)
                }
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (kotlin.math.abs(event.x - downX) > dp(12f) || kotlin.math.abs(event.y - downY) > dp(12f)) {
                    removeCallbacks(longPressAction)
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(longPressAction)
                val key = pressed?.takeIf { it.rect.contains(event.x, event.y) }
                if (!longPressTriggered && key != null) activate(key.spec)
                pressed = null
                invalidate()
                performClick()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longPressAction)
                pressed = null
                invalidate()
                return true
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = "android.view.View"
        info.contentDescription = "Keyboard. Keys are drawn on a canvas."
    }

    private fun activate(spec: KeySpec) {
        val connection = (context as? AeixInputMethodService)?.currentInputConnection ?: return
        when (spec.action) {
            KeyAction.LETTER -> {
                val raw = spec.label
                val output = if (caps) raw.uppercase() else raw
                connection.commitText(output, 1)
                if (caps && !capsLocked) caps = false
            }
            KeyAction.SHIFT -> {
                val now = SystemClock.uptimeMillis()
                if (now - shiftTapAt < ViewConfigurationCompat.doubleTapTimeout) {
                    capsLocked = !capsLocked
                    caps = capsLocked
                } else {
                    caps = !caps
                    capsLocked = false
                }
                shiftTapAt = now
            }
            KeyAction.DELETE -> connection.deleteSurroundingText(1, 0)
            KeyAction.SYMBOLS -> symbols = !symbols
            KeyAction.COMMA -> connection.commitText(",", 1)
            KeyAction.LANGUAGE -> chineseMode = !chineseMode
            KeyAction.SPACE -> connection.commitText(" ", 1)
            KeyAction.PERIOD -> connection.commitText(".", 1)
            KeyAction.ENTER -> {
                val service = context as? AeixInputMethodService
                val action = service?.currentInputEditorInfo?.imeOptions?.and(EditorInfo.IME_MASK_ACTION)
                if (action != null && action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED) {
                    connection.performEditorAction(action)
                } else {
                    connection.commitText("\n", 1)
                }
            }
        }
    }

    private fun displayLabel(spec: KeySpec): String = when (spec.action) {
        KeyAction.LETTER -> if (caps) spec.label.uppercase() else spec.label
        KeyAction.SPACE -> if (chineseMode) "中文" else "English"
        KeyAction.SYMBOLS -> if (symbols) "ABC" else "?123"
        else -> spec.label
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density

    private object ViewConfigurationCompat {
        val longPressTimeout: Long get() = android.view.ViewConfiguration.getLongPressTimeout().toLong()
        const val doubleTapTimeout = 300L
    }
}

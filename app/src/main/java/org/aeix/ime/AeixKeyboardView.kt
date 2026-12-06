package org.aeix.ime

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.min

/** One Canvas, with the same geometry used by painting and touch hit testing. */
class AeixKeyboardView(context: Context) : View(context) {
    internal var onKey: (KeyAction, String) -> Unit = { _, _ -> }
    private var caps = false
    private var capsLocked = false
    private var symbols = false
    private var chineseMode = false
    private var shiftTapAt = 0L
    private var enterLabel = "↵"
    private var cells = emptyList<KeyCell>()
    private data class Touch(val cell: KeyCell, var consumed: Boolean = false)
    private val touches = mutableMapOf<Int, Touch>()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF20242A.toInt()
        textAlign = Paint.Align.CENTER
        typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
    }
    private val rect = RectF()
    private val longPress = Runnable {
        touches.values.firstOrNull { it.cell.key.action == KeyAction.LANGUAGE && !it.consumed }?.let {
            it.consumed = true
            onKey(KeyAction.LANGUAGE, "picker")
            invalidate()
        }
    }
    init {
        isFocusable = false
        contentDescription = "Aeix keyboard"
        setBackgroundColor(0xFFE5E9EF.toInt())
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val screenHeight = resources.configuration.screenHeightDp.toFloat()
        val heightDp = min(if (landscape) 184f else 256f, screenHeight * if (landscape) .5f else .44f)
        setMeasuredDimension(
            resolveSize(resources.displayMetrics.widthPixels, widthMeasureSpec),
            resolveSize(dp(heightDp).toInt(), heightMeasureSpec)
        )
    }
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        rebuildCells()
    }
    fun resetForEditor(actionLabel: String) {
        cancelTouches()
        caps = false
        capsLocked = false
        symbols = false
        shiftTapAt = 0
        enterLabel = actionLabel
        rebuildCells()
        invalidate()
    }
    private fun rebuildCells() {
        cells = KeyboardLayout.cells(width.toFloat(), height.toFloat(), symbols)
    }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val gap = dp(2.5f)
        cells.forEach { cell ->
            val key = cell.key
            val pressed = touches.values.any { it.cell == cell && !it.consumed }
            val activeShift = key.action == KeyAction.SHIFT && caps
            paint.color = when {
                pressed -> 0xFFB7C9E2.toInt()
                activeShift || key.action == KeyAction.ENTER -> 0xFFC5DAF5.toInt()
                key.action == KeyAction.TEXT || key.action == KeyAction.SPACE -> 0xFFFFFFFF.toInt()
                else -> 0xFFCCD3DD.toInt()
            }
            rect.set(cell.left + gap, cell.top + gap, cell.right - gap, cell.bottom - gap)
            canvas.drawRoundRect(rect, dp(7f), dp(7f), paint)
            if (key.action == KeyAction.LANGUAGE) {
                drawGlobe(canvas, rect.centerX(), rect.centerY())
            } else {
                val label = when (key.action) {
                    KeyAction.TEXT -> if (caps && !symbols) key.label.uppercase() else key.label
                    KeyAction.SPACE -> if (chineseMode) "中文 · Aeix" else "English · Aeix"
                    KeyAction.SYMBOLS -> if (symbols) "ABC" else "?123"
                    KeyAction.SHIFT -> if (capsLocked) "⇪" else "⇧"
                    KeyAction.ENTER -> enterLabel
                    else -> key.label
                }
                textPaint.textSize = dp(if (label.length > 2) 14f else 22f)
                val maxTextWidth = (rect.width() - dp(6f)).coerceAtLeast(1f)
                val textWidth = textPaint.measureText(label)
                if (textWidth > maxTextWidth) textPaint.textSize *= maxTextWidth / textWidth
                val baseline = rect.centerY() - (textPaint.ascent() + textPaint.descent()) / 2
                canvas.drawText(label, rect.centerX(), baseline, textPaint)
            }
        }
    }
    private fun drawGlobe(canvas: Canvas, x: Float, y: Float) {
        val radius = dp(9f)
        paint.color = textPaint.color
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = dp(1.4f)
        canvas.drawCircle(x, y, radius, paint)
        canvas.drawOval(x - radius * .45f, y - radius, x + radius * .45f, y + radius, paint)
        canvas.drawLine(x - radius, y, x + radius, y, paint)
        paint.style = Paint.Style.FILL
    }
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val index = event.actionIndex
        val id = event.getPointerId(index)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                if (event.actionMasked == MotionEvent.ACTION_DOWN) cancelTouches()
                cells.firstOrNull { it.contains(event.getX(index), event.getY(index)) }?.let {
                    touches[id] = Touch(it)
                    if (it.key.action == KeyAction.LANGUAGE) postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
                }
            }
            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until event.pointerCount) {
                    touches[event.getPointerId(i)]?.let { touch ->
                        if (!touch.cell.contains(event.getX(i), event.getY(i))) {
                            touch.consumed = true
                            if (touch.cell.key.action == KeyAction.LANGUAGE) removeCallbacks(longPress)
                        }
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                touches.remove(id)?.let { touch ->
                    if (touch.cell.key.action == KeyAction.LANGUAGE) removeCallbacks(longPress)
                    if (!touch.consumed && touch.cell.contains(event.getX(index), event.getY(index))) {
                        activate(touch.cell.key)
                        performClick()
                    }
                }
            }
            MotionEvent.ACTION_CANCEL -> cancelTouches()
        }
        invalidate()
        return true
    }
    private fun cancelTouches() {
        removeCallbacks(longPress)
        touches.clear()
    }
    override fun onDetachedFromWindow() {
        cancelTouches()
        super.onDetachedFromWindow()
    }
    override fun performClick(): Boolean {
        super.performClick()
        return true
    }
    private fun activate(key: KeySpec) {
        if (key.action != KeyAction.SHIFT) shiftTapAt = 0
        when (key.action) {
            KeyAction.TEXT -> {
                onKey(key.action, if (caps && !symbols) key.label.uppercase() else key.label)
                if (!symbols && !capsLocked) caps = false
            }
            KeyAction.SHIFT -> {
                val now = SystemClock.uptimeMillis()
                when {
                    capsLocked -> { capsLocked = false; caps = false; shiftTapAt = 0 }
                    shiftTapAt != 0L && now - shiftTapAt <= ViewConfiguration.getDoubleTapTimeout() -> {
                        capsLocked = true; caps = true; shiftTapAt = 0
                    }
                    else -> { caps = !caps; shiftTapAt = now }
                }
            }
            KeyAction.SYMBOLS -> { symbols = !symbols; cancelTouches(); rebuildCells() }
            KeyAction.LANGUAGE -> chineseMode = !chineseMode
            else -> onKey(key.action, key.label)
        }
    }
    private fun dp(value: Float) = value * resources.displayMetrics.density
}

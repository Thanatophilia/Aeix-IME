package org.aeix.ime

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration

/** One Canvas, with the same geometry used by painting and touch hit testing. */
class AeixKeyboardView(context: Context) : View(context) {
    internal var onKey: (KeyAction, String) -> Unit = { _, _ -> }
    internal var onDeleteRepeatingStopped: () -> Unit = {}
    internal var onKeyPreviewChanged: () -> Unit = {}
    private var caps = false
    private var capsLocked = false
    private var symbols = false
    private var chineseMode = false
    private var flypyMode = false
    private var showFlypyHints = true
    private var inputEnabled = true
    private var shiftTapAt = 0L
    private var enterLabel = "↵"
    private var cells = emptyList<KeyCell>()
    private var conflicts = KeyConflicts()
    private data class Touch(val cell: KeyCell, var consumed: Boolean = false)
    private val touches = mutableMapOf<Int, Touch>()
    private var previewPointerId: Int? = null
    private var repeatingDeletePointerId: Int? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF20242A.toInt()
        textAlign = Paint.Align.CENTER
        typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
    }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF66707E.toInt()
        textAlign = Paint.Align.RIGHT
        typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
    }
    private val previewFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFDFEFF.toInt()
        style = Paint.Style.FILL
    }
    private val previewOutlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFB7C2D0.toInt()
        style = Paint.Style.STROKE
        strokeWidth = dp(1f)
    }
    private val previewTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF20242A.toInt()
        textAlign = Paint.Align.CENTER
        typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
        textSize = dp(27f)
    }
    private val previewPath = Path()
    private val rect = RectF()
    private val previewRect = RectF()
    // Load once; draw vector paths at the key size without rasterising assets.
    private val shiftLowercaseIcon = requireNotNull(context.getDrawable(R.drawable.ic_key_shift))
    private val shiftUppercaseIcon = requireNotNull(context.getDrawable(R.drawable.ic_key_shift_filled))
    private val enterIcon = requireNotNull(context.getDrawable(R.drawable.ic_key_enter))
    private val languageIcon = requireNotNull(context.getDrawable(R.drawable.ic_key_language))
    private val longPress = Runnable {
        touches.values.firstOrNull { it.cell.key.action == KeyAction.LANGUAGE && !it.consumed }?.let {
            it.consumed = true
            onKey(KeyAction.LANGUAGE, "picker")
            invalidate()
        }
    }
    private val repeatDelete = object : Runnable {
        override fun run() {
            val pointerId = repeatingDeletePointerId ?: return
            val touch = touches[pointerId]
            if (touch == null || touch.consumed || touch.cell.key.action != KeyAction.DELETE) {
                repeatingDeletePointerId = null
                return
            }
            onKey(KeyAction.DELETE, "repeat")
            if (repeatingDeletePointerId == pointerId && touches[pointerId] === touch) {
                postDelayed(this, DELETE_REPEAT_INTERVAL_MS)
            }
        }
    }
    init {
        isFocusable = false
        contentDescription = "Aeix keyboard"
        setBackgroundColor(0xFFE5E9EF.toInt())
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        // InputAreaView assigns the remaining budget after measuring its header.
        setMeasuredDimension(
            resolveSize(resources.displayMetrics.widthPixels, widthMeasureSpec),
            resolveSize(0, heightMeasureSpec)
        )
    }
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        cancelTouches()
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
    fun setChineseMode(chinese: Boolean) {
        chineseMode = chinese
        invalidate()
    }
    internal fun setKeyHintMode(schema: String, flypyHintsEnabled: Boolean) {
        flypyMode = schema == InputModePrefs.FLYPY_SCHEMA
        showFlypyHints = flypyHintsEnabled
        invalidate()
    }
    internal fun secondaryHintForLetter(letter: String): String? {
        if (symbols) return null
        val key = cells.firstOrNull { it.key.action == KeyAction.TEXT && it.key.label == letter }?.key ?: return null
        return if (flypyMode && showFlypyHints) key.flypyHint else key.symbolHint
    }
    internal fun setInputEnabled(enabled: Boolean) {
        if (inputEnabled == enabled) return
        inputEnabled = enabled
        if (!enabled) cancelTouches()
    }
    private fun rebuildCells() {
        cells = KeyboardLayout.cells(width.toFloat(), height.toFloat(), symbols, KeyboardLayoutPrefs.current(context),
            KeyboardLayoutPrefs.loadContents(context))
        conflicts = KeyConflicts.find(cells.map { it.key })
    }
    internal fun reloadCustomLayout() {
        cancelTouches()
        rebuildCells()
        invalidate()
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
            textPaint.color = if (key.id in conflicts.text) 0xFFC62828.toInt() else 0xFF20242A.toInt()
            val icon = when (key.action) {
                KeyAction.SHIFT -> if (caps) shiftUppercaseIcon else shiftLowercaseIcon
                KeyAction.LANGUAGE -> languageIcon
                KeyAction.ENTER -> enterIcon.takeIf { enterLabel == "↵" }
                else -> null
            }
            if (icon != null) {
                drawIcon(canvas, icon, rect, key.action == KeyAction.SHIFT && capsLocked)
            } else {
                val label = when (key.action) {
                    KeyAction.TEXT -> if (caps && !symbols) key.label.uppercase() else key.label
                    KeyAction.SPACE -> if (chineseMode) "中文 · Aeix" else "English · Aeix"
                    KeyAction.SYMBOLS -> if (symbols) "ABC" else "?123"
                    KeyAction.ENTER -> enterLabel
                    else -> key.label
                }
                textPaint.textSize = minOf(dp(if (label.length > 2) 14f else 22f), rect.height() * .7f)
                val maxTextWidth = (rect.width() - dp(6f)).coerceAtLeast(1f)
                val textWidth = textPaint.measureText(label)
                if (textWidth > maxTextWidth) textPaint.textSize *= maxTextWidth / textWidth
                val mappingHint = !symbols && flypyMode && showFlypyHints
                val hint = if (key.action == KeyAction.TEXT) {
                    if (mappingHint) key.flypyHint else key.symbolHint
                } else null
                val centerY = rect.centerY() + if (hint != null) dp(3f) else 0f
                val baseline = centerY - (textPaint.ascent() + textPaint.descent()) / 2
                canvas.drawText(label, rect.centerX(), baseline, textPaint)
                if (hint != null) {
                    hintPaint.color = if (!mappingHint && key.id in conflicts.hint) 0xFFC62828.toInt() else 0xFF66707E.toInt()
                    hintPaint.textSize = minOf(dp(9f), rect.height() * .2f)
                    val maxHintWidth = (rect.width() - dp(7f)).coerceAtLeast(1f)
                    val hintWidth = hintPaint.measureText(hint)
                    if (hintWidth > maxHintWidth) hintPaint.textSize *= maxHintWidth / hintWidth
                    canvas.drawText(hint, rect.right - dp(3.5f), rect.top + dp(11f), hintPaint)
                }
            }
        }
    }
    internal val keyPreviewLabel: String?
        get() {
            val touch = previewPointerId?.let(touches::get) ?: return null
            if (touch.consumed || touch.cell.key.action != KeyAction.TEXT) return null
            return if (caps && !symbols) touch.cell.key.label.uppercase() else touch.cell.key.label
        }

    /** Drawn by InputAreaView after its children, so the first row can use the header above it. */
    internal fun drawKeyPreview(canvas: Canvas, topLimit: Float) {
        val touch = previewPointerId?.let(touches::get) ?: return
        val cell = touch.cell
        val label = keyPreviewLabel ?: return
        val bubbleHeight = minOf(dp(44f), height - topLimit - dp(9f))
        if (bubbleHeight <= 0f) return
        val tailHeight = dp(9f)
        val edge = dp(3f)
        val maxWidth = minOf(dp(64f), this.width.toFloat() - edge * 2)
        if (maxWidth <= 0f) return
        val width = (previewTextPaint.measureText(label) + dp(22f))
            .coerceIn(minOf(dp(44f), maxWidth), maxWidth)
        val centerX = (cell.left + cell.right) / 2f
        val bubbleCenterX = centerX.coerceIn(edge + width / 2f, this.width - edge - width / 2f)
        val tailTipY = cell.top + minOf(dp(12f), (cell.bottom - cell.top) * .25f)
        val top = maxOf(topLimit + edge, tailTipY - bubbleHeight - tailHeight)
        previewRect.set(bubbleCenterX - width / 2f, top, bubbleCenterX + width / 2f, top + bubbleHeight)

        val tailHalfWidth = dp(7f)
        // Only the bubble body moves away from an edge; its tail stays over the key.
        previewPath.reset()
        previewPath.moveTo(centerX - tailHalfWidth, previewRect.bottom - dp(2f))
        previewPath.lineTo(centerX, tailTipY)
        previewPath.lineTo(centerX + tailHalfWidth, previewRect.bottom - dp(2f))
        previewPath.close()
        canvas.drawPath(previewPath, previewFillPaint)
        canvas.drawPath(previewPath, previewOutlinePaint)
        canvas.drawRoundRect(previewRect, dp(8f), dp(8f), previewFillPaint)
        canvas.drawRoundRect(previewRect, dp(8f), dp(8f), previewOutlinePaint)

        val baseline = previewRect.centerY() - (previewTextPaint.ascent() + previewTextPaint.descent()) / 2f
        canvas.drawText(label, previewRect.centerX(), baseline, previewTextPaint)
    }
    private fun drawIcon(canvas: Canvas, icon: Drawable, bounds: RectF, locked: Boolean) {
        val size = minOf(dp(24f), bounds.width() * .7f, bounds.height() * .65f)
        val left = bounds.centerX() - size / 2f
        val top = bounds.centerY() - size / 2f
        icon.setBounds(left.toInt(), top.toInt(), (left + size).toInt(), (top + size).toInt())
        icon.draw(canvas)
        if (locked) {
            paint.color = textPaint.color
            val y = bounds.centerY() + size / 2f + dp(1.5f)
            canvas.drawRoundRect(bounds.centerX() - size * .2f, y, bounds.centerX() + size * .2f,
                y + dp(2f), dp(1f), dp(1f), paint)
        }
    }
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!inputEnabled) {
            if (event.actionMasked == MotionEvent.ACTION_CANCEL) cancelTouches()
            return true
        }
        val index = event.actionIndex
        val id = event.getPointerId(index)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                if (event.actionMasked == MotionEvent.ACTION_DOWN) cancelTouches()
                cells.firstOrNull { it.contains(event.getX(index), event.getY(index)) }?.let {
                    val touch = Touch(it)
                    touches[id] = touch
                    if (it.key.action == KeyAction.TEXT) previewPointerId = id
                    when (it.key.action) {
                        KeyAction.LANGUAGE -> postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
                        KeyAction.DELETE -> {
                            // Delete once immediately; the long-press delay applies to repeats.
                            if (repeatingDeletePointerId == null) {
                                repeatingDeletePointerId = id
                                postDelayed(repeatDelete, ViewConfiguration.getLongPressTimeout().toLong())
                            }
                            activate(it.key, event.eventTime)
                        }
                        else -> Unit
                    }
                }
            }
            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until event.pointerCount) {
                    touches[event.getPointerId(i)]?.let { touch ->
                        if (!touch.cell.contains(event.getX(i), event.getY(i))) {
                            touch.consumed = true
                            if (previewPointerId == event.getPointerId(i)) previewPointerId = null
                            when (touch.cell.key.action) {
                                KeyAction.LANGUAGE -> removeCallbacks(longPress)
                                KeyAction.DELETE -> if (repeatingDeletePointerId == event.getPointerId(i)) {
                                    stopRepeatingDelete()
                                }
                                else -> Unit
                            }
                        }
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                if (previewPointerId == id) previewPointerId = null
                touches.remove(id)?.let { touch ->
                    if (touch.cell.key.action == KeyAction.LANGUAGE) removeCallbacks(longPress)
                    if (touch.cell.key.action == KeyAction.DELETE && repeatingDeletePointerId == id) {
                        stopRepeatingDelete()
                    }
                    if (!touch.consumed && touch.cell.contains(event.getX(index), event.getY(index))) {
                        if (touch.cell.key.action != KeyAction.DELETE) activate(touch.cell.key, event.eventTime)
                        performClick()
                    }
                }
            }
            MotionEvent.ACTION_CANCEL -> cancelTouches()
        }
        invalidate()
        onKeyPreviewChanged()
        return true
    }
    private fun stopRepeatingDelete() {
        removeCallbacks(repeatDelete)
        repeatingDeletePointerId = null
        onDeleteRepeatingStopped()
    }
    private fun cancelTouches() {
        removeCallbacks(longPress)
        stopRepeatingDelete()
        touches.clear()
        previewPointerId = null
        onKeyPreviewChanged()
    }
    override fun onCancelPendingInputEvents() {
        super.onCancelPendingInputEvents()
        cancelTouches()
        invalidate()
    }
    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility != VISIBLE) cancelTouches()
    }
    override fun onDetachedFromWindow() {
        cancelTouches()
        super.onDetachedFromWindow()
    }
    override fun performClick(): Boolean {
        super.performClick()
        return true
    }
    private fun activate(key: KeySpec, eventTime: Long) {
        if (key.action != KeyAction.SHIFT) shiftTapAt = 0
        when (key.action) {
            KeyAction.TEXT -> {
                onKey(key.action, if (caps && !symbols) key.label.uppercase() else key.label)
                if (!symbols && !capsLocked) caps = false
            }
            KeyAction.SHIFT -> {
                // Use touch timestamps so a busy UI thread cannot turn a physical
                // double tap into two unrelated Shift presses.
                val now = eventTime
                when {
                    capsLocked -> { capsLocked = false; caps = false; shiftTapAt = 0 }
                    shiftTapAt != 0L && now - shiftTapAt <= ViewConfiguration.getDoubleTapTimeout() -> {
                        capsLocked = true; caps = true; shiftTapAt = 0
                    }
                    else -> { caps = !caps; shiftTapAt = now }
                }
            }
            KeyAction.SYMBOLS -> { symbols = !symbols; cancelTouches(); rebuildCells(); onKey(key.action, key.label) }
            KeyAction.LANGUAGE -> onKey(key.action, "toggle")
            else -> onKey(key.action, key.label)
        }
    }
    private fun dp(value: Float) = value * resources.displayMetrics.density

    private companion object {
        const val DELETE_REPEAT_INTERVAL_MS = 60L
    }
}

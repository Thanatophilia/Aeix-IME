package org.aeix.ime

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeProvider

/** One Canvas, with the same geometry used by painting and touch hit testing. */
class AeixKeyboardView(context: Context) : View(context) {
    internal var onKey: (KeyAction, String) -> Unit = { _, _ -> }
    internal var onCandidate: (RimeState, Int) -> Unit = { _, _ -> }
    internal var onDeleteRepeatingStopped: () -> Unit = {}
    private var caps = false
    private var capsLocked = false
    private var symbols = false
    private var chineseMode = false
    private var shiftTapAt = 0L
    private var enterLabel = "↵"
    private var cells = emptyList<KeyCell>()
    private var candidatePage: RimeState? = null
    private val candidateAccessibilityProvider = object : AccessibilityNodeProvider() {
        override fun createAccessibilityNodeInfo(virtualViewId: Int): AccessibilityNodeInfo? {
            val state = candidatePage ?: return null
            if (virtualViewId == AccessibilityNodeProvider.HOST_VIEW_ID) {
                return AccessibilityNodeInfo.obtain(this@AeixKeyboardView).also { host ->
                    onInitializeAccessibilityNodeInfo(host)
                }
            }
            val candidate = state.candidates.getOrNull(virtualViewId) ?: return null
            val landscape = resources.configuration.orientation ==
                android.content.res.Configuration.ORIENTATION_LANDSCAPE
            val cell = KeyboardLayout.candidateCells(width.toFloat(), height.toFloat(), state.candidates, landscape)
                .getOrNull(virtualViewId) ?: return null
            return AccessibilityNodeInfo.obtain().apply {
                setSource(this@AeixKeyboardView, virtualViewId)
                setParent(this@AeixKeyboardView)
                packageName = context.packageName
                className = android.widget.Button::class.java.name
                text = candidate
                contentDescription = "候选 ${virtualViewId + 1} $candidate"
                isClickable = true
                isFocusable = true
                isEnabled = true
                isVisibleToUser = this@AeixKeyboardView.isShown
                setBoundsInParent(Rect(cell.left.toInt(), cell.top.toInt(), cell.right.toInt(), cell.bottom.toInt()))
                addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK)
            }
        }

        override fun findAccessibilityNodeInfosByText(text: String, virtualViewId: Int): List<AccessibilityNodeInfo> {
            val state = candidatePage ?: return emptyList()
            return state.candidates.indices.mapNotNull { index ->
                createAccessibilityNodeInfo(index)?.takeIf {
                    it.text?.toString()?.contains(text, ignoreCase = true) == true ||
                        it.contentDescription?.toString()?.contains(text, ignoreCase = true) == true
                }
            }
        }

        override fun performAction(virtualViewId: Int, action: Int, arguments: android.os.Bundle?): Boolean {
            if (action != AccessibilityNodeInfo.ACTION_CLICK) return false
            val state = candidatePage ?: return false
            if (state.candidates.getOrNull(virtualViewId) == null) return false
            onCandidate(state, virtualViewId)
            return true
        }
    }
    private sealed interface TouchTarget {
        data class Key(val cell: KeyCell) : TouchTarget
        data class Candidate(val cell: CandidateCell) : TouchTarget
    }
    private data class Touch(val target: TouchTarget, var consumed: Boolean = false)
    private val touches = mutableMapOf<Int, Touch>()
    private var repeatingDeletePointerId: Int? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF20242A.toInt()
        textAlign = Paint.Align.CENTER
        typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
    }
    private val rect = RectF()
    // Load once; draw vector paths at the key size without rasterising assets.
    private val shiftLowercaseIcon = requireNotNull(context.getDrawable(R.drawable.ic_key_shift))
    private val shiftUppercaseIcon = requireNotNull(context.getDrawable(R.drawable.ic_key_shift_filled))
    private val enterIcon = requireNotNull(context.getDrawable(R.drawable.ic_key_enter))
    private val languageIcon = requireNotNull(context.getDrawable(R.drawable.ic_key_language))
    private val longPress = Runnable {
        touches.values.firstOrNull {
            (it.target as? TouchTarget.Key)?.cell?.key?.action == KeyAction.LANGUAGE && !it.consumed
        }?.let {
            it.consumed = true
            onKey(KeyAction.LANGUAGE, "picker")
            invalidate()
        }
    }
    private val repeatDelete = object : Runnable {
        override fun run() {
            val pointerId = repeatingDeletePointerId ?: return
            val touch = touches[pointerId]
            val key = (touch?.target as? TouchTarget.Key)?.cell?.key
            if (touch == null || touch.consumed || key?.action != KeyAction.DELETE) {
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
    internal fun setCandidatePage(state: RimeState?) {
        val page = state?.takeIf { it.candidates.isNotEmpty() }
        if (candidatePage === page) return
        cancelTouches()
        candidatePage = page
        contentDescription = if (page == null) "Aeix keyboard" else "Aeix candidate page"
        invalidate()
        sendAccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)
    }
    override fun getAccessibilityNodeProvider(): AccessibilityNodeProvider? =
        candidateAccessibilityProvider.takeIf { candidatePage != null }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        candidatePage?.candidates?.indices?.forEach { info.addChild(this, it) }
    }
    private fun rebuildCells() {
        cells = KeyboardLayout.cells(width.toFloat(), height.toFloat(), symbols)
    }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        candidatePage?.let { drawCandidatePage(canvas, it); return }
        val gap = dp(2.5f)
        cells.forEach { cell ->
            val key = cell.key
            val pressed = touches.values.any {
                (it.target as? TouchTarget.Key)?.cell == cell && !it.consumed
            }
            textPaint.color = 0xFF20242A.toInt()
            val activeShift = key.action == KeyAction.SHIFT && caps
            paint.color = when {
                pressed -> 0xFFB7C9E2.toInt()
                activeShift || key.action == KeyAction.ENTER -> 0xFFC5DAF5.toInt()
                key.action == KeyAction.TEXT || key.action == KeyAction.SPACE -> 0xFFFFFFFF.toInt()
                else -> 0xFFCCD3DD.toInt()
            }
            rect.set(cell.left + gap, cell.top + gap, cell.right - gap, cell.bottom - gap)
            canvas.drawRoundRect(rect, dp(7f), dp(7f), paint)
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
                val baseline = rect.centerY() - (textPaint.ascent() + textPaint.descent()) / 2
                canvas.drawText(label, rect.centerX(), baseline, textPaint)
            }
        }
    }
    private fun drawCandidatePage(canvas: Canvas, state: RimeState) {
        val landscape = resources.configuration.orientation ==
            android.content.res.Configuration.ORIENTATION_LANDSCAPE
        val gap = dp(2.5f)
        KeyboardLayout.candidateCells(width.toFloat(), height.toFloat(), state.candidates, landscape).forEach { cell ->
            val pressed = touches.values.any {
                (it.target as? TouchTarget.Candidate)?.cell == cell && !it.consumed
            }
            rect.set(cell.left + gap, cell.top + gap, cell.right - gap, cell.bottom - gap)
            paint.color = when {
                pressed -> 0xFFB7C9E2.toInt()
                cell.index == 0 -> 0xFFDCE8F7.toInt()
                else -> 0xFFFFFFFF.toInt()
            }
            canvas.drawRoundRect(rect, dp(7f), dp(7f), paint)
            textPaint.color = if (cell.index == 0) 0xFF24578C.toInt() else 0xFF20242A.toInt()
            textPaint.textSize = minOf(dp(22f), rect.height() * .58f)
            val maxTextWidth = (rect.width() - dp(12f)).coerceAtLeast(1f)
            val textWidth = textPaint.measureText(cell.text)
            if (textWidth > maxTextWidth) textPaint.textSize *= maxTextWidth / textWidth
            val baseline = rect.centerY() - (textPaint.ascent() + textPaint.descent()) / 2
            canvas.drawText(cell.text, rect.centerX(), baseline, textPaint)
        }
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
        val index = event.actionIndex
        val id = event.getPointerId(index)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                if (event.actionMasked == MotionEvent.ACTION_DOWN) cancelTouches()
                val target = candidatePage?.let { state ->
                    val landscape = resources.configuration.orientation ==
                        android.content.res.Configuration.ORIENTATION_LANDSCAPE
                    KeyboardLayout.candidateCells(width.toFloat(), height.toFloat(), state.candidates, landscape)
                        .firstOrNull { it.contains(event.getX(index), event.getY(index)) }
                        ?.let { TouchTarget.Candidate(it) }
                } ?: cells.firstOrNull { it.contains(event.getX(index), event.getY(index)) }
                    ?.let(TouchTarget::Key)
                target?.let { target ->
                    val touch = Touch(target)
                    touches[id] = touch
                    val key = (target as? TouchTarget.Key)?.cell?.key
                    when (key?.action) {
                        KeyAction.LANGUAGE -> postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
                        KeyAction.DELETE -> {
                            // Delete once immediately; the long-press delay applies to repeats.
                            if (repeatingDeletePointerId == null) {
                                repeatingDeletePointerId = id
                                postDelayed(repeatDelete, ViewConfiguration.getLongPressTimeout().toLong())
                            }
                            activate(key, event.eventTime)
                        }
                        else -> Unit
                    }
                }
            }
            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until event.pointerCount) {
                    touches[event.getPointerId(i)]?.let { touch ->
                        val contains = when (val target = touch.target) {
                            is TouchTarget.Key -> target.cell.contains(event.getX(i), event.getY(i))
                            is TouchTarget.Candidate -> target.cell.contains(event.getX(i), event.getY(i))
                        }
                        if (!contains) {
                            touch.consumed = true
                            when ((touch.target as? TouchTarget.Key)?.cell?.key?.action) {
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
                touches.remove(id)?.let { touch ->
                    val key = (touch.target as? TouchTarget.Key)?.cell?.key
                    if (key?.action == KeyAction.LANGUAGE) removeCallbacks(longPress)
                    if (key?.action == KeyAction.DELETE && repeatingDeletePointerId == id) {
                        stopRepeatingDelete()
                    }
                    val contains = when (val target = touch.target) {
                        is TouchTarget.Key -> target.cell.contains(event.getX(index), event.getY(index))
                        is TouchTarget.Candidate -> target.cell.contains(event.getX(index), event.getY(index))
                    }
                    if (!touch.consumed && contains) {
                        when (val target = touch.target) {
                            is TouchTarget.Key -> if (target.cell.key.action != KeyAction.DELETE)
                                activate(target.cell.key, event.eventTime)
                            is TouchTarget.Candidate -> candidatePage?.let { onCandidate(it, target.cell.index) }
                        }
                        performClick()
                    }
                }
            }
            MotionEvent.ACTION_CANCEL -> cancelTouches()
        }
        invalidate()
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

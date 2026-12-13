package org.aeix.ime

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.text.InputType
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration

/** One Canvas, with the same geometry used by painting and touch hit testing. */
class AeixKeyboardView(context: Context) : View(context) {
    internal var onKey: (KeyAction, String) -> Unit = { _, _ -> }
    internal var onAlternateText: (String) -> Unit = {}
    internal var onAlternateSelectionAt: ((Float) -> Int?)? = null
    internal var onDeleteRepeatingStopped: () -> Unit = {}
    internal var onKeyPreviewChanged: () -> Unit = {}
    private var caps = false
    private var capsLocked = false
    private var page = KeyboardPage.LETTERS
    private var symbolCategory = KeyboardPagePrefs.category(context)
    private var symbolOffset = KeyboardPagePrefs.symbolOffset(context, symbolCategory)
    private var numberSymbolIndex = 0
    private var inputType = InputType.TYPE_CLASS_TEXT
    private var chineseMode = false
    private var flypyMode = false
    private var showFlypyHints = true
    private var inputEnabled = true
    private var shiftTapAt = 0L
    private var enterLabel = "↵"
    private var cells = emptyList<KeyCell>()
    private var conflicts = KeyConflicts()
    private data class Touch(val cell: KeyCell, var consumed: Boolean = false,
        var pageGestureConsumed: Boolean = false,
        var pageGestureAxis: Int = 0,
        var alternateShown: Boolean = false, var alternateOptions: List<String> = emptyList(),
        var alternateIndex: Int = 0, var alternateAnchorIndex: Int = 0,
        var lastX: Float = 0f, var lastY: Float = 0f,
        var gestureX: Float = 0f, var gestureY: Float = 0f,
        var alternateTouchOffsetX: Float = 0f,
        var alternateCallback: Runnable? = null)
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
    private val rect = RectF()
    // Load once; draw vector paths at the key size without rasterising assets.
    private val shiftLowercaseIcon = requireNotNull(context.getDrawable(R.drawable.ic_key_shift))
    private val shiftUppercaseIcon = requireNotNull(context.getDrawable(R.drawable.ic_key_shift_filled))
    private val enterIcon = requireNotNull(context.getDrawable(R.drawable.ic_key_enter))
    private val sendIcon = requireNotNull(context.getDrawable(R.drawable.ic_key_send))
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
        setBackgroundColor(AeixUi.KEYBOARD)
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
    fun resetForEditor(actionLabel: String, editorInputType: Int = InputType.TYPE_CLASS_TEXT) {
        cancelTouches()
        caps = false
        capsLocked = false
        inputType = editorInputType
        page = KeyboardLayout.pageForInputType(editorInputType)
        symbolCategory = KeyboardPagePrefs.category(context)
        symbolOffset = KeyboardPagePrefs.symbolOffset(context, symbolCategory)
        numberSymbolIndex = defaultNumberSymbolIndex(editorInputType, page)
        if (page != KeyboardPage.LETTERS) KeyboardPagePrefs.rememberPage(context, page)
        shiftTapAt = 0
        enterLabel = actionLabel
        rebuildCells()
        invalidate()
    }
    internal fun setEditorInputType(editorInputType: Int, resetPage: Boolean = true) {
        val nextPage = KeyboardLayout.pageForInputType(editorInputType)
        if (inputType == editorInputType && (!resetPage || page == nextPage)) return
        cancelTouches()
        inputType = editorInputType
        page = nextPage
        numberSymbolIndex = defaultNumberSymbolIndex(editorInputType, page)
        if (nextPage != KeyboardPage.LETTERS) KeyboardPagePrefs.rememberPage(context, nextPage)
        rebuildCells()
        invalidate()
    }
    fun setChineseMode(chinese: Boolean) {
        if (chineseMode == chinese) return
        cancelTouches()
        chineseMode = chinese
        invalidate()
    }
    internal fun setKeyHintMode(schema: String, flypyHintsEnabled: Boolean) {
        flypyMode = schema == InputModePrefs.FLYPY_SCHEMA
        showFlypyHints = flypyHintsEnabled
        invalidate()
    }
    internal fun secondaryHintForLetter(letter: String): String? {
        if (page != KeyboardPage.LETTERS) return null
        val key = cells.firstOrNull { it.key.action == KeyAction.TEXT && it.key.label == letter }?.key ?: return null
        return if (flypyMode && showFlypyHints) key.flypyHint else key.symbolHint
    }
    internal fun currentPage() = page
    internal fun currentSymbolCategory() = symbolCategory
    internal fun currentSymbolOffset() = symbolOffset
    private fun defaultNumberSymbolIndex(editorInputType: Int, targetPage: KeyboardPage): Int {
        val symbol = when {
            targetPage == KeyboardPage.PHONE -> "*"
            editorInputType and InputType.TYPE_MASK_CLASS == InputType.TYPE_CLASS_DATETIME &&
                editorInputType and InputType.TYPE_MASK_VARIATION == InputType.TYPE_DATETIME_VARIATION_DATE -> "/"
            editorInputType and InputType.TYPE_MASK_CLASS == InputType.TYPE_CLASS_DATETIME &&
                editorInputType and InputType.TYPE_MASK_VARIATION == InputType.TYPE_DATETIME_VARIATION_TIME -> ":"
            else -> "-"
        }
        return KeyboardLayout.numberSymbols.indexOf(symbol).coerceAtLeast(0)
    }
    internal fun setInputEnabled(enabled: Boolean) {
        if (inputEnabled == enabled) return
        inputEnabled = enabled
        if (!enabled) cancelTouches()
    }
    private fun rebuildCells() {
        cells = KeyboardLayout.cells(width.toFloat(), height.toFloat(), page, KeyboardLayoutPrefs.current(context),
            KeyboardLayoutPrefs.loadContents(context), inputType, symbolCategory, symbolOffset,
            KeyboardLayout.numberSymbols[numberSymbolIndex.coerceIn(KeyboardLayout.numberSymbols.indices)])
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
            val activeCategory = key.action == KeyAction.SYMBOL_CATEGORY &&
                key.id == "symbol-category:$symbolCategory"
            paint.color = when {
                pressed -> 0xFFB7C9E2.toInt()
                activeCategory -> AeixUi.ACCENT_SURFACE
                activeShift || key.action == KeyAction.ENTER -> 0xFFC5DAF5.toInt()
                key.action in setOf(KeyAction.TEXT, KeyAction.SPACE, KeyAction.LITERAL, KeyAction.NUMBER_SYMBOL) -> 0xFFFFFFFF.toInt()
                else -> 0xFFCCD3DD.toInt()
            }
            rect.set(cell.left + gap, cell.top + gap, cell.right - gap, cell.bottom - gap)
            canvas.drawRoundRect(rect, dp(7f), dp(7f), paint)
            textPaint.color = if (key.id in conflicts.text) 0xFFC62828.toInt() else 0xFF20242A.toInt()
            val icon = when (key.action) {
                KeyAction.SHIFT -> if (caps) shiftUppercaseIcon else shiftLowercaseIcon
                KeyAction.LANGUAGE -> languageIcon
                KeyAction.ENTER -> when (enterLabel) {
                    "↵" -> enterIcon
                    "发送" -> sendIcon
                    else -> null
                }
                else -> null
            }
            if (icon != null) {
                drawIcon(canvas, icon, rect, key.action == KeyAction.SHIFT && capsLocked)
            } else {
                val label = when (key.action) {
                    KeyAction.TEXT -> if (caps && page == KeyboardPage.LETTERS) key.label.uppercase() else key.label
                    KeyAction.SPACE -> if (chineseMode) "中文" else "English"
                    KeyAction.ALPHABET -> key.label
                    KeyAction.ENTER -> enterLabel
                    else -> key.label
                }
                textPaint.color = if (activeCategory) AeixUi.ACCENT else textPaint.color
                textPaint.textSize = minOf(dp(if (label.length > 2 || '\n' in label) 14f else 22f), rect.height() * .7f)
                val maxTextWidth = (rect.width() - dp(6f)).coerceAtLeast(1f)
                val lines = label.split('\n')
                val textWidth = lines.maxOfOrNull { textPaint.measureText(it) } ?: 0f
                if (textWidth > maxTextWidth) textPaint.textSize *= maxTextWidth / textWidth
                val mappingHint = page == KeyboardPage.LETTERS && flypyMode && showFlypyHints
                val hint = if (key.action == KeyAction.TEXT) {
                    if (mappingHint) key.flypyHint else key.symbolHint
                } else null
                val centerY = rect.centerY() + if (hint != null) dp(3f) else 0f
                val baseline = centerY - (textPaint.ascent() + textPaint.descent()) / 2
                if (key.action == KeyAction.NUMBER_SYMBOL) {
                    textPaint.textSize = minOf(dp(22f), rect.width() * .58f)
                    canvas.drawText("↑", rect.centerX(), rect.top + dp(23f), textPaint)
                    canvas.drawText(label, rect.centerX(), centerY - (textPaint.ascent() + textPaint.descent()) / 2, textPaint)
                    canvas.drawText("↓", rect.centerX(), rect.bottom - dp(8f), textPaint)
                } else if (lines.size > 1) {
                    val lineHeight = textPaint.descent() - textPaint.ascent()
                    lines.forEachIndexed { index, line ->
                        canvas.drawText(line, rect.centerX(), baseline + (index - (lines.size - 1) / 2f) * lineHeight, textPaint)
                    }
                } else canvas.drawText(label, rect.centerX(), baseline, textPaint)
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
            if (touch.alternateShown) return touch.alternateOptions.getOrNull(touch.alternateIndex)
            return if (caps && page == KeyboardPage.LETTERS) touch.cell.key.label.uppercase() else touch.cell.key.label
        }

    internal fun keyPreviewAnchor(): KeyPreviewAnchor? {
        val touch = previewPointerId?.let(touches::get) ?: return null
        val cell = touch.cell
        val label = keyPreviewLabel ?: return null
        val centerX = (cell.left + cell.right) / 2f
        val tailTipY = cell.top + minOf(dp(12f), (cell.bottom - cell.top) * .25f)
        // Reserve the final menu window on down; only the Canvas body expands on long press.
        return KeyPreviewAnchor(label, centerX, tailTipY, touch.alternateOptions, touch.alternateIndex,
            touch.alternateAnchorIndex, touch.alternateShown)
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
                    val touch = Touch(it, lastX = event.getX(index), lastY = event.getY(index),
                        gestureX = event.getX(index), gestureY = event.getY(index))
                    touches[id] = touch
                    if (it.key.action == KeyAction.TEXT &&
                        (page == KeyboardPage.LETTERS || it.key.longPressOptions != null)) {
                        previewPointerId = id
                        touch.alternateOptions = it.key.longPressChoices(chineseMode)
                        val preferredIndex = it.key.symbolHint?.let(touch.alternateOptions::indexOf) ?: -1
                        touch.alternateIndex = preferredIndex.takeIf { optionIndex -> optionIndex >= 0 } ?: 0
                        touch.alternateAnchorIndex = touch.alternateIndex
                    }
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
                        touch.lastX = event.getX(i)
                        touch.lastY = event.getY(i)
                        if (handlePageSwipe(touch, event.getX(i), event.getY(i))) return@let
                        if (touch.alternateShown && touch.alternateOptions.size > 1) {
                            val selected = onAlternateSelectionAt?.invoke(touch.lastX - touch.alternateTouchOffsetX)
                            if (selected != null && selected != touch.alternateIndex) {
                                touch.alternateIndex = selected
                                invalidate()
                                onKeyPreviewChanged()
                            }
                        } else if (!touch.cell.contains(event.getX(i), event.getY(i))) {
                            touch.consumed = true
                            if (previewPointerId == event.getPointerId(i)) previewPointerId = null
                            touch.alternateCallback?.let(::removeCallbacks)
                            touch.alternateCallback = null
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
                    touch.alternateCallback?.let(::removeCallbacks)
                    if (touch.cell.key.action == KeyAction.LANGUAGE) removeCallbacks(longPress)
                    if (touch.cell.key.action == KeyAction.DELETE && repeatingDeletePointerId == id) {
                        stopRepeatingDelete()
                    }
                    val insideKey = touch.cell.contains(event.getX(index), event.getY(index))
                    if (!touch.consumed && (insideKey || touch.alternateShown && touch.alternateOptions.size > 1)) {
                        if (touch.cell.key.action == KeyAction.TEXT && touch.alternateShown) {
                            shiftTapAt = 0
                            touch.alternateOptions.getOrNull(touch.alternateIndex)?.let { text ->
                                onAlternateText(text)
                                if (page == KeyboardPage.LETTERS && !capsLocked && text.any { it.isLetter() }) caps = false
                            }
                        } else if (insideKey && touch.cell.key.action != KeyAction.DELETE) {
                            activate(touch.cell.key, event.eventTime)
                        }
                        performClick()
                    }
                }
            }
            MotionEvent.ACTION_CANCEL -> cancelTouches()
        }
        invalidate()
        onKeyPreviewChanged()
        if (event.actionMasked == MotionEvent.ACTION_DOWN || event.actionMasked == MotionEvent.ACTION_POINTER_DOWN) {
            touches[id]?.takeIf { !it.consumed && it.cell.key.action == KeyAction.TEXT &&
                it.alternateOptions.isNotEmpty() }?.let { touch ->
                val callback = Runnable {
                    if (touches[id] === touch && !touch.consumed) {
                        touch.alternateTouchOffsetX = touch.lastX - (touch.cell.left + touch.cell.right) / 2f
                        touch.alternateShown = true
                        touch.alternateAnchorIndex = touch.alternateIndex
                        touch.alternateCallback = null
                        invalidate()
                        onKeyPreviewChanged()
                    }
                }
                touch.alternateCallback = callback
                postDelayed(callback, ViewConfiguration.getLongPressTimeout().toLong())
            }
        }
        return true
    }
    private fun stopRepeatingDelete() {
        removeCallbacks(repeatDelete)
        repeatingDeletePointerId = null
        onDeleteRepeatingStopped()
    }

    private fun handlePageSwipe(touch: Touch, x: Float, y: Float): Boolean {
        val key = touch.cell.key
        if (touch.consumed && !touch.pageGestureConsumed) return true
        val threshold = maxOf(dp(12f), ViewConfiguration.get(context).scaledTouchSlop * 1.25f)
        if (key.action == KeyAction.NUMBER_SYMBOL) {
            val delta = touch.gestureY - y
            if (!touch.pageGestureConsumed && kotlin.math.abs(delta) > threshold) {
                val step = if (delta > 0f) 1 else -1
                numberSymbolIndex = (numberSymbolIndex + step).mod(KeyboardLayout.numberSymbols.size)
                touch.consumed = true
                touch.pageGestureConsumed = true
                touch.pageGestureAxis = 1
                rebuildCells()
                invalidate()
                return true
            }
            return true
        }
        if (page != KeyboardPage.SYMBOLS || key.action !in setOf(KeyAction.TEXT, KeyAction.SYMBOL_CATEGORY)) return false
        val dx = x - touch.gestureX
        val dy = y - touch.gestureY
        if (touch.pageGestureAxis != 1 && kotlin.math.abs(dx) > threshold && kotlin.math.abs(dx) > kotlin.math.abs(dy) * 1.3f) {
            val direction = if (dx < 0f) 1 else -1
            val next = (symbolCategory + direction).mod(KeyboardLayout.symbolGroups.size)
            touch.consumed = true
            touch.pageGestureConsumed = true
            touch.pageGestureAxis = 2
            selectSymbolCategory(next, key.label)
            return true
        }
        if (touch.pageGestureAxis == 0 && kotlin.math.abs(dy) > threshold && kotlin.math.abs(dy) > kotlin.math.abs(dx) * 1.3f) {
            val maxOffset = ((KeyboardLayout.symbolGroups[symbolCategory].size - 19).coerceAtLeast(0) + 9) / 10 * 10
            if (maxOffset == 0) {
                touch.consumed = true
                touch.pageGestureConsumed = true
                touch.pageGestureAxis = 1
                return true
            }
            val direction = if (dy < 0f) 1 else -1
            symbolOffset = (symbolOffset + direction * 10).coerceIn(0, maxOffset)
            touch.consumed = true
            touch.pageGestureConsumed = true
            touch.pageGestureAxis = 1
            touch.gestureY = y
            KeyboardPagePrefs.rememberSymbolOffset(context, symbolCategory, symbolOffset)
            rebuildCells()
            invalidate()
            return true
        }
        // Keep tracking a browse gesture after leaving the original symbol cell.
        return true
    }

    private fun selectSymbolCategory(category: Int, selectedLabel: String = "") {
        val next = category.mod(KeyboardLayout.symbolCategories.size)
        symbolCategory = next
        symbolOffset = KeyboardPagePrefs.symbolOffset(context, symbolCategory)
        KeyboardPagePrefs.rememberCategory(context, symbolCategory)
        changePage(KeyboardPage.SYMBOLS, selectedLabel)
    }

    private fun changePage(next: KeyboardPage, actionLabel: String = "") {
        page = next
        if (next != KeyboardPage.LETTERS) KeyboardPagePrefs.rememberPage(context, next)
        if (next == KeyboardPage.SYMBOLS) {
            symbolOffset = KeyboardPagePrefs.symbolOffset(context, symbolCategory)
        }
        cancelTouches()
        rebuildCells()
        invalidate()
        onKey(KeyAction.SYMBOLS, actionLabel)
    }
    private fun cancelTouches() {
        removeCallbacks(longPress)
        touches.values.forEach { it.alternateCallback?.let(::removeCallbacks) }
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
                val text = if (caps && page == KeyboardPage.LETTERS) key.label.uppercase() else key.label
                onKey(if (page == KeyboardPage.LETTERS) KeyAction.TEXT else KeyAction.LITERAL, text)
                if (page == KeyboardPage.LETTERS && !capsLocked) caps = false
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
            KeyAction.SYMBOLS -> {
                val nextPage = when (page) {
                    KeyboardPage.LETTERS -> KeyboardPagePrefs.lastPage(context)
                    KeyboardPage.SYMBOLS -> KeyboardPage.NUMERIC
                    KeyboardPage.SYMBOLS_MORE -> KeyboardPage.NUMERIC
                    KeyboardPage.NUMERIC, KeyboardPage.PHONE -> KeyboardPage.SYMBOLS
                }
                changePage(nextPage, key.label)
            }
            KeyAction.ALPHABET -> {
                if (page != KeyboardPage.LETTERS) KeyboardPagePrefs.rememberPage(context, page)
                page = KeyboardPage.LETTERS
                cancelTouches()
                rebuildCells()
                onKey(key.action, key.label)
            }
            KeyAction.SYMBOL_CATEGORY -> {
                val category = key.id.substringAfterLast(':').toIntOrNull() ?: return
                if (category != symbolCategory) selectSymbolCategory(category, key.label)
            }
            KeyAction.LITERAL -> onKey(key.action, key.outputText ?: key.label)
            KeyAction.NUMBER_SYMBOL -> onKey(KeyAction.LITERAL,
                KeyboardLayout.numberSymbols[numberSymbolIndex.coerceIn(KeyboardLayout.numberSymbols.indices)])
            KeyAction.LANGUAGE -> onKey(key.action, "toggle")
            else -> onKey(key.action, key.label)
        }
    }
    private fun dp(value: Float) = value * resources.displayMetrics.density

    private companion object {
        const val DELETE_REPEAT_INTERVAL_MS = 60L
    }
}

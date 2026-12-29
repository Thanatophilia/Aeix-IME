package org.aeix.ime

import android.content.Context
import android.graphics.Canvas
import android.graphics.Path
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.widget.OverScroller
import android.view.VelocityTracker
import android.graphics.drawable.Drawable
import android.media.AudioManager
import android.os.SystemClock
import android.text.InputType
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat

/** One Canvas, with the same geometry used by painting and touch hit testing. */
class AeixKeyboardView(context: Context) : View(context) {
    internal var onKey: (KeyAction, String) -> Unit = { _, _ -> }
    internal var onSpaceDrag: (Int) -> Unit = {}
    internal var onDeleteDrag: (Int) -> Unit = {}
    internal var onDeleteDragFinished: (Boolean) -> Unit = {}
    private val feedbackPrefs = KeyFeedbackPrefs(context)
    private val audio = context.applicationContext.getSystemService(AudioManager::class.java)
    internal var keyFeedback = KeyFeedback.forView(this) { effect, volume -> audio?.playSoundEffect(effect, volume) }
    private val cursorStep = maxOf(dp(14f), ViewConfiguration.get(context).scaledTouchSlop * 1.25f)
    internal var onAlternateText: (String) -> Unit = {}
    internal var onAlternateSelectionAt: ((Float) -> Int?)? = null
    internal var onDeleteRepeatingStopped: () -> Unit = {}
    internal var onKeyPreviewChanged: () -> Unit = {}
    internal var onDisplayPageChanged: (KeyboardPage, Int) -> Unit = { _, _ -> }
    private var caps = false
    private var capsLocked = false
    private var page = KeyboardPage.LETTERS
    private var recentSymbols = KeyboardPagePrefs.recentSymbols(context)
    private var symbolCategory = KeyboardPagePrefs.category(context)
    private var symbolPageOffset = KeyboardPagePrefs.symbolOffset(context, symbolCategory)
    private var numberSymbolOffset: Float? = null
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
        var releasedAt: Long? = null,
        var spaceDrag: SpaceDrag? = null,
        var deleteDrag: DeleteDrag? = null,
        var deleteRepeated: Boolean = false,
        var pageGestureConsumed: Boolean = false,
        var pageGestureKind: PageGesture = PageGesture.NONE,
        var gestureStartScroll: Float = 0f,
        var alternateShown: Boolean = false, var alternateOptions: List<String> = emptyList(),
        var alternateIndex: Int = 0, var alternateAnchorIndex: Int = 0,
        var lastX: Float = 0f, var lastY: Float = 0f,
        var gestureX: Float = 0f, var gestureY: Float = 0f,
        var alternateTouchOffsetX: Float = 0f,
        var alternateCallback: Runnable? = null)
    private enum class PageGesture { NONE, NUMBER_SCROLL, SYMBOL_PAGE_SWITCH }
    private val touches = mutableMapOf<Int, Touch>()
    private val letterPresses = ArrayDeque<Touch>()
    private val velocityTracker = VelocityTracker.obtain()
    private val numberScroller = OverScroller(context)
    private val pageScroller = OverScroller(context)
    private var pageDragX = 0f
    private var pageSettleTarget: SymbolPagePosition? = null
    private var scrollFramePosted = false
    private var previewPointerId: Int? = null
    private var repeatingDeletePointerId: Int? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = AeixUi.color(0xFF20242A.toInt())
        textAlign = Paint.Align.CENTER
        typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
    }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = AeixUi.color(0xFF66707E.toInt())
        textAlign = Paint.Align.RIGHT
        typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
    }
    private val rect = RectF()
    private val spaceLanguageBounds = Rect()
    // Load once; draw vector paths at the key size without rasterising assets.
    private val shiftLowercaseIcon = keyIcon(R.drawable.ic_key_shift)
    private val shiftUppercaseIcon = keyIcon(R.drawable.ic_key_shift_filled)
    private val enterIcon = keyIcon(R.drawable.ic_key_enter)
    private val backspaceIcon = keyIcon(R.drawable.ic_key_backspace)
    private val sendIcon = keyIcon(R.drawable.ic_key_send)
    private val languageIcon = keyIcon(R.drawable.ic_key_language)
    private val spaceIcon = keyIcon(R.drawable.ic_key_space)

    private fun keyIcon(resource: Int) = requireNotNull(context.getDrawable(resource)).mutate().apply {
        if (AeixUi.isDark) setTint(AeixUi.color(0xFF20242A.toInt()))
    }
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
            val text = if (touch.deleteRepeated) "repeat" else touch.cell.key.label
            touch.deleteRepeated = true
            onKey(KeyAction.DELETE, text)
            if (repeatingDeletePointerId == pointerId && touches[pointerId] === touch) {
                postDelayed(this, DELETE_REPEAT_INTERVAL_MS)
            }
        }
    }
    private val scrollFrame = object : Runnable {
        override fun run() {
            scrollFramePosted = false
            var moving = false
            if (numberScroller.computeScrollOffset()) {
                val rowHeight = numberSymbolRowHeight()
                if (rowHeight > 0f) numberSymbolOffset = (numberScroller.currY / rowHeight).coerceIn(0f, maxNumberOffset())
                moving = moving || !numberScroller.isFinished
            }
            if (pageScroller.computeScrollOffset()) {
                pageDragX = pageScroller.currX.toFloat()
                if (pageScroller.isFinished) {
                    val target = pageSettleTarget
                    pageSettleTarget = null
                    pageDragX = 0f
                    if (target != null) selectSymbolPage(target)
                }
            }
            if (!numberScroller.isFinished || !pageScroller.isFinished) {
                rebuildCells(); invalidate(); scheduleScrollFrame()
            } else if (!moving) {
                KeyboardPagePrefs.rememberSymbolOffset(context, symbolCategory, symbolPageOffset)
                rebuildCells(); invalidate()
            }
        }
    }
    private val keyAccessibility = KeyboardAccessibility(this,
        available = { inputEnabled && isEnabled && isShown && isAttachedToWindow && windowVisibility == VISIBLE },
        description = { KeyboardAccessibilityLabels.key(it, page, caps, capsLocked, chineseMode, enterLabel) },
        longClickDescription = { key -> when (key.action) {
            KeyAction.SHIFT -> if (capsLocked) "关闭大写锁定" else "锁定大写"
            KeyAction.LANGUAGE -> "选择输入法"
            else -> null
        } },
        alternates = ::accessibleAlternates,
        activate = ::activateAccessibleKey,
        canScroll = ::canScrollAccessibly,
        scroll = ::scrollAccessibly)
    init {
        ViewCompat.setAccessibilityDelegate(this, keyAccessibility)
        isFocusable = false
        isSoundEffectsEnabled = false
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
        stopScrollAnimations()
        cancelTouches()
        rebuildCells(refreshSavedLayout = true)
    }
    // A redundant restart can arrive after DOWN but before UP. Preserve only a
    // single ordinary press on an unchanged, unshifted Latin keyboard.
    private fun canKeepLetter(editorInputType: Int): Boolean {
        if (inputType != editorInputType || page != KeyboardPage.LETTERS || chineseMode || caps ||
            touches.size != 1 || letterPresses.size != 1) return false
        val touch = letterPresses.first()
        return !touch.consumed && !touch.alternateShown && touch.releasedAt == null &&
            touches.values.first() === touch && touch.cell.key.label.singleOrNull()?.let { it in 'a'..'z' } == true
    }

    fun resetForEditor(actionLabel: String, editorInputType: Int = InputType.TYPE_CLASS_TEXT,
                       keepLetter: Boolean = false) {
        if (keepLetter && enterLabel == actionLabel && canKeepLetter(editorInputType)) return
        stopScrollAnimations()
        cancelTouches()
        caps = false
        capsLocked = false
        inputType = editorInputType
        recentSymbols = KeyboardPagePrefs.recentSymbols(context)
        page = KeyboardLayout.pageForInputType(editorInputType)
        symbolCategory = KeyboardPagePrefs.category(context)
        symbolPageOffset = KeyboardPagePrefs.symbolOffset(context, symbolCategory)
            .coerceIn(0f, KeyboardLayout.maxSymbolPage(symbolCategory))
        numberSymbolOffset = defaultNumberSymbolIndex(editorInputType, page).toFloat()
        if (page != KeyboardPage.LETTERS) KeyboardPagePrefs.rememberPage(context, page)
        shiftTapAt = 0
        enterLabel = actionLabel
        rebuildCells(resetAccessibility = true)
        onDisplayPageChanged(page, symbolCategory)
        invalidate()
    }
    internal fun setEditorInputType(editorInputType: Int, resetPage: Boolean = true, keepLetter: Boolean = false) {
        if (keepLetter && !resetPage && canKeepLetter(editorInputType)) return
        stopScrollAnimations()
        cancelTouches()
        val nextPage = KeyboardLayout.pageForInputType(editorInputType)
        if (inputType == editorInputType && (!resetPage || page == nextPage)) {
            if (resetPage) keyAccessibility.updateKeys(cells, resetIds = true)
            invalidate()
            return
        }
        inputType = editorInputType
        page = nextPage
        numberSymbolOffset = defaultNumberSymbolIndex(editorInputType, page).toFloat()
        if (nextPage != KeyboardPage.LETTERS) KeyboardPagePrefs.rememberPage(context, nextPage)
        rebuildCells(resetAccessibility = resetPage)
        onDisplayPageChanged(page, symbolCategory)
        invalidate()
    }
    fun setChineseMode(chinese: Boolean) {
        if (chineseMode == chinese) return
        cancelTouches()
        chineseMode = chinese
        keyAccessibility.updateKeys(cells, resetIds = true)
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
    internal fun currentEditorClass() = inputType and InputType.TYPE_MASK_CLASS
    internal fun currentSymbolCategory() = symbolCategory
    internal fun refreshRecentSymbols() {
        recentSymbols = KeyboardPagePrefs.recentSymbols(context)
        if (page == KeyboardPage.SYMBOLS && symbolCategory == SymbolCatalog.RECENT_CATEGORY_INDEX) {
            symbolPageOffset = 0f
            rebuildCells()
            invalidate()
        }
    }
    internal fun currentSymbolOffset() = symbolPageOffset
    internal fun currentSymbolPage() = symbolPageOffset.toInt()
    internal fun currentNumberSymbolOffset() = numberSymbolOffset ?: 0f
    internal fun visibleKeyCells() = cells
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
        keyAccessibility.invalidateKeys()
    }
    private var savedPlacements: Map<String, KeyPlacement>? = null
    private var savedContents: Map<String, KeyContent>? = null
    private fun rebuildCells(refreshSavedLayout: Boolean = false, resetAccessibility: Boolean = false) {
        if (refreshSavedLayout || savedPlacements == null) savedPlacements = KeyboardLayoutPrefs.current(context)
        if (refreshSavedLayout || savedContents == null) savedContents = KeyboardLayoutPrefs.loadContents(context)
        cells = KeyboardLayout.cells(width.toFloat(), height.toFloat(), page, savedPlacements.orEmpty(),
            savedContents.orEmpty(), inputType, symbolCategory, symbolPageOffset,
            numberSymbolOffset, recentSymbols)
        conflicts = KeyConflicts.find(cells.map { it.key })
        keyAccessibility.updateKeys(cells, resetIds = resetAccessibility)
    }
    internal fun reloadCustomLayout() {
        cancelTouches()
        rebuildCells(refreshSavedLayout = true)
        invalidate()
    }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val gap = dp(2.5f)
        if (page == KeyboardPage.SYMBOLS) {
            val viewport = KeyboardLayout.symbolViewport(width.toFloat(), height.toFloat())
            paint.color = AeixUi.color(0xFFF1F4F8.toInt())
            canvas.drawRoundRect(viewport.left + gap, viewport.top + gap, viewport.right - gap, viewport.bottom - gap, dp(7f), dp(7f), paint)
        } else if (page == KeyboardPage.NUMERIC || page == KeyboardPage.PHONE) {
            val rail = KeyboardLayout.numberViewport(width.toFloat(), height.toFloat())
            val railBounds = RectF(rail.left + gap, rail.top + gap, rail.right - gap, rail.bottom - gap)
            val radius = dp(7f)
            paint.color = AeixUi.color(0xFFFFFFFF.toInt())
            canvas.drawRoundRect(railBounds, radius, radius, paint)
            val clip = Path().apply {
                addRoundRect(railBounds, radius, radius, Path.Direction.CW)
            }
            val saved = canvas.save()
            canvas.clipPath(clip)
            cells.filter { it.key.action == KeyAction.NUMBER_SYMBOL }.forEach { drawKey(canvas, it) }
            canvas.restoreToCount(saved)
            cells.filterNot { it.key.action == KeyAction.NUMBER_SYMBOL }.forEach { drawKey(canvas, it) }
        } else {
            cells.forEach { drawKey(canvas, it) }
        }
        if (page == KeyboardPage.SYMBOLS) cells.forEach { cell ->
            if (page == KeyboardPage.SYMBOLS && cell.key.action == KeyAction.TEXT && cell.viewport != null) {
                drawSymbolPageCell(canvas, cell, pageDragX)
            }
        }
        if (page == KeyboardPage.SYMBOLS && pageDragX != 0f) {
            val viewport = KeyboardLayout.symbolViewport(width.toFloat(), height.toFloat())
            val direction = if (pageDragX < 0f) 1 else -1
            val target = adjacentSymbolPage(direction)
            if (target != null) KeyboardLayout.cells(width.toFloat(), height.toFloat(), KeyboardPage.SYMBOLS,
                symbolCategory = target.category, symbolPageOffset = target.page.toFloat(), recentSymbols = recentSymbols)
                .filter { it.key.action == KeyAction.TEXT && it.viewport != null }
                .forEach { drawSymbolPageCell(canvas, it, pageDragX + direction * viewport.width) }
        }
        if (page == KeyboardPage.SYMBOLS) {
            if (symbolCategory == SymbolCatalog.RECENT_CATEGORY_INDEX && recentSymbols.isEmpty() && pageDragX == 0f) {
                val viewport = KeyboardLayout.symbolViewport(width.toFloat(), height.toFloat())
                textPaint.textSize = dp(15f)
                textPaint.color = AeixUi.color(0xFF66707E.toInt())
                canvas.drawText("暂无最近符号", width / 2f,
                    (viewport.top + viewport.bottom - textPaint.fontMetrics.ascent - textPaint.fontMetrics.descent) / 2f,
                    textPaint)
            }
            // Keep the fixed controls above both grids during category transitions.
            drawSymbolPagination(canvas)
            cells.filterNot { it.key.action == KeyAction.TEXT && it.viewport != null }
                .forEach { drawKey(canvas, it) }
        }
    }
    private fun drawSymbolPagination(canvas: Canvas) {
        val count = KeyboardLayout.symbolPageCount(symbolCategory)
        val progress = (symbolPageOffset - pageDragX / width.coerceAtLeast(1))
            .coerceIn(0f, (count - 1).coerceAtLeast(0).toFloat())
        val barHeight = dp(2f).coerceAtLeast(1f)
        val top = height * .75f - barHeight / 2f
        paint.color = AeixUi.color(0xFFD8DEE7.toInt())
        canvas.drawRect(0f, top, width.toFloat(), top + barHeight, paint)
        if (count > 1) {
            val pageWidth = width / count.toFloat()
            paint.color = AeixUi.ACCENT
            canvas.drawRect(progress * pageWidth, top, (progress + 1f) * pageWidth, top + barHeight, paint)
        }
    }
    private fun drawSymbolPageCell(canvas: Canvas, cell: KeyCell, offset: Float) {
        val viewport = KeyboardLayout.symbolViewport(width.toFloat(), height.toFloat())
        val saved = canvas.save()
        canvas.clipRect(viewport.left, viewport.top, viewport.right, viewport.bottom)
        canvas.translate(offset, 0f)
        drawKey(canvas, cell.copy(viewport = null))
        canvas.restoreToCount(saved)
    }
    private fun drawKey(canvas: Canvas, cell: KeyCell) {
            val gap = dp(2.5f)
            val saved = canvas.save()
            cell.viewport?.let { canvas.clipRect(it.left, it.top, it.right, it.bottom) }
            val key = cell.key
            val symbolGlyph = page == KeyboardPage.SYMBOLS && key.action == KeyAction.TEXT
            val symbolPickerKey = page == KeyboardPage.SYMBOLS &&
                key.action in setOf(KeyAction.TEXT, KeyAction.DELETE)
            val horizontalGap = if (symbolPickerKey) dp(3f) else gap
            val verticalGap = if (symbolPickerKey) dp(7f) else gap
            val pressed = touches.values.any { it.cell.key.id == key.id && !it.consumed }
            val activeShift = key.action == KeyAction.SHIFT && caps
            paint.color = when {
                pressed && symbolGlyph -> AeixUi.color(0x1F24578C)
                pressed -> AeixUi.color(0xFFB7C9E2.toInt())
                activeShift || key.action == KeyAction.ENTER -> AeixUi.color(0xFFC5DAF5.toInt())
                key.action in setOf(KeyAction.TEXT, KeyAction.SPACE, KeyAction.LITERAL, KeyAction.NUMBER_SYMBOL) -> AeixUi.color(0xFFFFFFFF.toInt())
                else -> AeixUi.color(0xFFCCD3DD.toInt())
            }
            rect.set(cell.left + horizontalGap, cell.top + verticalGap, cell.right - horizontalGap, cell.bottom - verticalGap)
            if (symbolGlyph) {
                if (pressed) canvas.drawCircle(rect.centerX(), rect.centerY(),
                    minOf(rect.width(), rect.height()) * .42f, paint)
            } else if (key.action != KeyAction.NUMBER_SYMBOL || pressed) {
                canvas.drawRoundRect(rect, dp(7f), dp(7f), paint)
            }
            textPaint.color = when {
                key.id in conflicts.text -> AeixUi.color(0xFFC62828.toInt())
                symbolGlyph && pressed -> AeixUi.ACCENT
                else -> AeixUi.color(0xFF20242A.toInt())
            }
            val icon = when (key.action) {
                KeyAction.SHIFT -> if (caps) shiftUppercaseIcon else shiftLowercaseIcon
                KeyAction.LANGUAGE -> languageIcon
                KeyAction.DELETE -> if (page == KeyboardPage.SYMBOLS) backspaceIcon else null
                KeyAction.ENTER -> when (enterLabel) {
                    "↵" -> enterIcon
                    "发送" -> sendIcon
                    else -> null
                }
                else -> null
            }
            if (key.action == KeyAction.SPACE) {
                drawSpaceKey(canvas, rect)
                canvas.restoreToCount(saved)
                return
            }
            if (icon != null) {
                drawIcon(canvas, icon, rect, key.action == KeyAction.SHIFT && capsLocked)
            } else if (key.id == "SYMBOLS:NUMERIC") {
                drawNumberPageLabel(canvas, rect)
            } else if (SpaceKeyLabel.matches(key)) {
                SpaceKeyLabel.draw(canvas, rect, textPaint, resources.displayMetrics.density,
                    upper = key.action == KeyAction.SPACE)
            } else {
                val label = when (key.action) {
                    KeyAction.TEXT -> if (caps && page == KeyboardPage.LETTERS) key.label.uppercase() else key.label
                    KeyAction.ALPHABET -> key.label
                    KeyAction.ENTER -> enterLabel
                    else -> key.label
                }
                val symbolLabel = page == KeyboardPage.SYMBOLS && key.action == KeyAction.TEXT
                val targetTextSize = when {
                    label.length > 2 || '\n' in label -> 14f
                    symbolLabel -> 19f
                    else -> 22f
                }
                textPaint.textSize = minOf(dp(targetTextSize), rect.height() * .7f)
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
                if (lines.size > 1) {
                    val lineHeight = textPaint.descent() - textPaint.ascent()
                    lines.forEachIndexed { index, line ->
                        canvas.drawText(line, rect.centerX(), baseline + (index - (lines.size - 1) / 2f) * lineHeight, textPaint)
                    }
                } else canvas.drawText(label, rect.centerX(), baseline, textPaint)
                if (hint != null) {
                    hintPaint.color = if (!mappingHint && key.id in conflicts.hint) AeixUi.color(0xFFC62828.toInt()) else AeixUi.color(0xFF66707E.toInt())
                    hintPaint.textSize = minOf(dp(9f), rect.height() * .2f)
                    val maxHintWidth = (rect.width() - dp(7f)).coerceAtLeast(1f)
                    val hintWidth = hintPaint.measureText(hint)
                    if (hintWidth > maxHintWidth) hintPaint.textSize *= maxHintWidth / hintWidth
                    canvas.drawText(hint, rect.right - dp(3.5f), rect.top + dp(11f), hintPaint)
                }
            }
            canvas.restoreToCount(saved)
    }
    private fun drawSpaceKey(canvas: Canvas, bounds: RectF) {
        val language = if (chineseMode) "中文" else "English"
        val padding = minOf(dp(7f), bounds.height() * .16f, bounds.width() * .08f)
        val availableWidth = (bounds.width() - padding * 2f).coerceAtLeast(1f)
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.textSize = minOf(dp(if (chineseMode) 12f else 11f), bounds.height() * .26f)
        val textWidth = textPaint.measureText(language)
        if (textWidth > availableWidth) textPaint.textSize *= availableWidth / textWidth
        textPaint.getTextBounds(language, 0, language.length, spaceLanguageBounds)
        var iconWidth = minOf(dp(28f), availableWidth)
        var iconHeight = iconWidth * 10f / 28f
        var gap = minOf(dp(3f), bounds.height() * .06f)
        val availableHeight = (bounds.height() - padding * 2f).coerceAtLeast(1f)
        val contentHeight = spaceLanguageBounds.height() + gap + iconHeight
        if (contentHeight > availableHeight) {
            val scale = availableHeight / contentHeight
            textPaint.textSize *= scale
            iconWidth *= scale
            iconHeight *= scale
            gap *= scale
            textPaint.getTextBounds(language, 0, language.length, spaceLanguageBounds)
        }
        // Center the visible text and icon together, independent of font ascent or key height.
        val top = bounds.centerY() - (spaceLanguageBounds.height() + gap + iconHeight) / 2f
        canvas.drawText(language, bounds.centerX(), top - spaceLanguageBounds.top, textPaint)
        val iconLeft = bounds.centerX() - iconWidth / 2f
        val iconTop = top + spaceLanguageBounds.height() + gap
        spaceIcon.setBounds(iconLeft.toInt(), iconTop.toInt(),
            (iconLeft + iconWidth).toInt(), (iconTop + iconHeight).toInt())
        spaceIcon.draw(canvas)
    }
    private fun drawNumberPageLabel(canvas: Canvas, bounds: RectF) {
        textPaint.color = AeixUi.color(0xFF20242A.toInt())
        textPaint.textSize = minOf(dp(14f), bounds.width() * .4f, bounds.height() * .24f)
        val columnOffset = bounds.width() * .20f
        val rowOffset = bounds.height() * .22f
        val baselineOffset = (textPaint.ascent() + textPaint.descent()) / 2f
        canvas.drawText("1", bounds.centerX() - columnOffset, bounds.centerY() - rowOffset - baselineOffset, textPaint)
        canvas.drawText("2", bounds.centerX() + columnOffset, bounds.centerY() - rowOffset - baselineOffset, textPaint)
        canvas.drawText("3", bounds.centerX() - columnOffset, bounds.centerY() + rowOffset - baselineOffset, textPaint)
        canvas.drawText("4", bounds.centerX() + columnOffset, bounds.centerY() + rowOffset - baselineOffset, textPaint)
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
    override fun dispatchHoverEvent(event: MotionEvent): Boolean =
        keyAccessibility.dispatchHoverEvent(event) || super.dispatchHoverEvent(event)

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!inputEnabled) {
            if (event.actionMasked == MotionEvent.ACTION_CANCEL) cancelTouches()
            return true
        }
        val index = event.actionIndex
        val id = event.getPointerId(index)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                if (event.actionMasked == MotionEvent.ACTION_POINTER_DOWN && touches.values.any { it.deleteDrag?.consumed == true }) cancelTouches()
                if (event.actionMasked == MotionEvent.ACTION_POINTER_DOWN) touches.values.forEach { it.deleteDrag = null }
                if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                    cancelTouches()
                    stopScrollAnimations()
                    velocityTracker.clear()
                }
                velocityTracker.addMovement(event)
                val x = event.getX(index)
                val y = event.getY(index)
                val hit = cells.asReversed().firstOrNull { it.contains(x, y) } ?: if (page == KeyboardPage.SYMBOLS) {
                    val viewport = KeyboardLayout.symbolViewport(width.toFloat(), height.toFloat())
                    if (viewport.contains(x, y)) KeyCell(KeySpec("", KeyAction.TEXT, layoutId = "symbol-scroll-area"),
                        viewport.left, viewport.top, viewport.right, viewport.bottom, viewport) else null
                } else null
                hit?.let {
                    val touch = Touch(it, lastX = event.getX(index), lastY = event.getY(index),
                        gestureX = event.getX(index), gestureY = event.getY(index))
                    touch.gestureStartScroll = when {
                        page == KeyboardPage.SYMBOLS && it.viewport != null -> symbolPageOffset
                        it.key.action == KeyAction.NUMBER_SYMBOL -> numberSymbolOffset ?: defaultNumberSymbolIndex(inputType, page).toFloat()
                        else -> 0f
                    }
                    touches[id] = touch
                    if (it.key.action == KeyAction.SPACE) touch.spaceDrag = SpaceDrag(cursorStep)
                    if (it.key.action == KeyAction.DELETE && touches.size == 1) touch.deleteDrag = DeleteDrag(cursorStep)
                    keyFeedback.press(it.key, feedbackPrefs.haptics, feedbackPrefs.sounds, feedbackPrefs.followSystem)
                    if (page == KeyboardPage.LETTERS && it.key.action == KeyAction.TEXT) letterPresses.addLast(touch)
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
                            if (repeatingDeletePointerId == null) {
                                repeatingDeletePointerId = id
                                postDelayed(repeatDelete, ViewConfiguration.getLongPressTimeout().toLong())
                            }
                        }
                        else -> Unit
                    }
                }
            }
            MotionEvent.ACTION_MOVE -> {
                velocityTracker.addMovement(event)
                for (i in 0 until event.pointerCount) {
                    touches[event.getPointerId(i)]?.let { touch ->
                        touch.lastX = event.getX(i)
                        touch.lastY = event.getY(i)
                        if (touch.spaceDrag != null) {
                            updateSpaceDrag(touch, touch.lastX, touch.lastY)
                            return@let
                        }
                        if (touch.deleteDrag != null && !touch.deleteRepeated) {
                            updateDeleteDrag(touch, touch.lastX, touch.lastY)
                            return@let
                        }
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
                drainLetterPresses()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                velocityTracker.addMovement(event)
                if (previewPointerId == id) previewPointerId = null
                touches.remove(id)?.let { touch ->
                    touch.alternateCallback?.let(::removeCallbacks)
                    if (touch.cell.key.action == KeyAction.LANGUAGE) removeCallbacks(longPress)
                    if (touch.cell.key.action == KeyAction.DELETE && repeatingDeletePointerId == id) {
                        stopRepeatingDelete()
                    }
                    updateSpaceDrag(touch, event.getX(index), event.getY(index))
                    if (!touch.deleteRepeated) updateDeleteDrag(touch, event.getX(index), event.getY(index))
                    if (touch.deleteDrag?.consumed == true) onDeleteDragFinished(touch.deleteDrag!!.count > 0)
                    val insideKey = touch.cell.contains(event.getX(index), event.getY(index))
                    if (touch.pageGestureKind == PageGesture.NUMBER_SCROLL) {
                        startScrollFling(touch, event.getPointerId(index))
                    } else if (touch.pageGestureKind == PageGesture.SYMBOL_PAGE_SWITCH) {
                        settleSymbolPage(id)
                    }
                    val accepted = !touch.consumed &&
                        (insideKey || touch.alternateShown && touch.alternateOptions.size > 1)
                    if (page == KeyboardPage.LETTERS && touch.cell.key.action == KeyAction.TEXT) {
                        touch.consumed = !accepted
                        touch.releasedAt = event.eventTime
                        drainLetterPresses()
                    } else if (accepted) {
                        activateTouch(touch, event.eventTime)
                    }
                }
            }
            MotionEvent.ACTION_CANCEL -> { velocityTracker.clear(); stopScrollAnimations(); cancelTouches() }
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
    private fun updateSpaceDrag(touch: Touch, positionX: Float, positionY: Float) {
        val drag = touch.spaceDrag ?: return
        val steps = drag.move(positionX - touch.gestureX, positionY - touch.gestureY)
        touch.consumed = drag.consumed
        if (steps != 0) onSpaceDrag(steps)
    }
    private fun drainLetterPresses() {
        while (letterPresses.isNotEmpty()) {
            val touch = letterPresses.first()
            if (touch.consumed) {
                letterPresses.removeFirst()
                continue
            }
            val releasedAt = touch.releasedAt ?: return
            letterPresses.removeFirst()
            activateTouch(touch, releasedAt)
        }
    }
    private fun updateDeleteDrag(touch: Touch, positionX: Float, positionY: Float) {
        val drag = touch.deleteDrag ?: return
        drag.move(positionX - touch.gestureX, positionY - touch.gestureY)?.let(onDeleteDrag)
        touch.consumed = drag.consumed
        if (drag.consumed) stopRepeatingDelete()
    }
    private fun activateTouch(touch: Touch, eventTime: Long) {
        val key = touch.cell.key
        val previousCaps = caps
        if (key.action == KeyAction.TEXT && touch.alternateShown) {
            shiftTapAt = 0
            touch.alternateOptions.getOrNull(touch.alternateIndex)?.let { text ->
                if (page == KeyboardPage.SYMBOLS) onKey(KeyAction.SYMBOL_TEXT, text)
                else onAlternateText(text)
                if (page == KeyboardPage.LETTERS && !capsLocked && text.any { it.isLetter() }) caps = false
            }
        } else if (key.label.isNotEmpty() && (key.action != KeyAction.DELETE || !touch.deleteRepeated)) {
            activate(key, eventTime)
        }
        if (caps != previousCaps) keyAccessibility.invalidateKeys()
        performClick()
    }

    private fun accessibleAlternates(key: KeySpec): List<String> =
        if (key.action == KeyAction.TEXT &&
            (page == KeyboardPage.LETTERS || key.longPressOptions != null)) key.longPressChoices(chineseMode)
        else emptyList()

    private fun activateAccessibleKey(key: KeySpec, action: Int, alternate: Int?): Boolean {
        if (!inputEnabled || !isEnabled || !isShown) return false
        val text = if (alternate != null) accessibleAlternates(key).getOrNull(alternate) ?: return false else null
        stopScrollAnimations()
        cancelTouches()
        if (cells.none { it.key == key && it.visibleWidth > 0f && it.visibleHeight > 0f }) return false
        keyFeedback.press(key, feedbackPrefs.haptics, feedbackPrefs.sounds, feedbackPrefs.followSystem)
        when {
            text != null -> {
                shiftTapAt = 0
                if (page == KeyboardPage.SYMBOLS) onKey(KeyAction.SYMBOL_TEXT, text) else onAlternateText(text)
                if (page == KeyboardPage.LETTERS && !capsLocked && text.any { it.isLetter() }) caps = false
            }
            action == AccessibilityNodeInfoCompat.ACTION_LONG_CLICK -> when (key.action) {
                KeyAction.SHIFT -> {
                    capsLocked = !capsLocked
                    caps = capsLocked
                    shiftTapAt = 0
                }
                KeyAction.LANGUAGE -> onKey(KeyAction.LANGUAGE, "picker")
                else -> return false
            }
            else -> activate(key, SystemClock.uptimeMillis())
        }
        keyAccessibility.invalidateKeys()
        invalidate()
        return true
    }

    private fun canScrollAccessibly(direction: Int): Boolean = when (page) {
        KeyboardPage.SYMBOLS -> adjacentSymbolPage(direction) != null
        KeyboardPage.NUMERIC, KeyboardPage.PHONE -> if (direction < 0) currentNumberSymbolOffset() > 0f
            else currentNumberSymbolOffset() < maxNumberOffset()
        else -> false
    }

    private fun scrollAccessibly(direction: Int): Boolean {
        if (!inputEnabled || !isEnabled || !isShown || !canScrollAccessibly(direction)) return false
        stopScrollAnimations()
        cancelTouches()
        when (page) {
            KeyboardPage.SYMBOLS -> selectSymbolPage(adjacentSymbolPage(direction) ?: return false)
            KeyboardPage.NUMERIC, KeyboardPage.PHONE -> {
                numberSymbolOffset = (currentNumberSymbolOffset() + direction * KeyboardLayout.NUMBER_VISIBLE_SYMBOLS)
                    .coerceIn(0f, maxNumberOffset())
                rebuildCells()
                invalidate()
            }
            else -> return false
        }
        return true
    }
    private fun stopRepeatingDelete() {
        removeCallbacks(repeatDelete)
        repeatingDeletePointerId = null
        onDeleteRepeatingStopped()
    }
    private fun numberSymbolRowHeight() = KeyboardLayout.numberSymbolRowHeight(height.toFloat())
    private fun maxNumberOffset() = KeyboardLayout.maxNumberSymbolRows()
    private fun scheduleScrollFrame() {
        if (scrollFramePosted) return
        scrollFramePosted = true
        postOnAnimation(scrollFrame)
    }
    private fun stopScrollAnimations() {
        if (page == KeyboardPage.SYMBOLS) KeyboardPagePrefs.rememberSymbolOffset(context, symbolCategory, symbolPageOffset)
        numberScroller.forceFinished(true)
        pageScroller.forceFinished(true)
        val target = pageSettleTarget
        pageSettleTarget = null
        pageDragX = 0f
        if (target != null) selectSymbolPage(target)
        removeCallbacks(scrollFrame)
        scrollFramePosted = false
    }
    private fun startScrollFling(touch: Touch, pointerId: Int) {
        val config = ViewConfiguration.get(context)
        velocityTracker.computeCurrentVelocity(1000, config.scaledMaximumFlingVelocity.toFloat())
        val velocityY = -velocityTracker.getYVelocity(pointerId).toInt()
        when (touch.pageGestureKind) {
            PageGesture.NUMBER_SCROLL -> if (kotlin.math.abs(velocityY) >= config.scaledMinimumFlingVelocity) {
                val rowHeight = numberSymbolRowHeight()
                numberScroller.fling(0, ((numberSymbolOffset ?: 0f) * rowHeight).toInt(), 0, velocityY,
                    0, 0, 0, (maxNumberOffset() * rowHeight).toInt())
            }
            else -> Unit
        }
        if (!numberScroller.isFinished) scheduleScrollFrame()
    }

    private fun handlePageSwipe(touch: Touch, x: Float, y: Float): Boolean {
        val key = touch.cell.key
        if (touch.consumed && !touch.pageGestureConsumed) return true
        val threshold = maxOf(dp(12f), ViewConfiguration.get(context).scaledTouchSlop * 1.25f)
        val dx = x - touch.gestureX
        val dy = y - touch.gestureY
        when (touch.pageGestureKind) {
            PageGesture.NUMBER_SCROLL -> {
                val rowHeight = numberSymbolRowHeight()
                if (rowHeight > 0f) numberSymbolOffset = (touch.gestureStartScroll - dy / rowHeight).coerceIn(0f, maxNumberOffset())
                rebuildCells(); invalidate(); return true
            }
            PageGesture.SYMBOL_PAGE_SWITCH -> {
                val viewport = KeyboardLayout.symbolViewport(width.toFloat(), height.toFloat())
                pageDragX = dx.coerceIn(-viewport.width, viewport.width)
                if (adjacentSymbolPage(if (pageDragX < 0f) 1 else -1) == null) pageDragX *= .25f
                invalidate(); return true
            }
            PageGesture.NONE -> Unit
        }
        if (key.action == KeyAction.NUMBER_SYMBOL && page in setOf(KeyboardPage.NUMERIC, KeyboardPage.PHONE)) {
            if (kotlin.math.abs(dy) > threshold && kotlin.math.abs(dy) > kotlin.math.abs(dx) * 1.3f) {
                touch.consumed = true; touch.pageGestureConsumed = true
                touch.pageGestureKind = PageGesture.NUMBER_SCROLL
                handlePageSwipe(touch, x, y)
            }
            return true
        }
        if (page != KeyboardPage.SYMBOLS || key.action != KeyAction.TEXT || touch.cell.viewport == null) return false
        if (kotlin.math.abs(dx) > threshold && kotlin.math.abs(dx) > kotlin.math.abs(dy) * 1.3f) {
            touch.consumed = true; touch.pageGestureConsumed = true
            touch.pageGestureKind = PageGesture.SYMBOL_PAGE_SWITCH
            handlePageSwipe(touch, x, y)
            return true
        }
        if (kotlin.math.abs(dy) > threshold) touch.consumed = true
        return true
    }
    private fun settleSymbolPage(pointerId: Int) {
        val viewport = KeyboardLayout.symbolViewport(width.toFloat(), height.toFloat())
        val config = ViewConfiguration.get(context)
        velocityTracker.computeCurrentVelocity(1000, config.scaledMaximumFlingVelocity.toFloat())
        val vx = velocityTracker.getXVelocity(pointerId)
        val direction = if (pageDragX < 0f) 1 else -1
        val target = adjacentSymbolPage(direction)
        val passedDistance = kotlin.math.abs(pageDragX) > viewport.width * .2f
        val passedVelocity = kotlin.math.abs(vx) > config.scaledMinimumFlingVelocity * 4 &&
            (vx < 0f) == (pageDragX < 0f)
        val change = target != null && (passedDistance || passedVelocity)
        val targetX = if (change) -direction * viewport.width else 0f
        pageSettleTarget = target.takeIf { change }
        pageScroller.startScroll(pageDragX.toInt(), 0, (targetX - pageDragX).toInt(), 0, 140)
        scheduleScrollFrame()
    }

    private fun adjacentSymbolPage(direction: Int): SymbolPagePosition? =
        KeyboardLayout.adjacentSymbolPage(symbolCategory, symbolPageOffset.toInt(), direction)

    private fun selectSymbolPage(target: SymbolPagePosition) {
        KeyboardPagePrefs.rememberSymbolOffset(context, symbolCategory, symbolPageOffset)
        recentSymbols = KeyboardPagePrefs.recentSymbols(context)
        symbolCategory = target.category.coerceIn(KeyboardLayout.symbolCategories.indices)
        symbolPageOffset = target.page.toFloat().coerceIn(0f, KeyboardLayout.maxSymbolPage(symbolCategory))
        KeyboardPagePrefs.rememberSymbolOffset(context, symbolCategory, symbolPageOffset)
        KeyboardPagePrefs.rememberCategory(context, symbolCategory)
        rebuildCells()
        onDisplayPageChanged(page, symbolCategory)
        invalidate()
    }

    internal fun selectSymbolCategory(category: Int) {
        KeyboardPagePrefs.rememberSymbolOffset(context, symbolCategory, symbolPageOffset)
        val next = category.mod(KeyboardLayout.symbolCategories.size)
        recentSymbols = KeyboardPagePrefs.recentSymbols(context)
        symbolCategory = next
        symbolPageOffset = 0f
        KeyboardPagePrefs.rememberCategory(context, symbolCategory)
        rebuildCells()
        onDisplayPageChanged(page, symbolCategory)
        invalidate()
    }


    private fun changePage(next: KeyboardPage, actionLabel: String = "") {
        stopScrollAnimations()
        page = next
        if (next != KeyboardPage.LETTERS) KeyboardPagePrefs.rememberPage(context, next)
        if (next == KeyboardPage.SYMBOLS) {
            recentSymbols = KeyboardPagePrefs.recentSymbols(context)
            symbolPageOffset = KeyboardPagePrefs.symbolOffset(context, symbolCategory)
                .coerceIn(0f, KeyboardLayout.maxSymbolPage(symbolCategory))
        }
        cancelTouches()
        rebuildCells()
        onDisplayPageChanged(page, symbolCategory)
        invalidate()
        onKey(KeyAction.SYMBOLS, actionLabel)
    }
    private fun cancelTouches() {
        onDeleteDragFinished(false)
        removeCallbacks(longPress)
        touches.values.forEach { it.alternateCallback?.let(::removeCallbacks) }
        stopRepeatingDelete()
        touches.clear()
        letterPresses.clear()
        previewPointerId = null
        onKeyPreviewChanged()
    }
    override fun onCancelPendingInputEvents() {
        super.onCancelPendingInputEvents()
        stopScrollAnimations()
        cancelTouches()
        invalidate()
    }
    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility != VISIBLE) { stopScrollAnimations(); cancelTouches() }
        keyAccessibility.invalidateKeys()
    }
    override fun onDetachedFromWindow() {
        stopScrollAnimations()
        cancelTouches()
        super.onDetachedFromWindow()
    }
    override fun performClick(): Boolean {
        super.performClick()
        return true
    }
    private fun activate(key: KeySpec, eventTime: Long) {
        val previousCaps = caps
        val previousLock = capsLocked
        if (key.action != KeyAction.SHIFT) shiftTapAt = 0
        when (key.action) {
            KeyAction.TEXT -> {
                val text = if (caps && page == KeyboardPage.LETTERS) key.label.uppercase() else key.label
                onKey(when (page) {
                    KeyboardPage.LETTERS -> KeyAction.TEXT
                    KeyboardPage.SYMBOLS -> KeyAction.SYMBOL_TEXT
                    else -> KeyAction.LITERAL
                }, text)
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
                stopScrollAnimations()
                if (page != KeyboardPage.LETTERS) KeyboardPagePrefs.rememberPage(context, page)
                page = KeyboardPage.LETTERS
                cancelTouches()
                rebuildCells()
                onDisplayPageChanged(page, symbolCategory)
                onKey(key.action, key.label)
            }
            KeyAction.LITERAL -> onKey(key.action, key.outputText ?: key.label)
            KeyAction.NUMBER_SYMBOL -> onKey(KeyAction.LITERAL, key.label)
            KeyAction.LANGUAGE -> onKey(key.action, "toggle")
            else -> onKey(key.action, key.label)
        }
        if (caps != previousCaps || capsLocked != previousLock) keyAccessibility.invalidateKeys()
    }
    private fun dp(value: Float) = value * resources.displayMetrics.density

    private companion object {
        const val DELETE_REPEAT_INTERVAL_MS = 60L
    }
}

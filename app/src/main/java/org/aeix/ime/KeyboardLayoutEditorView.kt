package org.aeix.ime

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import kotlin.math.roundToInt

/** Direct-manipulation preview. Its cells come from the same layout function as the live keyboard. */
internal class KeyboardLayoutEditorView(context: Context) : View(context) {
    private val defaults = KeyboardLayout.defaultPlacements()
    private val placements = KeyboardLayoutPrefs.current(context).toMutableMap().apply {
        defaults.forEach { (id, bounds) -> if (!containsKey(id)) put(id, bounds) }
    }
    private val contents = KeyboardLayoutPrefs.loadContents(context).toMutableMap()
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.RIGHT }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1f)
        color = AeixUi.color(0xFFCAD1DC.toInt())
    }
    private val grid = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(.5f)
        color = AeixUi.color(0x224A5A70)
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = AeixUi.color(0xFF20242A.toInt())
        textAlign = Paint.Align.CENTER
        typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
    }
    private val selectedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(2f)
        color = AeixUi.color(0xFF168C83.toInt())
    }
    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AeixUi.color(0xFF168C83.toInt()) }
    private val rect = RectF()
    private var page = KeyboardPage.LETTERS
    private var selectedId: String? = null
    private var activePointer = -1
    private var resizing = false
    private var startX = 0f
    private var startY = 0f
    private var startPlacement = KeyPlacement(0f, 0f, 0f, 0f)
    internal var onSelectionChanged: (String?) -> Unit = {}
    internal var onLayoutChanged: () -> Unit = {}

    init {
        contentDescription = "自定义键盘布局预览"
        isFocusable = true
    }

    fun setSymbolPage(value: Boolean) {
        setPage(if (value) KeyboardPage.SYMBOLS else KeyboardPage.LETTERS)
    }

    fun setPage(value: KeyboardPage) {
        if (page == value) return
        page = value
        selectedId = null
        onSelectionChanged(null)
        invalidate()
    }

    fun cyclePage() {
        setPage(when (page) {
            KeyboardPage.LETTERS -> KeyboardPage.SYMBOLS
            KeyboardPage.SYMBOLS, KeyboardPage.SYMBOLS_MORE -> KeyboardPage.NUMERIC
            KeyboardPage.NUMERIC -> KeyboardPage.LETTERS
            else -> KeyboardPage.LETTERS
        })
    }

    fun currentPage() = page
    fun isSymbolPage() = page == KeyboardPage.SYMBOLS || page == KeyboardPage.SYMBOLS_MORE
    fun nextPageLabel() = when (page) {
        KeyboardPage.LETTERS -> "符号"
        KeyboardPage.SYMBOLS, KeyboardPage.SYMBOLS_MORE -> "数字"
        else -> "字母"
    }
    fun layoutSnapshot(): Map<String, KeyPlacement> = placements.toMap()
    fun contentSnapshot(): Map<String, KeyContent> = contents.toMap()
    fun pageKeys(): List<KeySpec> = KeyboardLayout.cells(1f, 1f, page, contents = contents).map { it.key }
    fun selectedKey(): KeySpec? = pageKeys().firstOrNull { it.id == selectedId }
    fun conflicts(): KeyConflicts = KeyConflicts.find(pageKeys())
    fun canSave(): Boolean = contents.values.none {
        it.text?.let { text -> text.isBlank() || text.length > 32 } == true || (it.hint?.length ?: 0) > 32 ||
            it.longPressOptions?.let { options -> options.size > LongPressCharacters.MAX_OPTIONS ||
                options.any { it.isBlank() || it.length > LongPressCharacters.MAX_OPTION_LENGTH } } == true
    }

    fun selectKey(id: String?) {
        selectedId = id?.takeIf { value -> pageKeys().any { it.id == value } }
        onSelectionChanged(selectedKey()?.label)
        invalidate()
    }

    private fun currentCells() = KeyboardLayout.cells(width.toFloat(), height.toFloat(), page, placements, contents)

    fun updateSelectedContent(text: String, hint: String, longPressOptionsText: String) {
        val key = selectedKey()?.takeIf { it.action == KeyAction.TEXT } ?: return
        val original = KeyboardLayout.cells(1f, 1f, page).single { it.key.id == key.id }.key
        val longPressOptions = longPressOptionsText.lineSequence().map(String::trim).filter(String::isNotEmpty)
            .distinct().toList().takeIf { it.isNotEmpty() }
        val content = KeyContent(text.takeUnless { it == original.label },
            hint.takeUnless { it == original.symbolHint.orEmpty() },
            longPressOptions)
        if (content.text == null && content.hint == null && content.longPressOptions == null) contents.remove(key.id)
        else contents[key.id] = content
        onLayoutChanged()
        invalidate()
    }

    fun restoreSelectedContent() {
        selectedId?.let(contents::remove)
        onSelectionChanged(selectedKey()?.label)
        onLayoutChanged()
        invalidate()
    }

    fun replaceContentDraft(draft: Map<String, KeyContent>) {
        contents.clear()
        contents.putAll(draft)
        invalidate()
    }

    fun replaceDraft(draft: Map<String, KeyPlacement>) {
        placements.clear()
        placements.putAll(defaults)
        placements.putAll(draft)
        invalidate()
    }

    fun restoreDefaults() {
        placements.clear()
        placements.putAll(defaults)
        contents.clear()
        selectedId = null
        onSelectionChanged(null)
        onLayoutChanged()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(AeixUi.color(0xFFE5E9EF.toInt()))
        for (column in 1 until GRID_COLUMNS) {
            val x = width * column / GRID_COLUMNS.toFloat()
            canvas.drawLine(x, 0f, x, height.toFloat(), grid)
        }
        for (row in 1 until GRID_ROWS) {
            val y = height * row / GRID_ROWS.toFloat()
            canvas.drawLine(0f, y, width.toFloat(), y, grid)
        }
        val cells = currentCells()
        val conflicts = KeyConflicts.find(cells.map { it.key })
        cells.forEach { cell ->
            val key = cell.key
            fill.color = if (key.action == KeyAction.TEXT || key.action == KeyAction.SPACE) AeixUi.color(0xFFFFFFFF.toInt()) else AeixUi.color(0xFFCCD3DD.toInt())
            val inset = dp(2f)
            rect.set(cell.left + inset, cell.top + inset, cell.right - inset, cell.bottom - inset)
            canvas.drawRoundRect(rect, dp(6f), dp(6f), fill)
            canvas.drawRoundRect(rect, dp(6f), dp(6f), outline)
            val selected = key.id == selectedId
            if (selected) canvas.drawRoundRect(rect, dp(6f), dp(6f), selectedPaint)
            val label = previewLabel(key)
            labelPaint.color = if (key.id in conflicts.text) AeixUi.color(0xFFC62828.toInt()) else AeixUi.color(0xFF20242A.toInt())
            labelPaint.textSize = minOf(dp(if (label.length > 2) 12f else 20f), rect.height() * .55f)
            val textWidth = labelPaint.measureText(label)
            val available = (rect.width() - dp(6f)).coerceAtLeast(1f)
            if (textWidth > available) labelPaint.textSize *= available / textWidth
            val hint = key.symbolHint?.takeIf { key.action == KeyAction.TEXT && it.isNotEmpty() }
            val baseline = rect.centerY() + (if (hint != null) dp(3f) else 0f) -
                (labelPaint.ascent() + labelPaint.descent()) / 2f
            if (SpaceKeyLabel.matches(key)) {
                SpaceKeyLabel.draw(canvas, rect, labelPaint, resources.displayMetrics.density,
                    upper = key.action == KeyAction.SPACE)
            } else {
                canvas.drawText(label, rect.centerX(), baseline, labelPaint)
            }
            if (hint != null) {
                hintPaint.color = if (key.id in conflicts.hint) AeixUi.color(0xFFC62828.toInt()) else AeixUi.color(0xFF66707E.toInt())
                hintPaint.textSize = minOf(dp(9f), rect.height() * .2f)
                val maxWidth = (rect.width() - dp(6f)).coerceAtLeast(1f)
                val hintWidth = hintPaint.measureText(hint)
                if (hintWidth > maxWidth) hintPaint.textSize *= maxWidth / hintWidth
                canvas.drawText(hint, rect.right - dp(3f), rect.top - hintPaint.ascent() + dp(2f), hintPaint)
            }
            if (selected) canvas.drawCircle(rect.right, rect.bottom, dp(5f), handlePaint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val cells = currentCells()
                val selectedCell = cells.firstOrNull { it.key.id == selectedId }
                val touchingHandle = selectedCell != null &&
                    event.x >= selectedCell.right - minOf(dp(14f), (selectedCell.right - selectedCell.left) * .3f) &&
                    event.x <= selectedCell.right + dp(6f) &&
                    event.y >= selectedCell.bottom - minOf(dp(14f), (selectedCell.bottom - selectedCell.top) * .3f) &&
                    event.y <= selectedCell.bottom + dp(6f)
                val cell = if (touchingHandle) selectedCell!!
                    else cells.lastOrNull { it.contains(event.x, event.y) } ?: return false
                selectedId = cell.key.id
                activePointer = event.getPointerId(0)
                startPlacement = placements.getValue(cell.key.id)
                resizing = touchingHandle
                parent.requestDisallowInterceptTouchEvent(true)
                startX = event.x
                startY = event.y
                onSelectionChanged(cell.key.label)
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val index = event.findPointerIndex(activePointer)
                if (index < 0) return true
                val dx = (event.getX(index) - startX) / width.coerceAtLeast(1)
                val dy = (event.getY(index) - startY) / height.coerceAtLeast(1)
                val candidate = if (resizing) {
                    val right = snap(startPlacement.x + startPlacement.width + dx, 1f / GRID_COLUMNS)
                        .coerceIn(startPlacement.x + MIN_WIDTH, 1f)
                    val bottom = snap(startPlacement.y + startPlacement.height + dy, 1f / GRID_ROWS)
                        .coerceIn(startPlacement.y + MIN_HEIGHT, 1f)
                    startPlacement.copy(width = right - startPlacement.x, height = bottom - startPlacement.y)
                } else {
                    val x = snap(startPlacement.x + dx, 1f / GRID_COLUMNS)
                        .coerceIn(0f, 1f - startPlacement.width)
                    val y = snap(startPlacement.y + dy, 1f / GRID_ROWS)
                        .coerceIn(0f, 1f - startPlacement.height)
                    startPlacement.copy(x = x, y = y)
                }
                val id = selectedId
                if (id != null && candidate != placements[id] && (!resizing || !overlapsVisibleKeys(id, candidate))) {
                    placements[id] = candidate
                    onLayoutChanged()
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                finishMove()
                parent.requestDisallowInterceptTouchEvent(false)
                activePointer = -1
                resizing = false
                performClick()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                selectedId?.let { placements[it] = startPlacement }
                parent.requestDisallowInterceptTouchEvent(false)
                onLayoutChanged()
                activePointer = -1
                resizing = false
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

    private fun overlapsVisibleKeys(id: String, candidate: KeyPlacement): Boolean {
        val test = placements.toMutableMap()
        test[id] = candidate
        return hasVisibleOverlap(test)
    }

    private fun hasVisibleOverlap(test: Map<String, KeyPlacement>): Boolean {
        if (test.values.any { it.x < 0f || it.y < 0f || it.x + it.width > 1.0001f ||
                it.y + it.height > 1.0001f }) return true
        val visibleCells = buildList {
            add(KeyboardLayout.cells(width.toFloat(), height.toFloat(), KeyboardPage.LETTERS, test))
            for (category in KeyboardLayout.symbolGroups.indices) {
                add(KeyboardLayout.cells(width.toFloat(), height.toFloat(), KeyboardPage.SYMBOLS,
                    test, symbolCategory = category))
            }
            add(KeyboardLayout.cells(width.toFloat(), height.toFloat(), KeyboardPage.NUMERIC, test))
        }
        for (cells in visibleCells) {
            for (i in cells.indices) for (j in i + 1 until cells.size) {
                val first = cells[i]
                val second = cells[j]
                if (minOf(first.right, second.right) - maxOf(first.left, second.left) > dp(1f) &&
                    minOf(first.bottom, second.bottom) - maxOf(first.top, second.top) > dp(1f)) return true
            }
        }
        return false
    }

    private fun finishMove() {
        val id = selectedId ?: return
        if (resizing) return
        val moved = placements[id] ?: return
        val cells = KeyboardLayout.cells(width.toFloat(), height.toFloat(), page, placements)
        val collisions = cells.filter { cell ->
            cell.key.id != id && minOf(cell.right, moved.x * width + moved.width * width) -
                maxOf(cell.left, moved.x * width) > dp(1f) &&
                minOf(cell.bottom, moved.y * height + moved.height * height) -
                maxOf(cell.top, moved.y * height) > dp(1f)
        }
        when (collisions.size) {
            0 -> if (hasVisibleOverlap(placements)) placements[id] = startPlacement
            1 -> {
                val otherId = collisions.single().key.id
                val other = placements[otherId] ?: defaults[otherId]
                if (other == null) placements[id] = startPlacement
                else {
                    // Exchange positions while retaining each key's independently
                    // configured size. Reject the swap if either rectangle would overlap.
                    val swapped = placements.toMutableMap().apply {
                        put(id, moved.copy(x = other.x, y = other.y,
                            width = startPlacement.width, height = startPlacement.height))
                        put(otherId, other.copy(x = startPlacement.x, y = startPlacement.y))
                    }
                    if (hasVisibleOverlap(swapped)) placements[id] = startPlacement
                    else {
                        placements[id] = swapped.getValue(id)
                        placements[otherId] = swapped.getValue(otherId)
                    }
                }
            }
            else -> placements[id] = startPlacement
        }
        onLayoutChanged()
        invalidate()
    }

    private fun previewLabel(key: KeySpec): String = when (key.action) {
        KeyAction.SHIFT -> "⇧"
        KeyAction.DELETE -> "⌫"
        KeyAction.LANGUAGE -> "🌐"
        KeyAction.SPACE -> key.label
        KeyAction.ENTER -> "↵"
        KeyAction.SYMBOLS -> key.label
        KeyAction.ALPHABET -> key.label
        KeyAction.LITERAL, KeyAction.NUMBER_SYMBOL, KeyAction.SYMBOL_CATEGORY ->
            if (SpaceKeyLabel.matches(key)) key.label else key.outputText ?: key.label
        else -> key.label
    }

    private fun snap(value: Float, step: Float) = (value / step).roundToInt() * step
    private fun dp(value: Float) = value * resources.displayMetrics.density

    private companion object {
        const val GRID_COLUMNS = 20
        const val GRID_ROWS = 8
        const val MIN_WIDTH = 1f / GRID_COLUMNS
        const val MIN_HEIGHT = 1f / GRID_ROWS
    }
}

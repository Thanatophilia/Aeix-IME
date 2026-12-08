package org.aeix.ime

/** Layout units are relative to the whole keyboard, independent of display density. */
internal enum class KeyAction { TEXT, SHIFT, DELETE, SYMBOLS, COMMA, LANGUAGE, SPACE, PERIOD, ENTER }
internal data class KeySpec(val label: String, val action: KeyAction, val weight: Float = 1f)
internal data class KeyRow(val keys: List<KeySpec>, val leading: Float = 0f, val trailing: Float = 0f)
internal data class KeyCell(val key: KeySpec, val left: Float, val top: Float, val right: Float, val bottom: Float) {
    fun contains(x: Float, y: Float) = x >= left && x < right && y >= top && y < bottom
}
internal data class CandidateCell(val index: Int, val text: String,
    val left: Float, val top: Float, val right: Float, val bottom: Float) {
    fun contains(x: Float, y: Float) = x >= left && x < right && y >= top && y < bottom
}
internal data class SegmentationCell(val index: Int, val segmentation: PinyinSegmentation,
    val left: Float, val top: Float, val right: Float, val bottom: Float) {
    fun contains(x: Float, y: Float) = x >= left && x < right && y >= top && y < bottom
}
internal enum class CandidatePageAction { DELETE, PREVIOUS, NEXT, ENTER }
internal data class CandidateActionCell(val action: CandidatePageAction, val enabled: Boolean,
    val left: Float, val top: Float, val right: Float, val bottom: Float) {
    fun contains(x: Float, y: Float) = x >= left && x < right && y >= top && y < bottom
}
internal data class CandidatePageLayout(
    val candidateCells: List<CandidateCell>,
    val segmentationCells: List<SegmentationCell>,
    val actionCells: List<CandidateActionCell>,
    val syllableLabel: CandidateCell
)

internal object KeyboardLayout {
    private fun textRow(labels: List<String>) = labels.map { KeySpec(it, KeyAction.TEXT) }
    private val letters = listOf(
        KeyRow(textRow("qwertyuiop".map(Char::toString))),
        KeyRow(textRow("asdfghjkl".map(Char::toString)), leading = .5f, trailing = .5f),
        KeyRow(listOf(KeySpec("⇧", KeyAction.SHIFT, 1.5f)) +
            textRow("zxcvbnm".map(Char::toString)) + KeySpec("⌫", KeyAction.DELETE, 1.5f))
    )
    private val symbols = listOf(
        KeyRow(textRow("1234567890".map(Char::toString))),
        KeyRow(textRow(listOf("@", "#", "$", "%", "&", "-", "+", "(", ")", "/"))),
        KeyRow(textRow(listOf("=", "*", "\"", "'", ":", ";", "!", "?")) + KeySpec("⌫", KeyAction.DELETE, 2f))
    )
    private val bottom = KeyRow(listOf(
        KeySpec("?123", KeyAction.SYMBOLS, 1.5f),
        KeySpec(",", KeyAction.COMMA, 1f),
        KeySpec("🌐", KeyAction.LANGUAGE, 1f),
        KeySpec("English", KeyAction.SPACE, 4f),
        KeySpec(".", KeyAction.PERIOD, 1f),
        KeySpec("↵", KeyAction.ENTER, 1.5f)
    ))
    fun cells(width: Float, height: Float, symbolPage: Boolean): List<KeyCell> {
        if (width <= 0f || height <= 0f) return emptyList()
        val rows = (if (symbolPage) symbols else letters) + bottom
        val rowHeight = height / rows.size
        return rows.flatMapIndexed { index, row ->
            val unit = width / (row.leading + row.trailing + row.keys.sumOf { it.weight.toDouble() }.toFloat())
            var x = row.leading * unit
            row.keys.map { key ->
                val right = x + key.weight * unit
                KeyCell(key, x, index * rowHeight, right, (index + 1) * rowHeight).also { x = right }
            }
        }
    }

    fun candidatePage(width: Float, height: Float, state: RimeState,
        segmentations: List<PinyinSegmentation>, landscape: Boolean): CandidatePageLayout? {
        if (width <= 0f || height <= 0f || state.candidates.isEmpty()) return null
        val leftWidth = width * if (landscape) .18f else .22f
        val rightWidth = width * if (landscape) .11f else .14f
        val contentLeft = leftWidth
        val contentRight = width - rightWidth
        val centerWidth = (contentRight - contentLeft).coerceAtLeast(1f)
        val columns = minOf(state.candidates.size, if (landscape) 5 else 3)
        val rows = (state.candidates.size + columns - 1) / columns
        val cellWidth = centerWidth / columns
        val cellHeight = height / rows
        val candidates = state.candidates.mapIndexed { index, text ->
            val column = index % columns
            val row = index / columns
            CandidateCell(index, text, contentLeft + column * cellWidth, row * cellHeight,
                contentLeft + (column + 1) * cellWidth, (row + 1) * cellHeight)
        }
        val labelHeight = height * .16f
        val visibleSegmentations = segmentations.take(4)
        val segmentationHeight = if (visibleSegmentations.isEmpty()) 0f
            else (height - labelHeight) / visibleSegmentations.size
        val segments = visibleSegmentations.mapIndexed { index, value ->
            SegmentationCell(index, value, 0f, labelHeight + index * segmentationHeight,
                leftWidth, labelHeight + (index + 1) * segmentationHeight)
        }
        val labels = CandidateCell(-1, "拼音", 0f, 0f, leftWidth, labelHeight)
        val actions = CandidatePageAction.values().mapIndexed { index, action ->
            val enabled = when (action) {
                CandidatePageAction.DELETE, CandidatePageAction.ENTER -> true
                CandidatePageAction.PREVIOUS -> state.page > 0
                CandidatePageAction.NEXT -> !state.lastPage
            }
            CandidateActionCell(action, enabled, contentRight, height * index / 4,
                width, height * (index + 1) / 4)
        }
        return CandidatePageLayout(candidates, segments, actions, labels)
    }
}

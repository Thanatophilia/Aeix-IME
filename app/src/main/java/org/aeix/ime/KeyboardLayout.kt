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

    /** Expanded candidates use the same measured key area and adapt rows to orientation. */
    fun candidateCells(width: Float, height: Float, candidates: List<String>, landscape: Boolean): List<CandidateCell> {
        if (width <= 0f || height <= 0f || candidates.isEmpty()) return emptyList()
        val columns = minOf(candidates.size, if (landscape) 5 else 3)
        val rows = (candidates.size + columns - 1) / columns
        val cellWidth = width / columns
        val cellHeight = height / rows
        return candidates.mapIndexed { index, text ->
            val column = index % columns
            val row = index / columns
            CandidateCell(index, text, column * cellWidth, row * cellHeight,
                (column + 1) * cellWidth, (row + 1) * cellHeight)
        }
    }
}

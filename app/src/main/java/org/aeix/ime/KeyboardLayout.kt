package org.aeix.ime

import android.text.InputType

/** Layout units are relative to the whole keyboard, independent of display density. */
internal enum class KeyAction { TEXT, SHIFT, DELETE, SYMBOLS, ALPHABET, COMMA, LANGUAGE, SPACE, PERIOD, ENTER }
internal enum class KeyboardPage { LETTERS, SYMBOLS, SYMBOLS_MORE, NUMERIC, PHONE }
internal data class KeySpec(
    val label: String,
    val action: KeyAction,
    val weight: Float = 1f,
    val symbolHint: String? = null,
    val flypyHint: String? = null,
    val longPressOptions: List<String>? = null,
    val layoutId: String? = null
) {
    val id: String get() = layoutId ?: action.name + ":" + label
}
internal data class KeyRow(val keys: List<KeySpec>, val leading: Float = 0f, val trailing: Float = 0f)
internal data class KeyCell(val key: KeySpec, val left: Float, val top: Float, val right: Float, val bottom: Float) {
    fun contains(x: Float, y: Float) = x >= left && x < right && y >= top && y < bottom
}

internal fun KeySpec.longPressChoices(chinese: Boolean = false): List<String> {
    longPressOptions?.let { return it }
    return LongPressCharacters.defaults(label, symbolHint, chinese)
}

/** Key bounds as fractions of the editable key area. */
internal data class KeyPlacement(val x: Float, val y: Float, val width: Float, val height: Float)

internal object KeyboardLayout {
    private val symbolHints = mapOf(
        "q" to "1", "w" to "2", "e" to "3", "r" to "4", "t" to "5",
        "y" to "6", "u" to "7", "i" to "8", "o" to "9", "p" to "0",
        "a" to "@", "s" to "#", "d" to "\$", "f" to "%", "g" to "&",
        "h" to "-", "j" to "+", "k" to "(", "l" to ")",
        "z" to "?", "x" to "!", "c" to ",", "v" to ";", "b" to ":",
        "n" to "\"", "m" to "'"
    )
    private val flypyHints = mapOf(
        "q" to "iu", "w" to "ei", "e" to "e", "r" to "uan", "t" to "ue",
        "y" to "un", "u" to "sh", "i" to "ch", "o" to "uo", "p" to "ie",
        "a" to "a", "s" to "ong", "d" to "ai", "f" to "en", "g" to "eng",
        "h" to "ang", "j" to "an", "k" to "ing", "l" to "iang",
        "z" to "ou", "x" to "ia", "c" to "ao", "v" to "zh", "b" to "in",
        "n" to "iao", "m" to "ian"
    )
    private fun textRow(labels: List<String>) = labels.map { label ->
        KeySpec(label, KeyAction.TEXT, symbolHint = symbolHints[label], flypyHint = flypyHints[label])
    }
    private val letters = listOf(
        KeyRow(textRow("qwertyuiop".map(Char::toString))),
        KeyRow(textRow("asdfghjkl".map(Char::toString)), leading = .5f, trailing = .5f),
        KeyRow(listOf(KeySpec("⇧", KeyAction.SHIFT, 1.5f)) +
            textRow("zxcvbnm".map(Char::toString)) + KeySpec("⌫", KeyAction.DELETE, 1.5f))
    )
    private val symbols = listOf(
        KeyRow(textRow("1234567890".map(Char::toString))),
        KeyRow(textRow(listOf("@", "#", "$", "%", "&", "-", "+", "(", ")", "/"))),
        KeyRow(textRow(listOf("=", "*", "\"", "'", ":", ";", "!")) +
            KeySpec("#+=", KeyAction.SYMBOLS) + KeySpec("⌫", KeyAction.DELETE, 2f))
    )
    private val extendedSymbols = listOf(
        KeyRow(textRow(listOf("[", "]", "{", "}", "<", ">", "^", "_", "\\", "|"))),
        KeyRow(textRow(listOf("~", "`", "€", "£", "¥", "•", "©", "®", "°", "…"))),
        KeyRow(textRow(listOf("=", "*", "\"", "'", ":", ";", "?")) +
            KeySpec("123", KeyAction.SYMBOLS) + KeySpec("⌫", KeyAction.DELETE, 2f))
    )
    private val bottom = KeyRow(listOf(
        KeySpec("?123", KeyAction.SYMBOLS, 1.5f, layoutId = "SYMBOLS:?123"),
        KeySpec(",", KeyAction.COMMA, 1f),
        KeySpec("🌐", KeyAction.LANGUAGE, 1f),
        KeySpec("English", KeyAction.SPACE, 4f),
        KeySpec(".", KeyAction.PERIOD, 1f),
        KeySpec("↵", KeyAction.ENTER, 1.5f)
    ))
    fun defaultPlacements(): Map<String, KeyPlacement> =
        (baseCells(1f, 1f, KeyboardPage.LETTERS) + baseCells(1f, 1f, KeyboardPage.SYMBOLS) +
            baseCells(1f, 1f, KeyboardPage.SYMBOLS_MORE))
            .associate { cell ->
                cell.key.id to KeyPlacement(cell.left, cell.top, cell.right - cell.left, cell.bottom - cell.top)
            }

    fun cells(
        width: Float,
        height: Float,
        symbolPage: Boolean,
        placements: Map<String, KeyPlacement> = emptyMap(),
        contents: Map<String, KeyContent> = emptyMap()
    ): List<KeyCell> = cells(width, height,
        if (symbolPage) KeyboardPage.SYMBOLS else KeyboardPage.LETTERS, placements, contents)

    fun cells(
        width: Float,
        height: Float,
        page: KeyboardPage,
        placements: Map<String, KeyPlacement> = emptyMap(),
        contents: Map<String, KeyContent> = emptyMap(),
        inputType: Int = InputType.TYPE_CLASS_NUMBER
    ): List<KeyCell> {
        if (width <= 0f || height <= 0f) return emptyList()
        return baseCells(width, height, page, inputType).map { base ->
            val content = contents[base.key.id]
            val cell = if (content != null && base.key.action == KeyAction.TEXT) {
                val label = content.text ?: base.key.label
                base.copy(key = base.key.copy(label = label, symbolHint = content.hint ?: base.key.symbolHint,
                    flypyHint = flypyHints[label], longPressOptions = content.longPressOptions))
            } else base
            val placement = placements[cell.key.id] ?: return@map cell
            val x = placement.x.coerceIn(0f, .95f)
            val y = placement.y.coerceIn(0f, .875f)
            val right = (x + placement.width.coerceIn(.05f, 1f - x)).coerceAtMost(1f)
            val bottom = (y + placement.height.coerceIn(.125f, 1f - y)).coerceAtMost(1f)
            KeyCell(cell.key, x * width, y * height, right * width, bottom * height)
        }
    }

    fun pageForInputType(inputType: Int): KeyboardPage = when (inputType and InputType.TYPE_MASK_CLASS) {
        InputType.TYPE_CLASS_PHONE -> KeyboardPage.PHONE
        InputType.TYPE_CLASS_NUMBER, InputType.TYPE_CLASS_DATETIME -> KeyboardPage.NUMERIC
        else -> KeyboardPage.LETTERS
    }

    private fun baseCells(width: Float, height: Float, page: KeyboardPage, inputType: Int = 0): List<KeyCell> {
        if (width <= 0f || height <= 0f) return emptyList()
        val rows = when (page) {
            KeyboardPage.LETTERS -> letters + bottom
            KeyboardPage.SYMBOLS -> symbols + bottom.copy(keys = bottom.keys.map {
                if (it.action == KeyAction.SYMBOLS) it.copy(label = "ABC", action = KeyAction.ALPHABET) else it
            })
            KeyboardPage.SYMBOLS_MORE -> extendedSymbols + bottom.copy(keys = bottom.keys.map {
                if (it.action == KeyAction.SYMBOLS) it.copy(label = "ABC", action = KeyAction.ALPHABET) else it
            })
            KeyboardPage.NUMERIC -> numericRows(inputType)
            KeyboardPage.PHONE -> phoneRows()
        }
        val pagePrefix = when (page) {
            KeyboardPage.LETTERS -> "letters:"
            KeyboardPage.SYMBOLS -> "symbols:"
            KeyboardPage.SYMBOLS_MORE -> "symbols-more:"
            KeyboardPage.NUMERIC -> "numeric:"
            KeyboardPage.PHONE -> "phone:"
        }
        val rowHeight = height / rows.size
        return rows.flatMapIndexed { index, row ->
            val unit = width / (row.leading + row.trailing + row.keys.sumOf { it.weight.toDouble() }.toFloat())
            var x = row.leading * unit
            row.keys.map { key ->
                val right = x + key.weight * unit
                val layoutId = if (index < rows.lastIndex) pagePrefix + key.id else key.layoutId ?: key.id
                val layoutKey = key.copy(layoutId = layoutId)
                KeyCell(layoutKey, x, index * rowHeight, right, (index + 1) * rowHeight).also { x = right }
            }
        }
    }

    private fun numericRows(inputType: Int): List<KeyRow> {
        val rows = listOf("123", "456", "789").map { digits ->
            KeyRow(textRow(digits.map(Char::toString)), leading = 1.5f, trailing = 1.5f)
        }
        val inputClass = inputType and InputType.TYPE_MASK_CLASS
        val variation = inputType and InputType.TYPE_MASK_VARIATION
        if (inputClass == InputType.TYPE_CLASS_DATETIME) {
            val separator = when (variation) {
                InputType.TYPE_DATETIME_VARIATION_DATE -> "/"
                InputType.TYPE_DATETIME_VARIATION_TIME -> ":"
                else -> "."
            }
            return rows + KeyRow(listOf(
                KeySpec("ABC", KeyAction.ALPHABET), KeySpec("🌐", KeyAction.LANGUAGE), KeySpec(separator, KeyAction.TEXT),
                KeySpec("0", KeyAction.TEXT, 1.5f), KeySpec("⌫", KeyAction.DELETE), KeySpec("↵", KeyAction.ENTER)
            ))
        }
        val signed = inputType and InputType.TYPE_NUMBER_FLAG_SIGNED != 0
        val decimal = inputType and InputType.TYPE_NUMBER_FLAG_DECIMAL != 0
        val actions = buildList {
            add(KeySpec("ABC", KeyAction.ALPHABET))
            add(KeySpec("🌐", KeyAction.LANGUAGE))
            if (signed) add(KeySpec("-", KeyAction.TEXT))
            add(KeySpec("0", KeyAction.TEXT, if (signed || decimal) 1f else 1.5f))
            if (decimal) add(KeySpec(".", KeyAction.TEXT))
            add(KeySpec("⌫", KeyAction.DELETE))
            add(KeySpec("↵", KeyAction.ENTER))
        }
        return rows + KeyRow(actions)
    }

    private fun phoneRows(): List<KeyRow> {
        val rows = listOf("123", "456", "789").map { digits ->
            KeyRow(textRow(digits.map(Char::toString)), leading = 1.5f, trailing = 1.5f)
        }
        val actions = listOf(
            KeySpec("ABC", KeyAction.ALPHABET), KeySpec("🌐", KeyAction.LANGUAGE), KeySpec("*", KeyAction.TEXT),
            KeySpec("0", KeyAction.TEXT, longPressOptions = listOf("0", "+")),
            KeySpec("#", KeyAction.TEXT), KeySpec("⌫", KeyAction.DELETE), KeySpec("↵", KeyAction.ENTER)
        )
        return rows + KeyRow(actions)
    }
}

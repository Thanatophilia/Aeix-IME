package org.aeix.ime

import android.text.InputType

/** Layout units are relative to the whole keyboard, independent of display density. */
internal enum class KeyAction { TEXT, SHIFT, DELETE, SYMBOLS, ALPHABET, COMMA, LANGUAGE, SPACE, PERIOD, ENTER, LITERAL, NUMBER_SYMBOL, SYMBOL_CATEGORY }
internal enum class KeyboardPage { LETTERS, SYMBOLS, SYMBOLS_MORE, NUMERIC, PHONE }
internal data class KeySpec(
    val label: String,
    val action: KeyAction,
    val weight: Float = 1f,
    val symbolHint: String? = null,
    val flypyHint: String? = null,
    val longPressOptions: List<String>? = null,
    val layoutId: String? = null,
    val outputText: String? = null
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
    val symbolCategories = listOf("中文符号", "数字", "英文", "片假", "数学")
    val symbolGroups = listOf(
        "，。、；：？！…—·“”‘’（）【】《》〈〉〔〕〖〗〘〙〚〛﹏～",
        "0123456789〇零一二三四五六七八九十百千万",
        "@#$%&-+()/=*\"':;!?[]{}<>_\\|~`^.,€£¥•©®",
        "アイウエオカキクケコサシスセソタチツテトナニヌネノハヒフヘホマミムメモヤユヨラリルレロワンー",
        "±×÷=≠≈<>≤≥∞√∑∏∫π°％‰℃℉∴∵∠⊥∥∈∩∪⊂⊃"
    ).map { it.toList().map(Char::toString) }
    val numberSymbols = listOf("-", "+", "=", "/", "*", "#", "(", ")", ":")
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
    private val bottom = KeyRow(listOf(
        KeySpec("?123", KeyAction.SYMBOLS, 1.5f, layoutId = "SYMBOLS:?123"),
        KeySpec(",", KeyAction.COMMA, 1f),
        KeySpec("🌐", KeyAction.LANGUAGE, 1f),
        KeySpec("English", KeyAction.SPACE, 4f),
        KeySpec(".", KeyAction.PERIOD, 1f),
        KeySpec("↵", KeyAction.ENTER, 1.5f)
    ))
    fun defaultPlacements(): Map<String, KeyPlacement> =
        (baseCells(1f, 1f, KeyboardPage.LETTERS) + symbolCategories.indices.flatMap { symbolCells(1f, 1f, it, 0) } +
            numericCells(1f, 1f, KeyboardPage.NUMERIC, numberSymbols.first()))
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
        inputType: Int = InputType.TYPE_CLASS_NUMBER,
        symbolCategory: Int = 0,
        symbolOffset: Int = 0,
        numberSymbol: String? = null
    ): List<KeyCell> {
        if (width <= 0f || height <= 0f) return emptyList()
        val base = when (page) {
            KeyboardPage.SYMBOLS, KeyboardPage.SYMBOLS_MORE -> symbolCells(width, height, symbolCategory, symbolOffset)
            KeyboardPage.NUMERIC, KeyboardPage.PHONE -> {
                val inputClass = inputType and InputType.TYPE_MASK_CLASS
                val variation = inputType and InputType.TYPE_MASK_VARIATION
                val selectedSymbol = numberSymbol ?: when {
                    page == KeyboardPage.PHONE -> "*"
                    inputClass == InputType.TYPE_CLASS_DATETIME && variation == InputType.TYPE_DATETIME_VARIATION_DATE -> "/"
                    inputClass == InputType.TYPE_CLASS_DATETIME && variation == InputType.TYPE_DATETIME_VARIATION_TIME -> ":"
                    else -> "-"
                }
                numericCells(width, height, page, selectedSymbol)
            }
            else -> baseCells(width, height, page, inputType)
        }
        return base.map { base ->
            val content = contents[base.key.id]
            val cell = if (content != null && base.key.action == KeyAction.TEXT) {
                val label = content.text ?: base.key.label
                base.copy(key = base.key.copy(label = label, symbolHint = content.hint ?: base.key.symbolHint,
                    flypyHint = flypyHints[label], longPressOptions = content.longPressOptions))
            } else base
            val placement = placements[cell.key.id] ?: when (cell.key.id) {
                // Reuse the former globe/ABC slots for the page switches after migration.
                "SYMBOLS:NUMERIC" -> placements["LANGUAGE:🌐"]
                "SYMBOLS:BACK" -> placements["SYMBOLS:?123"]
                else -> null
            } ?: return@map cell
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
        val rows = letters + bottom
        val pagePrefix = "letters:"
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

    /** Category strip, scrollable symbol grid, fixed delete, and a compact control row. */
    private fun symbolCells(width: Float, height: Float, category: Int, offset: Int): List<KeyCell> {
        if (width <= 0f || height <= 0f) return emptyList()
        val group = category.coerceIn(symbolCategories.indices)
        val unit = width / 10f
        val headerBottom = height * .19f
        val symbolsTop = headerBottom
        val bottomTop = height * .75f
        val symbolRowHeight = (bottomTop - symbolsTop) / 2f
        val result = mutableListOf<KeyCell>()
        val tabWidth = width / symbolCategories.size
        symbolCategories.forEachIndexed { index, name ->
            result += KeyCell(KeySpec(name, KeyAction.SYMBOL_CATEGORY, layoutId = "symbol-category:$index"),
                index * tabWidth, 0f, (index + 1) * tabWidth, headerBottom)
        }
        val first = offset.coerceIn(0, (symbolGroups[group].size - 1).coerceAtLeast(0))
        var index = first
        for (row in 0..1) for (column in 0..9) {
            val left = column * unit
            if (row == 1 && column == 9) {
                result += KeyCell(KeySpec("⌫", KeyAction.DELETE, layoutId = "symbols:DELETE"),
                    left, symbolsTop + row * symbolRowHeight, width, bottomTop)
            } else {
                symbolGroups[group].getOrNull(index)?.let { label ->
                    result += KeyCell(KeySpec(label, KeyAction.TEXT, layoutId = "symbols:$group:TEXT:$label"),
                        left, symbolsTop + row * symbolRowHeight, left + unit,
                        symbolsTop + (row + 1) * symbolRowHeight)
                }
                index++
            }
        }
        val bottom = listOf(
            KeySpec("返回", KeyAction.ALPHABET, 1.5f, layoutId = "SYMBOLS:BACK"),
            KeySpec(",", KeyAction.COMMA), KeySpec("12\n34", KeyAction.SYMBOLS, layoutId = "SYMBOLS:NUMERIC"),
            KeySpec("English", KeyAction.SPACE, 4f), KeySpec(".", KeyAction.PERIOD), KeySpec("↵", KeyAction.ENTER, 1.5f)
        )
        val total = bottom.sumOf { it.weight.toDouble() }.toFloat()
        var x = 0f
        bottom.forEach { key ->
            val right = x + width * key.weight / total
            result += KeyCell(key, x, bottomTop, right, height)
            x = right
        }
        return result
    }

    /** Three central digit columns align the zero in the middle of the seven-key footer. */
    private fun numericCells(width: Float, height: Float, page: KeyboardPage, numberSymbol: String): List<KeyCell> {
        val unit = width / 7f
        val rowHeight = height / 4f
        val digitWidth = 5f * unit / 3f
        fun cell(key: KeySpec, left: Float, top: Float, right: Float, bottom: Float): KeyCell {
            val id = when (key.action) {
                KeyAction.NUMBER_SYMBOL -> "number:symbol-picker"
                KeyAction.DELETE -> "number:DELETE"
                KeyAction.SYMBOLS -> "number:SYMBOLS"
                KeyAction.ALPHABET -> "number:ALPHABET"
                KeyAction.ENTER -> "number:ENTER"
                KeyAction.TEXT -> "number:TEXT:${key.label}"
                else -> "number:${key.action}:${key.label}"
            }
            return KeyCell(key.copy(layoutId = id), left, top, right, bottom)
        }
        return buildList {
            for (row in 0..2) for (column in 0..2) {
                val left = unit + column * digitWidth
                add(cell(KeySpec((row * 3 + column + 1).toString(), KeyAction.TEXT),
                    left, row * rowHeight, left + digitWidth, (row + 1) * rowHeight))
            }
            add(cell(KeySpec(numberSymbol, KeyAction.NUMBER_SYMBOL), 0f, 0f, unit, 3 * rowHeight))
            listOf(KeySpec("%", KeyAction.LITERAL), KeySpec("空格", KeyAction.LITERAL, outputText = " "), KeySpec("⌫", KeyAction.DELETE))
                .forEachIndexed { row, key ->
                    add(cell(key, 6 * unit, row * rowHeight, width, (row + 1) * rowHeight))
                }
            listOf(
                KeySpec("返回", KeyAction.ALPHABET), KeySpec(",", KeyAction.LITERAL),
                KeySpec("！？#", KeyAction.SYMBOLS),
                KeySpec("0", KeyAction.TEXT, longPressOptions = if (page == KeyboardPage.PHONE) listOf("0", "+") else null),
                KeySpec("=", KeyAction.LITERAL), KeySpec(".", KeyAction.LITERAL), KeySpec("↵", KeyAction.ENTER)
            ).forEachIndexed { column, key ->
                add(cell(key, column * unit, 3 * rowHeight, (column + 1) * unit, height))
            }
        }
    }
}

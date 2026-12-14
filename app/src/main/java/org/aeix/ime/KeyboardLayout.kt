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
internal data class KeyViewport(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width get() = right - left
    val height get() = bottom - top
    fun contains(x: Float, y: Float) = x >= left && x < right && y >= top && y < bottom
}
internal data class KeyCell(val key: KeySpec, val left: Float, val top: Float, val right: Float, val bottom: Float,
    val viewport: KeyViewport? = null) {
    val visibleLeft get() = maxOf(left, viewport?.left ?: left)
    val visibleTop get() = maxOf(top, viewport?.top ?: top)
    val visibleRight get() = minOf(right, viewport?.right ?: right)
    val visibleBottom get() = minOf(bottom, viewport?.bottom ?: bottom)
    val visibleWidth get() = (visibleRight - visibleLeft).coerceAtLeast(0f)
    val visibleHeight get() = (visibleBottom - visibleTop).coerceAtLeast(0f)
    fun contains(x: Float, y: Float) = x >= visibleLeft && x < visibleRight && y >= visibleTop && y < visibleBottom
}

internal fun KeySpec.longPressChoices(chinese: Boolean = false): List<String> {
    longPressOptions?.let { return it }
    return LongPressCharacters.defaults(label, symbolHint, chinese)
}

/** Key bounds as fractions of the editable key area. */
internal data class KeyPlacement(val x: Float, val y: Float, val width: Float, val height: Float)
internal data class SymbolPagePosition(val category: Int, val page: Int)

internal object KeyboardLayout {
    // Compact, searchable groups follow the broad set used by established IMEs.
    // Their labels stay short because the category strip scrolls horizontally.
    val symbolCategories = listOf(
        "中文", "数字", "英文", "片假", "括号", "序号", "数学", "希腊", "单位",
        "货币", "箭头", "图形", "拼音", "注音", "平假", "韩文", "音乐", "其他"
    )
    val symbolGroups = listOf(
        "，。！？…；：、·—～“”‘’《》〈〉【】〔〕（）「」『』〖〗〘〙〚〛﹏﹋＿／＂〃‖々〒※§¶",
        "0123456789０１２３４５６７８９〇零一二三四五六七八九十百千万亿+-−×÷=/%‰",
        ",.!?:;/'\"()[]{}<>@#$%&*+-=_\\|`~^…•°′″§¶©®™",
        "ァアィイゥウェエォオカガキギクグケゲコゴサザシジスズセゼソゾタダチヂッツヅテデトドナニヌネノハバパヒビピフブプヘベペホボポマミムメモャヤュユョヨラリルレロヮワヰヱヲンヴヵヶ・ー",
        "()（）[]［］{}｛｝<>〈〉《》「」『』【】〔〕〖〗〘〙〚〛〝〞﹙﹚﹛﹜﹝﹞〈〉⦅⦆⟨⟩⟦⟧",
        "①②③④⑤⑥⑦⑧⑨⑩⑪⑫⑬⑭⑮⑯⑰⑱⑲⑳❶❷❸❹❺❻❼❽❾❿㊀㊁㊂㊃㊄㊅㊆㊇㊈㊉㈠㈡㈢㈣㈤㈥㈦㈧㈨㈩⑴⑵⑶⑷⑸⑹⑺⑻⑼⑽ⅠⅡⅢⅣⅤⅥⅦⅧⅨⅩ壹贰叁肆伍陆柒捌玖拾",
        "±×÷=≠≈<>≤≥∞√∑∏∫π∂∆∇∴∵∠⊥∥∈∉∩∪⊂⊃⊆⊇∧∨∃∀∅∝∠℃℉°′″‖∣∶",
        "ΑΒΓΔΕΖΗΘΙΚΛΜΝΞΟΠΡΣΤΥΦΧΨΩαβγδεζηθικλμνξοπρστυφχψω",
        "℃℉㎜㎝㎞㎡㎢㎎㎏㎖㎗㎘㏄㎐㎑㎒㎓㎔㎅㎆㎇㎈㎉㎳㎲㎱㎨㎩㏀㏁㏄㏈㏊",
        "¥＄€£₩₹₽₺₫₴₦₱₲₵₡₭₮₸₼₿¤¢＄￠￡￥",
        "←↑→↓↖↗↘↙↔↕⇐⇑⇒⇓⇔⇕↩↪↫↬↶↷⟵⟶⟷➜➝➞➤➔⇦⇧⇨⇩",
        "●○◎◉◌◍◐◑◒◓◔◕■□▪▫◆◇◈▲△▼▽▶▷◀◁★☆✦✧✩✪♥♡♠♣♦♪♫☀☁☂☃☯✓✔✕✖",
        "āáǎàēéěèīíǐìōóǒòūúǔùǖǘǚǜĀÁǍÀĒÉĚÈĪÍǏÌŌÓǑÒŪÚǓÙǕǗǙǛüÜêÊńňňḿ",
        "ㄅㄆㄇㄈㄉㄊㄋㄌㄍㄎㄏㄐㄑㄒㄓㄔㄕㄖㄗㄘㄙㄚㄛㄜㄝㄞㄟㄠㄡㄢㄣㄤㄥㄦㄧㄨㄩ˙ˊˇˋˉ",
        "ぁあぃいぅうぇえぉおかがきぎくぐけげこごさざしじすずせぜそぞたただちぢっつづてでとどなにぬねのはばぱひびぴふぶぷへべぺほぼぽまみむめもゃやゅゆょよらりるれろゎわゐゑをん",
        "ㄱㄲㄳㄴㄵㄶㄷㄸㄹㄺㄻㄼㄽㄾㄿㅀㅁㅂㅃㅄㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎㅏㅐㅑㅒㅓㅔㅕㅖㅗㅘㅙㅚㅛㅜㅝㅞㅟㅠㅡㅢㅣ",
        "♪♫♬♩♭♮♯𝄞𝄢𝄪𝄫𝄐𝄑𝄒𝄓𝄔𝄕𝄖𝄗𝄘𝄙𝄚𝄛𝄜𝄝𝄟",
        "※〓〒〠〶〄〆〇々〃〱〲〳〴〵ゝゞヽヾ〻〼〽〿۞۩࿓࿔࿕"
    ).map { text ->
        // Supplementary music and other symbols occupy two UTF-16 code units.
        buildList {
            var offset = 0
            while (offset < text.length) {
                val end = offset + Character.charCount(text.codePointAt(offset))
                add(text.substring(offset, end))
                offset = end
            }
        }.distinct()
    }
    val numberSymbols = listOf("-", "+", "=", "/", "*", "#", "(", ")", ":", "%", ".", ",", "×", "÷", "±", "@", "&", "!", "?", "[", "]", "{", "}", "<", ">")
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
        (baseCells(1f, 1f, KeyboardPage.LETTERS) + symbolCells(1f, 1f, 0, 0f, 0f) +
            numericCells(1f, 1f, KeyboardPage.NUMERIC, 0f))
            .filter { it.viewport == null }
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
        symbolPageOffset: Float = 0f,
        categoryScrollOffset: Float = 0f,
        numberSymbolOffset: Float? = null
    ): List<KeyCell> {
        if (width <= 0f || height <= 0f) return emptyList()
        val base = when (page) {
            KeyboardPage.SYMBOLS, KeyboardPage.SYMBOLS_MORE -> symbolCells(width, height, symbolCategory, symbolPageOffset, categoryScrollOffset)
            KeyboardPage.NUMERIC, KeyboardPage.PHONE -> {
                val inputClass = inputType and InputType.TYPE_MASK_CLASS
                val variation = inputType and InputType.TYPE_MASK_VARIATION
                val selectedIndex = when {
                    page == KeyboardPage.PHONE -> "*"
                    inputClass == InputType.TYPE_CLASS_DATETIME && variation == InputType.TYPE_DATETIME_VARIATION_DATE -> "/"
                    inputClass == InputType.TYPE_CLASS_DATETIME && variation == InputType.TYPE_DATETIME_VARIATION_TIME -> ":"
                    else -> "-"
                }
                val startOffset = numberSymbolOffset ?: numberSymbols.indexOf(selectedIndex).coerceAtLeast(0).toFloat()
                numericCells(width, height, page, startOffset)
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
            // Scrolling cells own their geometry. Old saved positions cannot pin them
            // in place or undo the numeric grid/zero alignment.
            if (cell.viewport != null || page == KeyboardPage.NUMERIC || page == KeyboardPage.PHONE ||
                page == KeyboardPage.SYMBOLS && (cell.key.action == KeyAction.SYMBOL_CATEGORY ||
                    cell.key.action == KeyAction.DELETE || cell.top >= height * .75f)) return@map cell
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

    // Match Fcitx5's high-density picker: 28 symbols in a 10 × 3 grid.
    const val SYMBOL_COLUMNS = 10
    const val SYMBOL_VISIBLE_ROWS = 3
    private const val SYMBOL_BACKSPACE_ROW = SYMBOL_VISIBLE_ROWS - 1
    private const val SYMBOL_BACKSPACE_WIDTH_RATIO = .15f
    const val SYMBOL_PAGE_SLOTS = 28
    const val CATEGORY_VISIBLE_TABS = 5.25f
    const val NUMBER_VISIBLE_SYMBOLS = 4

    internal fun symbolViewport(width: Float, height: Float) = KeyViewport(0f, height * .10f, width, height * .75f)
    internal fun categoryViewport(width: Float, height: Float) = KeyViewport(0f, 0f, width, height * .10f)
    internal fun numberViewport(width: Float, height: Float) = KeyViewport(0f, 0f, width * .15f, height * .75f)
    internal fun symbolRowHeight(height: Float) = (height * .65f) / SYMBOL_VISIBLE_ROWS
    internal fun numberSymbolRowHeight(height: Float) = (height * .75f) / NUMBER_VISIBLE_SYMBOLS
    internal fun maxNumberSymbolRows() = (numberSymbols.size - NUMBER_VISIBLE_SYMBOLS).coerceAtLeast(0).toFloat()
    internal fun symbolPageCount(category: Int): Int =
        ((symbolGroups[category.coerceIn(symbolGroups.indices)].size + SYMBOL_PAGE_SLOTS - 1) /
            SYMBOL_PAGE_SLOTS).coerceAtLeast(1)

    internal fun maxSymbolPage(category: Int): Float = (symbolPageCount(category) - 1).toFloat()

    internal fun adjacentSymbolPage(category: Int, page: Int, direction: Int): SymbolPagePosition? {
        val group = category.coerceIn(symbolGroups.indices)
        val current = page.coerceIn(0, symbolPageCount(group) - 1)
        return when {
            direction > 0 && current < symbolPageCount(group) - 1 -> SymbolPagePosition(group, current + 1)
            direction > 0 && group < symbolGroups.lastIndex -> SymbolPagePosition(group + 1, 0)
            direction < 0 && current > 0 -> SymbolPagePosition(group, current - 1)
            direction < 0 && group > 0 -> SymbolPagePosition(group - 1, symbolPageCount(group - 1) - 1)
            else -> null
        }
    }

    /** The header is a short shared rail; symbols are shown as horizontal snapped pages. */
    private fun symbolCells(width: Float, height: Float, category: Int, pageOffset: Float, categoryOffset: Float): List<KeyCell> {
        if (width <= 0f || height <= 0f) return emptyList()
        val group = category.coerceIn(symbolCategories.indices)
        val unit = width / SYMBOL_COLUMNS
        val viewport = symbolViewport(width, height)
        val headerBottom = viewport.top
        val symbolsTop = viewport.top
        val bottomTop = height * .75f
        val symbolRowHeight = viewport.height / SYMBOL_VISIBLE_ROWS
        val result = mutableListOf<KeyCell>()
        val visibleTabs = CATEGORY_VISIBLE_TABS
        val tabWidth = width / visibleTabs
        val safeCategoryOffset = categoryOffset.coerceIn(0f, (symbolCategories.size - visibleTabs).coerceAtLeast(0f))
        val firstTab = safeCategoryOffset.toInt()
        val lastTab = (firstTab + visibleTabs.toInt() + 2).coerceAtMost(symbolCategories.size)
        for (index in firstTab until lastTab) {
            val name = symbolCategories[index]
            val left = (index - safeCategoryOffset) * tabWidth
            if (left < width) result += KeyCell(KeySpec(name, KeyAction.SYMBOL_CATEGORY, layoutId = "symbol-category:$index"),
                left, 0f, left + tabWidth, headerBottom, categoryViewport(width, height))
        }
        val symbols = symbolGroups[group]
        val safePage = pageOffset.coerceIn(0f, maxSymbolPage(group)).toInt()
        val pageStart = safePage * SYMBOL_PAGE_SLOTS
        val deleteHeight = symbolRowHeight
        val deleteTop = symbolsTop + SYMBOL_BACKSPACE_ROW * symbolRowHeight
        val finalRowCount = SYMBOL_PAGE_SLOTS - SYMBOL_COLUMNS * (SYMBOL_VISIBLE_ROWS - 1)
        val finalRowUnit = width * (1f - SYMBOL_BACKSPACE_WIDTH_RATIO) / finalRowCount
        for (slot in 0 until SYMBOL_PAGE_SLOTS) {
            val index = pageStart + slot
            if (index >= symbols.size) continue
            val column = slot % SYMBOL_COLUMNS
            val row = slot / SYMBOL_COLUMNS
            val rowUnit = if (row == SYMBOL_BACKSPACE_ROW) finalRowUnit else unit
            val left = column * rowUnit
            val top = symbolsTop + row * symbolRowHeight
            if (top < viewport.bottom - .01f &&
                top + symbolRowHeight > viewport.top + .01f) {
                result += KeyCell(KeySpec(symbols[index], KeyAction.TEXT, layoutId = "symbols:$group:TEXT:${symbols[index]}"),
                    left, top, left + rowUnit, top + symbolRowHeight, viewport)
            }
        }
        // Fcitx5 gives Backspace 15% of the width in the lower-right of the final row.
        result += KeyCell(KeySpec("⌫", KeyAction.DELETE, layoutId = "symbols:DELETE"),
            width * (1f - SYMBOL_BACKSPACE_WIDTH_RATIO), deleteTop, width, deleteTop + deleteHeight)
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

    /** Fixed 1.5-key side rails leave a centered three-column digit field. */
    private fun numericCells(width: Float, height: Float, page: KeyboardPage, numberSymbolOffset: Float): List<KeyCell> {
        val unit = width / 10f
        val rowHeight = height / 4f
        val sideWidth = 1.5f * unit
        val digitWidth = (width - sideWidth * 2f) / 3f
        fun cell(key: KeySpec, left: Float, top: Float, right: Float, bottom: Float): KeyCell {
            val id = when (key.action) {
                KeyAction.NUMBER_SYMBOL -> key.layoutId ?: "number:symbol-picker"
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
                val left = sideWidth + column * digitWidth
                add(cell(KeySpec((row * 3 + column + 1).toString(), KeyAction.TEXT),
                    left, row * rowHeight, left + digitWidth, (row + 1) * rowHeight))
            }
            val viewport = numberViewport(width, height)
            val symbolRowHeight = viewport.height / NUMBER_VISIBLE_SYMBOLS
            val maxNumberOffset = (numberSymbols.size - NUMBER_VISIBLE_SYMBOLS).coerceAtLeast(0).toFloat()
            val safeNumberOffset = numberSymbolOffset.coerceIn(0f, maxNumberOffset)
            val firstNumber = safeNumberOffset.toInt()
            val partialNumber = safeNumberOffset - firstNumber
            for (row in 0..NUMBER_VISIBLE_SYMBOLS) {
                val symbolIndex = firstNumber + row
                val top = (row - partialNumber) * symbolRowHeight
                numberSymbols.getOrNull(symbolIndex)?.let { symbol ->
                    if (top < viewport.bottom - .01f) add(cell(KeySpec(symbol, KeyAction.NUMBER_SYMBOL, layoutId = "number:symbol-picker:$symbolIndex"),
                        0f, top, sideWidth, top + symbolRowHeight).copy(viewport = viewport))
                }
            }
            listOf(KeySpec("%", KeyAction.LITERAL), KeySpec("空格", KeyAction.LITERAL, outputText = " "), KeySpec("⌫", KeyAction.DELETE))
                .forEachIndexed { row, key ->
                    add(cell(key, width - sideWidth, row * rowHeight, width, (row + 1) * rowHeight))
                }
            val footerSideKeyWidth = 1.5f * unit
            val footerMiddleKeyWidth = (width - footerSideKeyWidth * 2f - digitWidth) / 4f
            val bottomKeys = listOf(
                KeySpec("返回", KeyAction.ALPHABET), KeySpec(",", KeyAction.LITERAL),
                KeySpec("！？#", KeyAction.SYMBOLS),
                KeySpec("0", KeyAction.TEXT, longPressOptions = if (page == KeyboardPage.PHONE) listOf("0", "+") else null),
                KeySpec("=", KeyAction.LITERAL), KeySpec(".", KeyAction.LITERAL), KeySpec("↵", KeyAction.ENTER)
            )
            var x = 0f
            bottomKeys.forEachIndexed { index, key ->
                val keyWidth = when (index) {
                    0, bottomKeys.lastIndex -> footerSideKeyWidth
                    3 -> digitWidth
                    else -> footerMiddleKeyWidth
                }
                val left = x
                val right = left + keyWidth
                add(cell(key, left, 3 * rowHeight, right, height))
                x = right
            }
        }
    }
}

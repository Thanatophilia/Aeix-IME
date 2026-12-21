package org.aeix.ime

import org.junit.Assert.*
import org.junit.Test
import android.text.InputType

class KeyboardLayoutTest {
    @Test fun simplifiedSymbolGroupsKeepFractionsAndArtworkSymbolsAndMigrateOldNames() {
        assertEquals(22, KeyboardLayout.symbolCategories.size)
        assertFalse(KeyboardLayout.symbolCategories.contains("分数"))
        assertFalse(listOf("星形", "爱心", "天气", "装饰", "棋牌").any {
            it in KeyboardLayout.symbolCategories
        })
        val groups = KeyboardLayout.symbolCategories.zip(KeyboardLayout.symbolGroups).toMap()
        assertTrue(groups.getValue("数学").containsAll(listOf("½", "⅓", "¾", "√")))
        assertTrue(groups.getValue("图案").containsAll(listOf("★", "♡", "☀", "❀", "♠", "⚅")))
        assertEquals("数学", KeyboardPagePrefs.migratedCategoryName("分数"))
        assertEquals("图案", KeyboardPagePrefs.migratedCategoryName("星形"))
        assertEquals("symbols:数学:TEXT:½", KeyboardLayoutPrefs.migrateKeyId("symbols:分数:TEXT:½"))
        assertEquals("symbols:图案:TEXT:★", KeyboardLayoutPrefs.migrateKeyId("symbols:星形:TEXT:★"))
        assertEquals("symbols:常用:TEXT:，", KeyboardLayoutPrefs.migrateKeyId("symbols:常用:TEXT:，"))
        assertEquals("symbols:最近:TEXT:😀", KeyboardLayoutPrefs.migrateKeyId("symbols:最近:TEXT:😀"))
        assertEquals("symbols:图案:TEXT:★", KeyboardLayoutPrefs.migrateKeyId("symbols:12:TEXT:★"))
    }

    @Test fun candidateBatchPreservesTextCommentsAndWhetherMoreItemsRemain() {
        val batch = RimeCandidateBatch.parse(arrayOf("1", "你好", "名词", "你", ""))
        assertEquals(listOf(RimeCandidate("你好", "名词"), RimeCandidate("你", "")), batch.candidates)
        assertTrue(batch.hasMore)
        assertFalse(RimeCandidateBatch.parse(arrayOf("0")).hasMore)
    }

    @Test fun allKeysHaveIndependentVisibleTouchAreas() {
        for ((width, height) in listOf(320f to 256f, 412f to 256f, 900f to 184f)) {
            for (symbols in listOf(false, true)) {
                val keys = KeyboardLayout.cells(width, height, symbols)
                if (!symbols) assertEquals(34, keys.size)
                keys.forEach { cell ->
                    assertTrue(cell.right > cell.left && cell.bottom > cell.top)
                    assertTrue(cell.visibleLeft >= 0 && cell.visibleTop >= 0 && cell.visibleRight <= width + .01f && cell.visibleBottom <= height + .01f)
                    val centerX = (cell.visibleLeft + cell.visibleRight) / 2
                    val centerY = (cell.visibleTop + cell.visibleBottom) / 2
                    val hit = keys.asReversed().firstOrNull { it.contains(centerX, centerY) }
                    val backspace = keys.lastOrNull { it.key.action == KeyAction.DELETE }
                    if (symbols && cell.key.action == KeyAction.TEXT && cell.viewport != null &&
                        backspace?.contains(centerX, centerY) == true) {
                        assertSame(backspace, hit)
                    } else {
                        assertSame(cell, hit)
                    }
                }
                for (i in keys.indices) for (j in i + 1 until keys.size) {
                    val a = keys[i]; val b = keys[j]
                    val overlaps = minOf(a.visibleRight, b.visibleRight) - maxOf(a.visibleLeft, b.visibleLeft) > .01f &&
                        minOf(a.visibleBottom, b.visibleBottom) - maxOf(a.visibleTop, b.visibleTop) > .01f
                    assertFalse("${if (symbols) "symbols" else "letters"} overlap ${a.key.label} and ${b.key.label}", overlaps)
                }
            }
        }
    }

    @Test fun categorizedSymbolAndNineKeyNumericPagesHaveUsableNonOverlappingKeys() {
        val numberType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED or
            InputType.TYPE_NUMBER_FLAG_DECIMAL
        assertEquals(KeyboardPage.LETTERS, KeyboardLayout.pageForInputType(InputType.TYPE_CLASS_TEXT))
        assertEquals(KeyboardPage.NUMERIC, KeyboardLayout.pageForInputType(numberType))
        assertEquals(KeyboardPage.NUMERIC, KeyboardLayout.pageForInputType(InputType.TYPE_CLASS_DATETIME))
        assertEquals(KeyboardPage.PHONE, KeyboardLayout.pageForInputType(InputType.TYPE_CLASS_PHONE))

        val cases = listOf(
            KeyboardPage.SYMBOLS to InputType.TYPE_CLASS_TEXT,
            KeyboardPage.SYMBOLS_MORE to InputType.TYPE_CLASS_TEXT,
            KeyboardPage.NUMERIC to numberType,
            KeyboardPage.PHONE to InputType.TYPE_CLASS_PHONE
        )
        for ((page, inputType) in cases) {
            val cells = KeyboardLayout.cells(360f, 240f, page, inputType = inputType)
            cells.forEachIndexed { index, cell ->
                assertTrue("$page has a positive key target", cell.right > cell.left && cell.bottom > cell.top)
                for (other in cells.drop(index + 1)) {
                    val overlaps = minOf(cell.visibleRight, other.visibleRight) - maxOf(cell.visibleLeft, other.visibleLeft) > .01f &&
                        minOf(cell.visibleBottom, other.visibleBottom) - maxOf(cell.visibleTop, other.visibleTop) > .01f
                    assertFalse("$page overlaps ${cell.key.label} and ${other.key.label}", overlaps)
                }
            }
        }

        val firstSymbols = KeyboardLayout.cells(360f, 240f, KeyboardPage.SYMBOLS)
        assertEquals(listOf("最近", "常用", "中文", "英文", "括号", "序号"),
            KeyboardLayout.symbolCategories.take(6))
        assertEquals(KeyboardLayout.symbolCategories.size, KeyboardLayout.symbolGroups.size)
        assertFalse(KeyboardLayout.symbolCategories.contains("数字"))
        val groupedSymbols = KeyboardLayout.symbolGroups.flatten()
        assertTrue(groupedSymbols.none { it in "0123456789０１２３４５６７８９零〇一二三四五六七八九十百千万亿壹贰叁肆伍陆柒捌玖拾" })
        val groupsByName = KeyboardLayout.symbolCategories.zip(KeyboardLayout.symbolGroups).toMap()
        assertTrue(groupsByName.getValue("序号").contains("①"))
        assertTrue(groupsByName.getValue("上下标").contains("₀"))
        assertTrue(groupsByName.getValue("数学").contains("½"))
        assertTrue(groupsByName.getValue("图案").containsAll(listOf("★", "♡", "☀")))
        assertTrue(groupsByName.getValue("常用").containsAll(listOf("，", "。", "@", "#", "?", "/", "_")))
        assertTrue(groupsByName.getValue("常用").none { it in listOf("©", "™", "☢") })
        assertTrue(groupsByName.getValue("杂项").containsAll(listOf("©", "™", "☢")))
        assertTrue(groupsByName.getValue("平假").containsAll(listOf("じ", "ず", "ぴ", "ゔ")))
        assertTrue(groupsByName.getValue("片假").containsAll(listOf("ジ", "ズ", "ピ", "ヴ")))
        assertEquals(0,
            firstSymbols.count { it.key.action == KeyAction.SYMBOL_CATEGORY })
        assertTrue(firstSymbols.any { it.key.label == "，" })
        assertTrue(firstSymbols.any { it.key.action == KeyAction.DELETE })
        assertTrue(firstSymbols.any { it.key.action == KeyAction.ALPHABET && it.key.label == "返回" })
        assertTrue(firstSymbols.any { it.key.action == KeyAction.SYMBOLS && it.key.label == "12\n34" })
        val letterKeys = KeyboardLayout.cells(360f, 240f, KeyboardPage.LETTERS)
        val letterMode = letterKeys.first { it.key.action == KeyAction.SYMBOLS }
        val letterEnter = letterKeys.single { it.key.action == KeyAction.ENTER }
        val letterDelete = letterKeys.single { it.key.action == KeyAction.DELETE }
        val symbolViewport = firstSymbols.first { it.viewport != null }.viewport!!
        val symbolDelete = firstSymbols.single { it.key.action == KeyAction.DELETE }
        val symbolBack = firstSymbols.single { it.key.id == "SYMBOLS:BACK" }
        val symbolNumeric = firstSymbols.single { it.key.id == "SYMBOLS:NUMERIC" }
        val symbolEnter = firstSymbols.single { it.key.action == KeyAction.ENTER }
        assertSame(symbolDelete, firstSymbols.asReversed().first { it.contains(
            (symbolDelete.left + symbolDelete.right) / 2f, (symbolDelete.top + symbolDelete.bottom) / 2f) })
        assertEquals(0f, symbolViewport.top, .01f)
        assertEquals(360f, symbolViewport.right, .01f)
        assertEquals(180f, symbolViewport.bottom, .01f)
        assertEquals(306f, symbolDelete.left, .01f)
        assertEquals(120f, symbolDelete.top, .01f)
        assertEquals(360f, symbolDelete.right, .01f)
        assertEquals(180f, symbolDelete.bottom, .01f)
        assertEquals(54f, symbolDelete.right - symbolDelete.left, .01f)
        assertEquals(KeyboardLayout.symbolRowHeight(240f),
            symbolDelete.bottom - symbolDelete.top, .01f)
        assertEquals(10, KeyboardLayout.SYMBOL_COLUMNS)
        assertEquals(3, KeyboardLayout.SYMBOL_VISIBLE_ROWS)
        assertEquals(28, KeyboardLayout.SYMBOL_PAGE_SLOTS)
        val lastRowSymbols = firstSymbols.filter { it.key.action == KeyAction.TEXT && it.viewport != null &&
            it.top >= symbolDelete.top }
        assertEquals(8, lastRowSymbols.size)
        assertEquals(symbolDelete.left, lastRowSymbols.maxOf { it.right }, .01f)
        assertEquals(letterMode.right - letterMode.left, symbolBack.right - symbolBack.left, .01f)
        assertEquals(letterEnter.right - letterEnter.left, symbolEnter.right - symbolEnter.left, .01f)
        assertEquals(36f, symbolNumeric.right - symbolNumeric.left, .01f)
        KeyboardLayout.symbolGroups.indices.forEach { category ->
            val visibleAcrossPages = mutableListOf<String>()
            val pageCount = KeyboardLayout.symbolPageCount(category)
            assertEquals(pageCount - 1f, KeyboardLayout.maxSymbolPage(category), .001f)
            for (pageIndex in 0 until pageCount) {
                val pageCells = KeyboardLayout.cells(360f, 240f, KeyboardPage.SYMBOLS,
                    symbolCategory = category, symbolPageOffset = pageIndex.toFloat())
                val delete = pageCells.single { it.key.action == KeyAction.DELETE }
                val pageSymbols = pageCells.filter { it.key.action == KeyAction.TEXT && it.viewport != null }
                val expected = KeyboardLayout.symbolGroups[category]
                    .drop(pageIndex * KeyboardLayout.SYMBOL_PAGE_SLOTS)
                    .take(KeyboardLayout.SYMBOL_PAGE_SLOTS)
                assertEquals("Category $category page $pageIndex contains its horizontal slice",
                    expected, pageSymbols.map { it.key.label })
                assertTrue("Category $category page $pageIndex keeps Backspace clear",
                    pageSymbols.none { it.left < delete.right && it.right > delete.left &&
                        it.top < delete.bottom && it.bottom > delete.top })
                visibleAcrossPages += pageSymbols.map { it.key.label }
            }
            assertEquals("Category $category exposes every symbol across horizontal pages",
                KeyboardLayout.symbolGroups[category], visibleAcrossPages)
        }
        assertTrue(KeyboardLayout.cells(360f, 240f, KeyboardPage.SYMBOLS, symbolCategory = KeyboardLayout.symbolCategories.indexOf("英文"))
            .any { it.key.label == "@" })
        assertTrue(KeyboardLayout.cells(360f, 240f, KeyboardPage.SYMBOLS, symbolCategory = KeyboardLayout.symbolCategories.indexOf("片假"))
            .any { it.key.label == "ァ" })
        assertTrue(KeyboardLayout.cells(360f, 240f, KeyboardPage.SYMBOLS, symbolCategory = KeyboardLayout.symbolCategories.indexOf("数学"))
            .any { it.key.label == "√" })
        val chineseCategory = KeyboardLayout.symbolCategories.indexOf("中文")
        val firstChinesePage = KeyboardLayout.cells(360f, 240f, KeyboardPage.SYMBOLS,
            symbolCategory = chineseCategory)
        val secondChinesePage = KeyboardLayout.cells(360f, 240f, KeyboardPage.SYMBOLS,
            symbolCategory = chineseCategory, symbolPageOffset = 1f)
        assertNotEquals(firstChinesePage.filter { it.viewport != null }.map { it.key.label },
            secondChinesePage.filter { it.viewport != null }.map { it.key.label })

        val numeric = KeyboardLayout.cells(360f, 240f, KeyboardPage.NUMERIC, inputType = numberType)
        assertEquals("1", numeric.first().key.label)
        assertEquals(KeyAction.NUMBER_SYMBOL, numeric.first { it.key.action == KeyAction.NUMBER_SYMBOL }.key.action)
        assertTrue(numeric.any { it.key.label == "." && it.key.action == KeyAction.LITERAL })
        assertTrue(numeric.any { it.key.action == KeyAction.ALPHABET })
        assertEquals(7, numeric.filter { it.top >= 180f }.size)
        assertTrue(numeric.any { it.key.label == "%" })
        val numericSpace = numeric.first { it.key.outputText == " " }
        assertEquals("␣", numericSpace.key.label)
        assertEquals(KeyAction.LITERAL, numericSpace.key.action)
        val zero = numeric.first { it.key.label == "0" }
        assertEquals(180f, zero.top, .01f)
        assertEquals(360f / 2, (zero.left + zero.right) / 2, .01f)
        val middleDigit = numeric.first { it.key.label == "2" }
        assertEquals(middleDigit.left, zero.left, .01f)
        assertEquals(middleDigit.right, zero.right, .01f)
        val numericDelete = numeric.single { it.key.action == KeyAction.DELETE }
        val numericBack = numeric.single { it.key.action == KeyAction.ALPHABET }
        val numericEnter = numeric.single { it.key.action == KeyAction.ENTER }
        val numericRail = KeyboardLayout.numberViewport(360f, 240f)
        assertEquals(54f, numericRail.right, .01f)
        assertEquals(letterMode.right - letterMode.left, numericBack.right - numericBack.left, .01f)
        assertEquals(letterEnter.right - letterEnter.left, numericEnter.right - numericEnter.left, .01f)
        assertEquals(letterDelete.left, numericDelete.left, .01f)
        assertEquals(letterDelete.top, numericDelete.top, .01f)
        assertEquals(letterDelete.right, numericDelete.right, .01f)
        assertEquals(letterDelete.bottom, numericDelete.bottom, .01f)
        assertEquals(4, numeric.count { it.key.action == KeyAction.NUMBER_SYMBOL })
        assertEquals("1 2 3 4 5 6 7 8 9", (1..9).joinToString(" ") { digit ->
            numeric.first { it.key.label == digit.toString() }.key.label
        })
        val phone = KeyboardLayout.cells(360f, 240f, KeyboardPage.PHONE, inputType = InputType.TYPE_CLASS_PHONE)
        assertTrue(listOf("*", "0", "！？#").all { label -> phone.any { it.key.label == label } })
        assertEquals(listOf("0", "+"), phone.first { it.key.label == "0" }.key.longPressChoices())
        val date = KeyboardLayout.cells(360f, 240f, KeyboardPage.NUMERIC,
            inputType = InputType.TYPE_CLASS_DATETIME or InputType.TYPE_DATETIME_VARIATION_DATE)
        val time = KeyboardLayout.cells(360f, 240f, KeyboardPage.NUMERIC,
            inputType = InputType.TYPE_CLASS_DATETIME or InputType.TYPE_DATETIME_VARIATION_TIME)
        assertEquals("/", date.first { it.key.action == KeyAction.NUMBER_SYMBOL }.key.label)
        assertEquals(":", time.first { it.key.action == KeyAction.NUMBER_SYMBOL }.key.label)
    }

    @Test fun recentSymbolsAppearInTheFirstSymbolPage() {
        val emptyRecent = KeyboardLayout.cells(360f, 240f, KeyboardPage.SYMBOLS,
            symbolCategory = SymbolCatalog.RECENT_CATEGORY_INDEX)
        assertTrue(emptyRecent.none { it.key.action == KeyAction.TEXT && it.viewport != null })

        val recent = listOf("?", "😀", "，")
        val recentCells = KeyboardLayout.cells(360f, 240f, KeyboardPage.SYMBOLS,
            symbolCategory = SymbolCatalog.RECENT_CATEGORY_INDEX, recentSymbols = recent)
        assertEquals(recent, recentCells.filter { it.key.action == KeyAction.TEXT && it.viewport != null }
            .map { it.key.label })
    }

    @Test fun horizontalPagesTraverseEachGroupBeforeEnteringTheNextAndReturnInReverseOrder() {
        val expected = KeyboardLayout.symbolGroups.indices.flatMap { category ->
            (0 until KeyboardLayout.symbolPageCount(category)).map { SymbolPagePosition(category, it) }
        }
        var position: SymbolPagePosition? = expected.first()
        val forward = mutableListOf<SymbolPagePosition>()
        repeat(expected.size) {
            val current = requireNotNull(position)
            forward += current
            position = KeyboardLayout.adjacentSymbolPage(current.category, current.page, 1)
        }
        assertEquals(expected, forward)
        assertNull("The last group has an end", position)
        position = expected.last()
        val backward = mutableListOf<SymbolPagePosition>()
        repeat(expected.size) {
            val current = requireNotNull(position)
            backward += current
            position = KeyboardLayout.adjacentSymbolPage(current.category, current.page, -1)
        }
        assertEquals(expected.reversed(), backward)
        assertNull("The first group has a start", position)
    }

    @Test fun browsingKeepsFooterAndDeleteGeometryAndMovesOnlyTheRequestedRail() {
        for ((width, height) in listOf(320f to 256f, 412f to 256f, 900f to 184f)) {
            val letters = KeyboardLayout.cells(width, height, KeyboardPage.LETTERS)
            val symbols = KeyboardLayout.cells(width, height, KeyboardPage.SYMBOLS)
            val moving = KeyboardLayout.cells(width, height, KeyboardPage.SYMBOLS,
                symbolCategory = 4, symbolPageOffset = 1f)
            val originalFooter = letters.filter { it.top >= height * .75f }
            val footer = symbols.filter { it.top >= height * .75f && it.viewport == null }
            originalFooter.zip(footer).forEach { (original, actual) ->
                assertEquals(original.left, actual.left, .01f)
                assertEquals(original.top, actual.top, .01f)
                assertEquals(original.right, actual.right, .01f)
                assertEquals(original.bottom, actual.bottom, .01f)
            }
            assertEquals(footer.map { it.key.id }, moving.filter { it.viewport == null && it.top >= height * .75f }.map { it.key.id })
            assertEquals(symbols.single { it.key.action == KeyAction.DELETE }, moving.single { it.key.action == KeyAction.DELETE })
            assertTrue(moving.none { it.key.action == KeyAction.SYMBOL_CATEGORY })
            assertEquals(22, KeyboardLayout.symbolCategories.size)
            assertTrue(KeyboardLayout.symbolGroups.flatten().all { it.codePointCount(0, it.length) == 1 })
            val rail = KeyboardLayout.cells(width, height, KeyboardPage.NUMERIC, numberSymbolOffset = .4f)
            assertEquals(KeyboardLayout.numberSymbolRowHeight(height) * -.4f, rail.first { it.key.action == KeyAction.NUMBER_SYMBOL }.top, .01f)
        }
    }

    @Test fun customKeyBoundsDriveBothTheVisibleCellAndItsHitArea() {
        val placements = KeyboardLayout.defaultPlacements().toMutableMap()
        val qId = "letters:TEXT:q"
        val original = placements.getValue(qId)
        val adjusted = KeyPlacement(x = .05f, y = .25f, width = .05f, height = .25f)
        placements[qId] = adjusted

        val cells = KeyboardLayout.cells(400f, 240f, symbolPage = false, placements = placements)
        val q = cells.single { it.key.id == qId }
        assertEquals(adjusted.x * 400f, q.left, .01f)
        assertEquals(adjusted.y * 240f, q.top, .01f)
        assertEquals(adjusted.width * 400f, q.right - q.left, .01f)
        assertEquals(adjusted.height * 240f, q.bottom - q.top, .01f)
        assertTrue(q.contains((q.left + q.right) / 2, (q.top + q.bottom) / 2))
        assertFalse(q.contains(original.x * 400f + original.width * 200f, original.y * 240f + original.height * 120f))
    }

    @Test fun defaultPlacementsCoverBothPagesAndKeepSharedActionKeysLinked() {
        val defaults = KeyboardLayout.defaultPlacements()
        val letterKeys = KeyboardLayout.cells(400f, 240f, symbolPage = false)
        val symbolKeys = KeyboardLayout.cells(400f, 240f, symbolPage = true)
        assertNotEquals(letterKeys.first { it.key.label == "q" }.key.id,
            symbolKeys.first { it.key.label == "，" }.key.id)
        assertEquals(letterKeys.first { it.key.action == KeyAction.LANGUAGE }.left,
            symbolKeys.first { it.key.action == KeyAction.SYMBOLS }.left, .01f)

        for ((isSymbols, page) in listOf(false to letterKeys, true to symbolKeys)) {
            val configured = KeyboardLayout.cells(400f, 240f, isSymbols, defaults)
            assertEquals(page.map { it.key.id }.toSet(), configured.map { it.key.id }.toSet())
            page.forEach { original ->
                val actual = configured.single { it.key.id == original.key.id }
                assertEquals(original.left, actual.left, .01f)
                assertEquals(original.top, actual.top, .01f)
                assertEquals(original.right, actual.right, .01f)
                assertEquals(original.bottom, actual.bottom, .01f)
            }
        }
    }

    @Test fun mainTextAndCornerHintsReportDuplicatesIndependently() {
        val q = "letters:TEXT:q"
        val w = "letters:TEXT:w"
        val a = "letters:TEXT:a"
        val contents = mapOf(q to KeyContent(text = "a", hint = "2"))
        val keys = KeyboardLayout.cells(400f, 240f, false, contents = contents).map { it.key }
        val conflicts = KeyConflicts.find(keys)
        assertEquals(setOf(q, a), conflicts.text)
        assertEquals(setOf(q, w), conflicts.hint)

        val changedAgain = KeyboardLayout.cells(400f, 240f, false,
            contents = mapOf(q to KeyContent(text = "☀", hint = "★"))).map { it.key }
        val cleared = KeyConflicts.find(changedAgain)
        assertFalse(q in cleared.text)
        assertFalse(a in cleared.text)
        assertFalse(q in cleared.hint)
        assertFalse(w in cleared.hint)
    }

    @Test fun editedContentKeepsGeometryAndIdentityAndUsesTheNewXiaoheMapping() {
        val original = KeyboardLayout.cells(400f, 240f, false).first()
        val changed = KeyboardLayout.cells(400f, 240f, false,
            contents = mapOf(original.key.id to KeyContent("a", "★"))).first()
        assertEquals(original.key.id, changed.key.id)
        assertEquals(original.left, changed.left, 0f)
        assertEquals(original.right, changed.right, 0f)
        assertEquals("a", changed.key.label)
        assertEquals("★", changed.key.symbolHint)
        assertEquals("a", changed.key.flypyHint)
        assertTrue(KeyboardLayout.cells(400f, 240f, true,
            contents = mapOf(original.key.id to KeyContent("a", "★"))).any { it.key.label == "，" })

        val hiddenHint = KeyboardLayout.cells(400f, 240f, false,
            contents = mapOf(original.key.id to KeyContent(hint = ""))).first().key
        assertEquals("q", hiddenHint.label)
        assertEquals("", hiddenHint.symbolHint)
        assertEquals("iu", hiddenHint.flypyHint)
    }

    @Test fun longPressChoicesAreIndependentFromTheCornerHintAndXiaoheHint() {
        val qId = "letters:TEXT:q"
        val q = KeyboardLayout.cells(400f, 240f, false,
            contents = mapOf(qId to KeyContent(hint = "1", longPressOptions = listOf("1", "q", "Q"))))
            .single { it.key.id == qId }.key

        assertEquals("1", q.symbolHint)
        assertEquals("iu", q.flypyHint)
        assertEquals(listOf("1", "q", "Q"), q.longPressOptions)
        assertEquals(listOf("1", "q", "Q"), q.longPressChoices())

        val legacyQ = KeyboardLayout.cells(400f, 240f, false).single { it.key.id == qId }.key
        assertNull(legacyQ.longPressOptions)
        assertEquals(listOf("1", "q", "Q"), legacyQ.longPressChoices())
    }

    @Test fun defaultLongPressCharactersFollowLanguageAndKeepTheCornerFirst() {
        val keys = KeyboardLayout.cells(400f, 240f, false).map { it.key }.associateBy { it.label }
        val a = keys.getValue("a")
        assertEquals(listOf("@", "a", "A", "ā", "á", "ǎ", "à"), a.longPressChoices(chinese = true))
        assertEquals(listOf("@", "a", "A", "à", "á", "â", "ã", "ä", "å", "æ"), a.longPressChoices(chinese = false))
        assertEquals(listOf("\\", "m", "M"), keys.getValue("m").longPressChoices(chinese = true))
        assertTrue(keys.getValue("v").longPressChoices(chinese = true).containsAll(listOf("ü", "ǖ", "ǘ", "ǚ", "ǜ")))
        assertFalse(keys.getValue("v").longPressChoices(chinese = false).contains("ǖ"))
        assertFalse(keys.getValue("n").longPressChoices(chinese = true).contains("ñ"))
        assertTrue(keys.getValue("n").longPressChoices(chinese = false).contains("ñ"))
        for (key in keys.values.filter { it.action == KeyAction.TEXT }) for (chinese in listOf(false, true)) {
            val choices = key.longPressChoices(chinese)
            assertTrue(choices.size <= LongPressCharacters.MAX_OPTIONS)
            assertEquals(choices.distinct(), choices)
            assertEquals(key.symbolHint, choices.first())
        }
    }

    @Test fun editedLettersUseTheirOwnAlternatesAndSavedMenusWinInBothLanguages() {
        val id = "letters:TEXT:q"
        fun key(content: KeyContent) = KeyboardLayout.cells(400f, 240f, false,
            contents = mapOf(id to content)).single { it.key.id == id }.key
        assertEquals(listOf("ā", "a", "A", "á", "ǎ", "à"),
            key(KeyContent(text = "a", hint = "ā")).longPressChoices(chinese = true))
        assertEquals(listOf("a", "A", "ā", "á", "ǎ", "à"),
            key(KeyContent(text = "a", hint = "")).longPressChoices(chinese = true))
        val custom = key(KeyContent(text = "a", hint = "2", longPressOptions = listOf("★", "q", "Q")))
        assertEquals(listOf("★", "q", "Q"), custom.longPressChoices(chinese = true))
        assertEquals(listOf("★", "q", "Q"), custom.longPressChoices(chinese = false))
        assertTrue(key(KeyContent(longPressOptions = emptyList())).longPressChoices(chinese = true).isEmpty())
    }

    @Test fun qwertyHasAllLettersAndCentredSecondRow() {
        val keys = KeyboardLayout.cells(400f, 256f, false)
        assertEquals(('a'..'z').toSet(), keys.filter { it.key.action == KeyAction.TEXT }.map { it.key.label.single() }.toSet())
        val q = keys.first { it.key.label == "q" }
        val a = keys.first { it.key.label == "a" }
        val l = keys.first { it.key.label == "l" }
        assertEquals(q.right - q.left, a.right - a.left, .01f)
        assertEquals(a.left, 400f - l.right, .01f)
    }

    @Test fun letterKeysHaveSymbolHintsAndXiaoheMappings() {
        val letters = KeyboardLayout.cells(400f, 256f, false)
            .filter { it.key.action == KeyAction.TEXT }
            .associateBy { it.key.label }
        assertEquals(('a'..'z').map(Char::toString).toSet(), letters.keys)
        assertEquals("1", letters.getValue("q").key.symbolHint)
        assertEquals("0", letters.getValue("p").key.symbolHint)
        assertEquals("@", letters.getValue("a").key.symbolHint)
        assertEquals("*", letters.getValue("s").key.symbolHint)
        assertEquals("+", letters.getValue("d").key.symbolHint)
        assertEquals("-", letters.getValue("f").key.symbolHint)
        assertEquals("=", letters.getValue("g").key.symbolHint)
        assertEquals("/", letters.getValue("h").key.symbolHint)
        assertEquals("#", letters.getValue("j").key.symbolHint)
        assertEquals("'", letters.getValue("z").key.symbolHint)
        assertEquals(":", letters.getValue("x").key.symbolHint)
        assertEquals("\"", letters.getValue("c").key.symbolHint)
        assertEquals("?", letters.getValue("v").key.symbolHint)
        assertEquals("!", letters.getValue("b").key.symbolHint)
        assertEquals("~", letters.getValue("n").key.symbolHint)
        assertEquals("\\", letters.getValue("m").key.symbolHint)
        assertEquals("iu", letters.getValue("q").key.flypyHint)
        assertEquals("uan", letters.getValue("r").key.flypyHint)
        assertEquals("ong", letters.getValue("s").key.flypyHint)
        assertEquals("iang", letters.getValue("l").key.flypyHint)
        assertEquals("ian", letters.getValue("m").key.flypyHint)
        assertTrue("Every letter needs both kinds of hint", letters.values.all {
            it.key.symbolHint != null && it.key.flypyHint != null
        })
    }

    @Test fun bottomRowOuterKeysAlignWithShiftAndDelete() {
        for (width in listOf(320f, 412f, 900f)) {
            val keys = KeyboardLayout.cells(width, 256f, false)
            val shift = keys.first { it.key.action == KeyAction.SHIFT }
            val delete = keys.first { it.key.action == KeyAction.DELETE }
            val bottom = keys.filter { it.top >= 192f }
            val mode = bottom.first { it.key.action == KeyAction.SYMBOLS }
            val enter = bottom.first { it.key.action == KeyAction.ENTER }
            assertEquals("left mode key should align with shift", shift.left, mode.left, .01f)
            assertEquals("left key widths should match", shift.right, mode.right, .01f)
            assertEquals("right delete/enter edges should align", delete.left, enter.left, .01f)
            assertEquals("right key widths should match", delete.right, enter.right, .01f)
        }
    }

    @Test fun bottomMiddleKeysUseThirdRowBoundaries() {
        for (width in listOf(320f, 412f, 900f)) {
            val letters = KeyboardLayout.cells(width, 256f, false)
            fun letter(label: String) = letters.first { it.key.label == label }
            for (symbols in listOf(false, true)) {
                val bottom = KeyboardLayout.cells(width, 256f, symbols).filter { it.top >= 192f }
                for ((action, first, last) in listOf(
                    Triple(KeyAction.COMMA, "z", "z"),
                    Triple(KeyAction.SPACE, "c", "n"), Triple(KeyAction.PERIOD, "m", "m")
                )) {
                    val cell = bottom.first { it.key.action == action }
                    assertEquals("$action left edge", letter(first).left, cell.left, .01f)
                    assertEquals("$action right edge", letter(last).right, cell.right, .01f)
                }
            }
        }
    }

    @Test fun insetAlreadyReservedByWindowIsNotAddedAgain() {
        assertEquals(0, BottomSpacingPrefs.remainingSystemInset(24, 24, 24))
        assertEquals(12, BottomSpacingPrefs.remainingSystemInset(24, 12, 24))
        assertEquals(24, BottomSpacingPrefs.remainingSystemInset(24, 0, 24))
        assertEquals(24, BottomSpacingPrefs.remainingSystemInset(24, 30, 24))
    }

    @Test fun systemBottomInsetUsesNavigationThenGestureFallback() {
        assertEquals(24, BottomSpacingPrefs.systemBottomInsetPx(navPx = 24, mandatoryGesturePx = 18, systemGesturePx = 32, navFramePx = 48))
        assertEquals(18, BottomSpacingPrefs.systemBottomInsetPx(navPx = 0, mandatoryGesturePx = 18, systemGesturePx = 32, navFramePx = 48))
        assertEquals(48, BottomSpacingPrefs.systemBottomInsetPx(navPx = 0, mandatoryGesturePx = 0, systemGesturePx = 20, navFramePx = 48))
        assertEquals(0, BottomSpacingPrefs.systemBottomInsetPx(navPx = 0, mandatoryGesturePx = 0, systemGesturePx = 0, navFramePx = 48))
    }

    @Test fun inputAreaUsesPercentageOfWholeWindowInPixels() {
        // Current GT Neo6 display setting: 2376px / density 3 => ~269dp at 34%.
        assertEquals(808, KeyboardHeightPrefs.heightPx(2376, 34))
        assertEquals(653, KeyboardHeightPrefs.heightPx(1920, 34))
        assertEquals(367, KeyboardHeightPrefs.heightPx(1080, 34))
        assertEquals(672, KeyboardHeightPrefs.heightPx(1920, 35))
        assertEquals(1344, KeyboardHeightPrefs.heightPx(1920, 70, KeyboardHeightPrefs.MAX_LANDSCAPE_PERCENT))
    }

    private fun isSymbolBackspaceOverlay(symbol: KeyCell, backspace: KeyCell): Boolean {
        if (symbol.key.action != KeyAction.TEXT || symbol.viewport == null || backspace.key.action != KeyAction.DELETE) return false
        val overlapLeft = maxOf(symbol.visibleLeft, backspace.visibleLeft)
        val overlapTop = maxOf(symbol.visibleTop, backspace.visibleTop)
        val overlapRight = minOf(symbol.visibleRight, backspace.visibleRight)
        val overlapBottom = minOf(symbol.visibleBottom, backspace.visibleBottom)
        return overlapLeft >= backspace.left - .01f && overlapTop >= backspace.top - .01f &&
            overlapRight <= backspace.right + .01f && overlapBottom <= backspace.bottom + .01f
    }

}

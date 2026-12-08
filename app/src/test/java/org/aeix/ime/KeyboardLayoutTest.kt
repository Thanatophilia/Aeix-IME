package org.aeix.ime

import org.junit.Assert.*
import org.junit.Test

class KeyboardLayoutTest {
    @Test fun allKeysHaveIndependentVisibleTouchAreas() {
        for ((width, height) in listOf(320f to 256f, 412f to 256f, 900f to 184f)) {
            for (symbols in listOf(false, true)) {
                val keys = KeyboardLayout.cells(width, height, symbols)
                assertEquals(if (symbols) 35 else 34, keys.size)
                keys.forEach { cell ->
                    assertTrue(cell.right > cell.left && cell.bottom > cell.top)
                    assertTrue(cell.left >= 0 && cell.top >= 0 && cell.right <= width + .01f && cell.bottom <= height + .01f)
                    val centerX = (cell.left + cell.right) / 2
                    val centerY = (cell.top + cell.bottom) / 2
                    assertEquals(listOf(cell), keys.filter { it.contains(centerX, centerY) })
                }
                for (i in keys.indices) for (j in i + 1 until keys.size) {
                    val a = keys[i]; val b = keys[j]
                    assertFalse("Overlapping ${a.key.label} and ${b.key.label}",
                        minOf(a.right, b.right) - maxOf(a.left, b.left) > .01f &&
                        minOf(a.bottom, b.bottom) - maxOf(a.top, b.top) > .01f)
                }
            }
        }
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

    @Test fun candidatePageSeparatesPinyinCandidatesAndActionsAcrossOrientations() {
        val candidates = listOf("你好", "你", "拟", "尼", "呢", "泥", "妮", "倪", "腻")
        val segmentations = listOf(
            PinyinSegmentation("nihao", listOf("ni", "hao"), true),
            PinyinSegmentation("nihao", listOf("nihao"), false)
        )
        val state = RimeState(true, "", "nihao", "ni hao", 0, false, candidates)
        for ((width, height, landscape) in listOf(
            Triple(360f, 148f, false),
            Triple(640f, 98f, true)
        )) {
            val page = KeyboardLayout.candidatePage(width, height, state, segmentations, landscape)!!
            assertEquals(candidates.size, page.candidateCells.size)
            assertEquals(2, page.segmentationCells.size)
            assertEquals(CandidatePageAction.values().toSet(), page.actionCells.map { it.action }.toSet())
            assertTrue(page.actionCells.first { it.action == CandidatePageAction.PREVIOUS }.enabled.not())
            assertTrue(page.actionCells.first { it.action == CandidatePageAction.NEXT }.enabled)

            val leftWidth = width * if (landscape) .18f else .22f
            val rightWidth = width * if (landscape) .11f else .14f
            page.segmentationCells.forEach { cell ->
                assertTrue(cell.left >= 0f && cell.right <= leftWidth + .01f)
                assertEquals(listOf(cell), page.segmentationCells.filter {
                    it.contains((cell.left + cell.right) / 2f, (cell.top + cell.bottom) / 2f)
                })
            }
            page.candidateCells.forEach { cell ->
                assertTrue(cell.left >= leftWidth - .01f && cell.right <= width - rightWidth + .01f)
                assertEquals(listOf(cell), page.candidateCells.filter {
                    it.contains((cell.left + cell.right) / 2f, (cell.top + cell.bottom) / 2f)
                })
            }
            page.actionCells.forEach { cell ->
                assertTrue(cell.left >= width - rightWidth - .01f && cell.right <= width + .01f)
                assertEquals(listOf(cell), page.actionCells.filter {
                    it.contains((cell.left + cell.right) / 2f, (cell.top + cell.bottom) / 2f)
                })
            }
        }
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
                    Triple(KeyAction.COMMA, "z", "z"), Triple(KeyAction.LANGUAGE, "x", "x"),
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
    }
}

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

    @Test fun candidatePageGridFillsKeyboardAreaAndKeepsTargetsDistinct() {
        val candidates = listOf("你好", "你", "拟", "尼", "呢", "泥", "妮", "倪", "腻")
        for ((width, height, landscape, columns) in listOf(
            GridCase(360f, 148f, false, 3),
            GridCase(640f, 98f, true, 5),
            GridCase(240f, 148f, false, 3),
            GridCase(480f, 120f, true, 5)
        )) {
            val cells = KeyboardLayout.candidateCells(width, height, candidates, landscape)
            assertEquals("Every Rime candidate must be shown: $landscape", candidates.size, cells.size)
            val rows = (candidates.size + columns - 1) / columns
            cells.forEachIndexed { index, cell ->
                assertEquals(index, cell.index)
                assertEquals(candidates[index], cell.text)
                assertEquals(width / columns, cell.right - cell.left, .01f)
                assertEquals(height / rows, cell.bottom - cell.top, .01f)
                assertTrue(cell.left >= 0 && cell.top >= 0 && cell.right <= width && cell.bottom <= height)
                val centerX = (cell.left + cell.right) / 2
                val centerY = (cell.top + cell.bottom) / 2
                assertEquals(listOf(cell), cells.filter { it.contains(centerX, centerY) })
                for (other in cells.drop(index + 1)) {
                    assertFalse("Candidate targets may not overlap", minOf(cell.right, other.right) -
                        maxOf(cell.left, other.left) > .01f && minOf(cell.bottom, other.bottom) -
                        maxOf(cell.top, other.top) > .01f)
                }
            }
        }
        assertTrue(KeyboardLayout.candidateCells(0f, 148f, candidates, false).isEmpty())
        assertTrue(KeyboardLayout.candidateCells(360f, 0f, candidates, false).isEmpty())
        assertTrue(KeyboardLayout.candidateCells(360f, 148f, emptyList(), false).isEmpty())
    }

    private data class GridCase(val width: Float, val height: Float, val landscape: Boolean, val columns: Int)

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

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
}

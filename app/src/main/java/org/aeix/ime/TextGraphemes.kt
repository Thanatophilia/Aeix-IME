package org.aeix.ime

import java.text.BreakIterator
import java.util.Locale

internal object TextGraphemes {
    fun isBoundary(text: String, index: Int): Boolean {
        if (index !in 0..text.length) return false
        val iterator = BreakIterator.getCharacterInstance(Locale.ROOT).apply { setText(text) }
        return iterator.isBoundary(index) && !joins(text, index)
    }

    fun startBefore(text: String, end: Int, count: Int): Int {
        val iterator = BreakIterator.getCharacterInstance(Locale.ROOT).apply { setText(text) }
        var cursor = end
        repeat(count.coerceIn(0, text.length)) {
            if (cursor == 0) return 0
            var boundary = iterator.preceding(cursor).coerceAtLeast(0)
            while (boundary > 0 && joins(text, boundary)) boundary = iterator.preceding(boundary).coerceAtLeast(0)
            cursor = boundary
        }
        return cursor
    }

    private fun joins(text: String, index: Int): Boolean {
        if (index <= 0 || index >= text.length) return false
        if (Character.isSurrogatePair(text[index - 1], text[index])) return true
        val before = text.codePointBefore(index)
        val after = text.codePointAt(index)
        if (before == 13 && after == 10) return true
        if (Character.getType(before) == Character.CONTROL.toInt() || Character.getType(after) == Character.CONTROL.toInt()) return false
        if (before == 0x200D || after == 0x200D) return true
        val type = Character.getType(after)
        if (type == Character.NON_SPACING_MARK.toInt() || type == Character.COMBINING_SPACING_MARK.toInt() ||
            type == Character.ENCLOSING_MARK.toInt() || after in 0xFE00..0xFE0F ||
            after in 0xE0100..0xE01EF || after in 0x1F3FB..0x1F3FF || after in 0xE0020..0xE007F) return true
        if (before in 0x1F1E6..0x1F1FF && after in 0x1F1E6..0x1F1FF) {
            var cursor = index
            var regionalCount = 0
            while (cursor > 0 && text.codePointBefore(cursor) in 0x1F1E6..0x1F1FF) {
                cursor -= Character.charCount(text.codePointBefore(cursor))
                regionalCount++
            }
            return regionalCount % 2 == 1
        }
        return false
    }
}

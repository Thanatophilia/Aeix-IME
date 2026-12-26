package org.aeix.ime

internal data class EditorSelection(val text: String, val offset: Int, val start: Int, val end: Int)

internal class DeleteSelection(
    private val read: () -> EditorSelection?,
    private val select: (Int, Int) -> Boolean,
    private val delete: () -> Boolean
) {
    private var original: EditorSelection? = null
    private var expected: EditorSelection? = null
    private var count = 0
    private var valid = true

    fun update(characters: Int): Boolean {
        if (!valid) return false
        val current = read() ?: return invalidate()
        val saved = original ?: current.also {
            if (!TextGraphemes.isBoundary(it.text, it.start) || !TextGraphemes.isBoundary(it.text, it.end)) return invalidate()
            original = it
            expected = it
        }
        if (current != expected) return invalidate()
        count = characters.coerceAtLeast(0)
        val start = if (count == 0) saved.start else TextGraphemes.startBefore(saved.text, minOf(saved.start, saved.end), count)
        val end = if (count == 0) saved.end else maxOf(saved.start, saved.end)
        if (!select(saved.offset + start, saved.offset + end)) return invalidate()
        expected = saved.copy(start = start, end = end)
        return true
    }

    fun finish(commit: Boolean): Boolean {
        val saved = original ?: return false
        if (!valid || read() != expected) return false
        valid = false
        if (commit && count > 0 && expected?.start != expected?.end) return delete()
        select(saved.offset + saved.start, saved.offset + saved.end)
        return false
    }

    private fun invalidate(): Boolean { valid = false; return false }
}

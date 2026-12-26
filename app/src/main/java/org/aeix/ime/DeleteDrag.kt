package org.aeix.ime

import kotlin.math.abs

internal class DeleteDrag(private val step: Float) {
    var consumed = false
        private set
    var count = 0
        private set
    private var canceled = false

    fun move(horizontal: Float, vertical: Float): Int? {
        if (canceled) return null
        val drift = abs(vertical)
        if (drift >= step * 2 || (!consumed && drift >= step && drift > abs(horizontal)) || horizontal >= step) {
            canceled = true
            consumed = true
            count = 0
            return 0
        }
        if (!consumed && -horizontal < maxOf(step, drift * 1.3f)) return null
        val next = (-horizontal / step).toInt().coerceAtLeast(0)
        if (next == count) return null
        consumed = true
        count = next
        return count
    }
}

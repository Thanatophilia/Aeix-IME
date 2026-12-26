package org.aeix.ime

import kotlin.math.abs

internal class SpaceDrag(private val step: Float) {
    private var anchor = 0f
    private var canceled = false
    var consumed = false
        private set

    fun move(horizontal: Float, vertical: Float): Int {
        if (canceled) return 0
        val drift = abs(vertical)
        if (drift >= step * 2 || (!consumed && drift >= step && abs(horizontal) < drift * 1.3f)) {
            canceled = true
            consumed = true
            return 0
        }
        if (!consumed && abs(horizontal) < drift * 1.3f) return 0
        val steps = ((horizontal - anchor) / step).toInt()
        if (steps != 0) {
            consumed = true
            anchor += steps * step
        }
        return steps
    }
}

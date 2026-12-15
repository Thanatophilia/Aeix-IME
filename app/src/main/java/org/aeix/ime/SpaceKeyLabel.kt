package org.aeix.ime

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF

/** Position the visible space glyph rather than its font's full line box. */
internal object SpaceKeyLabel {
    private val glyphBounds = Rect()

    fun matches(key: KeySpec) = key.action == KeyAction.SPACE ||
        key.action == KeyAction.LITERAL && key.outputText == " "

    fun draw(canvas: Canvas, bounds: RectF, paint: Paint, density: Float, upper: Boolean) {
        val label = "␣"
        paint.textSize = minOf((if (upper) 14f else 22f) * density,
            bounds.height() * .7f, bounds.width() * .6f)
        val alignment = paint.textAlign
        paint.textAlign = Paint.Align.LEFT
        paint.getTextBounds(label, 0, label.length, glyphBounds)
        val x = bounds.centerX() - glyphBounds.exactCenterX()
        val baseline = if (upper) {
            bounds.top + minOf(6f * density, bounds.height() * .16f) - glyphBounds.top
        } else {
            bounds.centerY() - glyphBounds.exactCenterY()
        }
        canvas.drawText(label, x, baseline, paint)
        paint.textAlign = alignment
    }
}

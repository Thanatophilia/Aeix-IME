package org.aeix.ime

import android.content.Context
import android.text.Layout
import android.text.TextUtils
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.TextView
import kotlin.math.ceil

/** Popup content only; never attached to the measured input-area hierarchy. */
internal class PreeditView(context: Context) : TextView(context) {
    init {
        contentDescription = "Aeix pinyin preedit"
        gravity = Gravity.CENTER_VERTICAL
        setTextColor(AeixUi.color(0xFF404958.toInt()))
        val density = resources.displayMetrics.density
        setPadding((10 * density + .5f).toInt(), (4 * density + .5f).toInt(),
            (10 * density + .5f).toInt(), (4 * density + .5f).toInt())
        textSize = 14f
        background = GradientDrawable().apply {
            setColor(AeixUi.color(0xFFE5E9EF.toInt()))
            cornerRadius = 5 * density
            setStroke((density + .5f).toInt(), AeixUi.color(0xFFCCD3DD.toInt()))
        }
        isSingleLine = true
        includeFontPadding = false
        ellipsize = TextUtils.TruncateAt.END
        isFocusable = false
    }

    fun measureContent(maxWidth: Int) {
        // Use the full text, independent of the previous popup's constrained layout.
        val textWidth = ceil(Layout.getDesiredWidth(text, paint).toDouble()).toInt()
        val width = (textWidth + compoundPaddingLeft + compoundPaddingRight)
            .coerceIn(1, maxWidth.coerceAtLeast(1))
        measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
    }
}

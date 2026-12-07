package org.aeix.ime

import android.content.Context
import android.text.TextUtils
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.TextView

/** Popup content only; never attached to the measured input-area hierarchy. */
internal class PreeditView(context: Context) : TextView(context) {
    init {
        contentDescription = "Aeix pinyin preedit"
        gravity = Gravity.CENTER_VERTICAL
        setTextColor(0xFF404958.toInt())
        val density = resources.displayMetrics.density
        setPadding((10 * density + .5f).toInt(), (4 * density + .5f).toInt(),
            (10 * density + .5f).toInt(), (4 * density + .5f).toInt())
        textSize = 14f
        minWidth = (64 * density + .5f).toInt()
        background = GradientDrawable().apply {
            setColor(0xFFE5E9EF.toInt())
            cornerRadius = 5 * density
            setStroke((density + .5f).toInt(), 0xFFCCD3DD.toInt())
        }
        isSingleLine = true
        includeFontPadding = false
        ellipsize = TextUtils.TruncateAt.END
        isFocusable = false
    }
}

package org.aeix.ime

import android.content.Context
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.widget.TextView

/** The encoding has its own reserved strip; empty text never changes key bounds. */
internal class PreeditView(context: Context) : TextView(context) {
    init {
        contentDescription = "Aeix pinyin preedit"
        gravity = Gravity.CENTER_VERTICAL
        setTextColor(0xFF404958.toInt())
        val padding = (10 * resources.displayMetrics.density + .5f).toInt()
        setPadding(padding, 0, padding, 0)
        isSingleLine = true
        includeFontPadding = false
        ellipsize = TextUtils.TruncateAt.END
        isFocusable = false
        visibility = INVISIBLE
    }

    fun render(encoding: String, status: String) {
        text = status.ifEmpty { encoding }
        visibility = if (text.isNullOrEmpty()) INVISIBLE else VISIBLE
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val textSize = minOf(12 * resources.displayMetrics.scaledDensity, MeasureSpec.getSize(heightMeasureSpec) * .8f)
        setTextSize(TypedValue.COMPLEX_UNIT_PX, textSize)
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}

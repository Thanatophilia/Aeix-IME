package org.aeix.ime

import android.content.Context
import android.widget.FrameLayout
import android.widget.LinearLayout

/** One height budget for keys, and later the preedit/candidate views. */
internal class InputAreaView(context: Context, keyboard: AeixKeyboardView) : LinearLayout(context) {
    internal val headerArea = FrameLayout(context).apply { visibility = GONE }

    init {
        orientation = VERTICAL
        contentDescription = "Aeix input area"
        addView(headerArea, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(keyboard, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val requestedHeight = KeyboardHeightPrefs.heightPx(
            KeyboardHeightPrefs.windowHeightPx(context), KeyboardHeightPrefs.get(context)
        )
        val height = resolveSize(requestedHeight, heightMeasureSpec)
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
    }
}

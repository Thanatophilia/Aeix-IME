package org.aeix.ime

import android.content.Context
import android.widget.LinearLayout
import kotlin.math.roundToInt

/** Permanent preedit and top-bar slots share one height budget with the keys. */
internal class InputAreaView(context: Context, keyboard: AeixKeyboardView, topBar: KeyboardTopBar) : LinearLayout(context) {
    internal val preedit = PreeditView(context)
    internal val headerArea = LinearLayout(context).apply {
        orientation = VERTICAL
        addView(preedit, LayoutParams(LayoutParams.MATCH_PARENT, 0, 2f))
        addView(topBar, LayoutParams(LayoutParams.MATCH_PARENT, 0, 5f))
    }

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
        headerArea.layoutParams.height = minOf((56 * resources.displayMetrics.density).roundToInt(), (height * .25f).roundToInt())
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
    }
}

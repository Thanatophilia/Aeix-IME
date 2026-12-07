package org.aeix.ime

import android.content.Context
import android.widget.LinearLayout
import kotlin.math.roundToInt

/** Only the permanent top bar and keys share the height budget. Preedit floats outside it. */
internal class InputAreaView(context: Context, keyboard: AeixKeyboardView, topBar: KeyboardTopBar) : LinearLayout(context) {
    internal val headerArea = LinearLayout(context).apply {
        orientation = VERTICAL
        addView(topBar, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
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
        headerArea.layoutParams.height = minOf((40 * resources.displayMetrics.density).roundToInt(), (height * .20f).roundToInt())
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
    }
}

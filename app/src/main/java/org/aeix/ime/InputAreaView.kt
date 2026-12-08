package org.aeix.ime

import android.content.Context
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import kotlin.math.roundToInt

/** The top bar and interchangeable key/candidate area share a height budget. Preedit floats outside it. */
internal class InputAreaView(context: Context, private val keyboard: AeixKeyboardView,
    topBar: KeyboardTopBar, private val candidates: ExpandedCandidateView) : LinearLayout(context) {
    internal val headerArea = LinearLayout(context).apply {
        orientation = VERTICAL
        addView(topBar, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }
    internal val keyboardArea = FrameLayout(context).apply {
        addView(keyboard, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(candidates, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        candidates.visibility = View.GONE
    }

    fun showCandidates(expanded: Boolean) {
        if (expanded == (candidates.visibility == View.VISIBLE)) return
        keyboard.cancelPendingInputEvents()
        candidates.cancelPendingInputEvents()
        keyboard.visibility = if (expanded) View.GONE else View.VISIBLE
        candidates.visibility = if (expanded) View.VISIBLE else View.GONE
    }

    init {
        orientation = VERTICAL
        contentDescription = "Aeix input area"
        addView(headerArea, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(keyboardArea, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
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

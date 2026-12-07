package org.aeix.ime

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.roundToInt

/** Composition and a scrollable, paged candidate row share the input-area budget. */
internal class CandidateBar(context: Context) : LinearLayout(context) {
    var onCandidate: (RimeState, Int) -> Unit = { _, _ -> }
    var onPage: (RimeState, Boolean) -> Unit = { _, _ -> }
    private val encoding = TextView(context).apply {
        contentDescription = "Aeix pinyin preedit"
        gravity = Gravity.CENTER_VERTICAL
        setTextColor(0xFF404958.toInt())
        setPadding(dp(10), 0, dp(10), 0)
        isSingleLine = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }
    private val row = LinearLayout(context).apply { orientation = HORIZONTAL }
    private val words = LinearLayout(context).apply { orientation = HORIZONTAL }
    private val scroller = HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
        addView(words)
        isFocusable = false
    }
    private val previous = pageButton("‹", "上一页候选")
    private val next = pageButton("›", "下一页候选")

    init {
        orientation = VERTICAL
        isFocusable = false
        contentDescription = "Aeix candidates"
        setBackgroundColor(0xFFE5E9EF.toInt())
        addView(encoding, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        row.addView(previous, LayoutParams(dp(30), LayoutParams.MATCH_PARENT))
        row.addView(scroller, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        row.addView(next, LayoutParams(dp(30), LayoutParams.MATCH_PARENT))
        addView(row, LayoutParams(LayoutParams.MATCH_PARENT, 0, 2f))
        render(null, "正在准备离线词库…")
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val areaHeight = KeyboardHeightPrefs.heightPx(KeyboardHeightPrefs.windowHeightPx(context), KeyboardHeightPrefs.get(context))
        val wanted = minOf(dp(56), (areaHeight * .25f).roundToInt())
        encoding.textSize = minOf(12f, wanted / resources.displayMetrics.density * .23f)
        val candidateSize = minOf(18 * resources.displayMetrics.scaledDensity, wanted * .46f)
        for (i in 0 until words.childCount) (words.getChildAt(i) as TextView)
            .setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, candidateSize)
        val height = resolveSize(wanted, heightMeasureSpec)
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
    }

    fun render(state: RimeState?, status: String = "") {
        encoding.text = status.ifEmpty { state?.preedit?.ifEmpty { state.input }?.ifEmpty { "全拼" } ?: "全拼" }
        words.removeAllViews()
        previous.visibility = if (state != null && state.page > 0) VISIBLE else GONE
        next.visibility = if (state != null && state.candidates.isNotEmpty() && !state.lastPage) VISIBLE else GONE
        previous.setOnClickListener { if (state != null) onPage(state, false) }
        next.setOnClickListener { if (state != null) onPage(state, true) }
        if (state == null || state.candidates.isEmpty()) {
            words.addView(word("输入拼音，空格选词").apply { setTextColor(0xFF667180.toInt()); textSize = 13f },
                LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
        } else {
            state.candidates.forEachIndexed { index, candidate ->
                words.addView(word(candidate).apply {
                    contentDescription = "候选 ${index + 1} $candidate"
                    setTextColor(if (index == 0) 0xFF24578C.toInt() else 0xFF20242A.toInt())
                    setOnClickListener { onCandidate(state, index) }
                }, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
            }
        }
        scroller.scrollTo(0, 0)
    }

    private fun word(label: String) = TextView(context).apply {
        text = label
        textSize = 18f
        gravity = Gravity.CENTER
        setPadding(dp(12), 0, dp(12), 0)
        isSingleLine = true
        includeFontPadding = false
        isFocusable = false
        setTextColor(Color.BLACK)
    }
    private fun pageButton(label: String, description: String) = word(label).apply {
        contentDescription = description
        setPadding(0, 0, 0, 0)
    }
    private fun dp(value: Int) = (value * resources.displayMetrics.density + .5f).toInt()
}

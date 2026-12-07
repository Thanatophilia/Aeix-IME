package org.aeix.ime

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView

/** A permanent slot shared by idle tools and candidates, independent of language. */
internal class KeyboardTopBar(context: Context) : FrameLayout(context) {
    var onCandidate: (RimeState, Int) -> Unit = { _, _ -> }
    var onPage: (RimeState, Boolean) -> Unit = { _, _ -> }
    var onExpandCandidates: () -> Unit = {}
    var onCollapseCandidates: () -> Unit = {}
    var onCandidateDelete: () -> Unit = {}
    var onCandidateEnter: () -> Unit = {}
    var onSettings: () -> Unit = {}
    var onHideKeyboard: () -> Unit = {}
    private val words = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
    private val scroller = HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
        addView(words)
        isFocusable = false
    }
    private val previous = pageButton("‹", "上一页候选")
    private val next = pageButton("›", "下一页候选")
    private val expand = toolButton(R.drawable.ic_toolbar_expand_candidates, "展开候选页") { onExpandCandidates() }
    private val candidateRow = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        contentDescription = "Aeix candidates"
        addView(previous, LinearLayout.LayoutParams(dp(36), LayoutParams.MATCH_PARENT))
        addView(scroller, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        addView(next, LinearLayout.LayoutParams(dp(36), LayoutParams.MATCH_PARENT))
        addView(expand, LinearLayout.LayoutParams(dp(40), LayoutParams.MATCH_PARENT))
    }
    private val expandedPrevious = pageButton("‹", "上一页候选")
    private val expandedNext = pageButton("›", "下一页候选")
    private val pageTitle = TextView(context).apply {
        gravity = Gravity.CENTER
        textSize = 13f
        setTextColor(0xFF404958.toInt())
        isSingleLine = true
        includeFontPadding = false
        isFocusable = false
    }
    private val expandedControls = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        contentDescription = "Aeix candidate page controls"
        addView(expandedPrevious, LinearLayout.LayoutParams(dp(36), LayoutParams.MATCH_PARENT))
        addView(pageTitle, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        addView(expandedNext, LinearLayout.LayoutParams(dp(36), LayoutParams.MATCH_PARENT))
        addView(pageButton("⌫", "候选页退格").apply {
            setOnClickListener { onCandidateDelete() }
        }, LinearLayout.LayoutParams(dp(40), LayoutParams.MATCH_PARENT))
        addView(pageButton("↵", "候选页回车").apply {
            setOnClickListener { onCandidateEnter() }
        }, LinearLayout.LayoutParams(dp(40), LayoutParams.MATCH_PARENT))
        addView(toolButton(R.drawable.ic_toolbar_hide, "收起候选页") { onCollapseCandidates() },
            LinearLayout.LayoutParams(dp(40), LayoutParams.MATCH_PARENT))
    }
    private val toolbar = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        contentDescription = "Aeix toolbar"
        addView(toolButton(R.drawable.ic_toolbar_settings, "输入法设置") { onSettings() },
            LinearLayout.LayoutParams(dp(44), LayoutParams.MATCH_PARENT))
        addView(View(context), LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        addView(toolButton(R.drawable.ic_toolbar_hide, "收起键盘") { onHideKeyboard() },
            LinearLayout.LayoutParams(dp(44), LayoutParams.MATCH_PARENT))
    }
    private var displayedState: RimeState? = null

    init {
        isFocusable = false
        contentDescription = "Aeix top bar"
        setBackgroundColor(0xFFE5E9EF.toInt())
        addView(toolbar, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(candidateRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(expandedControls, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        render(null, false)
    }

    fun render(state: RimeState?, candidatePageExpanded: Boolean) {
        val composing = state != null && (state.input.isNotEmpty() || state.candidates.isNotEmpty())
        val expanded = composing && candidatePageExpanded
        toolbar.visibility = if (composing) GONE else VISIBLE
        candidateRow.visibility = if (composing && !expanded) VISIBLE else GONE
        expandedControls.visibility = if (expanded) VISIBLE else GONE
        if (state !== displayedState) {
            displayedState = state
            words.removeAllViews()
            if (state != null) state.candidates.forEachIndexed { index, candidate ->
                words.addView(word(candidate).apply {
                    contentDescription = "候选 ${index + 1} $candidate"
                    setTextColor(if (index == 0) 0xFF24578C.toInt() else 0xFF20242A.toInt())
                    setOnClickListener { onCandidate(state, index) }
                }, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
            }
            scroller.scrollTo(0, 0)
        }
        previous.visibility = if (composing && state!!.page > 0) VISIBLE else GONE
        next.visibility = if (composing && state!!.candidates.isNotEmpty() && !state.lastPage) VISIBLE else GONE
        previous.setOnClickListener { if (state != null) onPage(state, false) }
        next.setOnClickListener { if (state != null) onPage(state, true) }
        expand.visibility = if (composing && state!!.candidates.size > 1 && !expanded) VISIBLE else GONE
        val canGoPrevious = composing && state!!.page > 0
        val canGoNext = composing && state!!.candidates.isNotEmpty() && !state.lastPage
        expandedPrevious.isEnabled = canGoPrevious
        expandedPrevious.alpha = if (canGoPrevious) 1f else .38f
        expandedNext.isEnabled = canGoNext
        expandedNext.alpha = if (canGoNext) 1f else .38f
        expandedPrevious.setOnClickListener { if (state != null && canGoPrevious) onPage(state, false) }
        expandedNext.setOnClickListener { if (state != null && canGoNext) onPage(state, true) }
        pageTitle.text = if (composing) "候选页 · ${state!!.page + 1}" else "候选页"
        pageTitle.contentDescription = if (composing) "候选页 第${state!!.page + 1}页" else "候选页"
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val height = MeasureSpec.getSize(heightMeasureSpec)
        val textSize = minOf(18 * resources.displayMetrics.scaledDensity, height * .7f)
        for (i in 0 until words.childCount) (words.getChildAt(i) as TextView)
            .setTextSize(TypedValue.COMPLEX_UNIT_PX, textSize)
        previous.setTextSize(TypedValue.COMPLEX_UNIT_PX, textSize)
        next.setTextSize(TypedValue.COMPLEX_UNIT_PX, textSize)
        expandedPrevious.setTextSize(TypedValue.COMPLEX_UNIT_PX, textSize)
        expandedNext.setTextSize(TypedValue.COMPLEX_UNIT_PX, textSize)
        pageTitle.setTextSize(TypedValue.COMPLEX_UNIT_PX, minOf(14 * resources.displayMetrics.scaledDensity, height * .55f))
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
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
        background = selectableBackground()
    }
    private fun pageButton(label: String, description: String) = word(label).apply {
        contentDescription = description
        setPadding(0, 0, 0, 0)
    }
    private fun toolButton(icon: Int, description: String, action: () -> Unit) = ImageButton(context).apply {
        contentDescription = description
        isFocusable = false
        setImageResource(icon)
        scaleType = android.widget.ImageView.ScaleType.CENTER_INSIDE
        setPadding(dp(10), dp(5), dp(10), dp(5))
        background = selectableBackground()
        setOnClickListener { action() }
    }
    private fun selectableBackground() = TypedValue().let {
        if (context.theme.resolveAttribute(android.R.attr.selectableItemBackground, it, true) && it.resourceId != 0)
            context.getDrawable(it.resourceId) else ColorDrawable(Color.TRANSPARENT)
    }
    private fun dp(value: Int) = (value * resources.displayMetrics.density + .5f).toInt()
}

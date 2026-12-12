package org.aeix.ime

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView

/** A permanent slot shared by idle tools and candidates, independent of language. */
internal class KeyboardTopBar(context: Context) : FrameLayout(context) {
    var onCandidate: (RimeState, Int) -> Unit = { _, _ -> }
    var onPrediction: (String, String) -> Unit = { _, _ -> }
    var onPage: (RimeState, Boolean) -> Unit = { _, _ -> }
    var onExpandCandidates: () -> Unit = {}
    var onCollapseCandidates: () -> Unit = {}
    var onTool: (KeyboardToolPage) -> Unit = {}
    var onHideKeyboard: () -> Unit = {}
    private val words = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
    private val scroller = HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
        addView(words)
        isFocusable = false
    }
    private val previous = pageButton("‹", "上一页候选")
    private val next = pageButton("›", "下一页候选")
    private val moreTool = toolButton(R.drawable.ic_toolbar_more, "更多工具") { onTool(KeyboardToolPage.MORE) }
    private val emojiTool = toolButton(R.drawable.ic_toolbar_emoji, "表情") { onTool(KeyboardToolPage.EMOJI) }
    private val clipboardTool = toolButton(R.drawable.ic_toolbar_clipboard, "剪贴板") { onTool(KeyboardToolPage.CLIPBOARD) }
    private val inputModeTool = toolButton(R.drawable.ic_toolbar_input_mode, "输入方式") { onTool(KeyboardToolPage.INPUT_MODE) }
    private val textEditTool = toolButton(R.drawable.ic_toolbar_edit, "文本编辑") { onTool(KeyboardToolPage.TEXT_EDIT) }
    private var activeTool: KeyboardToolPage? = null
    private var expanded = false
    private var arrowInitialized = false
    private var arrowExpanded = false
    private val expand = toolButton(R.drawable.ic_toolbar_hide, "展开候选页") {
        if (expanded) onCollapseCandidates() else onExpandCandidates()
    }
    private val candidateRow = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        contentDescription = "Aeix candidates"
        addView(previous, LinearLayout.LayoutParams(dp(36), LayoutParams.MATCH_PARENT))
        addView(scroller, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        addView(next, LinearLayout.LayoutParams(dp(36), LayoutParams.MATCH_PARENT))
        addView(expand, LinearLayout.LayoutParams(dp(40), LayoutParams.MATCH_PARENT))
    }
    private val toolbar = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        contentDescription = "Aeix toolbar"
        addView(moreTool,
            LinearLayout.LayoutParams(dp(40), LayoutParams.MATCH_PARENT))
        addView(emojiTool,
            LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        addView(clipboardTool, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        addView(inputModeTool,
            LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        addView(textEditTool, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        addView(toolButton(R.drawable.ic_toolbar_hide, "收起键盘") { onHideKeyboard() },
            LinearLayout.LayoutParams(dp(44), LayoutParams.MATCH_PARENT))
    }
    private var displayedState: RimeState? = null
    private var displayedPredictions: List<String> = emptyList()
    private var predictionContext = ""
    private var showingCandidates = false

    private fun updateRowVisibility() {
        toolbar.visibility = if (showingCandidates) GONE else VISIBLE
        candidateRow.visibility = if (showingCandidates) VISIBLE else GONE
    }

    fun setActiveTool(page: KeyboardToolPage?) {
        if (activeTool == page) return
        activeTool = page
        listOf(
            KeyboardToolPage.MORE to moreTool,
            KeyboardToolPage.EMOJI to emojiTool,
            KeyboardToolPage.CLIPBOARD to clipboardTool,
            KeyboardToolPage.INPUT_MODE to inputModeTool,
            KeyboardToolPage.TEXT_EDIT to textEditTool
        ).forEach { (toolPage, button) ->
            val active = toolPage == page
            button.isSelected = active
            button.imageTintList = if (active) ColorStateList.valueOf(ACTIVE_TOOL_ICON) else null
            button.background = if (active) RippleDrawable(
                ColorStateList.valueOf(0x303F688C),
                GradientDrawable().apply {
                    setColor(ACTIVE_TOOL_BACKGROUND)
                    cornerRadius = dp(9).toFloat()
                },
                null
            ) else selectableBackground()
        }
    }

    init {
        isFocusable = false
        contentDescription = "Aeix top bar"
        setBackgroundColor(0xFFE5E9EF.toInt())
        addView(toolbar, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(candidateRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        render(null, false)
    }

    fun render(
        state: RimeState?,
        candidatePageExpanded: Boolean,
        predictions: List<String> = emptyList(),
        predictionContext: String = "",
        sensitiveToolsAllowed: Boolean = true
    ) {
        val composing = state != null && (state.input.isNotEmpty() || state.candidates.isNotEmpty())
        val showingPredictions = !composing && predictions.isNotEmpty()
        expanded = composing && candidatePageExpanded
        clipboardTool.isEnabled = sensitiveToolsAllowed
        clipboardTool.alpha = if (sensitiveToolsAllowed) 1f else .4f
        textEditTool.isEnabled = sensitiveToolsAllowed
        textEditTool.alpha = if (sensitiveToolsAllowed) 1f else .4f
        showingCandidates = composing || showingPredictions
        updateRowVisibility()
        candidateRow.contentDescription = if (showingPredictions) "Aeix next-character predictions" else "Aeix candidates"
        val visibleValues = if (composing) state!!.candidates else if (showingPredictions) predictions else emptyList()
        val contentChanged = if (composing) {
            displayedState !== state || displayedPredictions.isNotEmpty()
        } else {
            displayedState !== state || displayedPredictions != visibleValues || this.predictionContext != predictionContext
        }
        if (contentChanged) {
            displayedState = state
            displayedPredictions = if (showingPredictions) visibleValues.toList() else emptyList()
            this.predictionContext = if (showingPredictions) predictionContext else ""
            words.removeAllViews()
            visibleValues.forEachIndexed { index, candidate ->
                words.addView(word(candidate).apply {
                    contentDescription = if (showingPredictions) {
                        "联想候选 ${index + 1} $candidate"
                    } else {
                        "候选 ${index + 1} $candidate"
                    }
                    setTextColor(if (index == 0) 0xFF24578C.toInt() else 0xFF20242A.toInt())
                    if (showingPredictions) {
                        val context = predictionContext
                        setOnClickListener { onPrediction(context, candidate) }
                    } else if (state != null) {
                        setOnClickListener { onCandidate(state, index) }
                    }
                }, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
            }
            scroller.scrollTo(0, 0)
        }
        previous.visibility = if (composing && !expanded && state!!.page > 0) VISIBLE else GONE
        next.visibility = if (composing && !expanded && state!!.candidates.isNotEmpty() && !state.lastPage) VISIBLE else GONE
        previous.setOnClickListener { if (composing && state != null) onPage(state, false) }
        next.setOnClickListener { if (composing && state != null) onPage(state, true) }
        expand.visibility = if (composing && (expanded || (state!!.input.isNotEmpty() && state.candidates.isNotEmpty()))) VISIBLE else GONE
        expand.contentDescription = if (expanded) "收起候选页" else "展开候选页"
        if (!arrowInitialized) {
            arrowInitialized = true
            arrowExpanded = expanded
            expand.rotation = if (expanded) -180f else 0f
        } else if (arrowExpanded != expanded) {
            arrowExpanded = expanded
            expand.animate().cancel()
            expand.animate()
                .rotation(if (expanded) -180f else 0f)
                .setDuration(240L)
                .setInterpolator(AccelerateDecelerateInterpolator())
                .start()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val height = MeasureSpec.getSize(heightMeasureSpec)
        val textSize = minOf(18 * resources.displayMetrics.scaledDensity, height * .7f)
        for (i in 0 until words.childCount) (words.getChildAt(i) as TextView)
            .setTextSize(TypedValue.COMPLEX_UNIT_PX, textSize)
        previous.setTextSize(TypedValue.COMPLEX_UNIT_PX, textSize)
        next.setTextSize(TypedValue.COMPLEX_UNIT_PX, textSize)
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

    private companion object {
        val ACTIVE_TOOL_ICON = 0xFF24578C.toInt()
        val ACTIVE_TOOL_BACKGROUND = 0xFFD5E2F1.toInt()
    }
}

package org.aeix.ime

import android.content.Context
import android.content.ContextWrapper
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
    private val feedbackPrefs = KeyFeedbackPrefs(context)
    internal var keyFeedback = KeyFeedback.forView(this)
    var onCandidate: (RimeState, Int) -> Unit = { _, _ -> }
    var onPrediction: (String, String) -> Unit = { _, _ -> }
    var onExpandCandidates: () -> Unit = {}
    var onCollapseCandidates: () -> Unit = {}
    var onTool: (KeyboardToolPage) -> Unit = {}
    var onSymbolCategory: (Int) -> Unit = {}
    var onQuickPaste: (String) -> Unit = {}
    var onTemporaryPaste: (String) -> Unit = { text ->
        var editorContext = context
        while (editorContext is ContextWrapper && editorContext !is android.inputmethodservice.InputMethodService) {
            editorContext = editorContext.baseContext
        }
        val ime = editorContext as? android.inputmethodservice.InputMethodService
        val editor = ime?.currentInputEditorInfo
        if (ime != null && editor != null && !EditorInputPolicy.from(editor).isPassword) {
            ime.currentInputConnection?.commitText(text, 1)
        }
    }
    var onDismissQuickPaste: () -> Unit = {}
    var onHideKeyboard: () -> Unit = {}
    private val spareWords = java.util.ArrayDeque<TextView>()
    private val words = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
    private val scroller = HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
        addView(words)
        isFocusable = false
    }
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
        keyFeedback.click(feedbackPrefs)
        if (expanded) onCollapseCandidates() else onExpandCandidates()
    }.apply { isSoundEffectsEnabled = false }
    private val candidateRow = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        contentDescription = "Aeix candidates"
        addView(scroller, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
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
            LinearLayout.LayoutParams(dp(40), LayoutParams.MATCH_PARENT))
    }
    private val quickPastePreview = TextView(context).apply {
        textSize = 14f
        gravity = Gravity.CENTER_VERTICAL
        isSingleLine = true
        ellipsize = android.text.TextUtils.TruncateAt.END
        setTextColor(AeixUi.color(0xFF20242A.toInt()))
        setPadding(dp(8), 0, dp(8), 0)
        background = selectableBackground()
        setOnClickListener {
            val offer = quickPasteOffer ?: return@setOnClickListener
            if (offer.temporary) {
                setClipboardQuickPaste(null)
                onDismissQuickPaste()
                onTemporaryPaste(offer.text)
            } else onQuickPaste(offer.text)
        }
    }
    private var quickPasteOffer: ClipboardQuickPaste? = null
    private val quickPasteRow = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        contentDescription = "剪贴板快捷上屏"
        addView(toolButton(R.drawable.ic_toolbar_more, "更多工具") { onTool(KeyboardToolPage.MORE) },
            LinearLayout.LayoutParams(dp(40), LayoutParams.MATCH_PARENT))
        addView(quickPastePreview, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        addView(toolButton(R.drawable.ic_toolbar_clipboard, "剪贴板") { onTool(KeyboardToolPage.CLIPBOARD) },
            LinearLayout.LayoutParams(dp(40), LayoutParams.MATCH_PARENT))
        addView(TextView(context).apply {
            text = "×"
            contentDescription = "关闭快捷粘贴"
            textSize = 18f
            gravity = Gravity.CENTER
            setTextColor(AeixUi.color(0xFF66707E.toInt()))
            background = selectableBackground()
            setOnClickListener { setClipboardQuickPaste(null); onDismissQuickPaste() }
        }, LinearLayout.LayoutParams(dp(36), LayoutParams.MATCH_PARENT))
        addView(toolButton(R.drawable.ic_toolbar_hide, "收起键盘") { onHideKeyboard() },
            LinearLayout.LayoutParams(dp(40), LayoutParams.MATCH_PARENT))
    }
    private val symbolMoreTool = toolButton(R.drawable.ic_toolbar_more, "更多工具") { onTool(KeyboardToolPage.MORE) }
    private val symbolTabs = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
    private val symbolScroller = HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
        isFillViewport = false
        addView(symbolTabs)
        isFocusable = false
    }
    private val symbolCategoryRow = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        contentDescription = "符号分组"
        addView(symbolMoreTool, LinearLayout.LayoutParams(dp(40), LayoutParams.MATCH_PARENT))
        addView(symbolScroller, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
    }
    private var showingSymbolCategories = false
    private var selectedSymbolCategory = SymbolCatalog.COMMON_CATEGORY_INDEX
    private var displayedState: RimeState? = null
    private var displayedPredictions: List<String> = emptyList()
    private var predictionContext = ""
    private var showingCandidates = false
    private var showingComposition = false

    private fun updateRowVisibility() {
        val showQuickPaste = !showingComposition && !showingSymbolCategories && activeTool == null &&
            quickPasteOffer != null
        toolbar.visibility = if (showingCandidates || showingSymbolCategories || showQuickPaste) GONE else VISIBLE
        symbolCategoryRow.visibility = if (!showingCandidates && showingSymbolCategories) VISIBLE else GONE
        quickPasteRow.visibility = if (showQuickPaste) VISIBLE else GONE
        candidateRow.visibility = if (showingCandidates && !showQuickPaste) VISIBLE else GONE
    }

    fun setActiveTool(page: KeyboardToolPage?) {
        if (activeTool == page) return
        activeTool = page
        updateRowVisibility()
        listOf(
            KeyboardToolPage.MORE to moreTool,
            KeyboardToolPage.EMOJI to emojiTool,
            KeyboardToolPage.CLIPBOARD to clipboardTool,
            KeyboardToolPage.INPUT_MODE to inputModeTool,
            KeyboardToolPage.TEXT_EDIT to textEditTool
        ).forEach { (toolPage, button) ->
            val active = toolPage == page
            styleToolButton(button, active)
        }
        styleToolButton(symbolMoreTool, page == KeyboardToolPage.MORE)
    }

    private fun styleToolButton(button: ImageButton, active: Boolean) {
        button.isSelected = active
        button.imageTintList = if (active) ColorStateList.valueOf(ACTIVE_TOOL_ICON) else if (AeixUi.isDark) ColorStateList.valueOf(AeixUi.color(0xFF20242A.toInt())) else null
        button.background = if (active) RippleDrawable(
                ColorStateList.valueOf(AeixUi.color(0x303F688C)),
                GradientDrawable().apply {
                    setColor(ACTIVE_TOOL_BACKGROUND)
                    cornerRadius = dp(9).toFloat()
                },
                null
            ) else selectableBackground()
    }

    fun setSymbolPage(shown: Boolean, category: Int) {
        showingSymbolCategories = shown
        selectedSymbolCategory = category.coerceIn(KeyboardLayout.symbolCategories.indices)
        updateRowVisibility()
        updateSymbolTabs()
    }

    fun setClipboardQuickPaste(offer: ClipboardQuickPaste?) {
        quickPasteOffer = offer
        quickPastePreview.text = offer?.preview.orEmpty()
        quickPastePreview.contentDescription = offer?.description
        updateRowVisibility()
    }

    fun setClipboardQuickPaste(text: String) {
        setClipboardQuickPaste(text.takeIf { it.isNotBlank() }?.let { ClipboardQuickPaste(it, temporary = false) })
    }

    internal fun isSymbolCategoryRowShown() = symbolCategoryRow.visibility == VISIBLE
    internal fun isToolbarRowShown() = toolbar.visibility == VISIBLE
    internal fun isSymbolMoreShown() = symbolMoreTool.visibility == VISIBLE
    internal fun isQuickPasteRowShown() = quickPasteRow.visibility == VISIBLE
    internal fun quickPasteButton(): View = quickPastePreview
    internal fun symbolCategoryTab(index: Int): View? = symbolTabs.getChildAt(index)

    private fun updateSymbolTabs() {
        if (symbolTabs.childCount != KeyboardLayout.symbolCategories.size) {
            symbolTabs.removeAllViews()
            KeyboardLayout.symbolCategories.forEachIndexed { index, name ->
                val tab = TextView(context).apply {
                    text = name
                    textSize = 15f
                    gravity = Gravity.CENTER
                    isSingleLine = true
                    isFocusable = false
                    contentDescription = "符号分组 $name"
                    background = selectableBackground()
                    setOnClickListener { onSymbolCategory(index) }
                }
                symbolTabs.addView(tab, LinearLayout.LayoutParams(dp(64), LayoutParams.MATCH_PARENT))
            }
        }
        for (index in 0 until symbolTabs.childCount) {
            val tab = symbolTabs.getChildAt(index) as TextView
            val selected = index == selectedSymbolCategory
            tab.isSelected = selected
            tab.setTextColor(if (selected) ACTIVE_TOOL_ICON else AeixUi.color(0xFF454B55.toInt()))
            tab.background = if (selected) GradientDrawable().apply {
                setColor(ACTIVE_TOOL_BACKGROUND)
                cornerRadius = dp(8).toFloat()
            } else selectableBackground()
        }
        symbolScroller.post { scrollSelectedSymbolTabWhenLaidOut() }
    }

    private fun scrollSelectedSymbolTabWhenLaidOut() {
        fun scrollIfReady(): Boolean {
            val tab = symbolTabs.getChildAt(selectedSymbolCategory) ?: return true
            if (symbolScroller.width <= 0 || tab.width <= 0) return false
            when {
                tab.left < symbolScroller.scrollX -> symbolScroller.smoothScrollTo(tab.left, 0)
                tab.right > symbolScroller.scrollX + symbolScroller.width ->
                    symbolScroller.smoothScrollTo(tab.right - symbolScroller.width, 0)
            }
            return true
        }

        if (scrollIfReady()) return
        val listener = object : View.OnLayoutChangeListener {
            override fun onLayoutChange(
                view: View, left: Int, top: Int, right: Int, bottom: Int,
                oldLeft: Int, oldTop: Int, oldRight: Int, oldBottom: Int
            ) {
                if (scrollIfReady()) symbolScroller.removeOnLayoutChangeListener(this)
            }
        }
        symbolScroller.addOnLayoutChangeListener(listener)
    }

    init {
        isFocusable = false
        contentDescription = "Aeix top bar"
        setBackgroundColor(AeixUi.KEYBOARD)
        addView(toolbar, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(symbolCategoryRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(quickPasteRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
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
        showingComposition = composing
        val showingPredictions = !showingSymbolCategories && !composing && predictions.isNotEmpty()
        expanded = candidatePageExpanded && (composing || showingPredictions)
        clipboardTool.isEnabled = sensitiveToolsAllowed
        clipboardTool.alpha = if (sensitiveToolsAllowed) 1f else .4f
        textEditTool.isEnabled = sensitiveToolsAllowed
        textEditTool.alpha = if (sensitiveToolsAllowed) 1f else .4f
        showingCandidates = composing || showingPredictions
        updateRowVisibility()
        candidateRow.contentDescription = if (showingPredictions) "Aeix next-character predictions" else "Aeix candidates"
        val visibleValues = if (composing) state!!.candidates else if (showingPredictions) predictions else emptyList()
        val visibleContext = if (showingPredictions) predictionContext else ""
        val contentChanged = if (composing) {
            displayedState !== state || displayedPredictions.isNotEmpty()
        } else {
            displayedState !== state || displayedPredictions != visibleValues || this.predictionContext != visibleContext
        }
        if (contentChanged) {
            displayedState = state
            displayedPredictions = if (showingPredictions) visibleValues.toList() else emptyList()
            this.predictionContext = visibleContext
            while (words.childCount > visibleValues.size) {
                val index = words.childCount - 1
                val view = words.getChildAt(index) as TextView
                words.removeViewAt(index)
                view.setOnClickListener(null)
                view.text = null
                view.contentDescription = null
                if (spareWords.size < MAX_PREDICTION_CANDIDATES) spareWords.addLast(view)
            }
            visibleValues.forEachIndexed { index, candidate ->
                val item = words.getChildAt(index) as? TextView ?: (spareWords.pollLast() ?: word()).also {
                    words.addView(it, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
                }
                item.apply {
                    // Do not let a press on an old row select the replacement at this index.
                    cancelPendingInputEvents()
                    isPressed = false
                    if (!android.text.TextUtils.equals(text, candidate)) text = candidate
                    contentDescription = if (showingPredictions) {
                        "联想候选 ${index + 1} $candidate"
                    } else {
                        "候选 ${index + 1} $candidate"
                    }
                    setTextColor(if (index == 0) AeixUi.color(0xFF24578C.toInt()) else AeixUi.color(0xFF20242A.toInt()))
                    if (showingPredictions) {
                        val context = predictionContext
                        setOnClickListener { keyFeedback.click(feedbackPrefs); onPrediction(context, candidate) }
                    } else if (state != null) {
                        setOnClickListener { keyFeedback.click(feedbackPrefs); onCandidate(state, index) }
                    }
                }
            }
            scroller.scrollTo(0, 0)
        }
        expand.visibility = if (showingPredictions ||
            (composing && (expanded || (state!!.input.isNotEmpty() && state.candidates.isNotEmpty())))) VISIBLE else GONE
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
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    private fun word() = TextView(context).apply {
        isSoundEffectsEnabled = false
        isHapticFeedbackEnabled = false
        textSize = 18f
        gravity = Gravity.CENTER
        setPadding(dp(12), 0, dp(12), 0)
        isSingleLine = true
        includeFontPadding = false
        isFocusable = false
        setTextColor(AeixUi.color(Color.BLACK))
        background = selectableBackground()
    }
    private fun toolButton(icon: Int, description: String, action: () -> Unit) = ImageButton(context).apply {
        contentDescription = description
        isFocusable = false
        setImageResource(icon)
        AeixUi.tintIcon(this)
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
        val ACTIVE_TOOL_ICON get() = AeixUi.color(0xFF24578C.toInt())
        val ACTIVE_TOOL_BACKGROUND get() = AeixUi.color(0xFFD5E2F1.toInt())
    }
}

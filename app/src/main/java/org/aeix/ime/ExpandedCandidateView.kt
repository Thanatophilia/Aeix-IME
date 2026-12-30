package org.aeix.ime

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.RippleDrawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.flexbox.FlexDirection
import com.google.android.flexbox.FlexWrap
import com.google.android.flexbox.FlexboxLayoutManager
import kotlin.math.max
import kotlin.math.roundToInt

/** A scrolling candidate list shares the key area's height and uses native accessible items. */
internal class ExpandedCandidateView(context: Context) : LinearLayout(context) {
    private val feedbackPrefs = KeyFeedbackPrefs(context)
    internal var keyFeedback = KeyFeedback.forView(this)
    var onSelect: (RimeState, Int) -> Unit = { _, _ -> }
    var onSelectPrediction: (String, String) -> Unit = { _, _ -> }
    var onSelectPinyin: (RimeState, RimePinyinChoice) -> Unit = { _, _ -> }
    var onToggleSingleCharacter: (Boolean) -> Unit = {}
    var onLoadMore: (RimeState, Int, Int) -> Unit = { _, _, _ -> }
    var onKey: (KeyAction, String) -> Unit = { _, _ -> }
    var onDeleteRepeatingStopped: () -> Unit = {}
    var onShowCandidateActions: (View, String, () -> Unit) -> Unit = { _, _, _ -> }
    var onDismissCandidateActions: () -> Unit = {}
    private var displayedState: RimeState? = null
    private var predictionContext = ""
    private var predictionMode = false
    private var displayedPredictions: List<String> = emptyList()
    private data class IndexedCandidate(val globalIndex: Int, val candidate: RimeCandidate)
    private val candidates = mutableListOf<IndexedCandidate>()
    private var visibleCandidates = emptyList<IndexedCandidate>()
    private var pinyinChoices = emptyList<RimePinyinChoice>()
    private var singleCharacterOnly = false
    private var hasMore = true
    private var loading = false
    private var advanceAfterLoad = false
    private var inputEnabled = true
    private val rowHeight = dp(40)
    private var candidateMaxWidth = dp(44)
    private fun createFlowLayout() = FlexboxLayoutManager(context).apply {
        flexDirection = FlexDirection.ROW
        flexWrap = FlexWrap.WRAP
    }
    private val flowLayout get() = list.layoutManager as FlexboxLayoutManager
    internal val list = object : RecyclerView(context) {
        override fun computeVerticalScrollOffset(): Int {
            val reported = super.computeVerticalScrollOffset()
            val layout = layoutManager ?: return reported
            val first = layout.findViewByPosition(0) ?: return reported
            // Flexbox 3.0 reports zero while the first flex line is still visible,
            // even when that line is partly above the viewport. Keep scroll
            // controls accurate when a tall keyboard leaves less than one row to scroll.
            return max(reported, (paddingTop - layout.getDecoratedTop(first)).coerceAtLeast(0))
        }
    }.apply {
        contentDescription = "Aeix expanded candidates"
        layoutManager = createFlowLayout()
        itemAnimator = null
        isFocusable = false
        isVerticalScrollBarEnabled = true
        setBackgroundColor(AeixUi.color(0xFFF5F7FA.toInt()))
    }
    private val pinyinList = RecyclerView(context).apply {
        contentDescription = "候选拼音选项"
        layoutManager = LinearLayoutManager(context)
        itemAnimator = null
        isFocusable = false
        isVerticalScrollBarEnabled = false
    }
    private val singleCharacter = TextView(context).apply {
        isSoundEffectsEnabled = false
        contentDescription = "仅显示单字"
        text = "单字"
        textSize = 16f
        gravity = Gravity.CENTER
        isSingleLine = true
        includeFontPadding = false
        setPadding(dp(2), dp(4), dp(2), dp(4))
        setTextColor(AeixUi.color(0xFF20242A.toInt()))
        background = ripple()
        setOnClickListener {
            if (!inputEnabled) return@setOnClickListener
            keyFeedback.click(feedbackPrefs)
            singleCharacterOnly = !singleCharacterOnly
            renderVisibleCandidates()
            list.stopScroll()
            list.scrollToPosition(0)
            isSelected = singleCharacterOnly
            contentDescription = if (singleCharacterOnly) "显示全部候选" else "仅显示单字"
            text = if (singleCharacterOnly) "候选" else "单字"
            background = if (singleCharacterOnly) ColorDrawable(AeixUi.color(0xFFCED8E5.toInt())) else ripple()
            onToggleSingleCharacter(singleCharacterOnly)
            requestMoreIfNeeded(force = true)
        }
    }
    private val pinyinAdapter = object : RecyclerView.Adapter<PinyinHolder>() {
        override fun getItemCount() = pinyinChoices.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PinyinHolder {
            val label = TextView(context).apply {
                isSoundEffectsEnabled = false
                isHapticFeedbackEnabled = false
                textSize = 16f
                gravity = Gravity.CENTER
                includeFontPadding = false
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
                layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48))
                minHeight = dp(48)
                setPadding(dp(2), dp(4), dp(2), dp(4))
                background = ripple()
            }
            return PinyinHolder(label)
        }

        override fun onBindViewHolder(holder: PinyinHolder, position: Int) {
            val choice = pinyinChoices[position]
            val state = displayedState ?: return
            holder.label.text = choice.text
            holder.label.contentDescription = "选择拼音 ${choice.text}"
            holder.label.setTextColor(if (choice.selected) AeixUi.color(0xFF24578C.toInt()) else AeixUi.color(0xFF20242A.toInt()))
            holder.label.isSelected = choice.selected
            holder.label.background = if (choice.selected) ColorDrawable(AeixUi.color(0xFFC5DAF5.toInt())) else ripple()
            holder.label.setOnClickListener {
                if (!inputEnabled || displayedState !== state) return@setOnClickListener
                keyFeedback.click(feedbackPrefs)
                onSelectPinyin(state, choice)
            }
        }
    }
    private val previous = actionButton(R.drawable.ic_candidate_up, "候选列表向上翻屏") { page(-1) }
    private val next = actionButton(R.drawable.ic_candidate_down, "候选列表向下翻屏") { page(1) }
    private val backspace = object : ImageButton(context) {
        private var repeating = false
        private var finishingTouch = false
        private val repeatAction = object : Runnable {
            override fun run() {
                if (!repeating || !isShown || !inputEnabled) return
                onKey(KeyAction.DELETE, "repeat")
                postDelayed(this, 60)
            }
        }

        fun stopRepeat() {
            repeating = false
            isPressed = false
            removeCallbacks(repeatAction)
            onDeleteRepeatingStopped()
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    stopRepeat()
                    keyFeedback.click(feedbackPrefs, KeyAction.DELETE)
                    repeating = true
                    isPressed = true
                    postDelayed(repeatAction, ViewConfiguration.getLongPressTimeout().toLong())
                    onKey(KeyAction.DELETE, "candidate-page")
                }
                MotionEvent.ACTION_MOVE -> if (event.x < 0 || event.x >= width || event.y < 0 || event.y >= height) stopRepeat()
                MotionEvent.ACTION_UP -> {
                    val clicked = repeating
                    stopRepeat()
                    if (clicked) {
                        finishingTouch = true
                        try { performClick() } finally { finishingTouch = false }
                    }
                }
                MotionEvent.ACTION_CANCEL -> stopRepeat()
            }
            return true
        }

        override fun performClick(): Boolean {
            if (!inputEnabled) return false
            if (!finishingTouch) {
                keyFeedback.click(feedbackPrefs, KeyAction.DELETE)
                onKey(KeyAction.DELETE, "candidate-accessibility")
            }
            super.performClick()
            return true
        }

        override fun onCancelPendingInputEvents() { super.onCancelPendingInputEvents(); stopRepeat() }
        override fun onWindowVisibilityChanged(visibility: Int) {
            super.onWindowVisibilityChanged(visibility)
            if (visibility != View.VISIBLE) stopRepeat()
        }
        override fun onDetachedFromWindow() { stopRepeat(); super.onDetachedFromWindow() }
    }.apply {
        configureButton(this, R.drawable.ic_key_backspace, "候选页退格")
    }
    private val enter = actionButton(R.drawable.ic_key_enter, "候选页回车", KeyAction.ENTER) { onKey(KeyAction.ENTER, "candidate-page") }
    private val pinyinRail = LinearLayout(context).apply {
        orientation = VERTICAL
        setBackgroundColor(AeixUi.color(0xFFE5E9EF.toInt()))
        addView(pinyinList, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        addView(singleCharacter, LayoutParams(LayoutParams.MATCH_PARENT, dp(48)))
    }
    private val actionRail = LinearLayout(context).apply {
        orientation = VERTICAL
        setBackgroundColor(AeixUi.color(0xFFE5E9EF.toInt()))
        listOf(previous, next, backspace, enter).forEach {
            addView(it, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f).apply {
                setMargins(dp(2), dp(2), dp(2), dp(2))
            })
        }
    }
    private val candidateAdapter = object : RecyclerView.Adapter<CandidateHolder>() {
        override fun getItemCount() = visibleCandidates.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): CandidateHolder {
            val label = TextView(context).apply {
                isSoundEffectsEnabled = false
                isHapticFeedbackEnabled = false
                textSize = 20f
                gravity = Gravity.CENTER
                isSingleLine = true
                includeFontPadding = false
                ellipsize = TextUtils.TruncateAt.END
                minWidth = dp(44)
                setPadding(dp(10), 0, dp(10), 0)
                background = ripple()
                layoutParams = FlexboxLayoutManager.LayoutParams(LayoutParams.WRAP_CONTENT, rowHeight).apply {
                    flexGrow = 1f
                }
            }
            return CandidateHolder(label)
        }

        override fun onBindViewHolder(holder: CandidateHolder, position: Int) {
            val state = displayedState
            val predicting = predictionMode
            val boundContext = predictionContext
            val indexed = visibleCandidates[position]
            val candidate = indexed.candidate
            val color = if (indexed.globalIndex == 0) AeixUi.color(0xFF24578C.toInt()) else AeixUi.color(0xFF20242A.toInt())
            holder.label.setTextColor(color)
            holder.label.maxWidth = candidateMaxWidth
            holder.label.text = SpannableStringBuilder(candidate.text).apply {
                if (candidate.comment.isNotBlank()) {
                    val start = length
                    append("  ").append(candidate.comment)
                    setSpan(RelativeSizeSpan(.65f), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    setSpan(ForegroundColorSpan(AeixUi.color(0xFF748090.toInt())), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }
            holder.label.contentDescription = if (predicting) {
                "展开联想候选 ${indexed.globalIndex + 1} ${candidate.text}"
            } else {
                "展开候选 ${indexed.globalIndex + 1} ${candidate.text}"
            }
            holder.label.setOnClickListener {
                if (!inputEnabled) return@setOnClickListener
                keyFeedback.click(feedbackPrefs)
                if (predicting) onSelectPrediction(boundContext, candidate.text)
                else if (state != null) onSelect(state, indexed.globalIndex)
            }
            holder.label.setOnLongClickListener { anchor ->
                if (!inputEnabled) return@setOnLongClickListener false
                keyFeedback.click(feedbackPrefs)
                onShowCandidateActions(anchor, candidate.text) {
                    val stillDisplayed = if (predicting) {
                        predictionMode && predictionContext == boundContext
                    } else {
                        !predictionMode && displayedState === state
                    }
                    if (stillDisplayed) {
                        (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                            .setPrimaryClip(ClipData.newPlainText("", candidate.text))
                    }
                }
                true
            }
        }
    }

    init {
        orientation = HORIZONTAL
        contentDescription = "Aeix candidate page"
        isFocusable = false
        addView(pinyinRail, LayoutParams(0, LayoutParams.MATCH_PARENT))
        addView(list, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        addView(actionRail, LayoutParams(0, LayoutParams.MATCH_PARENT))
        pinyinList.adapter = pinyinAdapter
        list.adapter = candidateAdapter
        list.addItemDecoration(object : RecyclerView.ItemDecoration() {
            private val paint = Paint().apply { color = AeixUi.color(0xFFDDE2EA.toInt()); strokeWidth = dp(1).toFloat() }
            override fun onDrawOver(canvas: Canvas, parent: RecyclerView, state: RecyclerView.State) {
                for (i in 0 until parent.childCount) {
                    val child = parent.getChildAt(i)
                    canvas.drawLine(child.left.toFloat(), child.bottom.toFloat(), child.right.toFloat(), child.bottom.toFloat(), paint)
                    canvas.drawLine(child.right.toFloat(), child.top.toFloat(), child.right.toFloat(), child.bottom.toFloat(), paint)
                }
            }
        })
        list.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) { updateControls(); requestMoreIfNeeded() }
        })
        updateControls()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val railWidth = (width * .15f).roundToInt()
        pinyinRail.layoutParams.width = railWidth
        actionRail.layoutParams.width = railWidth
        val candidateWidth = (width - railWidth - if (pinyinRail.visibility == GONE) 0 else railWidth).coerceAtLeast(dp(44))
        if (candidateMaxWidth != candidateWidth) {
            candidateMaxWidth = candidateWidth
            resetCandidateLayout()
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    fun render(state: RimeState?) {
        if (!predictionMode && displayedState === state) return
        onDismissCandidateActions()
        predictionMode = false
        predictionContext = ""
        displayedPredictions = emptyList()
        displayedState = state
        pinyinRail.visibility = VISIBLE
        candidates.clear()
        visibleCandidates = emptyList()
        pinyinChoices = emptyList()
        pinyinAdapter.notifyDataSetChanged()
        pinyinList.scrollToPosition(0)
        if (state == null) {
            singleCharacterOnly = false
            singleCharacter.text = "单字"
            singleCharacter.contentDescription = "仅显示单字"
            singleCharacter.background = ripple()
        }
        loading = false
        advanceAfterLoad = false
        hasMore = state != null
        resetCandidateLayout()
        if (state == null) backspace.stopRepeat()
        updateControls()
        post { requestMoreIfNeeded() }
    }

    fun renderPredictions(context: String, predictions: List<String>) {
        if (predictionMode && predictionContext == context && displayedPredictions == predictions) return
        onDismissCandidateActions()
        predictionMode = true
        predictionContext = context
        displayedPredictions = predictions.toList()
        displayedState = null
        pinyinRail.visibility = GONE
        candidates.clear()
        predictions.forEachIndexed { index, text ->
            candidates += IndexedCandidate(index, RimeCandidate(text))
        }
        visibleCandidates = candidates.toList()
        pinyinChoices = emptyList()
        pinyinAdapter.notifyDataSetChanged()
        pinyinList.scrollToPosition(0)
        singleCharacterOnly = false
        singleCharacter.isSelected = false
        singleCharacter.text = "单字"
        singleCharacter.contentDescription = "仅显示单字"
        singleCharacter.background = ripple()
        loading = false
        advanceAfterLoad = false
        hasMore = false
        resetCandidateLayout()
        updateControls()
    }

    fun setPinyinChoices(state: RimeState, choices: List<RimePinyinChoice>) {
        if (displayedState !== state) return
        pinyinChoices = choices
        pinyinAdapter.notifyDataSetChanged()
        pinyinList.scrollToPosition(0)
    }

    fun append(state: RimeState, offset: Int, batch: RimeCandidateBatch) {
        if (displayedState !== state || candidates.size != offset) return
        loading = false
        hasMore = batch.hasMore
        batch.candidates.forEachIndexed { index, candidate ->
            candidates += IndexedCandidate(offset + index, candidate)
        }
        renderVisibleCandidates(append = true)
        list.post {
            if (advanceAfterLoad) { advanceAfterLoad = false; page(1) }
            updateControls()
            requestMoreIfNeeded()
        }
    }

    fun loadFailed(state: RimeState) {
        if (displayedState !== state) return
        loading = false
        hasMore = false
        updateControls()
    }

    fun setInputEnabled(enabled: Boolean) {
        inputEnabled = enabled
        isEnabled = enabled
        singleCharacter.isEnabled = enabled
        backspace.isEnabled = enabled
        enter.isEnabled = enabled
        updateControls()
        if (!enabled) cancelPendingInputEvents()
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        return if (inputEnabled) super.dispatchTouchEvent(event) else true
    }

    private fun requestMoreIfNeeded(force: Boolean = false) {
        val state = displayedState ?: return
        if (loading || !hasMore || !isShown || (singleCharacterOnly && candidates.size >= MAX_FILTER_SCAN)) return
        if (singleCharacterOnly) {
            if (!force && visibleCandidates.size >= FILTER_INITIAL_VISIBLE &&
                flowLayout.findLastVisibleItemPosition() < visibleCandidates.size - FILTER_PREFETCH) return
        } else if (!force && candidates.isNotEmpty() && flowLayout.findLastVisibleItemPosition() < candidates.size - 12) return
        loading = true
        onLoadMore(state, candidates.size, 48)
    }

    private fun renderVisibleCandidates(append: Boolean = false) {
        val previousCount = visibleCandidates.size
        visibleCandidates = if (singleCharacterOnly) candidates.filter { indexed ->
            indexed.candidate.text.codePointCount(0, indexed.candidate.text.length) == 1
        } else candidates.toList()
        if (append) {
            val inserted = visibleCandidates.size - previousCount
            if (inserted > 0) candidateAdapter.notifyItemRangeInserted(previousCount, inserted)
        } else {
            resetCandidateLayout()
        }
        updateControls()
    }

    private fun resetCandidateLayout() {
        list.stopScroll()
        list.layoutManager = createFlowLayout()
        candidateAdapter.notifyDataSetChanged()
        list.scrollToPosition(0)
    }

    private fun page(direction: Int) {
        if (direction > 0 && !list.canScrollVertically(1) && hasMore) {
            advanceAfterLoad = true
            requestMoreIfNeeded(force = true)
            return
        }
        val distance = max(rowHeight, (list.height / rowHeight) * rowHeight)
        list.smoothScrollBy(0, direction * distance)
    }

    private fun updateControls() {
        previous.isEnabled = inputEnabled && list.canScrollVertically(-1)
        next.isEnabled = inputEnabled && (list.canScrollVertically(1) ||
            (hasMore && (!singleCharacterOnly || candidates.size < MAX_FILTER_SCAN)))
        previous.alpha = if (previous.isEnabled) 1f else .35f
        next.alpha = if (next.isEnabled) 1f else .35f
    }

    private fun configureButton(button: ImageButton, icon: Int, description: String) {
        button.isSoundEffectsEnabled = false
        button.setImageResource(icon)
        AeixUi.tintIcon(button)
        button.scaleType = android.widget.ImageView.ScaleType.CENTER_INSIDE
        button.setPadding(dp(8), dp(6), dp(8), dp(6))
        button.contentDescription = description
        button.background = ripple()
        button.isClickable = true
        button.isFocusable = false
    }

    private fun actionButton(icon: Int, description: String, feedbackAction: KeyAction = KeyAction.TEXT, action: () -> Unit) = ImageButton(context).apply {
        configureButton(this, icon, description)
        setOnClickListener {
            if (!inputEnabled) return@setOnClickListener
            keyFeedback.click(feedbackPrefs, feedbackAction)
            action()
        }
    }

    private fun ripple() = RippleDrawable(ColorStateList.valueOf(AeixUi.color(0xFFB7C9E2.toInt())), ColorDrawable(0x00000000), ColorDrawable(-1))

    override fun onCancelPendingInputEvents() {
        super.onCancelPendingInputEvents()
        backspace.stopRepeat()
        list.stopScroll()
        onDismissCandidateActions()
    }

    override fun onDetachedFromWindow() { cancelPendingInputEvents(); super.onDetachedFromWindow() }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        list.post { updateControls(); requestMoreIfNeeded() }
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()
    private class CandidateHolder(val label: TextView) : RecyclerView.ViewHolder(label)
    private class PinyinHolder(val label: TextView) : RecyclerView.ViewHolder(label)

    private companion object {
        const val FILTER_INITIAL_VISIBLE = 18
        const val FILTER_PREFETCH = 8
        const val MAX_FILTER_SCAN = 6000
    }
}

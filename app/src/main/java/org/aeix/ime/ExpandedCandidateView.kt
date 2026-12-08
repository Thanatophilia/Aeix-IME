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
import android.widget.PopupMenu
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.google.android.flexbox.FlexDirection
import com.google.android.flexbox.FlexWrap
import com.google.android.flexbox.FlexboxLayoutManager
import kotlin.math.max
import kotlin.math.roundToInt

/** A scrolling candidate list shares the key area's height and uses native accessible items. */
internal class ExpandedCandidateView(context: Context) : LinearLayout(context) {
    var onSelect: (RimeState, Int) -> Unit = { _, _ -> }
    var onLoadMore: (RimeState, Int, Int) -> Unit = { _, _, _ -> }
    var onKey: (KeyAction, String) -> Unit = { _, _ -> }
    var onDeleteRepeatingStopped: () -> Unit = {}
    private var displayedState: RimeState? = null
    private val candidates = mutableListOf<RimeCandidate>()
    private var hasMore = true
    private var loading = false
    private var advanceAfterLoad = false
    private var candidateMenu: PopupMenu? = null
    private var inputEnabled = true
    private val rowHeight = dp(40)
    private val flowLayout = FlexboxLayoutManager(context).apply {
        flexDirection = FlexDirection.ROW
        flexWrap = FlexWrap.WRAP
    }
    internal val list = RecyclerView(context).apply {
        contentDescription = "Aeix expanded candidates"
        layoutManager = flowLayout
        itemAnimator = null
        isFocusable = false
        isVerticalScrollBarEnabled = true
        setBackgroundColor(0xFFF5F7FA.toInt())
    }
    private val previous = actionButton(R.drawable.ic_candidate_up, "候选列表向上翻屏") { page(-1) }
    private val next = actionButton(R.drawable.ic_candidate_down, "候选列表向下翻屏") { page(1) }
    private val backspace = object : ImageButton(context) {
        private var repeating = false
        private var finishingTouch = false
        private val repeatAction = object : Runnable {
            override fun run() {
                if (!repeating || !isShown) return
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
            if (!finishingTouch) onKey(KeyAction.DELETE, "candidate-accessibility")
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
    private val enter = actionButton(R.drawable.ic_key_enter, "候选页回车") { onKey(KeyAction.ENTER, "candidate-page") }
    private val actionRail = LinearLayout(context).apply {
        orientation = VERTICAL
        setBackgroundColor(0xFFE5E9EF.toInt())
        listOf(previous, next, backspace, enter).forEach {
            addView(it, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f).apply {
                setMargins(dp(2), dp(2), dp(2), dp(2))
            })
        }
    }
    private val candidateAdapter = object : RecyclerView.Adapter<CandidateHolder>() {
        override fun getItemCount() = candidates.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): CandidateHolder {
            val label = TextView(context).apply {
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
            val state = displayedState ?: return
            val candidate = candidates[position]
            val color = if (position == 0) 0xFF24578C.toInt() else 0xFF20242A.toInt()
            holder.label.setTextColor(color)
            holder.label.maxWidth = list.width.coerceAtLeast(dp(44))
            holder.label.text = SpannableStringBuilder(candidate.text).apply {
                if (candidate.comment.isNotBlank()) {
                    val start = length
                    append("  ").append(candidate.comment)
                    setSpan(RelativeSizeSpan(.65f), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    setSpan(ForegroundColorSpan(0xFF748090.toInt()), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
            }
            holder.label.contentDescription = "展开候选 ${position + 1} ${candidate.text}"
            holder.label.setOnClickListener { onSelect(state, position) }
            holder.label.setOnLongClickListener { anchor ->
                candidateMenu?.dismiss()
                candidateMenu = PopupMenu(context, anchor).apply {
                    menu.add("复制候选词").setOnMenuItemClickListener {
                        (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                            .setPrimaryClip(ClipData.newPlainText("", candidate.text))
                        true
                    }
                    show()
                }
                true
            }
        }
    }

    init {
        orientation = HORIZONTAL
        contentDescription = "Aeix candidate page"
        isFocusable = false
        addView(list, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        addView(actionRail, LayoutParams(0, LayoutParams.MATCH_PARENT))
        list.adapter = candidateAdapter
        list.addItemDecoration(object : RecyclerView.ItemDecoration() {
            private val paint = Paint().apply { color = 0xFFDDE2EA.toInt(); strokeWidth = dp(1).toFloat() }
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
        actionRail.layoutParams.width = (MeasureSpec.getSize(widthMeasureSpec) * .15f).roundToInt()
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    fun render(state: RimeState?) {
        if (displayedState === state) return
        candidateMenu?.dismiss()
        candidateMenu = null
        displayedState = state
        candidates.clear()
        loading = false
        advanceAfterLoad = false
        hasMore = state != null
        candidateAdapter.notifyDataSetChanged()
        list.stopScroll()
        list.scrollToPosition(0)
        if (state == null) backspace.stopRepeat()
        updateControls()
        post { requestMoreIfNeeded() }
    }

    fun append(state: RimeState, offset: Int, batch: RimeCandidateBatch) {
        if (displayedState !== state || candidates.size != offset) return
        loading = false
        hasMore = batch.hasMore
        candidates.addAll(batch.candidates)
        candidateAdapter.notifyItemRangeInserted(offset, batch.candidates.size)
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
        if (!enabled) cancelPendingInputEvents()
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        return if (inputEnabled) super.dispatchTouchEvent(event) else true
    }

    private fun requestMoreIfNeeded(force: Boolean = false) {
        val state = displayedState ?: return
        if (loading || !hasMore || !isShown) return
        if (!force && candidates.isNotEmpty() && flowLayout.findLastVisibleItemPosition() < candidates.size - 12) return
        loading = true
        onLoadMore(state, candidates.size, 48)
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
        previous.isEnabled = list.canScrollVertically(-1)
        next.isEnabled = list.canScrollVertically(1) || hasMore
        previous.alpha = if (previous.isEnabled) 1f else .35f
        next.alpha = if (next.isEnabled) 1f else .35f
    }

    private fun configureButton(button: ImageButton, icon: Int, description: String) {
        button.setImageResource(icon)
        button.scaleType = android.widget.ImageView.ScaleType.CENTER_INSIDE
        button.setPadding(dp(8), dp(6), dp(8), dp(6))
        button.contentDescription = description
        button.background = ripple()
        button.isClickable = true
        button.isFocusable = false
    }

    private fun actionButton(icon: Int, description: String, action: () -> Unit) = ImageButton(context).apply {
        configureButton(this, icon, description)
        setOnClickListener { action() }
    }

    private fun ripple() = RippleDrawable(ColorStateList.valueOf(0xFFB7C9E2.toInt()), ColorDrawable(0x00000000), ColorDrawable(-1))

    override fun onCancelPendingInputEvents() {
        super.onCancelPendingInputEvents()
        backspace.stopRepeat()
        list.stopScroll()
        candidateMenu?.dismiss()
    }

    override fun onDetachedFromWindow() { cancelPendingInputEvents(); super.onDetachedFromWindow() }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w != oldw) candidateAdapter.notifyDataSetChanged()
        list.post { updateControls(); requestMoreIfNeeded() }
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()
    private class CandidateHolder(val label: TextView) : RecyclerView.ViewHolder(label)
}

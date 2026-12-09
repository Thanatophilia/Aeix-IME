package org.aeix.ime

import android.content.Context
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.roundToInt

/** A touchable menu inside the existing IME window; it never takes editor focus. */
internal class CandidateActionMenu(context: Context) : FrameLayout(context) {
    var onVisibilityChanged: (Boolean) -> Unit = {}
    private var copyAction: (() -> Unit)? = null
    private val anchorBounds = Rect()
    private val title = TextView(context).apply {
        textSize = 16f
        setTextColor(0xFF66707E.toInt())
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
        setPadding(dp(12), dp(8), dp(12), dp(8))
    }
    private val copy = TextView(context).apply {
        text = "复制候选词"
        contentDescription = "复制候选词"
        textSize = 16f
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(12), 0, dp(12), 0)
        setTextColor(0xFF20242A.toInt())
        isFocusable = false
        val attributes = context.obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackground))
        background = attributes.getDrawable(0)
        attributes.recycle()
        setOnClickListener {
            val action = copyAction
            dismiss()
            action?.invoke()
        }
    }
    private val panel = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        isFocusable = false
        setOnClickListener { /* Consume touches on the card without dismissing it. */ }
        elevation = dp(4).toFloat()
        background = GradientDrawable().apply {
            setColor(0xFFFDFEFF.toInt())
            cornerRadius = dp(8).toFloat()
            setStroke(dp(1), 0xFFB7C2D0.toInt())
        }
        setPadding(dp(4), dp(4), dp(4), dp(4))
        addView(title, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(copy, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(48)))
    }

    init {
        visibility = View.GONE
        isFocusable = false
        descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        setBackgroundColor(0x14000000)
        setOnClickListener { dismiss() }
        addView(panel, LayoutParams(dp(220), LayoutParams.WRAP_CONTENT))
    }

    fun show(anchor: View, text: String, onCopy: () -> Unit) {
        val anchorLocation = IntArray(2)
        val menuLocation = IntArray(2)
        anchor.getLocationOnScreen(anchorLocation)
        getLocationOnScreen(menuLocation)
        anchorBounds.set(anchorLocation[0] - menuLocation[0], anchorLocation[1] - menuLocation[1],
            anchorLocation[0] - menuLocation[0] + anchor.width,
            anchorLocation[1] - menuLocation[1] + anchor.height)
        title.text = text
        copyAction = onCopy
        visibility = View.VISIBLE
        bringToFront()
        onVisibilityChanged(true)
        requestLayout()
    }

    fun dismiss(): Boolean {
        if (visibility != View.VISIBLE) return false
        visibility = View.GONE
        copyAction = null
        onVisibilityChanged(false)
        return true
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        panel.layoutParams.width = minOf(dp(220), (MeasureSpec.getSize(widthMeasureSpec) - dp(16)).coerceAtLeast(1))
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        val edge = dp(8)
        val x = (anchorBounds.centerX() - panel.measuredWidth / 2)
            .coerceIn(edge, maxOf(edge, width - panel.measuredWidth - edge))
        val above = anchorBounds.top - panel.measuredHeight - edge
        val preferredY = if (above >= edge) above else anchorBounds.bottom + edge
        val y = preferredY.coerceIn(edge, maxOf(edge, height - panel.measuredHeight - edge))
        panel.layout(x, y, x + panel.measuredWidth, y + panel.measuredHeight)
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()
}

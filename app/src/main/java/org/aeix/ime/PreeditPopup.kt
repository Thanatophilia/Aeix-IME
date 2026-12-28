package org.aeix.ime

import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewTreeObserver
import android.view.WindowManager
import android.widget.PopupWindow

/** An IME-attached popup changes neither the input view's size nor the app's IME insets. */
internal class PreeditPopup(private val anchor: View) {
    var onRetry: () -> Unit = {}
    private val textView = PreeditView(anchor.context).apply { setOnClickListener { onRetry() } }
    private val popup = PopupWindow(anchor.context).apply {
        contentView = textView
        isFocusable = false
        isTouchable = false
        isOutsideTouchable = false
        inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED
        softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
        setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        isAttachedInDecor = false
        elevation = 2 * anchor.resources.displayMetrics.density
        animationStyle = 0
        if (Build.VERSION.SDK_INT >= 29) {
            setIsLaidOutInScreen(true)
            setIsClippedToScreen(true)
            isTouchModal = false
        }
    }
    private var active = false
    private var closed = false
    internal var windowShows = 0
        private set
    private val position = IntArray(2)
    private var lastX = 0
    private var lastY = 0
    private var lastWidth = 0
    private var lastHeight = 0
    private var lastTouchable = false
    private var measuredFor = 0
    private var loadingLabel: String? = null
    private val showLoading = Runnable {
        val label = loadingLabel
        loadingLabel = null
        if (active && !closed && label != null) display(label, false)
    }
    private val release = Runnable { if (textView.visibility != View.VISIBLE) popup.dismiss() }
    private val update = Runnable { updatePosition() }
    private val globalLayout = ViewTreeObserver.OnGlobalLayoutListener { scheduleUpdate() }
    private val attachListener = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(view: View) {
            view.viewTreeObserver.addOnGlobalLayoutListener(globalLayout)
            scheduleUpdate()
        }
        override fun onViewDetachedFromWindow(view: View) {
            if (view.viewTreeObserver.isAlive) view.viewTreeObserver.removeOnGlobalLayoutListener(globalLayout)
            dismiss()
        }
    }

    init {
        anchor.addOnAttachStateChangeListener(attachListener)
        if (anchor.isAttachedToWindow) anchor.viewTreeObserver.addOnGlobalLayoutListener(globalLayout)
    }

    fun render(encoding: String, status: String, retryable: Boolean) {
        if (closed || !active) return
        // Schema switches normally finish before a progress message would be useful.
        // Real preedit and actionable errors never wait for this timer.
        if (status.isNotEmpty() && !retryable) {
            if (loadingLabel == status || (popup.isShowing && android.text.TextUtils.equals(textView.text, status))) return
            display("", false)
            loadingLabel = status
            anchor.removeCallbacks(showLoading)
            anchor.postDelayed(showLoading, 250L)
            return
        }
        if (loadingLabel != null) {
            loadingLabel = null
            anchor.removeCallbacks(showLoading)
        }
        display(status.ifEmpty { encoding }, retryable)
    }

    private fun display(label: String, retryable: Boolean) {
        if (label.isEmpty()) {
            if (textView.text.isNullOrEmpty()) return
            anchor.removeCallbacks(update)
            textView.visibility = View.INVISIBLE
            textView.text = ""
            // Only a transparent, non-touchable surface may survive between words.
            if (popup.isTouchable) popup.dismiss()
            else if (popup.isShowing) anchor.postDelayed(release, 1000L)
            return
        }
        anchor.removeCallbacks(release)
        if (android.text.TextUtils.equals(textView.text, label) && popup.isTouchable == retryable && popup.isShowing) return
        textView.text = label
        textView.visibility = View.VISIBLE
        measuredFor = 0
        popup.isTouchable = retryable
        scheduleUpdate()
    }

    fun setActive(value: Boolean) {
        active = value
        if (value) scheduleUpdate() else dismiss()
    }

    private fun dismiss() {
        loadingLabel = null
        anchor.removeCallbacks(showLoading)
        anchor.removeCallbacks(release)
        anchor.removeCallbacks(update)
        popup.dismiss()
        textView.text = ""
    }

    private fun scheduleUpdate() {
        if (closed || !active || textView.text.isNullOrEmpty()) return
        anchor.removeCallbacks(update)
        anchor.post(update)
    }

    private fun updatePosition() {
        if (closed || !active || textView.text.isNullOrEmpty() || !anchor.isAttachedToWindow ||
            !anchor.isShown || anchor.windowVisibility != View.VISIBLE || anchor.width <= 0) {
            popup.dismiss()
            return
        }
        val density = anchor.resources.displayMetrics.density
        val margin = (6 * density + .5f).toInt()
        val gap = (2 * density + .5f).toInt()
        val maxWidth = (anchor.width - margin * 2).coerceAtLeast(1)
        if (measuredFor != maxWidth || textView.isLayoutRequested) {
            textView.measureContent(maxWidth)
            measuredFor = maxWidth
        }
        val width = textView.measuredWidth
        val height = textView.measuredHeight
        if (Build.VERSION.SDK_INT >= 29) anchor.getLocationOnScreen(position) else anchor.getLocationInWindow(position)
        val x = position[0] + margin
        val y = (position[1] - height - gap).coerceAtLeast(0)
        if (popup.isShowing && lastX == x && lastY == y && lastWidth == width &&
            lastHeight == height && lastTouchable == popup.isTouchable) return
        lastX = x
        lastY = y
        lastWidth = width
        lastHeight = height
        lastTouchable = popup.isTouchable
        if (popup.isShowing) popup.update(x, y, width, height)
        else {
            popup.width = width
            popup.height = height
            popup.showAtLocation(anchor, Gravity.TOP or Gravity.LEFT, x, y)
            windowShows++
        }
    }

    fun close() {
        closed = true
        active = false
        dismiss()
        anchor.removeOnAttachStateChangeListener(attachListener)
        if (anchor.viewTreeObserver.isAlive) anchor.viewTreeObserver.removeOnGlobalLayoutListener(globalLayout)
    }
}

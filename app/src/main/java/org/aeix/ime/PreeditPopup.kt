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
    private val position = IntArray(2)
    private val update = Runnable { updatePosition() }
    private val globalLayout = ViewTreeObserver.OnGlobalLayoutListener { scheduleUpdate() }
    private val attachListener = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(view: View) {
            view.viewTreeObserver.addOnGlobalLayoutListener(globalLayout)
            scheduleUpdate()
        }
        override fun onViewDetachedFromWindow(view: View) {
            if (view.viewTreeObserver.isAlive) view.viewTreeObserver.removeOnGlobalLayoutListener(globalLayout)
            view.removeCallbacks(update)
            popup.dismiss()
        }
    }

    init {
        anchor.addOnAttachStateChangeListener(attachListener)
        if (anchor.isAttachedToWindow) anchor.viewTreeObserver.addOnGlobalLayoutListener(globalLayout)
    }

    fun render(encoding: String, status: String, retryable: Boolean) {
        val label = status.ifEmpty { encoding }
        if (android.text.TextUtils.equals(textView.text, label) && popup.isTouchable == retryable &&
            (label.isEmpty() || popup.isShowing)) return
        textView.text = label
        popup.isTouchable = retryable
        if (textView.text.isNullOrEmpty()) popup.dismiss() else scheduleUpdate()
    }

    fun setActive(value: Boolean) {
        active = value
        if (value) scheduleUpdate() else {
            anchor.removeCallbacks(update)
            popup.dismiss()
        }
    }

    private fun scheduleUpdate() {
        if (closed) return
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
        textView.measureContent(maxWidth)
        val width = textView.measuredWidth
        val height = textView.measuredHeight
        if (Build.VERSION.SDK_INT >= 29) anchor.getLocationOnScreen(position) else anchor.getLocationInWindow(position)
        val x = position[0] + margin
        val y = (position[1] - height - gap).coerceAtLeast(0)
        if (popup.isShowing) popup.update(x, y, width, height)
        else {
            popup.width = width
            popup.height = height
            popup.showAtLocation(anchor, Gravity.TOP or Gravity.LEFT, x, y)
        }
    }

    fun close() {
        closed = true
        active = false
        anchor.removeCallbacks(update)
        anchor.removeOnAttachStateChangeListener(attachListener)
        if (anchor.viewTreeObserver.isAlive) anchor.viewTreeObserver.removeOnGlobalLayoutListener(globalLayout)
        popup.dismiss()
    }
}

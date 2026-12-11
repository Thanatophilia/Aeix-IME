package org.aeix.ime

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewTreeObserver
import android.view.WindowManager
import android.widget.PopupWindow
import kotlin.math.ceil

internal data class KeyPreviewAnchor(val label: String, val centerX: Float, val tipY: Float)
internal data class KeyPreviewGeometry(val bounds: Rect, val tipX: Int, val tipY: Int)

/** A touch-through IME popup so the preview can extend above the keyboard window. */
internal class KeyPreviewPopup(private val anchor: View) {
    private val bubble = KeyPreviewBubbleView(anchor.context)
    private val popup = PopupWindow(anchor.context).apply {
        contentView = bubble
        isFocusable = false
        isTouchable = false
        isOutsideTouchable = false
        inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED
        softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
        setBackgroundDrawable(ColorDrawable(android.graphics.Color.TRANSPARENT))
        isAttachedInDecor = false
        elevation = 2 * anchor.resources.displayMetrics.density
        animationStyle = 0
        if (Build.VERSION.SDK_INT >= 29) {
            setIsLaidOutInScreen(true)
            setIsClippedToScreen(true)
            isTouchModal = false
        }
    }
    private var closed = false
    private val keyboardScreenLocation = IntArray(2)
    private val anchorScreenLocation = IntArray(2)
    private val anchorWindowLocation = IntArray(2)
    private var latestKeyboard: View? = null
    private var latestPreview: KeyPreviewAnchor? = null
    private var geometry: KeyPreviewGeometry? = null
    private val update = Runnable {
        val keyboard = latestKeyboard
        val preview = latestPreview
        if (keyboard != null && preview != null) show(keyboard, preview)
    }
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

    internal val screenGeometry: KeyPreviewGeometry? get() = if (popup.isShowing) geometry else null

    fun show(keyboard: View, preview: KeyPreviewAnchor) {
        if (closed || !anchor.isAttachedToWindow || !anchor.isShown || keyboard.width <= 0) {
            dismiss()
            return
        }
        latestKeyboard = keyboard
        latestPreview = preview
        keyboard.getLocationOnScreen(keyboardScreenLocation)
        val density = anchor.resources.displayMetrics.density
        val margin = (6 * density + .5f).toInt()
        val screenWidth = anchor.resources.displayMetrics.widthPixels
        val maxWidth = (screenWidth - margin * 2).coerceAtLeast(1)
        bubble.setContent(preview.label, maxWidth)

        val tipX = keyboardScreenLocation[0] + preview.centerX.toInt()
        val tipY = keyboardScreenLocation[1] + preview.tipY.toInt()
        val left = (tipX - bubble.measuredWidth / 2)
            .coerceIn(margin, (screenWidth - margin - bubble.measuredWidth).coerceAtLeast(margin))
        val top = (tipY - bubble.tipLocalY).coerceAtLeast(0)
        bubble.setTailOffset((tipX - left).toFloat())
        val bounds = Rect(left, top, left + bubble.measuredWidth, top + bubble.measuredHeight)
        geometry = KeyPreviewGeometry(bounds, tipX, tipY)

        if (Build.VERSION.SDK_INT < 29) {
            anchor.getLocationOnScreen(anchorScreenLocation)
            anchor.getLocationInWindow(anchorWindowLocation)
        }
        val x = if (Build.VERSION.SDK_INT >= 29) left else
            left - anchorScreenLocation[0] + anchorWindowLocation[0]
        val y = if (Build.VERSION.SDK_INT >= 29) top else
            top - anchorScreenLocation[1] + anchorWindowLocation[1]
        if (popup.isShowing) popup.update(x, y, bounds.width(), bounds.height())
        else {
            popup.width = bounds.width()
            popup.height = bounds.height()
            popup.showAtLocation(anchor, Gravity.TOP or Gravity.LEFT, x, y)
        }
    }

    fun dismiss() {
        latestKeyboard = null
        latestPreview = null
        geometry = null
        popup.dismiss()
    }

    private fun scheduleUpdate() {
        if (closed || geometry == null) return
        anchor.removeCallbacks(update)
        anchor.post(update)
    }

    fun close() {
        closed = true
        dismiss()
        anchor.removeCallbacks(update)
        anchor.removeOnAttachStateChangeListener(attachListener)
        if (anchor.viewTreeObserver.isAlive) anchor.viewTreeObserver.removeOnGlobalLayoutListener(globalLayout)
    }
}

internal class KeyPreviewBubbleView(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFDFEFF.toInt()
        style = Paint.Style.FILL
    }
    private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFB7C2D0.toInt()
        style = Paint.Style.STROKE
        strokeWidth = density
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF20242A.toInt()
        textAlign = Paint.Align.CENTER
        typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
        textSize = 27 * density
    }
    private val path = Path()
    private var label = ""
    internal val previewLabel get() = label
    private var tailX = 0f
    private val bodyHeight = (44 * density + .5f).toInt()
    private val tailHeight = (9 * density + .5f).toInt()
    private val inset = (density + .5f).toInt().coerceAtLeast(1)
    private val cornerRadius = 8 * density
    val tipLocalY get() = inset + bodyHeight + tailHeight

    init {
        contentDescription = "Aeix key preview"
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun setContent(value: String, maxWidth: Int) {
        label = value
        val minimumWidth = minOf((44 * density + .5f).toInt(), maxWidth)
        val horizontalPadding = (22 * density + .5f).toInt() + inset * 2
        val availableTextWidth = (maxWidth - horizontalPadding).coerceAtLeast(1).toFloat()
        textPaint.textSize = 27 * density
        val textWidth = textPaint.measureText(value)
        if (textWidth > availableTextWidth) {
            textPaint.textSize = (textPaint.textSize * availableTextWidth / textWidth).coerceAtLeast(14 * density)
        }
        val wantedWidth = ceil(textPaint.measureText(value).toDouble()).toInt() + horizontalPadding
        val width = wantedWidth.coerceIn(minimumWidth, maxWidth.coerceAtLeast(minimumWidth))
        val height = bodyHeight + tailHeight + inset * 2
        measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
    }

    fun setTailOffset(value: Float) {
        tailX = value.coerceIn(inset.toFloat(), (measuredWidth - inset).toFloat())
        invalidate()
    }

    fun tailTipOnScreen(): Pair<Int, Int> {
        val position = IntArray(2)
        getLocationOnScreen(position)
        return (position[0] + tailX.toInt()) to (position[1] + tipLocalY)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val halfTail = 7 * density
        val left = inset.toFloat()
        val right = width - inset.toFloat()
        val top = inset.toFloat()
        val bottom = top + bodyHeight
        val radius = minOf(cornerRadius, (right - left) / 2f)
        val tailLeft = (tailX - halfTail).coerceIn(left + radius, right - radius)
        val tailRight = (tailX + halfTail).coerceIn(left + radius, right - radius)
        path.reset()
        path.moveTo(left + radius, top)
        path.lineTo(right - radius, top)
        path.quadTo(right, top, right, top + radius)
        path.lineTo(right, bottom - radius)
        path.quadTo(right, bottom, right - radius, bottom)
        path.lineTo(tailRight, bottom)
        path.lineTo(tailX, tipLocalY.toFloat())
        path.lineTo(tailLeft, bottom)
        path.lineTo(left + radius, bottom)
        path.quadTo(left, bottom, left, bottom - radius)
        path.lineTo(left, top + radius)
        path.quadTo(left, top, left + radius, top)
        path.close()
        canvas.drawPath(path, fill)
        canvas.drawPath(path, outline)
        val baseline = top + bodyHeight / 2f - (textPaint.ascent() + textPaint.descent()) / 2f
        canvas.drawText(label, width / 2f, baseline, textPaint)
    }
}

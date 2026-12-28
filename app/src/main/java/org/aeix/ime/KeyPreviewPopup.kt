package org.aeix.ime

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewTreeObserver
import android.view.WindowManager
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.FrameLayout
import android.widget.PopupWindow
import kotlin.math.ceil
import kotlin.math.abs
import kotlin.math.roundToInt

internal data class KeyPreviewAnchor(
    val label: String,
    val centerX: Float,
    val tipY: Float,
    val choices: List<String> = emptyList(),
    val selectedIndex: Int = 0,
    val anchorIndex: Int = selectedIndex,
    val choicesVisible: Boolean = choices.isNotEmpty()
)
internal data class KeyPreviewGeometry(
    val bounds: Rect,
    val tipX: Int,
    val tipY: Int,
    val choiceBounds: List<Rect> = emptyList(),
    val choiceIndices: List<Int> = emptyList()
)

/** A touch-through IME popup so the preview can extend above the keyboard window. */
internal class KeyPreviewPopup(private val anchor: View) {
    private val bubble = KeyPreviewBubbleView(anchor.context)
    // Keep one non-interactive surface for a burst of typing. Only the child moves
    // between rows, so the window manager never animates the pointer to a new key.
    private val host = FrameLayout(anchor.context).apply {
        addView(bubble, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, bubble.popupHeight))
    }
    private var hostBounds: Rect? = null
    private val release = Runnable { dismiss() }
    private val popup = PopupWindow(anchor.context).apply {
        contentView = host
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
            dismiss()
        }
    }

    init {
        anchor.addOnAttachStateChangeListener(attachListener)
        if (anchor.isAttachedToWindow) anchor.viewTreeObserver.addOnGlobalLayoutListener(globalLayout)
    }

    internal var windowShows = 0
        private set
    internal val screenGeometry: KeyPreviewGeometry? get() = if (popup.isShowing) geometry else null

    fun show(keyboard: View, preview: KeyPreviewAnchor) {
        if (closed || !anchor.isAttachedToWindow || !anchor.isShown || keyboard.width <= 0) {
            dismiss()
            return
        }
        keyboard.getLocationOnScreen(keyboardScreenLocation)
        val density = anchor.resources.displayMetrics.density
        val margin = (6 * density + .5f).toInt()
        val screenWidth = anchor.resources.displayMetrics.widthPixels
        val windowWidth = (screenWidth - margin * 2).coerceAtLeast(1)
        val tipX = keyboardScreenLocation[0] + preview.centerX.toInt()
        val tipY = keyboardScreenLocation[1] + preview.tipY.toInt()
        val top = (tipY - bubble.tipLocalY).coerceAtLeast(0)
        val bounds = Rect(margin, top, margin + windowWidth, top + bubble.popupHeight)
        val surface = Rect(margin, (keyboardScreenLocation[1] - bubble.tipLocalY).coerceAtLeast(0),
            margin + windowWidth, maxOf(keyboardScreenLocation[1] + keyboard.height, bounds.bottom))
        if (popup.isShowing && hostBounds != surface) dismiss()
        anchor.removeCallbacks(release)
        if (popup.isShowing && latestPreview == preview && geometry?.bounds == bounds && geometry?.tipX == tipX) return
        if (latestPreview?.centerX != preview.centerX || latestPreview?.tipY != preview.tipY) bubble.reset()
        bubble.translationY = (top - surface.top).toFloat()
        bubble.visibility = View.VISIBLE
        latestKeyboard = keyboard
        latestPreview = preview
        // Both the small preview and full menu are painted inside the same transparent
        // window. Changing choices or selection never calls PopupWindow.update().
        bubble.setContent(preview, windowWidth, (tipX - margin).toFloat(), tipX > screenWidth / 2)
        val choiceBounds = bubble.choiceBounds().map { cell ->
            Rect(cell).apply { offset(margin, top) }
        }
        geometry = KeyPreviewGeometry(bounds, tipX, tipY, choiceBounds, bubble.choiceIndices())

        if (!popup.isShowing) {
            if (Build.VERSION.SDK_INT < 29) {
                anchor.getLocationOnScreen(anchorScreenLocation)
                anchor.getLocationInWindow(anchorWindowLocation)
            }
            val x = if (Build.VERSION.SDK_INT >= 29) margin else
                margin - anchorScreenLocation[0] + anchorWindowLocation[0]
            val y = if (Build.VERSION.SDK_INT >= 29) surface.top else
                surface.top - anchorScreenLocation[1] + anchorWindowLocation[1]
            hostBounds = surface
            popup.width = surface.width()
            popup.height = surface.height()
            popup.showAtLocation(anchor, Gravity.TOP or Gravity.LEFT, x, y)
            windowShows++
        }
    }

    fun hidePreview() {
        if (latestPreview == null) return
        clearPreview()
        // A short idle timeout bounds the lifetime of the transparent surface.
        anchor.postDelayed(release, 1000L)
    }

    private fun clearPreview() {
        latestKeyboard = null
        latestPreview = null
        geometry = null
        anchor.removeCallbacks(update)
        bubble.visibility = View.INVISIBLE
        bubble.reset()
    }

    fun dismiss() {
        anchor.removeCallbacks(release)
        clearPreview()
        hostBounds = null
        popup.dismiss()
    }

    fun choiceIndexAt(screenX: Float): Int? {
        val choices = geometry?.choiceBounds?.takeIf { it.isNotEmpty() } ?: return null
        val indices = geometry?.choiceIndices.orEmpty()
        val anchorIndex = latestPreview?.anchorIndex ?: return null
        val anchorPosition = indices.indexOf(anchorIndex).takeIf { it >= 0 } ?: return null
        val anchorCenter = choices[anchorPosition].exactCenterX()
        val spacing = when {
            anchorPosition < choices.lastIndex -> choices[anchorPosition + 1].exactCenterX() - anchorCenter
            anchorPosition > 0 -> anchorCenter - choices[anchorPosition - 1].exactCenterX()
            else -> 0f
        }
        if (spacing <= 0f) return indices.getOrNull(anchorPosition)
        // Keyboard touch coordinates are rebased to the key tip when the menu opens.
        // Screen-edge clamping moves the painted cells, never the gesture origin.
        val offset = screenX - (geometry?.tipX ?: return null)
        val sensitivity = LongPressSelectionPrefs.sensitivityMultiplier(anchor.context)
        val steps = (abs(offset) / spacing * sensitivity + .5f).toInt()
        val position = (anchorPosition + if (offset < 0f) -steps else steps).coerceIn(0, choices.lastIndex)
        return indices.getOrNull(position) ?: position
    }

    private fun scheduleUpdate() {
        if (closed || geometry == null) return
        anchor.removeCallbacks(update)
        anchor.post(update)
    }

    fun close() {
        closed = true
        dismiss()
        anchor.removeOnAttachStateChangeListener(attachListener)
        if (anchor.viewTreeObserver.isAlive) anchor.viewTreeObserver.removeOnGlobalLayoutListener(globalLayout)
    }
}

internal class KeyPreviewBubbleView(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = AeixUi.color(0xFFFDFEFF.toInt())
        style = Paint.Style.FILL
    }
    private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = AeixUi.color(0xFFB7C2D0.toInt())
        style = Paint.Style.STROKE
        strokeWidth = density
    }
    private val choiceHighlight = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = AeixUi.color(0xFFDCEBFA.toInt())
    }
    private val textPaint = android.text.TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = AeixUi.color(0xFF20242A.toInt())
        textAlign = Paint.Align.CENTER
        typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
    }
    private val path = Path()
    private var label = ""
    private var choices = emptyList<String>()
    private var choiceOrder = emptyList<Int>()
    private var selectedChoice = 0
    private var choiceCellBounds = emptyList<Rect>()
    private var menuVisible = false
    private var regularLabel = ""
    private val regularBody = RectF()
    private val menuBody = RectF()
    private var revealProgress = 0f
    private var revealAnimator: ValueAnimator? = null
    internal val previewLabel get() = label
    internal val revealFraction get() = revealProgress
    internal val paintedBodyBounds: RectF
        get() = if (menuVisible) RectF(
            lerp(regularBody.left, menuBody.left), regularBody.top,
            lerp(regularBody.right, menuBody.right), regularBody.bottom
        ) else RectF(regularBody)
    private var tailX = 0f
    private val bodyHeight = (44 * density + .5f).toInt()
    private val tailHeight = (9 * density + .5f).toInt()
    private val inset = (density + .5f).toInt().coerceAtLeast(1)
    private val cornerRadius = 8 * density
    val tipLocalY get() = inset + bodyHeight + tailHeight
    val popupHeight get() = bodyHeight + tailHeight + inset * 2

    init {
        contentDescription = "Aeix key preview"
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun setContent(preview: KeyPreviewAnchor, maxWidth: Int, tipX: Float, mirrorChoices: Boolean) {
        val wasMenuVisible = menuVisible
        label = preview.label
        choices = preview.choices
        menuVisible = preview.choicesVisible && choices.size > 1
        val anchorChoice = preview.anchorIndex.coerceIn(0, (choices.size - 1).coerceAtLeast(0))
        val otherChoices = choices.indices.filter { it != anchorChoice }
        choiceOrder = if (mirrorChoices) otherChoices + anchorChoice else listOf(anchorChoice) + otherChoices
        selectedChoice = preview.selectedIndex.coerceIn(0, (choices.size - 1).coerceAtLeast(0))
        tailX = tipX.coerceIn(inset.toFloat(), (maxWidth - inset).toFloat())
        val bodyMaxWidth = (maxWidth - inset * 2).coerceAtLeast(1)
        // Preserve the original key label and body throughout expansion, including selection updates.
        if (!menuVisible || regularLabel.isEmpty()) {
            regularLabel = label
            textPaint.textSize = 27 * density
            textPaint.isFakeBoldText = false
            val bodyWidth = maxOf(42 * density, ceil(textPaint.measureText(label)) + 22 * density)
                .coerceAtMost(bodyMaxWidth.toFloat())
            val left = (tailX - bodyWidth / 2f)
                .coerceIn(inset.toFloat(), (maxWidth - inset - bodyWidth).coerceAtLeast(inset.toFloat()))
            regularBody.set(left, inset.toFloat(), left + bodyWidth, (inset + bodyHeight).toFloat())
        }
        choiceCellBounds = emptyList()
        if (choices.size > 1) {
            textPaint.textSize = 20 * density
            textPaint.isFakeBoldText = false
            val maxTextWidth = choices.maxOf { textPaint.measureText(it) }
            val desiredCellWidth = maxOf((42 * density + .5f).toInt(), ceil(maxTextWidth + 20 * density).toInt())
            val cellWidth = minOf(desiredCellWidth, bodyMaxWidth / choices.size).coerceAtLeast(1)
            val bodyWidth = cellWidth * choices.size
            val anchorPosition = choiceOrder.indexOf(anchorChoice)
            val left = (tailX - cellWidth * (anchorPosition + .5f)).roundToInt()
                .coerceIn(inset, (maxWidth - inset - bodyWidth).coerceAtLeast(inset))
            menuBody.set(left.toFloat(), inset.toFloat(), (left + bodyWidth).toFloat(),
                (inset + bodyHeight).toFloat())
            choiceCellBounds = choiceOrder.mapIndexed { visualIndex, _ ->
                val cellLeft = left + visualIndex * cellWidth
                Rect(cellLeft, inset, cellLeft + cellWidth, inset + bodyHeight)
            }
        }
        measure(MeasureSpec.makeMeasureSpec(maxWidth, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(popupHeight, MeasureSpec.EXACTLY))
        if (!menuVisible) cancelReveal()
        else if (!wasMenuVisible) startChoiceReveal()
        invalidate()
    }

    fun choiceBounds(): List<Rect> = if (menuVisible) choiceCellBounds.map(::Rect) else emptyList()

    fun choiceIndices(): List<Int> = if (menuVisible) choiceOrder else emptyList()

    private fun startChoiceReveal() {
        cancelReveal()
        val animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = CHOICE_REVEAL_DURATION_MS
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener {
                revealProgress = it.animatedValue as Float
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                private var cancelled = false

                override fun onAnimationCancel(animation: Animator) {
                    cancelled = true
                }

                override fun onAnimationEnd(animation: Animator) {
                    if (!cancelled) {
                        revealProgress = 1f
                        invalidate()
                    }
                    if (revealAnimator === animation) revealAnimator = null
                }
            })
        }
        revealAnimator = animator
        animator.start()
    }

    private fun cancelReveal() {
        revealAnimator?.cancel()
        revealAnimator = null
        revealProgress = 0f
    }

    fun reset() {
        cancelReveal()
        menuVisible = false
        regularLabel = ""
        label = ""
        choices = emptyList()
        choiceOrder = emptyList()
        choiceCellBounds = emptyList()
    }

    override fun onDetachedFromWindow() {
        reset()
        super.onDetachedFromWindow()
    }

    fun tailTipOnScreen(): Pair<Int, Int> {
        val position = IntArray(2)
        getLocationOnScreen(position)
        return (position[0] + tailX.toInt()) to (position[1] + tipLocalY)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val body = paintedBodyBounds
        val left = body.left
        val right = body.right
        val top = body.top
        val bottom = body.bottom
        val radius = minOf(cornerRadius, body.width() / 2f)
        val halfTail = 7 * density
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
        if (menuVisible) {
            canvas.save()
            canvas.clipPath(path)
            val alpha = (255 * revealProgress).roundToInt().coerceIn(0, 255)
            choiceHighlight.alpha = alpha
            choiceCellBounds.forEachIndexed { visualIndex, bounds ->
                val index = choiceOrder[visualIndex]
                if (index == selectedChoice) {
                    canvas.drawRoundRect(bounds.left + density * 3f, bounds.top + density * 3f,
                        bounds.right - density * 3f, bounds.bottom - density * 3f,
                        7 * density, 7 * density, choiceHighlight)
                }
                drawLabel(canvas, choices[index], bounds.exactCenterX(), bounds.width() - 10 * density,
                    20 * density, 11 * density, index == selectedChoice, alpha)
            }
            canvas.restore()
        }
        if (!menuVisible || revealProgress < 1f) {
            val alpha = if (menuVisible) (255 * (1f - revealProgress)).roundToInt() else 255
            drawLabel(canvas, regularLabel, regularBody.centerX(), regularBody.width() - 10 * density,
                27 * density, 14 * density, false, alpha)
        }
    }

    private fun drawLabel(canvas: Canvas, text: String, centerX: Float, availableWidth: Float,
        size: Float, minimumSize: Float, bold: Boolean, alpha: Int) {
        textPaint.textSize = size
        textPaint.isFakeBoldText = bold
        textPaint.alpha = alpha.coerceIn(0, 255)
        val available = availableWidth.coerceAtLeast(1f)
        val measured = textPaint.measureText(text)
        if (measured > available) textPaint.textSize = (size * available / measured).coerceAtLeast(minimumSize)
        val baseline = inset + bodyHeight / 2f - (textPaint.ascent() + textPaint.descent()) / 2f
        val visibleLabel = android.text.TextUtils.ellipsize(text, textPaint, available,
            android.text.TextUtils.TruncateAt.END)
        canvas.drawText(visibleLabel.toString(), centerX, baseline, textPaint)
        textPaint.alpha = 255
    }

    private fun lerp(from: Float, to: Float): Float = from + (to - from) * revealProgress

    private companion object {
        const val CHOICE_REVEAL_DURATION_MS = 100L
    }
}

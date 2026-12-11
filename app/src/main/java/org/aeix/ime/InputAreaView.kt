package org.aeix.ime

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import kotlin.math.roundToInt

/** The top bar and interchangeable key/candidate area share a height budget. Preedit floats outside it. */
internal class InputAreaView(context: Context, private val keyboard: AeixKeyboardView,
    private val topBar: KeyboardTopBar, private val candidates: ExpandedCandidateView,
    private val tools: KeyboardToolsPanel) : LinearLayout(context) {
    private var candidateTransition: ValueAnimator? = null
    private var candidateTransitionGeneration = 0
    private var candidatePageExpanded = false
    private val candidateActions = CandidateActionMenu(context)
    internal val isCandidateMenuShown get() = candidateActions.visibility == View.VISIBLE
    internal val isToolPanelShown get() = tools.visibility == View.VISIBLE
    internal fun isShowingToolPage(page: KeyboardToolPage) = tools.isShowing(page)
    internal fun dismissCandidateMenu() = candidateActions.dismiss()

    internal var onCandidateDrawerTranslation: ((Float) -> Unit)? = null
    internal val isCandidatePageExpanded get() = candidatePageExpanded
    internal val isCandidatePageAnimating get() = candidateTransition?.isRunning == true

    internal val headerArea = LinearLayout(context).apply {
        orientation = VERTICAL
        addView(topBar, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }
    internal val keyboardArea = FrameLayout(context).apply {
        addView(keyboard, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(candidates, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(tools, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(candidateActions, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        candidates.visibility = View.GONE
        candidates.translationY = 0f
    }

    fun showCandidates(expanded: Boolean, animate: Boolean = true, onCollapsed: () -> Unit = {}) {
        if (isToolPanelShown) {
            candidatePageExpanded = expanded
            return
        }
        if (expanded == candidatePageExpanded && candidateTransition?.isRunning == true && animate) return
        if (expanded == candidatePageExpanded && candidateTransition?.isRunning != true) {
            if (!expanded) onCollapsed()
            return
        }

        val wasVisible = candidates.visibility == View.VISIBLE
        val previousTranslation = candidates.translationY
        val generation = ++candidateTransitionGeneration
        candidateTransition?.cancel()
        candidateTransition = null
        keyboard.cancelPendingInputEvents()
        candidates.cancelPendingInputEvents()
        candidatePageExpanded = expanded

        keyboard.visibility = View.VISIBLE
        candidates.visibility = if (expanded || wasVisible) View.VISIBLE else View.GONE
        keyboard.setInputEnabled(false)
        candidates.setInputEnabled(false)
        if (expanded) candidates.bringToFront()

        val distance = keyboardArea.height.toFloat()
        if (!animate || distance <= 0f || !keyboardArea.isLaidOut || candidates.visibility != View.VISIBLE) {
            finishCandidateTransition(generation, expanded, onCollapsed)
            return
        }

        val from = if (wasVisible) previousTranslation else -distance
        val to = if (expanded) 0f else -distance
        candidates.translationY = from
        onCandidateDrawerTranslation?.invoke(from)
        candidateTransition = ValueAnimator.ofFloat(from, to).apply {
            duration = DRAWER_DURATION_MS
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener { animator ->
                if (generation == candidateTransitionGeneration) {
                    val translation = animator.animatedValue as Float
                    candidates.translationY = translation
                    onCandidateDrawerTranslation?.invoke(translation)
                }
            }
            addListener(object : AnimatorListenerAdapter() {
                private var cancelled = false

                override fun onAnimationCancel(animation: Animator) {
                    cancelled = true
                }

                override fun onAnimationEnd(animation: Animator) {
                    if (cancelled || generation != candidateTransitionGeneration) return
                    candidateTransition = null
                    finishCandidateTransition(generation, expanded, onCollapsed)
                }
            })
            start()
        }
    }

    fun showTools(page: KeyboardToolPage, clipboard: List<ClipboardEntry>, chinese: Boolean, schema: String,
        restrictClipboardAndEditing: Boolean, directInputOnly: Boolean) {
        candidateTransitionGeneration++
        candidateTransition?.cancel()
        candidateTransition = null
        candidateActions.dismiss()
        keyboard.cancelPendingInputEvents()
        candidates.cancelPendingInputEvents()
        candidates.visibility = View.GONE
        candidates.translationY = 0f
        onCandidateDrawerTranslation?.invoke(0f)
        keyboard.visibility = View.GONE
        keyboard.setInputEnabled(false)
        candidates.setInputEnabled(false)
        tools.show(page, clipboard, chinese, schema, restrictClipboardAndEditing, directInputOnly)
        tools.bringToFront()
        topBar.setToolsShown(true)
    }

    fun hideTools() {
        if (!isToolPanelShown) return
        tools.visibility = View.GONE
        topBar.setToolsShown(false)
        candidates.translationY = 0f
        keyboard.visibility = if (candidatePageExpanded) View.GONE else View.VISIBLE
        candidates.visibility = if (candidatePageExpanded) View.VISIBLE else View.GONE
        keyboard.setInputEnabled(!candidatePageExpanded)
        candidates.setInputEnabled(candidatePageExpanded)
    }

    fun refreshClipboard(clipboard: List<ClipboardEntry>) = tools.refreshClipboard(clipboard)

    private fun finishCandidateTransition(generation: Int, expanded: Boolean, onCollapsed: () -> Unit) {
        if (generation != candidateTransitionGeneration) return
        candidateTransition = null
        candidates.translationY = 0f
        candidates.visibility = if (expanded) View.VISIBLE else View.GONE
        keyboard.visibility = if (expanded) View.GONE else View.VISIBLE
        keyboard.setInputEnabled(true)
        candidates.setInputEnabled(true)
        if (!expanded) onCollapsed()
    }

    init {
        orientation = VERTICAL
        contentDescription = "Aeix input area"
        keyboard.onKeyPreviewChanged = { invalidate() }
        candidates.onShowCandidateActions = { anchor, text, onCopy -> candidateActions.show(anchor, text, onCopy) }
        candidates.onDismissCandidateActions = { candidateActions.dismiss() }
        candidateActions.onVisibilityChanged = { shown ->
            candidates.importantForAccessibility = if (shown) View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                else View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        }
        addView(headerArea, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(keyboardArea, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        if (keyboard.visibility != View.VISIBLE) return
        val keyboardLeft = keyboardArea.left + keyboard.left
        val keyboardTop = keyboardArea.top + keyboard.top
        val saved = canvas.save()
        canvas.translate(keyboardLeft.toFloat(), keyboardTop.toFloat())
        keyboard.drawKeyPreview(canvas, -keyboardTop.toFloat())
        canvas.restoreToCount(saved)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val requestedHeight = KeyboardHeightPrefs.heightPx(
            KeyboardHeightPrefs.windowHeightPx(context), KeyboardHeightPrefs.get(context)
        )
        val height = resolveSize(requestedHeight, heightMeasureSpec)
        headerArea.layoutParams.height = minOf((40 * resources.displayMetrics.density).roundToInt(), (height * .20f).roundToInt())
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
    }

    override fun onDetachedFromWindow() {
        candidateTransitionGeneration++
        candidateTransition?.cancel()
        candidateTransition = null
        candidatePageExpanded = false
        candidateActions.dismiss()
        candidates.translationY = 0f
        candidates.visibility = View.GONE
        tools.visibility = View.GONE
        topBar.setToolsShown(false)
        keyboard.visibility = View.VISIBLE
        keyboard.setInputEnabled(true)
        candidates.setInputEnabled(true)
        super.onDetachedFromWindow()
    }

    private companion object {
        const val DRAWER_DURATION_MS = 240L
    }
}

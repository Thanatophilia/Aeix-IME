package org.aeix.ime

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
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
    private var toolTransition: ValueAnimator? = null
    private var toolTransitionGeneration = 0
    private var toolPanelOpen = false
    private var candidatePageExpanded = false
    private val candidateActions = CandidateActionMenu(context)
    private val keyPreviewPopup = KeyPreviewPopup(this)
    internal val previewWindowShows get() = keyPreviewPopup.windowShows
    internal val keyPreviewGeometry get() = keyPreviewPopup.screenGeometry
    internal val isCandidateMenuShown get() = candidateActions.visibility == View.VISIBLE
    internal val isToolPanelShown get() = tools.visibility == View.VISIBLE
    internal fun isShowingToolPage(page: KeyboardToolPage) = toolPanelOpen && tools.isShowing(page)
    internal fun dismissCandidateMenu() = candidateActions.dismiss()

    internal var onCandidateDrawerTranslation: ((Float) -> Unit)? = null
    internal val isCandidatePageExpanded get() = candidatePageExpanded
    internal val isCandidatePageAnimating get() = candidateTransition?.isRunning == true
    internal val isToolPanelAnimating get() = toolTransition?.isRunning == true
    internal val toolPanelTranslationY get() = tools.translationY
    internal var onToolDrawerTranslation: ((Float) -> Unit)? = null

    internal fun dismissKeyPreview() = keyPreviewPopup.dismiss()
    internal fun closeKeyPreviewPopup() = keyPreviewPopup.close()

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
        restrictClipboardAndEditing: Boolean) {
        val wasVisible = isToolPanelShown
        val from = if (wasVisible) tools.translationY else -maxOf(keyboardArea.height, tools.height).toFloat()
        val generation = ++toolTransitionGeneration
        toolTransition?.cancel()
        toolTransition = null
        toolPanelOpen = true
        topBar.setActiveTool(page)
        candidateTransitionGeneration++
        candidateTransition?.cancel()
        candidateTransition = null
        candidateActions.dismiss()
        keyboard.cancelPendingInputEvents()
        candidates.cancelPendingInputEvents()
        candidates.visibility = View.GONE
        candidates.translationY = 0f
        onCandidateDrawerTranslation?.invoke(0f)
        keyboard.visibility = View.VISIBLE
        keyboard.setInputEnabled(false)
        candidates.setInputEnabled(false)
        tools.show(page, clipboard, chinese, schema, restrictClipboardAndEditing)
        tools.setInputEnabled(false)
        tools.bringToFront()
        tools.translationY = from
        onToolDrawerTranslation?.invoke(from)
        animateToolDrawer(from, 0f, generation) {
            tools.translationY = 0f
            tools.setInputEnabled(true)
            keyboard.visibility = View.GONE
            onToolDrawerTranslation?.invoke(0f)
        }
    }

    fun hideTools(animate: Boolean = true) {
        if (!isToolPanelShown) return
        if (!toolPanelOpen && toolTransition?.isRunning == true && animate) return
        toolPanelOpen = false
        topBar.setActiveTool(null)
        val from = tools.translationY
        val to = -maxOf(keyboardArea.height, tools.height).toFloat()
        val generation = ++toolTransitionGeneration
        toolTransition?.cancel()
        toolTransition = null
        if (!animate || from <= to + 1f || keyboardArea.height <= 0 || !keyboardArea.isLaidOut) {
            finishToolPanelClose(generation)
            return
        }
        tools.setInputEnabled(false)
        keyboard.visibility = if (candidatePageExpanded) View.GONE else View.VISIBLE
        candidates.visibility = if (candidatePageExpanded) View.VISIBLE else View.GONE
        animateToolDrawer(from, to, generation) { finishToolPanelClose(generation) }
    }

    private fun animateToolDrawer(from: Float, to: Float, generation: Int, onEnd: () -> Unit) {
        if (from == to || keyboardArea.height <= 0 || !keyboardArea.isLaidOut) {
            onEnd()
            return
        }
        toolTransition = ValueAnimator.ofFloat(from, to).apply {
            duration = DRAWER_DURATION_MS
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener { animator ->
                if (generation == toolTransitionGeneration) {
                    val translation = animator.animatedValue as Float
                    tools.translationY = translation
                    onToolDrawerTranslation?.invoke(translation)
                }
            }
            addListener(object : AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationCancel(animation: Animator) { cancelled = true }
                override fun onAnimationEnd(animation: Animator) {
                    if (cancelled || generation != toolTransitionGeneration) return
                    toolTransition = null
                    onEnd()
                }
            })
            start()
        }
    }

    private fun finishToolPanelClose(generation: Int) {
        if (generation != toolTransitionGeneration) return
        toolTransition = null
        toolPanelOpen = false
        tools.translationY = 0f
        tools.visibility = View.GONE
        tools.setInputEnabled(false)
        candidates.translationY = 0f
        keyboard.visibility = if (candidatePageExpanded) View.GONE else View.VISIBLE
        candidates.visibility = if (candidatePageExpanded) View.VISIBLE else View.GONE
        keyboard.setInputEnabled(!candidatePageExpanded)
        candidates.setInputEnabled(candidatePageExpanded)
    }

    fun refreshClipboard(clipboard: List<ClipboardEntry>) = tools.refreshClipboard(clipboard)

    fun setTextSelectionState(mode: Boolean, active: Boolean) = tools.setTextSelectionState(mode, active)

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
        keyboard.onKeyPreviewChanged = {
            keyboard.keyPreviewAnchor()?.let { keyPreviewPopup.show(keyboard, it) } ?: keyPreviewPopup.hidePreview()
        }
        keyboard.onAlternateSelectionAt = { localX ->
            val location = IntArray(2)
            keyboard.getLocationOnScreen(location)
            keyPreviewPopup.choiceIndexAt(location[0] + localX)
        }
        candidates.onShowCandidateActions = { anchor, text, onCopy -> candidateActions.show(anchor, text, onCopy) }
        candidates.onDismissCandidateActions = { candidateActions.dismiss() }
        keyboard.onDisplayPageChanged = { page, category ->
            topBar.setSymbolPage(page == KeyboardPage.SYMBOLS, category)
        }
        topBar.onSymbolCategory = { category ->
            keyboard.onCancelPendingInputEvents()
            keyboard.selectSymbolCategory(category)
        }
        topBar.setSymbolPage(keyboard.currentPage() == KeyboardPage.SYMBOLS, keyboard.currentSymbolCategory())
        candidateActions.onVisibilityChanged = { shown ->
            candidates.importantForAccessibility = if (shown) View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                else View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        }
        addView(headerArea, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(keyboardArea, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val requestedHeight = KeyboardHeightPrefs.heightPx(
            KeyboardHeightPrefs.windowHeightPx(context), KeyboardHeightPrefs.get(context),
            KeyboardHeightPrefs.maxPercent(context)
        )
        val height = resolveSize(requestedHeight, heightMeasureSpec)
        headerArea.layoutParams.height = minOf((40 * resources.displayMetrics.density).roundToInt(), (height * .20f).roundToInt())
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
    }

    override fun onDetachedFromWindow() {
        candidateTransitionGeneration++
        candidateTransition?.cancel()
        candidateTransition = null
        toolTransitionGeneration++
        toolTransition?.cancel()
        toolTransition = null
        toolPanelOpen = false
        candidatePageExpanded = false
        candidateActions.dismiss()
        candidates.translationY = 0f
        candidates.visibility = View.GONE
        tools.visibility = View.GONE
        tools.translationY = 0f
        tools.setInputEnabled(false)
        keyPreviewPopup.dismiss()
        keyboard.visibility = View.VISIBLE
        keyboard.setInputEnabled(true)
        candidates.setInputEnabled(true)
        super.onDetachedFromWindow()
    }

    private companion object {
        const val DRAWER_DURATION_MS = 240L
    }
}

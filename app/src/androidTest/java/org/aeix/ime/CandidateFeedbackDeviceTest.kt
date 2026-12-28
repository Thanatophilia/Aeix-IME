package org.aeix.ime

import android.content.Intent
import android.media.AudioManager
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class CandidateFeedbackDeviceTest {
    private fun find(root: View, description: String): View? {
        if (root.contentDescription == description) return root
        if (root is ViewGroup) {
            for (index in 0 until root.childCount) find(root.getChildAt(index), description)?.let { return it }
        }
        return null
    }

    @Test fun compactRowReusesViewsAndBindsOnlyCurrentCandidates() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val bar = KeyboardTopBar(instrumentation.targetContext)
            var selected = ""
            bar.keyFeedback = KeyFeedback({ false }, { false }, {}, { _, _ -> })
            bar.onPrediction = { context, word -> selected = context + word }
            bar.onCandidate = { state, index -> selected = state.input + state.candidates[index] }
            val first = RimeState(true, "", "n", "n", 0, true, listOf("你", "呢"), "n")
            bar.render(first, false)
            val view = checkNotNull(find(bar, "候选 1 你"))
            bar.render(first.copy(input = "ni", candidates = listOf("泥")), false)
            assertSame(view, find(bar, "候选 1 泥"))
            view.performClick()
            assertEquals("ni泥", selected)
            bar.render(null, false)
            bar.render(null, false, List(49) { (it + 1).toString() }, "词")
            assertSame(view, find(bar, "联想候选 1 1"))
            checkNotNull(find(bar, "联想候选 49 49")).performClick()
            assertEquals("词49", selected)
            bar.render(null, false, listOf("们"), "我")
            check(find(bar, "联想候选 49 49") == null)
            view.performClick()
            assertEquals("我们", selected)
        }
    }

    @Test fun candidatesAndPredictionsShareLiveSwitchesAndEmitOneFeedbackPerSelection() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.startActivitySync(Intent(instrumentation.targetContext,
            KeyboardPreviewActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        val prefs = KeyFeedbackPrefs(context)
        val previous = Triple(prefs.haptics, prefs.sounds, prefs.followSystem)
        val state = RimeState(true, "", "ni", "ni", 0, true, listOf("你"), "ni")
        var pulses = 0
        var selections = 0
        val effects = mutableListOf<Int>()
        lateinit var expanded: ExpandedCandidateView
        fun awaitLayout(update: () -> Unit) {
            val ready = CountDownLatch(1)
            instrumentation.runOnMainSync {
                update()
                check(expanded.isAttachedToWindow)
                expanded.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
                    override fun onPreDraw(): Boolean {
                        expanded.viewTreeObserver.removeOnPreDrawListener(this)
                        ready.countDown()
                        return true
                    }
                })
                expanded.invalidate()
            }
            check(ready.await(5, TimeUnit.SECONDS)) { "Expanded candidates did not complete layout" }
        }
        try {
            instrumentation.runOnMainSync {
                prefs.haptics = true
                prefs.sounds = true
                prefs.followSystem = false
                val feedback = KeyFeedback({ true }, { true }, { pulses++ }, { effect, volume ->
                    assertEquals(-1f, volume, 0f)
                    effects.add(effect)
                })
                val bar = KeyboardTopBar(context).apply {
                    keyFeedback = feedback
                    onCandidate = { _, _ -> selections++ }
                    onPrediction = { _, _ -> selections++ }
                    render(state, false)
                }
                val candidate = checkNotNull(find(bar, "候选 1 你"))
                bar.render(state, false, listOf("好"), "你")
                assertSame(candidate, find(bar, "候选 1 你"))
                candidate.performClick()
                bar.render(null, false, listOf("好"), "你")
                checkNotNull(find(bar, "联想候选 1 好")).performClick()
                expanded = ExpandedCandidateView(context).apply {
                    keyFeedback = feedback
                    onSelect = { _, _ -> selections++ }
                    onSelectPrediction = { _, _ -> selections++ }
                }
            }
            awaitLayout {
                context.setContentView(expanded)
                expanded.render(state)
            }
            awaitLayout {
                expanded.append(state, 0, RimeCandidateBatch(listOf(RimeCandidate("你")), false))
            }
            awaitLayout {
                checkNotNull(find(expanded, "展开候选 1 你")).performClick()
                expanded.renderPredictions("你", listOf("好"))
            }
            instrumentation.runOnMainSync {
                val prediction = checkNotNull(find(expanded, "展开联想候选 1 好"))
                prediction.performClick()
                assertEquals(4, selections)
                assertEquals(4, pulses)
                assertEquals(List(4) { AudioManager.FX_KEYPRESS_STANDARD }, effects)
                prefs.haptics = false
                prefs.sounds = false
                prediction.performClick()
                assertEquals(5, selections)
                assertEquals(4, pulses)
                assertEquals(4, effects.size)
            }
        } finally {
            instrumentation.runOnMainSync {
                prefs.haptics = previous.first
                prefs.sounds = previous.second
                prefs.followSystem = previous.third
                context.finish()
            }
        }
    }
}

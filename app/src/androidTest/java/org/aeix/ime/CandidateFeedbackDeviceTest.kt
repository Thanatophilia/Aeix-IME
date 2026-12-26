package org.aeix.ime

import android.media.AudioManager
import android.view.View
import android.view.ViewGroup
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CandidateFeedbackDeviceTest {
    private fun find(root: View, description: String): View? {
        if (root.contentDescription == description) return root
        if (root is ViewGroup) {
            for (index in 0 until root.childCount) find(root.getChildAt(index), description)?.let { return it }
        }
        return null
    }

    @Test fun candidatesAndPredictionsShareLiveSwitchesAndEmitOneFeedbackPerSelection() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val context = instrumentation.targetContext
            val prefs = KeyFeedbackPrefs(context)
            val previous = Triple(prefs.haptics, prefs.sounds, prefs.followSystem)
            try {
                prefs.haptics = true
                prefs.sounds = true
                prefs.followSystem = false
                var pulses = 0
                var selections = 0
                val effects = mutableListOf<Int>()
                val feedback = KeyFeedback({ true }, { true }, { pulses++ }, { effect, volume ->
                    assertEquals(-1f, volume, 0f)
                    effects.add(effect)
                })
                val state = RimeState(true, "", "ni", "ni", 0, true, listOf("你"), "ni")
                val bar = KeyboardTopBar(context).apply {
                    keyFeedback = feedback
                    onCandidate = { _, _ -> selections++ }
                    onPrediction = { _, _ -> selections++ }
                    render(state, false)
                }
                checkNotNull(find(bar, "候选 1 你")).performClick()
                bar.render(null, false, listOf("好"), "你")
                checkNotNull(find(bar, "联想候选 1 好")).performClick()
                val expanded = ExpandedCandidateView(context).apply {
                    keyFeedback = feedback
                    onSelect = { _, _ -> selections++ }
                    onSelectPrediction = { _, _ -> selections++ }
                }
                fun layout() {
                    expanded.measure(View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY))
                    expanded.layout(0, 0, 1000, 400)
                }
                expanded.render(state)
                expanded.append(state, 0, RimeCandidateBatch(listOf(RimeCandidate("你")), false))
                layout()
                checkNotNull(find(expanded, "展开候选 1 你")).performClick()
                expanded.renderPredictions("你", listOf("好"))
                layout()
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
            } finally {
                prefs.haptics = previous.first
                prefs.sounds = previous.second
                prefs.followSystem = previous.third
            }
        }
    }
}

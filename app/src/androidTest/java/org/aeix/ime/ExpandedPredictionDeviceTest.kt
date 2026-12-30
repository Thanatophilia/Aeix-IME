package org.aeix.ime

import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ExpandedPredictionDeviceTest {
    @Test fun scrolledCandidateListsCanShrinkClearAndExpandAgain() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val activity = instrumentation.startActivitySync(Intent(instrumentation.targetContext,
            KeyboardPreviewActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        lateinit var expanded: ExpandedCandidateView
        lateinit var host: FrameLayout
        val words = (1..49).map { "测试候选$it" }
        var selected: Pair<String, String>? = null
        fun layout(update: () -> Unit) {
            val ready = CountDownLatch(1)
            instrumentation.runOnMainSync {
                host.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
                    override fun onPreDraw(): Boolean {
                        host.viewTreeObserver.removeOnPreDrawListener(this)
                        ready.countDown()
                        return true
                    }
                })
                update()
                host.requestLayout()
                host.invalidate()
            }
            assertTrue("Expanded page did not finish layout", ready.await(10, TimeUnit.SECONDS))
        }
        fun checkWords(expected: List<String>) {
            instrumentation.runOnMainSync {
                assertEquals(expected.size, expanded.list.adapter!!.itemCount)
                assertEquals(0, expanded.list.computeVerticalScrollOffset())
                val first = expanded.list.findViewHolderForAdapterPosition(0)?.itemView as? TextView
                if (expected.isNotEmpty()) {
                    assertEquals(expected.first(), first?.text?.toString())
                    first!!.performClick()
                    assertEquals("今天" to expected.first(), selected)
                }
                for (position in 0 until expanded.list.childCount) {
                    val child = expanded.list.getChildAt(position)
                    val adapterPosition = expanded.list.getChildAdapterPosition(child)
                    assertTrue(adapterPosition in expected.indices)
                    assertEquals(expected[adapterPosition], (child as TextView).text.toString())
                }
            }
        }
        try {
            instrumentation.runOnMainSync {
                val density = activity.resources.displayMetrics.density
                expanded = ExpandedCandidateView(activity).apply {
                    onSelectPrediction = { context, text -> selected = context to text }
                }
                host = FrameLayout(activity).apply {
                    addView(expanded, FrameLayout.LayoutParams((320 * density).toInt(), (160 * density).toInt()))
                }
                activity.setContentView(host)
            }
            for (limit in listOf(5, 10, 20, 49, 5, 20, 10)) {
                layout { expanded.renderPredictions("昨天", words) }
                layout { expanded.list.scrollBy(0, 10000) }
                instrumentation.runOnMainSync {
                    assertTrue("Large list must scroll", expanded.list.canScrollVertically(-1))
                }
                layout { expanded.renderPredictions("今天", words.take(limit)) }
                checkWords(words.take(limit))
                for (width in listOf(280, 360, 320)) {
                    layout {
                        expanded.layoutParams.width = (width * activity.resources.displayMetrics.density).toInt()
                        expanded.requestLayout()
                    }
                    checkWords(words.take(limit))
                    instrumentation.runOnMainSync {
                        for (position in 0 until expanded.list.childCount) {
                            val child = expanded.list.getChildAt(position) as TextView
                            assertEquals(expanded.list.width, child.maxWidth)
                        }
                    }
                }
                layout {
                    expanded.visibility = View.GONE
                    expanded.render(null)
                }
                layout {
                    expanded.renderPredictions("今天", words.take(limit))
                    expanded.visibility = View.VISIBLE
                }
                checkWords(words.take(limit))
            }
            val state = RimeState(true, "", "ni", "ni", 0, true, listOf("你"), "ni")
            layout { expanded.render(state) }
            layout { expanded.append(state, 0, RimeCandidateBatch(words.map { RimeCandidate(it) }, false)) }
            layout { expanded.list.scrollBy(0, 10000) }
            layout { expanded.renderPredictions("今天", words.take(5)) }
            checkWords(words.take(5))
            layout { expanded.renderPredictions("今天", emptyList()) }
            instrumentation.runOnMainSync {
                assertEquals(0, expanded.list.adapter!!.itemCount)
                assertFalse(expanded.list.canScrollVertically(-1))
                assertFalse(expanded.list.canScrollVertically(1))
            }
        } finally {
            instrumentation.runOnMainSync { activity.finish() }
        }
    }
}

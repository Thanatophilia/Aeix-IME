package org.aeix.ime

import android.content.Context
import android.content.ContextWrapper
import android.os.Debug
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.inputmethod.InputMethodManager
import android.view.inspector.WindowInspector
import android.widget.EditText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import java.io.File
import java.util.ArrayDeque
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.ceil
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Synthetic input into our own editor. Persist aggregate timings only. */
@RunWith(AndroidJUnit4::class)
class InputPerformanceDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)
    private val target = instrumentation.targetContext

    private class Probe : InputTimingObserver {
        private val arrived = ArrayDeque<Long>()
        val waits = ArrayList<Long>()
        var peak = 0
        var finished = 0
        val engineQueue = ArrayList<Long>()
        val engineWork = ArrayList<Long>()
        val mainQueue = ArrayList<Long>()
        val editorWrites = ArrayList<Long>()
        val renderTimes = ArrayList<Long>()
        var completedAt = 0L
        var reads = 0
        override fun queued(depth: Int) {
            peak = maxOf(peak, depth)
            arrived.addLast(SystemClock.elapsedRealtimeNanos())
        }
        override fun started() { waits.add(SystemClock.elapsedRealtimeNanos() - arrived.removeFirst()) }
        override fun completed() {
            completedAt = SystemClock.elapsedRealtimeNanos()
            finished++
        }
        override fun engine(waitNanos: Long, workNanos: Long, callbackNanos: Long) {
            engineQueue.add(waitNanos)
            engineWork.add(workNanos)
            mainQueue.add(callbackNanos)
        }
        override fun editorWrite(nanos: Long) { editorWrites.add(nanos) }
        override fun rendered(nanos: Long) { renderTimes.add(nanos) }
        override fun caretRead() { reads++ }
    }

    private fun find(view: View, match: (View) -> Boolean): View? {
        if (match(view)) return view
        if (view is ViewGroup) for (index in 0 until view.childCount) {
            find(view.getChildAt(index), match)?.let { return it }
        }
        return null
    }

    private fun visible(match: (View) -> Boolean): View? = WindowInspector.getGlobalWindowViews()
        .firstNotNullOfOrNull { root -> find(root) { it.isShown && match(it) } }

    private fun await(message: String, check: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 30000
        do {
            var ready = false
            instrumentation.runOnMainSync { ready = check() }
            if (ready) return
            SystemClock.sleep(15)
        } while (SystemClock.uptimeMillis() < deadline)
        fail(message)
    }

    private fun stats(values: List<Long>): JSONObject {
        val sorted = values.sorted()
        fun ms(fraction: Double) = sorted[ceil(sorted.size * fraction).toInt() - 1] / 1e6
        return JSONObject().put("samples", sorted.size).put("median_ms", ms(.5))
            .put("p95_ms", ms(.95)).put("max_ms", ms(1.0))
    }

    private fun tap(keyboard: AeixKeyboardView, label: String) {
        val key = keyboard.visibleKeyCells().first { it.key.label == label }
        val down = SystemClock.uptimeMillis()
        for (action in intArrayOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action,
                (key.left + key.right) / 2f, (key.top + key.bottom) / 2f, 0)
            try { check(keyboard.dispatchTouchEvent(event)) } finally { event.recycle() }
        }
    }

    private fun verifyPreeditReuse(area: InputAreaView) {
        lateinit var popup: PreeditPopup
        instrumentation.runOnMainSync {
            popup = PreeditPopup(area)
            popup.setActive(true)
            popup.render("", "loading", false)
            popup.render("", "", false)
        }
        try {
            SystemClock.sleep(350)
            instrumentation.runOnMainSync {
                assertEquals("A quick schema switch must not create a progress window", 0, popup.windowShows)
                popup.render("n", "", false)
            }
            await("Preedit should appear without a loading delay") { popup.windowShows == 1 }
            instrumentation.runOnMainSync {
                popup.render("", "", false)
                assertNull(visible { it is PreeditView })
                popup.render("ni", "", false)
            }
            await("Window reuse must update the displayed encoding") {
                visible { it is PreeditView && it.text.toString() == "ni" } != null
            }
            instrumentation.runOnMainSync {
                assertEquals(1, popup.windowShows)
                popup.setActive(false)
            }
            await("Deactivation must remove preedit") { visible { it is PreeditView } == null }
        } finally {
            instrumentation.runOnMainSync { popup.close() }
        }
    }

    @Test fun longEditorAndPinyinBursts() {
        EmulatorUi.prepare(device)
        val oldLanguage = InputLanguagePrefs.isChinese(target)
        val oldPinyin = InputLanguagePrefs.showPinyinInEditor(target)
        val oldSchema = InputModePrefs.getSchema(target)
        val oldPair = PairedPunctuationPrefs(target).enabled
        val oldPredictions = PredictionPrefs.isEnabled(target)
        val seconds = InstrumentationRegistry.getArguments().getString("soak_seconds")
            ?.toIntOrNull()?.coerceIn(0, 600) ?: 0
        val report = JSONObject()
        val probe = Probe()
        var service: AeixInputMethodService? = null
        try {
            device.setOrientationNatural()
            instrumentation.runOnMainSync {
                InputLanguagePrefs.setChinese(target, false)
                InputLanguagePrefs.setShowPinyinInEditor(target, true)
                InputModePrefs.setSchema(target, InputModePrefs.FULL_PINYIN_SCHEMA)
                PairedPunctuationPrefs(target).enabled = true
                PredictionPrefs.setEnabled(target, true)
            }
            device.executeShellCommand("ime enable org.aeix.ime/.AeixInputMethodService")
            device.executeShellCommand("ime set org.aeix.ime/.AeixInputMethodService")
            device.executeShellCommand("am start -W -f 0x10008000 -n org.aeix.ime/.KeyboardPreviewActivity")
            assertTrue(device.wait(Until.hasObject(By.desc("Aeix test editor")), 15000))
            lateinit var editor: EditText
            lateinit var keyboard: AeixKeyboardView
            lateinit var area: InputAreaView
            val prefix = "a".repeat(8192)
            var focusAt = 0L
            instrumentation.runOnMainSync {
                editor = visible { it is EditText && it.contentDescription == "Aeix test editor" } as EditText
                editor.setText(prefix)
                editor.setSelection(editor.length())
                focusAt = SystemClock.elapsedRealtimeNanos()
                editor.requestFocus()
                val manager = target.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                manager.restartInput(editor)
                editor.post { manager.showSoftInput(editor, InputMethodManager.SHOW_IMPLICIT) }
            }
            await("The real keyboard must become visible") {
                val view = visible { it is AeixKeyboardView && it.width > 0 && it.height > 0 } as? AeixKeyboardView
                if (view == null || !editor.hasFocus()) false else {
                    keyboard = view
                    area = visible { it is InputAreaView } as InputAreaView
                    var owner: Context = view.context
                    while (owner is ContextWrapper && owner !is AeixInputMethodService) owner = owner.baseContext
                    service = owner as AeixInputMethodService
                    true
                }
            }
            report.put("focus_to_visible_ms", (SystemClock.elapsedRealtimeNanos() - focusAt) / 1e6)
            instrumentation.waitForIdleSync()
            val letters = "qazwsxedcrfv"
            instrumentation.runOnMainSync {
                service!!.timingObserver = probe
                val before = area.previewWindowShows
                for (letter in letters) {
                    tap(keyboard, letter.toString())
                    check(area.keyPreviewGeometry == null)
                }
                val shows = area.previewWindowShows - before
                report.put("preview_window_shows", shows).put("preview_taps", letters.length)
                assertEquals("Burst should share one window across rows", 1, shows)
            }
            val base = prefix + letters
            await("Latin burst lost or reordered a key") { editor.text.toString() == base }
            instrumentation.runOnMainSync {
                assertEquals(0, probe.reads)
                report.put("latin_caret_reads", probe.reads)
                keyboard.onKey(KeyAction.LANGUAGE, "toggle")
            }
            await("Expected Chinese input") { InputLanguagePrefs.isChinese(target) }
            val samples = ArrayList<Long>()
            val drawWait = ArrayList<Long>()
            var preeditStart = 0
            instrumentation.runOnMainSync { preeditStart = service!!.preeditWindowShows }
            val pssStart = Debug.getPss()
            var peakPss = pssStart
            val start = SystemClock.elapsedRealtime()
            val word = "nihao"
            do {
                val drawn = CountDownLatch(1)
                var releaseAt = 0L
                var latency = 0L
                lateinit var listener: ViewTreeObserver.OnDrawListener
                instrumentation.runOnMainSync {
                    val targetCount = probe.finished + word.length
                    listener = ViewTreeObserver.OnDrawListener {
                        if (drawn.count != 0L && probe.finished >= targetCount &&
                            find(area) { it.isShown && it.contentDescription == "候选 1 你好" } != null) {
                            val now = SystemClock.elapsedRealtimeNanos()
                            latency = now - releaseAt
                            drawWait.add(now - probe.completedAt)
                            drawn.countDown()
                        }
                    }
                    area.viewTreeObserver.addOnDrawListener(listener)
                    for (letter in word) {
                        releaseAt = SystemClock.elapsedRealtimeNanos()
                        tap(keyboard, letter.toString())
                    }
                }
                val ready = drawn.await(30, TimeUnit.SECONDS)
                instrumentation.runOnMainSync { area.viewTreeObserver.removeOnDrawListener(listener) }
                assertTrue("Burst must draw the final candidate", ready)
                samples.add(latency)
                await("Pinyin was reordered") { editor.text.toString() == base + word }
                instrumentation.runOnMainSync {
                    repeat(word.length) { keyboard.onKey(KeyAction.DELETE, "") }
                }
                await("Backspace must restore the original text") { editor.text.toString() == base }
                if (samples.size % 10 == 0) peakPss = maxOf(peakPss, Debug.getPss())
                if (seconds > 0) SystemClock.sleep(300)
            } while (samples.size < 12 || SystemClock.elapsedRealtime() - start < seconds * 1000L)
            val endPss = Debug.getPss()
            instrumentation.runOnMainSync {
                service!!.timingObserver = null
                assertEquals(letters.length + 1 + 2 * word.length * samples.size, probe.finished)
                assertEquals(probe.finished, probe.waits.size)
                assertTrue(probe.peak >= 2)
                assertEquals("Every key must still reach Rime", 2 * word.length * samples.size, probe.engineWork.size)
                assertEquals("Publish one composing edit per run of letters or deletes", 2 * samples.size, probe.editorWrites.size)
                assertTrue("Intermediate candidate rows should be skipped", probe.renderTimes.size < probe.finished)
                report.put("preedit_window_shows", service!!.preeditWindowShows - preeditStart)
            }
            report.put("duration_ms", SystemClock.elapsedRealtime() - start)
                .put("pss_start_kb", pssStart).put("pss_end_kb", endPss).put("sampled_peak_kb", maxOf(peakPss, endPss))
                .put("commands", probe.finished).put("queue_peak", probe.peak).put("renders", probe.renderTimes.size)
                .put("engine_queue", stats(probe.engineQueue)).put("engine_work", stats(probe.engineWork))
                .put("engine_to_main", stats(probe.mainQueue)).put("editor_write", stats(probe.editorWrites))
                .put("render", stats(probe.renderTimes)).put("final_command_to_draw", stats(drawWait))
                .put("queue_wait", stats(probe.waits)).put("last_tap_to_candidate_draw", stats(samples))
            val dir = File(target.getExternalFilesDir(null), "aeix-tests").apply { mkdirs() }
            File(dir, "input-performance.json").writeText(report.toString(2))

            // Cross delete, text and raw commit boundaries without waiting between keys.
            instrumentation.runOnMainSync {
                for (letter in "ni") tap(keyboard, letter.toString())
                keyboard.onKey(KeyAction.DELETE, "")
                for (letter in "ihao") tap(keyboard, letter.toString())
                keyboard.onKey(KeyAction.ENTER, "")
            }
            await("A mixed burst must commit the edited raw code exactly once") {
                editor.text.toString() == base + word &&
                    android.view.inputmethod.BaseInputConnection.getComposingSpanStart(editor.text) == -1
            }
            verifyPreeditReuse(area)
        } finally {
            instrumentation.runOnMainSync {
                service?.timingObserver = null
                InputLanguagePrefs.setChinese(target, oldLanguage)
                InputLanguagePrefs.setShowPinyinInEditor(target, oldPinyin)
                InputModePrefs.setSchema(target, oldSchema)
                PairedPunctuationPrefs(target).enabled = oldPair
                PredictionPrefs.setEnabled(target, oldPredictions)
            }
        }
    }
}

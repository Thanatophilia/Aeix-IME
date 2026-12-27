package org.aeix.ime

import android.app.Activity
import android.content.Context
import android.graphics.Rect
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.view.inspector.WindowInspector
import android.widget.EditText
import android.widget.Switch
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.Until
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class PredictionDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)
    private val target = instrumentation.targetContext

    private fun find(root: View, predicate: (View) -> Boolean): View? {
        if (predicate(root)) return root
        if (root is ViewGroup) for (index in 0 until root.childCount) {
            find(root.getChildAt(index), predicate)?.let { return it }
        }
        return null
    }

    private fun editor(): EditText = WindowInspector.getGlobalWindowViews().firstNotNullOfOrNull {
        find(it) { view -> view is EditText && view.contentDescription == "Aeix test editor" }
    } as? EditText ?: error("Missing prediction test editor")

    private fun text(): String {
        var result = ""
        instrumentation.runOnMainSync { result = editor().text.toString() }
        return result
    }

    private fun await(message: String, timeout: Long = 10000, predicate: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + timeout
        while (SystemClock.uptimeMillis() < deadline) {
            if (predicate()) return
            SystemClock.sleep(75)
        }
        assertTrue(message + "; editor=" + text(), predicate())
    }

    private fun awaitText(expected: String) = await("Expected committed text: " + expected) { text() == expected }

    private fun focusEditor() {
        instrumentation.runOnMainSync {
            val view = editor()
            view.requestFocus()
            val manager = view.context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            manager.restartInput(view)
            view.post { manager.showSoftInput(view, InputMethodManager.SHOW_IMPLICIT) }
        }
        assertNotNull(device.wait(Until.findObject(By.desc("Aeix keyboard")), 10000))
    }

    private fun setText(value: String) {
        instrumentation.runOnMainSync {
            editor().setText(value)
            editor().setSelection(value.length)
        }
        device.waitForIdle()
    }

    private fun type(text: String) {
        for (letter in text) {
            val keys = device.wait(Until.findObject(By.desc("Aeix keyboard")), 10000)!!.visibleBounds
            val row: Int
            val fraction: Float
            when {
                letter in "qwertyuiop" -> {
                    row = 0
                    fraction = ("qwertyuiop".indexOf(letter) + .5f) / 10
                }
                letter in "asdfghjkl" -> {
                    row = 1
                    fraction = ("asdfghjkl".indexOf(letter) + 1f) / 10
                }
                else -> {
                    row = 2
                    fraction = ("zxcvbnm".indexOf(letter) + 2f) / 10
                }
            }
            device.click((keys.left + keys.width() * fraction).toInt(),
                (keys.top + keys.height() * (row + .5f) / 4).toInt())
        }
    }

    private fun tapBottom(fraction: Float) {
        val keys = device.wait(Until.findObject(By.desc("Aeix keyboard")), 10000)!!.visibleBounds
        device.click((keys.left + keys.width() * fraction).toInt(),
            (keys.top + keys.height() * .875f).toInt())
    }

    private fun slideSpace(distanceDp: Int) {
        val keys = device.wait(Until.findObject(By.desc("Aeix keyboard")), 10000)!!.visibleBounds
        val start = keys.centerX()
        val row = (keys.top + keys.height() * .875f).toInt()
        val end = start + (target.resources.displayMetrics.density * distanceDp).toInt()
        assertTrue(device.swipe(start, row, end, row, 12))
        device.waitForIdle()
    }

    private fun awaitCaret(position: Int) {
        await("Space swipe must move the caret to $position") {
            var matched = false
            instrumentation.runOnMainSync {
                matched = editor().selectionStart == position && editor().selectionEnd == position
            }
            matched
        }
    }

    private fun chooseFirst(text: String) {
        await("Missing pinyin candidate " + text, 90000) {
            try {
                device.findObject(By.desc("候选 1 " + text))?.let {
                    it.click()
                    true
                } ?: false
            } catch (_: StaleObjectException) {
                // Rotation/schema callbacks may replace the row between finding and tapping it.
                false
            }
        }
    }

    private fun prediction(candidate: String) =
        device.wait(Until.findObject(By.desc("联想候选 1 " + candidate)), 10000)

    private fun noPredictions() {
        await("Old predictions must be cleared") {
            !device.hasObject(By.desc("Aeix next-character predictions"))
        }
    }

    private fun toggleSetting(enabled: Boolean) {
        instrumentation.runOnMainSync {
            val view = WindowInspector.getGlobalWindowViews().firstNotNullOfOrNull {
                find(it) { candidate -> candidate is Switch && candidate.contentDescription == "上屏后联想下一字" }
            } as? Switch ?: error("Missing persistent prediction switch")
            assertTrue("Bundled model must enable the switch", view.isEnabled)
            if (view.isChecked != enabled) view.performClick()
            assertEquals(enabled, view.isChecked)
        }
        await("Setting must persist") { PredictionPrefs.isEnabled(target) == enabled }
    }

    private fun screenshot(name: String) {
        val root = File(target.getExternalFilesDir(null), "aeix-tests").apply { mkdirs() }
        device.takeScreenshot(File(root, name + ".png"))
    }

    @Test fun legacyCandidateLimitsPreserveExpandedPredictionsAndSelection() {
        EmulatorUi.prepare(device)
        val previousEnabled = PredictionPrefs.isEnabled(target)
        val previousPersonal = PredictionPrefs.isPersonalEnabled(target)
        val preferences = target.getSharedPreferences(PredictionPrefs.FILE, Context.MODE_PRIVATE)
        val previousLimit = preferences.all["candidate_limit"] as? Int
        val previousSchema = InputModePrefs.getSchema(target)
        val previousModel = PredictionPrefs.getActiveModelId(target)
        try {
            device.setOrientationNatural()
            instrumentation.runOnMainSync {
                PredictionPrefs.setEnabled(target, true)
                PredictionPrefs.setPersonalEnabled(target, false)
                preferences.edit().putInt("candidate_limit", 5).commit()
                PredictionPrefs.setActiveModelId(target, PredictionPrefs.BUILTIN_MODEL_ID)
                InputModePrefs.setSchema(target, InputModePrefs.FULL_PINYIN_SCHEMA)
                target.getSharedPreferences("input-language", Context.MODE_PRIVATE).edit()
                    .putBoolean("chinese", true).commit()
            }
            device.executeShellCommand("ime enable org.aeix.ime/.AeixInputMethodService")
            device.executeShellCommand("ime set org.aeix.ime/.AeixInputMethodService")
            device.executeShellCommand("am start -W -n org.aeix.ime/.KeyboardPreviewActivity")
            assertNotNull(device.wait(Until.findObject(By.desc("Aeix test editor")), 15000))
            instrumentation.runOnMainSync {
                assertFalse(WindowInspector.getGlobalWindowViews().any { root ->
                    find(root) { view -> view is android.widget.Button &&
                        view.text.toString().startsWith("联想候选数量") } != null
                })
            }
            focusEditor()
            setText("")
            type("wo")
            chooseFirst("我")
            awaitText("我")
            assertNotNull(prediction("们"))
            val expectedCount = PredictionModelStore.openIndex(target).nextCandidates("我").size
            for (legacyLimit in listOf(49, 5, 10, 20, 49, 5)) {
                instrumentation.runOnMainSync { preferences.edit().putInt("candidate_limit", legacyLimit).commit() }
                assertNotNull(prediction("们"))
                checkNotNull(device.wait(Until.findObject(By.desc("展开候选页")), 5000)).click()
                assertNotNull(device.wait(Until.findObject(By.desc("展开联想候选 1 们")), 5000))
                var ready = false
                await("Legacy limit $legacyLimit must not truncate expanded predictions") {
                    instrumentation.runOnMainSync {
                        val page = WindowInspector.getGlobalWindowViews().firstNotNullOfOrNull {
                            find(it) { view -> view is ExpandedCandidateView && view.isShown }
                        } as? ExpandedCandidateView
                        ready = page?.list?.adapter?.itemCount == minOf(MAX_PREDICTION_CANDIDATES, expectedCount)
                    }
                    ready
                }
                checkNotNull(device.wait(Until.findObject(By.desc("收起候选页")), 5000)).click()
                assertTrue(device.wait(Until.gone(By.desc("Aeix candidate page")), 5000))
            }
            checkNotNull(device.wait(Until.findObject(By.desc("展开候选页")), 5000)).click()
            checkNotNull(device.wait(Until.findObject(By.desc("展开联想候选 1 们")), 5000)).click()
            awaitText("我们")
            assertTrue(device.wait(Until.gone(By.desc("Aeix candidate page")), 5000))
            assertNotNull(prediction("的"))
        } finally {
            instrumentation.runOnMainSync {
                PredictionPrefs.setEnabled(target, previousEnabled)
                PredictionPrefs.setPersonalEnabled(target, previousPersonal)
                val editor = preferences.edit()
                if (previousLimit == null) editor.remove("candidate_limit") else editor.putInt("candidate_limit", previousLimit)
                editor.commit()
                PredictionPrefs.setActiveModelId(target, previousModel)
                InputModePrefs.setSchema(target, previousSchema)
            }
            device.unfreezeRotation()
        }
    }

    @Test fun postCommitPredictionsPreserveGeometryAndFollowEditorState() {
        EmulatorUi.prepare(device)
        assumeTrue("This suite requires the application prediction assets", PredictionPrefs.isIndexAvailable(target))
        val previousPersonal = PredictionPrefs.isPersonalEnabled(target)
        try {
            device.setOrientationNatural()
            instrumentation.runOnMainSync {
                PredictionPrefs.setEnabled(target, true)
                PredictionPrefs.setPersonalEnabled(target, false)
                InputModePrefs.setSchema(target, InputModePrefs.FULL_PINYIN_SCHEMA)
                target.getSharedPreferences("input-language", Context.MODE_PRIVATE).edit()
                    .putBoolean("chinese", true).commit()
            }
            device.executeShellCommand("ime enable org.aeix.ime/.AeixInputMethodService")
            device.executeShellCommand("ime set org.aeix.ime/.AeixInputMethodService")
            device.executeShellCommand("am start -W -n org.aeix.ime/.KeyboardPreviewActivity")
            assertNotNull(device.wait(Until.findObject(By.desc("Aeix test editor")), 15000))
            focusEditor()
            setText("")
            val idleKeys = Rect(device.findObject(By.desc("Aeix keyboard")).visibleBounds)
            val idleBar = Rect(device.findObject(By.desc("Aeix top bar")).visibleBounds)

            type("wo")
            chooseFirst("我")
            awaitText("我")
            assertNotNull("Commit 我 must offer 们", prediction("们"))
            assertEquals(idleKeys, device.findObject(By.desc("Aeix keyboard")).visibleBounds)
            assertEquals(idleBar, device.findObject(By.desc("Aeix top bar")).visibleBounds)
            assertTrue("Predictions must expose the expanded candidate page",
                device.wait(Until.hasObject(By.desc("展开候选页")), 5000))
            assertFalse("Predictions must not display a pinyin rail", device.hasObject(By.desc("候选拼音选项")))
            screenshot("prediction-after-wo")

            device.findObject(By.desc("展开候选页")).click()
            assertTrue("Expanded prediction page must replace the letter keys",
                device.wait(Until.hasObject(By.desc("Aeix candidate page")), 5000))
            assertNotNull("Expanded prediction page must list predictions",
                device.wait(Until.findObject(By.desc("展开联想候选 1 们")), 5000))
            assertFalse("Expanded predictions must not display a pinyin rail",
                device.hasObject(By.desc("候选拼音选项")))
            assertFalse("Expanded predictions must not display the single-character filter",
                device.hasObject(By.desc("仅显示单字")))
            screenshot("prediction-expanded")
            device.findObject(By.desc("收起候选页")).click()
            assertTrue("Collapsing predictions must restore the keyboard",
                device.wait(Until.gone(By.desc("Aeix candidate page")), 5000))
            assertNotNull("Predictions must remain after collapsing", prediction("们"))
            device.findObject(By.desc("展开候选页")).click()
            assertNotNull("Expanded prediction page must list predictions again",
                device.wait(Until.findObject(By.desc("展开联想候选 1 们")), 5000))
            device.findObject(By.desc("展开联想候选 1 们")).click()
            awaitText("我们")
            assertTrue("Selecting a prediction must close the expanded page",
                device.wait(Until.gone(By.desc("Aeix candidate page")), 5000))
            assertNotNull("Selecting 们 must continue using 我们", prediction("的"))
            screenshot("prediction-continuous-chain")
            toggleSetting(false)
            noPredictions()
            assertTrue(device.hasObject(By.desc("Aeix toolbar")))
            toggleSetting(true)
            assertNotNull(prediction("的"))

            type("nihao")
            chooseFirst("你好")
            awaitText("我们你好")
            assertNotNull(prediction("吗"))
            screenshot("prediction-after-nihao")
            val predictionBackspace = device.findObject(By.desc("Aeix keyboard")).visibleBounds
            val predictionBackspaceX = (predictionBackspace.left + predictionBackspace.width() * .925f).toInt()
            val predictionBackspaceY = (predictionBackspace.top + predictionBackspace.height() * .625f).toInt()
            device.swipe(predictionBackspaceX, predictionBackspaceY, predictionBackspaceX, predictionBackspaceY, 900)
            awaitText("我们你好")
            noPredictions()
            assertTrue("Backspace must restore the toolbar after clearing predictions",
                device.hasObject(By.desc("Aeix toolbar")))

            setText("")
            type("nihao")
            chooseFirst("你好")
            awaitText("你好")
            assertNotNull(prediction("吗"))
            device.findObject(By.desc("展开候选页")).click()
            device.wait(Until.findObject(By.desc("候选页退格")), 5000)!!.click()
            awaitText("你")
            noPredictions()
            assertTrue(device.wait(Until.hasObject(By.desc("Aeix keyboard")), 5000))

            setText("")
            type("nihao")
            chooseFirst("你好")
            awaitText("你好")
            assertNotNull(prediction("吗"))
            instrumentation.runOnMainSync {
                val keyboard = WindowInspector.getGlobalWindowViews().firstNotNullOfOrNull {
                    find(it) { view -> view is AeixKeyboardView && view.isShown }
                } as? AeixKeyboardView ?: error("Missing keyboard")
                keyboard.onKey(KeyAction.TEXT, "n")
                keyboard.onKey(KeyAction.DELETE, "")
            }
            awaitText("你好")
            assertNotNull(prediction("吗"))
            // Backspace removes pinyin first; the committed context survives that edit.
            type("n")
            noPredictions()
            val deleteKeys = device.findObject(By.desc("Aeix keyboard")).visibleBounds
            device.click((deleteKeys.left + deleteKeys.width() * .925f).toInt(),
                (deleteKeys.top + deleteKeys.height() * .625f).toInt())
            awaitText("你好")
            assertNotNull(prediction("吗"))
            // Predictions returned after removing the pinyin; Backspace dismisses them first.
            device.click((deleteKeys.left + deleteKeys.width() * .925f).toInt(),
                (deleteKeys.top + deleteKeys.height() * .625f).toInt())
            noPredictions()
            awaitText("你好")
            // With no pinyin or prediction row left, deleting a committed character clears the chain.
            device.click((deleteKeys.left + deleteKeys.width() * .925f).toInt(),
                (deleteKeys.top + deleteKeys.height() * .625f).toInt())
            awaitText("你")
            noPredictions()
            setText("")
            type("nihao")
            chooseFirst("你好")
            assertNotNull(prediction("吗"))
            // Typing resumes pinyin; delayed prediction callbacks must not replace it.
            type("n")
            awaitText("你好n")
            noPredictions()
            SystemClock.sleep(250)
            assertNotNull(device.wait(Until.findObject(By.descStartsWith("候选 1 ")), 5000))
            noPredictions()

            // New editor state discards the old composition and prediction context.
            setText("")
            focusEditor()
            type("wo")
            chooseFirst("我")
            assertNotNull(prediction("们"))
            instrumentation.runOnMainSync { editor().setSelection(0) }
            noPredictions()
            assertTrue(device.hasObject(By.desc("Aeix toolbar")))

            setText("")
            type("wo")
            chooseFirst("我")
            assertNotNull(prediction("们"))
            tapBottom(.5f)
            awaitText("我 ")
            noPredictions()

            setText("")
            type("nihao")
            awaitText("nihao")
            assertTrue(device.wait(Until.hasObject(By.desc("候选 1 你好")), 5000))
            slideSpace(-20)
            awaitText("nihao")
            awaitCaret(5)
            assertTrue("Swiping must not accept the composition", device.hasObject(By.desc("候选 1 你好")))
            tapBottom(.5f)
            awaitText("你好")
            assertNotNull(prediction("吗"))
            slideSpace(-20)
            awaitCaret(1)
            noPredictions()
            slideSpace(20)
            awaitCaret(2)
            awaitText("你好")

            setText("")
            InputModePrefs.setSchema(target, InputModePrefs.FLYPY_SCHEMA)
            type("nihc")
            chooseFirst("你好")
            awaitText("你好")
            assertNotNull("Xiaohe must share the same prediction model", prediction("吗"))
            screenshot("prediction-xiaohe")
            tapBottom(.28f)
            noPredictions()
            tapBottom(.28f)
            noPredictions()

            setText("")
            device.setOrientationLeft()
            focusEditor()
            await("Wait for landscape layout") {
                device.findObject(By.desc("Aeix keyboard")).visibleBounds.width() > idleKeys.width()
            }
            val landscapeKeys = Rect(device.findObject(By.desc("Aeix keyboard")).visibleBounds)
            type("wo")
            chooseFirst("我")
            assertNotNull(prediction("们"))
            assertEquals(landscapeKeys, device.findObject(By.desc("Aeix keyboard")).visibleBounds)
            screenshot("prediction-landscape")
            tapBottom(.2f)
            awaitText("我，")
            noPredictions()

            // The persistent switch survives a settings Activity recreation.
            toggleSetting(false)
            instrumentation.runOnMainSync { (editor().context as Activity).recreate() }
            await("Prediction switch must persist after Activity recreation") {
                var checked: Boolean? = null
                instrumentation.runOnMainSync {
                    checked = WindowInspector.getGlobalWindowViews().firstNotNullOfOrNull {
                        find(it) { view -> view is Switch && view.contentDescription == "上屏后联想下一字" }
                    }?.let { (it as Switch).isChecked }
                }
                checked == false
            }
        } finally {
            instrumentation.runOnMainSync {
                PredictionPrefs.setEnabled(target, false)
                PredictionPrefs.setPersonalEnabled(target, previousPersonal)
                InputModePrefs.setSchema(target, InputModePrefs.FULL_PINYIN_SCHEMA)
            }
            device.setOrientationNatural()
        }
    }
}

package org.aeix.ime

import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.view.MotionEvent
import android.view.InputDevice
import android.view.inspector.WindowInspector
import android.view.inputmethod.InputMethodManager
import android.view.accessibility.AccessibilityNodeInfo
import android.os.Bundle
import android.widget.EditText
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class KeyboardDeviceTest {
    private var savedHeaderViews = emptyList<View>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)
    private fun findView(root: View, predicate: (View) -> Boolean): View? {
        if (predicate(root)) return root
        if (root is ViewGroup) for (i in 0 until root.childCount) {
            findView(root.getChildAt(i), predicate)?.let { return it }
        }
        return null
    }

    private fun testEditor(): EditText = WindowInspector.getGlobalWindowViews().firstNotNullOfOrNull {
        findView(it) { view -> view is EditText && view.contentDescription == "Aeix test editor" }
    } as? EditText ?: error("Editor is missing")

    private fun focusEditor() {
        instrumentation.runOnMainSync {
            val editor = testEditor()
            editor.requestFocus()
            editor.setSelection(editor.text.length)
            editor.post {
                (editor.context.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as InputMethodManager)
                    .showSoftInput(editor, InputMethodManager.SHOW_IMPLICIT)
            }
        }
    }

    private data class Geometry(val keyboard: Rect, val area: Rect, val screen: Rect, val systemInset: Int, val measuredHeight: Int)

    /** Read the real IME View and system WindowInsets, independently of production calculations. */
    private fun geometry(): Geometry? {
        var result: Geometry? = null
        instrumentation.runOnMainSync {
            val view = WindowInspector.getGlobalWindowViews().firstNotNullOfOrNull { root ->
                findView(root) { it is AeixKeyboardView && it.isShown }
            } ?: return@runOnMainSync
            if (view.isLayoutRequested || view.width <= 0 || view.height <= 0) return@runOnMainSync
            val insets = view.rootWindowInsets ?: return@runOnMainSync
            val nav = insets.getInsets(WindowInsets.Type.navigationBars()).bottom
            val mandatory = insets.getInsets(WindowInsets.Type.mandatorySystemGestures()).bottom
            val gestures = insets.getInsets(WindowInsets.Type.systemGestures()).bottom
            val expected = if (maxOf(nav, mandatory) > 0) maxOf(nav, mandatory) else if (gestures > 0) {
                val id = view.resources.getIdentifier("navigation_bar_frame_height", "dimen", "android")
                val frame = if (id > 0) view.resources.getDimensionPixelSize(id) else (48 * view.resources.displayMetrics.density).toInt()
                maxOf(gestures, frame)
            } else 0
            val position = IntArray(2)
            view.getLocationOnScreen(position)
            val area = view.parent as View
            val areaPosition = IntArray(2)
            area.getLocationOnScreen(areaPosition)
            val wm = view.context.getSystemService(android.content.Context.WINDOW_SERVICE) as WindowManager
            result = Geometry(Rect(position[0], position[1], position[0] + view.width, position[1] + view.height),
                Rect(areaPosition[0], areaPosition[1], areaPosition[0] + area.width, areaPosition[1] + area.height),
                wm.currentWindowMetrics.bounds, expected, view.measuredHeight)
        }
        return result
    }

    private fun assertBottomSpacing(extraDp: Int, landscape: Boolean = false): Rect {
        val deadline = android.os.SystemClock.uptimeMillis() + 8000
        var last: Geometry? = null
        var matching = 0
        val density = instrumentation.targetContext.resources.displayMetrics.density
        while (android.os.SystemClock.uptimeMillis() < deadline) {
            val current = geometry()
            val expectedExtra = (extraDp * density + .5f).toInt()
            val matchesOrientation = current != null && (current.screen.width() > current.screen.height()) == landscape
            val expectedGap = (current?.systemInset ?: 0) + expectedExtra
            if (matchesOrientation && kotlin.math.abs(current!!.screen.bottom - current.keyboard.bottom - expectedGap) <= 1 &&
                current == last) matching++ else matching = 0
            last = current
            if (matching >= 3) {
                val dir = File(instrumentation.targetContext.getExternalFilesDir(null), "aeix-tests").apply { mkdirs() }
                File(dir, "bottom-geometry.txt").appendText("extraDp=$extraDp landscape=$landscape $current\n")
                return current!!.keyboard
            }
            android.os.SystemClock.sleep(100)
        }
        fail("Bottom edge must equal system inset + ${extraDp}dp, landscape=$landscape; actual=$last")
        error("unreachable")
    }
    private fun keyboard(): Rect {
        val view = device.wait(Until.findObject(By.desc("Aeix keyboard")), 10000)
        assertNotNull("Actual IME did not appear", view)
        return view!!.visibleBounds
    }
    // Deliberately independent of the production geometry: real screen taps.
    private fun tap(x: Float, row: Int) {
        val rect = keyboard()
        assertTrue(device.click((rect.left + rect.width() * x).toInt(), (rect.top + rect.height() * (row + .5f) / 4).toInt()))
    }
    private fun typeLetters() {
        for (i in 0..9) tap((i + .5f) / 10, 0)
        for (i in 0..8) tap((i + 1f) / 10, 1)
        for (i in 0..6) tap((i + 2f) / 10, 2)
    }
    private fun typePinyin(text: String) {
        for (letter in text) {
            when {
                letter in "qwertyuiop" -> tap(("qwertyuiop".indexOf(letter) + .5f) / 10, 0)
                letter in "asdfghjkl" -> tap(("asdfghjkl".indexOf(letter) + 1f) / 10, 1)
                else -> tap(("zxcvbnm".indexOf(letter) + 2f) / 10, 2)
            }
        }
    }
    private fun verifyFullPinyin(landscape: Boolean) {
        val original = editorText()
        tap(.28f, 3)
        assertTrue("Offline engine must be ready", device.wait(Until.hasObject(By.desc("Aeix pinyin preedit").text("全拼")), 90000))
        val header = device.findObject(By.desc("Aeix candidates")).visibleBounds
        assertHeight(landscape, headerPx = header.height())
        assertBottomSpacing(0, landscape)
        typePinyin("nihao")
        assertEditor(original + "nihao")
        val hello = device.wait(Until.findObject(By.text("你好")), 5000)
        assertNotNull("nihao must offer 你好", hello)
        screenshot(if (landscape) "landscape-full-pinyin" else "portrait-full-pinyin")
        hello!!.click()
        assertEditor(original + "你好")
        typePinyin("zhongguo")
        tap(.55f, 3)
        assertEditor(original + "你好中国")
        typePinyin("wo")
        tap(.20f, 3)
        val committed = original + "你好中国我，"
        assertEditor(committed)

        typePinyin("nihao")
        assertEditor(committed + "nihao")
        tap(.925f, 2)
        assertEditor(committed + "niha")
        repeat(4) { tap(.925f, 2) }
        assertEditor(committed)

        typePinyin("ni")
        // Candidate views for the preceding 'n' can still exist while the
        // worker handles 'i'. Wait for the final composition before reading.
        assertEditor(committed + "ni")
        device.waitForIdle()
        instrumentation.waitForIdleSync()
        val originalFirst = device.wait(Until.findObject(By.descStartsWith("候选 1 ")), 5000)
        assertNotNull(originalFirst)
        val originalCandidate = originalFirst!!.text
        val nextPage = device.wait(Until.findObject(By.desc("下一页候选")), 5000)
        assertNotNull("Candidate page button is missing", nextPage)
        nextPage!!.click()
        assertTrue("Previous page button must appear", device.wait(Until.hasObject(By.desc("上一页候选")), 5000))
        device.findObject(By.desc("上一页候选")).click()
        val firstPage = device.wait(Until.findObject(By.desc("候选 1 $originalCandidate")), 5000)
        assertNotNull("Previous page must restore the first candidate", firstPage)
        firstPage!!.click()
        assertEditor(committed + originalCandidate)
        tap(.925f, 2)
        assertEditor(committed)

        typePinyin("nihao")
        tap(.925f, 3) // Enter commits raw pinyin before running editor actions.
        assertEditor(committed + "nihao")
        repeat(5) { tap(.925f, 2) }
        assertEditor(committed)

        typePinyin("nihaozhongguoshijie")
        assertEditor(committed + "nihaozhongguoshijie")
        val before = editorText()
        val bounds = keyboard()
        val x = (bounds.left + bounds.width() * .925f).toInt()
        val y = (bounds.top + bounds.height() * 2.5f / 4).toInt()
        val down = android.os.SystemClock.uptimeMillis()
        injectTouch(MotionEvent.ACTION_DOWN, x, y, down)
        android.os.SystemClock.sleep(android.view.ViewConfiguration.getLongPressTimeout().toLong() + 400)
        injectTouch(MotionEvent.ACTION_UP, x, y, down)
        device.waitForIdle()
        val after = assertDeletionStopped("Rime must not continue queued Backspaces after release")
        assertTrue("Long Backspace must delete pinyin letters", before.length - after.length >= 4)
        assertTrue("Long Backspace must preserve the committed prefix while pinyin remains", after.startsWith(committed) && after.length > committed.length)
        tap(.28f, 3) // Preserve remaining raw pinyin and return to English.
        assertEditor(after)
        assertTrue(device.wait(Until.gone(By.desc("Aeix candidates")), 5000))
        tap(.05f, 0)
        assertEditor(after + "q")
        setEditorText(original)
        assertEditor(original)
        assertHeight(landscape)
    }
    private fun doubleTap(x: Int, y: Int) {
        // Preserve the physical tap interval regardless of emulator dispatch load.
        val now = android.os.SystemClock.uptimeMillis()
        for (offset in listOf(160L, 60L)) {
            val down = now - offset
            for ((action, time) in listOf(MotionEvent.ACTION_DOWN to down, MotionEvent.ACTION_UP to down + 20)) {
                val event = MotionEvent.obtain(down, time, action, x.toFloat(), y.toFloat(), 0)
                event.source = InputDevice.SOURCE_TOUCHSCREEN
                try {
                    assertTrue(instrumentation.uiAutomation.injectInputEvent(event, true))
                } finally {
                    event.recycle()
                }
            }
        }
    }
    private fun injectTouch(action: Int, x: Int, y: Int, downTime: Long, requireDelivery: Boolean = true) {
        val eventTime = android.os.SystemClock.uptimeMillis()
        val event = MotionEvent.obtain(downTime, eventTime, action, x.toFloat(), y.toFloat(), 0)
        event.source = InputDevice.SOURCE_TOUCHSCREEN
        try {
            val delivered = instrumentation.uiAutomation.injectInputEvent(event, true)
            if (requireDelivery) assertTrue("Touch event $action must reach the keyboard", delivered)
        } finally {
            event.recycle()
        }
    }
    private fun editorText(): String {
        var text = ""
        instrumentation.runOnMainSync { text = testEditor().text.toString() }
        return text
    }
    private fun setEditorText(text: String) {
        instrumentation.runOnMainSync {
            testEditor().apply {
                setText(text)
                setSelection(text.length)
            }
        }
        instrumentation.waitForIdleSync()
    }
    private fun assertDeletionStopped(reason: String): String {
        instrumentation.waitForIdleSync()
        val stoppedText = editorText()
        android.os.SystemClock.sleep(android.view.ViewConfiguration.getLongPressTimeout().toLong() + 150)
        assertEquals(reason, stoppedText, editorText())
        return stoppedText
    }
    private fun verifyBackspaceRepeat(landscape: Boolean) {
        val originalText = editorText()
        val seed = "qwertyuiopasdfghjklzxcvbnm".repeat(4)
        setEditorText(seed)
        val bounds = keyboard()
        val x = (bounds.left + bounds.width() * .925f).toInt()
        val y = (bounds.top + bounds.height() * 2.5f / 4).toInt()
        val holdTime = android.view.ViewConfiguration.getLongPressTimeout().toLong() + 500

        tap(.925f, 2)
        assertEditor(seed.dropLast(1))
        assertEquals("A short tap must delete exactly once", seed.dropLast(1),
            assertDeletionStopped("A short tap must cancel the scheduled repeats"))

        val beforeHold = editorText()
        val holdStart = android.os.SystemClock.uptimeMillis()
        injectTouch(MotionEvent.ACTION_DOWN, x, y, holdStart)
        android.os.SystemClock.sleep(holdTime)
        injectTouch(MotionEvent.ACTION_UP, x, y, holdStart)
        val afterHold = assertDeletionStopped("Backspace kept deleting after release")
        assertTrue("Holding Backspace should delete several characters", beforeHold.length - afterHold.length >= 4)
        assertTrue("Deletion must preserve the prefix", beforeHold.startsWith(afterHold))
        assertTrue("Test text must remain to detect unwanted deletion", afterHold.isNotEmpty())

        val beforeSlide = editorText()
        val slideStart = android.os.SystemClock.uptimeMillis()
        injectTouch(MotionEvent.ACTION_DOWN, x, y, slideStart)
        android.os.SystemClock.sleep(holdTime)
        val letterX = (bounds.left + bounds.width() * .80f).toInt()
        injectTouch(MotionEvent.ACTION_MOVE, letterX, y, slideStart)
        val afterSlideOut = assertDeletionStopped("Backspace kept deleting after sliding off the key")
        assertTrue("Backspace should repeat before sliding away", beforeSlide.length - afterSlideOut.length >= 4)
        injectTouch(MotionEvent.ACTION_UP, letterX, y, slideStart)
        assertEquals("Sliding off Backspace must not activate another key", afterSlideOut, editorText())

        val cancelStart = android.os.SystemClock.uptimeMillis()
        injectTouch(MotionEvent.ACTION_DOWN, x, y, cancelStart)
        injectTouch(MotionEvent.ACTION_CANCEL, x, y, cancelStart)
        val afterCancel = assertDeletionStopped("Touch cancellation must cancel scheduled repeats")
        assertEquals("Only the initial delete should occur before cancellation", afterSlideOut.dropLast(1), afterCancel)

        val hideStart = android.os.SystemClock.uptimeMillis()
        injectTouch(MotionEvent.ACTION_DOWN, x, y, hideStart)
        android.os.SystemClock.sleep(holdTime)
        instrumentation.runOnMainSync {
            val editor = testEditor()
            (editor.context.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as InputMethodManager)
                .hideSoftInputFromWindow(editor.windowToken, 0)
        }
        assertTrue("Keyboard should close", device.wait(Until.gone(By.desc("Aeix keyboard")), 5000))
        val afterHide = assertDeletionStopped("Hiding the keyboard must stop deletion")
        // Android may discard this final UP after removing the touched IME window.
        // It still needs to be sent to finish the injected gesture.
        injectTouch(MotionEvent.ACTION_UP, x, y, hideStart, requireDelivery = false)
        focusEditor()
        keyboard()
        assertEditor(afterHide)

        val dir = File(instrumentation.targetContext.getExternalFilesDir(null), "aeix-tests").apply { mkdirs() }
        File(dir, "backspace-repeat.txt").appendText(
            "landscape=$landscape shortTap=1 held=${beforeHold.length - afterHold.length} " +
                "slideOut=${beforeSlide.length - afterSlideOut.length} " +
                "release=stopped slideOut=stopped cancel=stopped hide=stopped\n")
        setEditorText(originalText)
        assertEditor(originalText)
    }
    private fun setSpacing(value: Int) {
        instrumentation.runOnMainSync { BottomSpacingPrefs.set(instrumentation.targetContext, value) }
        device.waitForIdle()
        instrumentation.waitForIdleSync()
        android.os.SystemClock.sleep(300)
    }
    private fun assertEditor(expected: String) {
        assertTrue("Expected editor text: $expected", device.wait(Until.hasObject(By.desc("Aeix test editor").text(expected)), 5000))
    }
    private fun screenshot(name: String) {
        device.waitForIdle()
        instrumentation.waitForIdleSync()
        android.os.SystemClock.sleep(100) // Allow the Canvas frame to reach the display.
        val dir = File(instrumentation.targetContext.getExternalFilesDir(null), "aeix-tests")
        dir.mkdirs()
        assertTrue(device.takeScreenshot(File(dir, "$name.png")))
    }
    private fun assertHeight(landscape: Boolean, percent: Int = 30, headerPx: Int = 0) {
        val deadline = android.os.SystemClock.uptimeMillis() + 8000
        var last: Geometry? = null
        var matching = 0
        while (android.os.SystemClock.uptimeMillis() < deadline) {
            val current = geometry()
            val expectedHeight = current?.let { kotlin.math.round(it.screen.height() * percent / 100f).toInt() }
            if (current != null && (current.screen.width() > current.screen.height()) == landscape &&
                current.area.height() == expectedHeight && current.keyboard.height() == expectedHeight - headerPx && current == last
            ) matching++ else matching = 0
            last = current
            if (matching >= 3) {
                assertTrue("Editor should remain visible", current!!.area.top > current.screen.height() / 3)
                assertTrue("Keyboard should use available width", current.keyboard.width() > current.screen.width() * .85f)
                val dir = File(instrumentation.targetContext.getExternalFilesDir(null), "aeix-tests").apply { mkdirs() }
                File(dir, "height-geometry.txt").appendText("percent=$percent landscape=$landscape headerPx=$headerPx $current\n")
                return
            }
            android.os.SystemClock.sleep(100)
        }
        fail("Input area should be $percent% of the window, landscape=$landscape headerPx=$headerPx; actual=$last")
    }

    private fun adjustHeightSlider(percent: Int) {
        instrumentation.runOnMainSync {
            val slider = WindowInspector.getGlobalWindowViews().firstNotNullOfOrNull { root ->
                findView(root) { it.contentDescription == "输入区高度百分比" }
            } ?: error("Height percentage slider is missing")
            assertTrue(slider.performAccessibilityAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id,
                Bundle().apply { putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, (percent - 20).toFloat()) }))
            assertEquals("Slider must save the new percentage", percent, KeyboardHeightPrefs.get(instrumentation.targetContext))
        }
    }

    private fun showTestHeader(heightPx: Int) {
        // A stand-in for the future composition/candidate views must share the same budget.
        instrumentation.runOnMainSync {
            val area = WindowInspector.getGlobalWindowViews().firstNotNullOfOrNull { root ->
                findView(root) { it is InputAreaView && it.isShown }
            } as? InputAreaView ?: error("Input area is missing")
            if (heightPx > 0) savedHeaderViews = (0 until area.headerArea.childCount).map { area.headerArea.getChildAt(it) }
            area.headerArea.removeAllViews()
            if (heightPx > 0) area.headerArea.addView(TextView(area.context).apply { text = "Test header" },
                ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, heightPx))
            area.headerArea.visibility = if (heightPx > 0) View.VISIBLE else View.GONE
            if (heightPx == 0) {
                savedHeaderViews.forEach { area.headerArea.addView(it) }
                savedHeaderViews = emptyList()
            }
        }
    }
    @Test fun realImePortraitAndLandscape() {
        try {
            device.setOrientationNatural()
            setSpacing(0)
            device.executeShellCommand("ime enable org.aeix.ime/.AeixInputMethodService")
            device.executeShellCommand("ime set org.aeix.ime/.AeixInputMethodService")
            device.executeShellCommand("am start -W -n org.aeix.ime/.KeyboardPreviewActivity")
            val editor = device.wait(Until.findObject(By.desc("Aeix test editor")), 15000)
            assertNotNull("Test editor did not open", editor)
            focusEditor()
            keyboard()
            device.waitForIdle()
            android.os.SystemClock.sleep(300)
            assertHeight(false)
            screenshot("portrait-height-30-percent")
            for (percent in listOf(20, 35, 50, 30)) {
                adjustHeightSlider(percent)
                assertHeight(false, percent)
                assertBottomSpacing(0)
            }
            val headerPx = (48 * instrumentation.targetContext.resources.displayMetrics.density + .5f).toInt()
            showTestHeader(headerPx)
            assertHeight(false, headerPx = headerPx)
            showTestHeader(0)
            assertHeight(false)
            val originalKeyboard = assertBottomSpacing(0)
            setSpacing(24)
            val spacing = device.wait(Until.findObject(By.desc("Keyboard bottom spacing")), 5000)
            assertNotNull("Adjustable bottom spacer is missing", spacing)
            assertEquals(24f, spacing!!.visibleBounds.height() / instrumentation.targetContext.resources.displayMetrics.density, 1f)
            val raisedKeyboard = assertBottomSpacing(24)
            assertTrue("Bottom spacer should raise the keys", raisedKeyboard.top < originalKeyboard.top - 15)
            assertEquals("User spacing must not change key area height", originalKeyboard.height(), raisedKeyboard.height())
            screenshot("portrait-bottom-spacing-24dp")
            setSpacing(0)
            val restoredBounds = assertBottomSpacing(0)
            assertEquals("Zero spacing should restore key position", originalKeyboard.top, restoredBounds.top)
            focusEditor()
            device.waitForIdle()
            screenshot("portrait-letters")
            typeLetters()
            val alphabet = "qwertyuiopasdfghjklzxcvbnm"
            assertEditor(alphabet)
            verifyBackspaceRepeat(landscape = false)
            tap(.075f, 2) // Shift once
            screenshot("portrait-shift-uppercase-once")
            tap(.05f, 0)
            tap(.15f, 0)
            assertEditor(alphabet + "Qw")
            // Inject timed touch events instead of timing two UI automation calls.
            val rect = keyboard()
            val sx = (rect.left + rect.width() * .075f).toInt()
            val sy = (rect.top + rect.height() * 2.5f / 4).toInt()
            doubleTap(sx, sy)
            screenshot("portrait-caps-lock")
            tap(.05f, 0)
            tap(.15f, 0)
            assertEditor(alphabet + "QwQW")
            tap(.075f, 2) // Unlock
            tap(.05f, 0)
            tap(.925f, 2) // Delete
            assertEditor(alphabet + "QwQW")
            tap(.07f, 3) // Symbols
            screenshot("portrait-symbols")
            tap(.05f, 0)
            tap(.95f, 0)
            tap(.07f, 3) // Back to letters
            tap(.185f, 3) // comma
            tap(.545f, 3) // space
            tap(.805f, 3) // period
            assertEditor(alphabet + "QwQW10, .")
            tap(.925f, 3) // Newline in a multiline editor
            tap(.05f, 0)
            val typed = alphabet + "QwQW10, .\nq"
            assertEditor(typed)
            // A tap toggles language without opening a picker.
            tap(.28f, 3)
            assertEditor(typed)
            keyboard()
            screenshot("portrait-language")
            tap(.28f, 3) // Return to English before the remaining basic checks.
            verifyFullPinyin(landscape = false)
            // Long press opens the system picker, without committing any text.
            val kb = keyboard()
            val x = (kb.left + kb.width() * .28f).toInt()
            val y = (kb.top + kb.height() * 3.5f / 4).toInt()
            device.swipe(x, y, x, y, 160)
            assertTrue(device.wait(Until.hasObject(By.pkg("android").textContains("Aeix")), 5000))
            screenshot("system-picker")
            device.pressBack()
            val returnEditor = device.wait(Until.findObject(By.desc("Aeix test editor")), 5000)
            assertNotNull("Editor disappeared after input method picker", returnEditor)
            device.setOrientationLeft()
            device.waitForIdle()
            focusEditor()
            keyboard()
            assertBottomSpacing(0, landscape = true)
            device.waitForIdle()
            assertHeight(true)
            assertEditor(typed) // Rotation must preserve the demo editor contents.
            screenshot("landscape-letters")
            typeLetters()
            assertEditor(typed + alphabet)
            verifyBackspaceRepeat(landscape = true)
            verifyFullPinyin(landscape = true)
            adjustHeightSlider(40)
            assertHeight(true, 40)
            device.setOrientationNatural()
            device.waitForIdle()
            focusEditor()
            keyboard()
            assertHeight(false, 30) // Landscape changes must not alter the portrait setting.
            assertBottomSpacing(0)
        } catch (failure: Throwable) {
            screenshot("failure")
            throw failure
        } finally {
            device.setOrientationNatural()
            device.unfreezeRotation()
        }
    }
}

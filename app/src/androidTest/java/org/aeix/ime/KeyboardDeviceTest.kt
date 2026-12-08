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

    private data class Geometry(val keyboard: Rect, val area: Rect, val header: Rect, val bar: Rect,
        val screen: Rect, val systemInset: Int, val measuredHeight: Int,
        val editor: Rect, val app: Rect, val imeInset: Int)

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
            val area = view.parent as InputAreaView
            val areaPosition = IntArray(2)
            area.getLocationOnScreen(areaPosition)
            fun bounds(view: View): Rect {
                val point = IntArray(2)
                view.getLocationOnScreen(point)
                return Rect(point[0], point[1], point[0] + view.width, point[1] + view.height)
            }
            val topBar = findView(area.headerArea) { it is KeyboardTopBar } ?: return@runOnMainSync
            val wm = view.context.getSystemService(android.content.Context.WINDOW_SERVICE) as WindowManager
            val editor = testEditor()
            result = Geometry(Rect(position[0], position[1], position[0] + view.width, position[1] + view.height),
                Rect(areaPosition[0], areaPosition[1], areaPosition[0] + area.width, areaPosition[1] + area.height),
                bounds(area.headerArea), bounds(topBar),
                wm.currentWindowMetrics.bounds, expected, view.measuredHeight,
                bounds(editor), bounds(editor.rootView), editor.rootWindowInsets.getInsets(WindowInsets.Type.ime()).bottom)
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
        val view = device.wait(Until.findObject(By.desc("Aeix keyboard")), 1500)
            ?: device.wait(Until.findObject(By.desc("Aeix candidate page")), 8500)
        assertNotNull("Actual IME did not appear", view)
        return view!!.visibleBounds
    }
    // Deliberately independent of the production geometry: real screen taps.
    private fun tap(x: Float, row: Int) {
        val rect = keyboard()
        assertTrue(device.click((rect.left + rect.width() * x).toInt(), (rect.top + rect.height() * (row + .5f) / 4).toInt()))
    }
    private fun tapCandidate(index: Int, landscape: Boolean, count: Int = 9) {
        // Read the measured IME View rather than a cached UiObject: its
        // contentDescription intentionally changes while the candidate page is open.
        val bounds = geometry()?.keyboard ?: error("Candidate keyboard geometry is unavailable")
        val columns = minOf(count, if (landscape) 5 else 3)
        val rows = (count + columns - 1) / columns
        val column = index % columns
        val row = index / columns
        val leftRail = if (landscape) .18f else .22f
        val rightRail = if (landscape) .11f else .14f
        val candidateWidth = bounds.width() * (1f - leftRail - rightRail)
        val x = bounds.left + bounds.width() * leftRail + candidateWidth * (column + .5f) / columns
        val y = bounds.top + bounds.height() * (row + .5f) / rows
        File(instrumentation.targetContext.getExternalFilesDir(null), "aeix-tests/candidate-taps.txt")
            .appendText("index=$index landscape=$landscape count=$count bounds=$bounds point=$x,$y\n")
        assertTrue("Candidate $index must receive its tap", device.click(x.toInt(), y.toInt()))
    }
    private fun tapExpandedEnter(landscape: Boolean) {
        tapCandidatePageAction(CandidatePageAction.ENTER, landscape)
    }
    private fun tapCandidatePageAction(action: CandidatePageAction, landscape: Boolean) {
        val bounds = geometry()?.keyboard ?: error("Candidate page geometry is unavailable")
        val rightRail = if (landscape) .11f else .14f
        val actionIndex = CandidatePageAction.values().indexOf(action)
        val x = bounds.right - (bounds.width() * rightRail / 2f).toInt()
        val y = bounds.top + (bounds.height() * (actionIndex + .5f) / CandidatePageAction.values().size).toInt()
        assertTrue("Candidate-page $action must receive its tap", device.click(x, y))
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
        val stable = assertHeight(landscape)
        assertToolbar(stable, "English idle")
        tap(.28f, 3)
        assertToolbar(stable, "Chinese idle")
        screenshot(if (landscape) "landscape-toolbar-chinese-idle" else "portrait-toolbar-chinese-idle")
        assertBottomSpacing(0, landscape)
        typePinyin("n")
        assertEditor(original + "n", timeout = 90000)
        val oneLetter = awaitPreeditBounds("n")
        screenshot(if (landscape) "landscape-preedit-one-letter" else "portrait-preedit-one-letter")
        typePinyin("i")
        assertEditor(original + "ni")
        val twoLetters = awaitPreeditBounds("ni")
        assertTrue("Adding i must expand the encoding popup", twoLetters.width() > oneLetter.width())
        typePinyin("hao")
        assertEditor(original + "nihao", timeout = 90000)
        val helloBounds = awaitPreeditBounds("nihao")
        assertTrue("Adding hao must expand the encoding popup", helloBounds.width() > twoLetters.width())
        assertEquals("Encoding must grow from its left anchor", oneLetter.left, helloBounds.left)
        assertEquals("Encoding width changes must preserve its vertical position", oneLetter.bottom, helloBounds.bottom)
        val hello = device.wait(Until.findObject(By.text("你好")), 5000)
        assertNotNull("nihao must offer 你好", hello)
        assertSameBarBounds(stable, "Pinyin candidates")
        assertTrue("Candidates must replace the toolbar", device.wait(Until.gone(By.desc("Aeix toolbar")), 5000))
        assertFloatingPreedit(stable)
        assertTrue("The compact candidates must expose an expand action", device.wait(Until.hasObject(By.desc("展开候选页")), 5000))
        device.findObject(By.desc("展开候选页")).click()
        assertTrue("The expanded candidate page must replace the letter keys", device.wait(Until.hasObject(By.desc("Aeix candidate page")), 5000))
        assertTrue("The compact candidate strip must yield to the expanded page", device.wait(Until.gone(By.desc("Aeix candidates")), 5000))
        assertTrue("Expanded candidates must remain individually accessible",
            device.wait(Until.hasObject(By.desc("候选 1 你好")), 5000))
        assertSameBarBounds(stable, "Expanded candidate page")
        assertFloatingPreedit(stable)
        screenshot(if (landscape) "landscape-candidate-page" else "portrait-candidate-page")
        tapCandidate(0, landscape)
        assertEditor(original + "你好")
        assertTrue("Selecting a candidate must close the expanded page", device.wait(Until.gone(By.desc("Aeix candidate page")), 5000))
        assertToolbar(stable, "Candidate committed")
        assertPreeditVisible(false, "The floating encoding should disappear after committing")
        typePinyin("zhongguo")
        tap(.55f, 3)
        assertEditor(original + "你好中国")
        typePinyin("wo")
        tap(.20f, 3)
        val committed = original + "你好中国我，"
        assertEditor(committed)

        typePinyin("nihao")
        assertEditor(committed + "nihao")
        assertEquals(helloBounds, awaitPreeditBounds("nihao"))
        device.findObject(By.desc("展开候选页")).click()
        assertTrue("Candidate page must open before editing", device.wait(Until.hasObject(By.desc("Aeix candidate page")), 5000))
        tapCandidatePageAction(CandidatePageAction.DELETE, landscape)
        assertEditor(committed + "niha")
        val deletedBounds = awaitPreeditBounds("niha")
        assertTrue("Backspace must shrink the encoding popup", deletedBounds.width() < helloBounds.width())
        assertSameBarBounds(stable, "Candidate-page Backspace")
        device.findObject(By.desc("收起候选页")).click()
        assertTrue("Closing the candidate page must restore the keyboard", device.wait(Until.gone(By.desc("Aeix candidate page")), 5000))
        repeat(3) { tap(.925f, 2) }
        assertEditor(committed + "n")
        val remainingLetter = awaitPreeditBounds("n")
        assertEquals("Shrinking to one letter must restore the original width", oneLetter, remainingLetter)
        tap(.925f, 2)
        assertEditor(committed)
        assertToolbar(stable, "Composition deleted")
        assertPreeditVisible(false, "Deleting all pinyin must dismiss the floating encoding")
        tap(.07f, 3)
        assertToolbar(stable, "Chinese symbols")
        tap(.07f, 3)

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
        device.findObject(By.desc("展开候选页")).click()
        assertTrue("Expanded page must start at the first Rime page",
            device.wait(Until.hasObject(By.desc("候选页 第1页")), 5000))
        val expandedNext = device.wait(Until.findObject(By.desc("下一页候选")), 5000)
        assertNotNull("Expanded page navigation must be accessible", expandedNext)
        assertTrue("Canvas page controls must expose their on-screen touch bounds", expandedNext!!.visibleBounds.width() > 0)
        expandedNext.click()
        assertTrue("Expanded page navigation must advance the Rime page",
            device.wait(Until.hasObject(By.desc("候选页 第2页")), 5000))
        device.findObject(By.desc("上一页候选")).click()
        assertTrue("Expanded page navigation must return to the previous page",
            device.wait(Until.hasObject(By.desc("候选页 第1页")), 5000))
        assertAccessibleCandidate(0, originalCandidate)
        assertSameBarBounds(stable, "Expanded page previous/next navigation")
        tapCandidate(0, landscape)
        assertEditor(committed + originalCandidate)
        tap(.925f, 2)
        assertEditor(committed)

        typePinyin("xian")
        assertEditor(committed + "xian")
        device.findObject(By.desc("展开候选页")).click()
        val alternative = device.wait(Until.findObject(By.descContains("xian")), 5000)
        assertNotNull("The candidate page must show the full xian syllable choice", alternative)
        val alternativeBounds = alternative!!.visibleBounds
        assertTrue("The visible pinyin alternative must receive its tap",
            device.click(alternativeBounds.centerX(), alternativeBounds.centerY()))
        assertEditor(committed + "xian")
        val selectedAlternative = device.wait(Until.findObject(By.descContains("xian")), 5000)
        assertNotNull("Selecting the full xian syllable must update the active Rime reading", selectedAlternative)
        assertTrue("The active Rime syllable split must be marked selected", selectedAlternative!!.isSelected)
        screenshot(if (landscape) "landscape-candidate-split-selected" else "portrait-candidate-split-selected")
        val segmentedCandidate = device.wait(Until.findObject(By.descStartsWith("候选 1 ")), 5000)
        assertNotNull(segmentedCandidate)
        val segmentedText = segmentedCandidate!!.text
        tapCandidate(0, landscape)
        assertEditor(committed + segmentedText)
        repeat(segmentedText.codePointCount(0, segmentedText.length)) { tap(.925f, 2) }
        assertEditor(committed)

        typePinyin("nihao")
        device.findObject(By.desc("展开候选页")).click()
        tapExpandedEnter(landscape) // Expanded-page Enter commits raw pinyin.
        assertEditor(committed + "nihao")
        assertTrue("Expanded-page Enter must restore the keyboard", device.wait(Until.gone(By.desc("Aeix candidate page")), 5000))
        assertToolbar(stable, "Raw pinyin committed")
        repeat(5) { tap(.925f, 2) }
        assertEditor(committed)

        typePinyin("nihao")
        assertEditor(committed + "nihao")
        assertFloatingPreedit(stable)
        instrumentation.runOnMainSync {
            val editor = testEditor()
            (editor.context.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as InputMethodManager)
                .hideSoftInputFromWindow(editor.windowToken, 0)
        }
        assertTrue("The keyboard must close", device.wait(Until.gone(By.desc("Aeix keyboard")), 5000))
        assertPreeditVisible(false, "Closing the keyboard must dismiss its floating encoding")
        focusEditor()
        keyboard()
        assertToolbar(stable, "Reopened after floating composition")
        assertEditor(committed + "nihao")
        repeat(5) { tap(.925f, 2) }
        assertEditor(committed)

        typePinyin("nihaozhongguoshijie")
        assertEditor(committed + "nihaozhongguoshijie")
        val sentenceBounds = awaitPreeditBounds("nihaozhongguoshijie")
        assertTrue("Longer pinyin must expand beyond nihao", sentenceBounds.width() > helloBounds.width())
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
        val afterRepeatBounds = awaitPreeditBounds(after.removePrefix(committed))
        assertTrue("Repeating Backspace must shrink the encoding popup", afterRepeatBounds.width() < sentenceBounds.width())
        assertFloatingPreedit(stable)
        val evidence = File(instrumentation.targetContext.getExternalFilesDir(null), "aeix-tests/preedit-width.txt")
        evidence.appendText("landscape=$landscape n=$oneLetter ni=$twoLetters nihao=$helloBounds " +
            "niha=$deletedBounds shrunk=$remainingLetter sentence=$sentenceBounds afterRepeat=$afterRepeatBounds\n")
        tap(.28f, 3) // Preserve remaining raw pinyin and return to English.
        assertEditor(after)
        assertToolbar(stable, "Switched back to English")
        assertPreeditVisible(false, "English mode must dismiss the floating encoding")
        tap(.05f, 0)
        assertEditor(after + "q")
        setEditorText(original)
        assertEditor(original)
        assertHeight(landscape)
    }
    private fun assertSameBarBounds(expected: Geometry, stage: String) {
        val actual = assertHeight(expected.screen.width() > expected.screen.height())
        assertEquals("$stage must preserve all key bounds", expected.keyboard, actual.keyboard)
        assertEquals("$stage must preserve the input-area bounds", expected.area, actual.area)
        assertEquals("$stage must preserve the header bounds", expected.header, actual.header)
        assertEquals("$stage must reuse the same toolbar/candidate slot", expected.bar, actual.bar)
        assertEquals("$stage must not resize or move the app editor", expected.editor, actual.editor)
        assertEquals("$stage must not resize the app window", expected.app, actual.app)
        assertEquals("$stage must not increase app IME insets", expected.imeInset, actual.imeInset)
        val dir = File(instrumentation.targetContext.getExternalFilesDir(null), "aeix-tests").apply { mkdirs() }
        File(dir, "top-bar-geometry.txt").appendText("stage=$stage $actual\n")
    }
    // Non-touchable popup windows do not enter the accessibility window tree.
    // Inspect the actual attached views for both appearance and dismissal.
    private fun assertPreeditVisible(expected: Boolean, message: String) {
        val deadline = android.os.SystemClock.uptimeMillis() + 5000
        var visible = !expected
        while (android.os.SystemClock.uptimeMillis() < deadline) {
            instrumentation.runOnMainSync {
                visible = WindowInspector.getGlobalWindowViews().any { root ->
                    findView(root) { view ->
                        view is PreeditView && view.isAttachedToWindow && view.isShown &&
                            view.windowVisibility == View.VISIBLE && view.width > 0 && view.height > 0
                    } != null
                }
            }
            if (visible == expected) return
            android.os.SystemClock.sleep(50)
        }
        assertEquals(message, expected, visible)
    }
    private fun assertAccessibleCandidate(index: Int, expected: String) {
        instrumentation.runOnMainSync {
            val view = WindowInspector.getGlobalWindowViews().firstNotNullOfOrNull { root ->
                findView(root) { it is AeixKeyboardView && it.isShown }
            } as? AeixKeyboardView ?: error("Candidate keyboard view is missing")
            val node = view.accessibilityNodeProvider
                ?.createAccessibilityNodeInfo(index) ?: error("Candidate accessibility node is missing")
            assertEquals("Candidate grid must expose the text at index $index", expected, node.text.toString())
            assertEquals("Candidate grid must expose the matching selection index",
                "候选 ${index + 1} $expected", node.contentDescription.toString())
        }
    }
    private fun awaitPreeditBounds(raw: String): Rect {
        val deadline = android.os.SystemClock.uptimeMillis() + 5000
        var previous: Rect? = null
        var actualText = ""
        while (android.os.SystemClock.uptimeMillis() < deadline) {
            var current: Rect? = null
            instrumentation.runOnMainSync {
                val view = WindowInspector.getGlobalWindowViews().firstNotNullOfOrNull { root ->
                    findView(root) { it is PreeditView && it.isAttachedToWindow && it.isShown }
                } as? PreeditView ?: return@runOnMainSync
                actualText = view.text.toString()
                assertFalse("The floating pinyin must hide Rime's syllable delimiters", actualText.contains("'"))
                if (actualText.replace(" ", "").replace("'", "") != raw ||
                    view.isLayoutRequested || view.rootView.isLayoutRequested) return@runOnMainSync
                val position = IntArray(2)
                val window = view.rootView
                window.getLocationOnScreen(position)
                if (window.width > 0 && window.height > 0)
                    current = Rect(position[0], position[1], position[0] + window.width, position[1] + window.height)
            }
            current?.let { if (it == previous) return it }
            previous = current
            android.os.SystemClock.sleep(50)
        }
        error("Encoding popup did not settle for $raw; text=$actualText bounds=$previous")
    }

    private fun verifyPreeditWidthLimit(landscape: Boolean) {
        val stable = assertHeight(landscape)
        var popup: PreeditPopup? = null
        val longEncoding = "ni hao ".repeat(50).trim()
        try {
            instrumentation.runOnMainSync {
                val area = WindowInspector.getGlobalWindowViews().firstNotNullOfOrNull { root ->
                    findView(root) { it is InputAreaView && it.isShown }
                } ?: error("Input area is missing")
                popup = PreeditPopup(area).also {
                    it.setActive(true)
                    it.render(longEncoding, "", false)
                }
            }
            val capped = awaitPreeditBounds(longEncoding.replace(" ", ""))
            assertTrue("Long encoding must use the available width", capped.width() > stable.area.width() * .95f)
            assertFloatingPreedit(stable)
            screenshot(if (landscape) "landscape-preedit-width-capped" else "portrait-preedit-width-capped")
            instrumentation.runOnMainSync { popup!!.render("n", "", false) }
            val shrunk = awaitPreeditBounds("n")
            assertTrue("A capped popup must shrink again", shrunk.width() < capped.width() / 4)
            assertEquals("Shrinking must preserve the left anchor", capped.left, shrunk.left)
            assertEquals("Shrinking must preserve popup height", capped.height(), shrunk.height())
            assertFloatingPreedit(stable)
            val evidence = File(instrumentation.targetContext.getExternalFilesDir(null), "aeix-tests/preedit-width.txt")
            evidence.appendText("landscape=$landscape capped=$capped shrunk=$shrunk\n")
        } finally {
            instrumentation.runOnMainSync { popup?.close() }
        }
        assertPreeditVisible(false, "Closing the width-check popup must dismiss it")
    }
    private fun assertFloatingPreedit(expected: Geometry) {
        assertPreeditVisible(true, "Floating encoding must appear")
        var popupBounds = Rect()
        instrumentation.runOnMainSync {
            val popup = WindowInspector.getGlobalWindowViews().firstNotNullOfOrNull { root ->
                findView(root) { it is PreeditView && it.isShown }
            } ?: error("Floating encoding view is missing")
            val inputArea = WindowInspector.getGlobalWindowViews().firstNotNullOfOrNull { root ->
                findView(root) { it is InputAreaView && it.isShown }
            } ?: error("Input area is missing")
            assertNotSame("Encoding must be a separate window, outside keyboard measurement", inputArea.rootView, popup.rootView)
            val position = IntArray(2)
            popup.getLocationOnScreen(position)
            popupBounds = Rect(position[0], position[1], position[0] + popup.width, position[1] + popup.height)
            val params = popup.rootView.layoutParams as WindowManager.LayoutParams
            assertTrue("Encoding popup must not steal focus", params.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE != 0)
            assertTrue("Normal encoding must let app touches pass through", params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE != 0)
        }
        assertTrue("Encoding must sit above the input area: popup=$popupBounds area=${expected.area}",
            popupBounds.height() > 0 && popupBounds.bottom <= expected.area.top)
        assertTrue("Encoding must fit the keyboard width", popupBounds.left >= expected.area.left && popupBounds.right <= expected.area.right)
        assertSameBarBounds(expected, "Floating preedit")
        val dir = File(instrumentation.targetContext.getExternalFilesDir(null), "aeix-tests").apply { mkdirs() }
        File(dir, "preedit-overlay-geometry.txt").appendText("popup=$popupBounds $expected\n")
    }
    private fun assertToolbar(expected: Geometry, stage: String) {
        assertTrue("$stage must show the toolbar", device.wait(Until.hasObject(By.desc("Aeix toolbar")), 5000))
        assertTrue("$stage must hide old candidates", device.wait(Until.gone(By.desc("Aeix candidates")), 5000))
        assertSameBarBounds(expected, stage)
    }
    private fun verifyToolbarActions() {
        val text = editorText()
        val stable = assertHeight(false)
        device.findObject(By.desc("收起键盘")).click()
        assertTrue("Toolbar Hide must close the IME", device.wait(Until.gone(By.desc("Aeix keyboard")), 5000))
        assertEditor(text)
        focusEditor()
        keyboard()
        assertToolbar(stable, "Keyboard reopened")
        device.findObject(By.desc("输入法设置")).click()
        assertTrue("Toolbar settings must open the existing settings screen", device.wait(Until.hasObject(By.desc("输入区高度百分比")), 5000))
        assertEditor(text)
        focusEditor()
        keyboard()
        assertToolbar(stable, "Returned from settings")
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
    private fun assertEditor(expected: String, timeout: Long = 5000) {
        assertTrue("Expected editor text: $expected", device.wait(Until.hasObject(By.desc("Aeix test editor").text(expected)), timeout))
    }
    private fun screenshot(name: String) {
        device.waitForIdle()
        instrumentation.waitForIdleSync()
        android.os.SystemClock.sleep(100) // Allow the Canvas frame to reach the display.
        val dir = File(instrumentation.targetContext.getExternalFilesDir(null), "aeix-tests")
        dir.mkdirs()
        assertTrue(device.takeScreenshot(File(dir, "$name.png")))
    }
    private fun assertHeight(landscape: Boolean, percent: Int = 34): Geometry {
        val deadline = android.os.SystemClock.uptimeMillis() + 8000
        var last: Geometry? = null
        var matching = 0
        while (android.os.SystemClock.uptimeMillis() < deadline) {
            val current = geometry()
            val expectedHeight = current?.let { kotlin.math.round(it.screen.height() * percent / 100f).toInt() }
            if (current != null && (current.screen.width() > current.screen.height()) == landscape &&
                current.area.height() == expectedHeight && current.header.height() > 0 && current.bar.height() > 0 &&
                current.header.top == current.area.top && current.header.bottom == current.keyboard.top &&
                current.bar == current.header && current.keyboard.height() == expectedHeight - current.bar.height() && current == last
            ) matching++ else matching = 0
            last = current
            if (matching >= 3) {
                assertTrue("Editor should remain visible", current!!.area.top > current.screen.height() / 3)
                assertTrue("Keyboard should use available width", current.keyboard.width() > current.screen.width() * .85f)
                val dir = File(instrumentation.targetContext.getExternalFilesDir(null), "aeix-tests").apply { mkdirs() }
                File(dir, "height-geometry.txt").appendText("percent=$percent landscape=$landscape $current\n")
                return current
            }
            android.os.SystemClock.sleep(100)
        }
        fail("Input area should be $percent% of the window with a permanent header, landscape=$landscape; actual=$last")
        error("unreachable")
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
            screenshot("portrait-height-34-percent")
            assertToolbar(assertHeight(false), "Initial English keyboard")
            for (percent in listOf(20, 35, 50, 34)) {
                adjustHeightSlider(percent)
                assertHeight(false, percent)
                assertBottomSpacing(0)
            }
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
            assertToolbar(assertHeight(false), "English symbols")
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
            verifyPreeditWidthLimit(landscape = false)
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
            verifyPreeditWidthLimit(landscape = true)
            verifyFullPinyin(landscape = true)
            adjustHeightSlider(40)
            assertHeight(true, 40)
            device.setOrientationNatural()
            device.waitForIdle()
            focusEditor()
            keyboard()
            assertHeight(false, 34) // Landscape changes must not alter the portrait setting.
            assertBottomSpacing(0)
            verifyToolbarActions()
        } catch (failure: Throwable) {
            screenshot("failure")
            throw failure
        } finally {
            device.setOrientationNatural()
            device.unfreezeRotation()
        }
    }
}

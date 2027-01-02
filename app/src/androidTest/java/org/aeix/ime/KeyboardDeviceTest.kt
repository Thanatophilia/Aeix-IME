package org.aeix.ime

import android.content.Context
import android.graphics.Rect
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowInsets
import android.view.WindowManager
import android.view.MotionEvent
import android.view.InputDevice
import android.view.inspector.WindowInspector
import android.view.inputmethod.InputMethodManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import android.view.accessibility.AccessibilityNodeInfo
import android.os.Bundle
import android.widget.EditText
import android.text.InputType
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

private class TerminalTestEditText(context: Context) : EditText(context) {
    var inputTypeOverride: Int? = null
    init {
        inputType = InputType.TYPE_CLASS_TEXT
        contentDescription = "Aeix test editor"
        setTextSize(20f)
    }

    override fun onCheckIsTextEditor(): Boolean = true

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? {
        val delegate = super.onCreateInputConnection(outAttrs) ?: return null
        outAttrs.inputType = inputTypeOverride ?: InputType.TYPE_NULL
        outAttrs.imeOptions = EditorInfo.IME_ACTION_NONE
        return object : InputConnectionWrapper(delegate, false) {
            override fun setComposingText(text: CharSequence?, newCursorPosition: Int): Boolean = false
            override fun setComposingRegion(start: Int, end: Int): Boolean = false
        }
    }
}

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
            val inputMethodManager = editor.context.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as InputMethodManager
            val deadline = android.os.SystemClock.uptimeMillis() + 8000
            fun showWhenServed() {
                if (!editor.isAttachedToWindow || !editor.hasWindowFocus()) {
                    if (android.os.SystemClock.uptimeMillis() < deadline) editor.postDelayed({ showWhenServed() }, 150)
                    return
                }
                if (!inputMethodManager.showSoftInput(editor, InputMethodManager.SHOW_IMPLICIT) &&
                    android.os.SystemClock.uptimeMillis() < deadline) {
                    editor.postDelayed({ showWhenServed() }, 150)
                }
            }
            editor.post { showWhenServed() }
        }
    }

    private data class Geometry(val keyboard: Rect, val area: Rect, val header: Rect, val bar: Rect,
        val screen: Rect, val systemInset: Int, val measuredHeight: Int,
        val editor: Rect, val app: Rect, val imeInset: Int)

    /** Read the real IME View and system WindowInsets, independently of production calculations. */
    private fun geometry(): Geometry? {
        var result: Geometry? = null
        instrumentation.runOnMainSync {
            val area = WindowInspector.getGlobalWindowViews().firstNotNullOfOrNull { root ->
                findView(root) { it is InputAreaView && it.isShown }
            } as? InputAreaView ?: return@runOnMainSync
            val view = area.keyboardArea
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
            result = Geometry(bounds(view),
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
    private fun keyboardSecondaryHint(letter: String): String? {
        var hint: String? = null
        instrumentation.runOnMainSync {
            val view = WindowInspector.getGlobalWindowViews().firstNotNullOfOrNull { root ->
                findView(root) { it is AeixKeyboardView && it.isShown }
            } as? AeixKeyboardView ?: return@runOnMainSync
            hint = view.secondaryHintForLetter(letter)
        }
        return hint
    }
    private fun keyboardPage(): KeyboardPage? {
        var page: KeyboardPage? = null
        instrumentation.runOnMainSync {
            val view = WindowInspector.getGlobalWindowViews().firstNotNullOfOrNull { root ->
                findView(root) { it is AeixKeyboardView && it.isShown }
            } as? AeixKeyboardView ?: return@runOnMainSync
            page = view.currentPage()
        }
        return page
    }
    private fun keyboardSymbolCategory(): Int {
        var category = -1
        instrumentation.runOnMainSync {
            val view = WindowInspector.getGlobalWindowViews().firstNotNullOfOrNull { root ->
                findView(root) { it is AeixKeyboardView && it.isShown }
            } as? AeixKeyboardView ?: return@runOnMainSync
            category = view.currentSymbolCategory()
        }
        return category
    }
    private fun keyboardSymbolPage(): Int {
        var page = -1
        instrumentation.runOnMainSync {
            val view = WindowInspector.getGlobalWindowViews().firstNotNullOfOrNull { root ->
                findView(root) { it is AeixKeyboardView && it.isShown }
            } as? AeixKeyboardView ?: return@runOnMainSync
            page = view.currentSymbolPage()
        }
        return page
    }
    private fun selectSymbolCategory(name: String) {
        val tab = device.wait(Until.findObject(By.desc("符号分组 $name")), 5000)
            ?: error("Symbol category $name is not visible")
        tab.click()
    }
    private fun setEditorInputType(inputType: Int) {
        instrumentation.runOnMainSync {
            val editor = testEditor()
            editor.inputType = inputType
            val manager = editor.context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            manager.restartInput(editor)
        }
        // The phone keyboard can already be on ABC when the editor itself is still a phone field.
        val deadline = android.os.SystemClock.uptimeMillis() + 5000
        val expectedClass = inputType and InputType.TYPE_MASK_CLASS
        do {
            var ready = false
            instrumentation.runOnMainSync {
                val keyboard = WindowInspector.getGlobalWindowViews().firstNotNullOfOrNull { root ->
                    findView(root) { it is AeixKeyboardView && it.isShown }
                } as? AeixKeyboardView
                ready = keyboard?.currentEditorClass() == expectedClass && testEditor().hasFocus()
            }
            if (ready) return
            android.os.SystemClock.sleep(25)
        } while (android.os.SystemClock.uptimeMillis() < deadline)
        fail("The keyboard did not receive editor class $expectedClass")
    }
    private fun awaitKeyboardPage(expected: KeyboardPage) {
        val deadline = android.os.SystemClock.uptimeMillis() + 5000
        while (android.os.SystemClock.uptimeMillis() < deadline && keyboardPage() != expected) {
            android.os.SystemClock.sleep(50)
        }
        assertEquals("Keyboard page follows the active editor type", expected, keyboardPage())
    }
    private fun awaitKeyboardSecondaryHint(letter: String, expected: String) {
        val deadline = android.os.SystemClock.uptimeMillis() + 5000
        var actual: String? = null
        while (android.os.SystemClock.uptimeMillis() < deadline) {
            actual = keyboardSecondaryHint(letter)
            if (actual == expected) return
            android.os.SystemClock.sleep(50)
        }
        assertEquals("Secondary hint for $letter", expected, actual)
    }
    // Deliberately independent of the production geometry: real screen taps.
    private fun tap(x: Float, row: Int) {
        tapFraction(x, (row + .5f) / 4f)
    }
    private fun tapFraction(x: Float, y: Float) {
        val rect = keyboard()
        assertTrue(device.click((rect.left + rect.width() * x).toInt(), (rect.top + rect.height() * y).toInt()))
    }
    private fun swipeKeyboard(fromX: Float, fromY: Float, toX: Float, toY: Float, steps: Int = 5) {
        val rect = keyboard()
        assertTrue(device.swipe(
            (rect.left + rect.width() * fromX).toInt(), (rect.top + rect.height() * fromY).toInt(),
            (rect.left + rect.width() * toX).toInt(), (rect.top + rect.height() * toY).toInt(), steps
        ))
    }
    private fun tapCandidate(index: Int) {
        awaitCandidatePageSettled(true)
        val candidate = device.wait(Until.findObject(By.descStartsWith("展开候选 ${index + 1} ")), 5000)
        assertNotNull("Expanded candidate $index must be accessible", candidate)
        val bounds = candidate!!.visibleBounds
        assertTrue("Expanded candidate target must be visible", bounds.width() > 0 && bounds.height() > 0)
        assertTrue("Expanded candidate $index must receive its tap", device.click(bounds.centerX(), bounds.centerY()))
    }
    private fun tapExpandedEnter() {
        awaitCandidatePageSettled(true)
        val enter = device.wait(Until.findObject(By.desc("候选页回车")), 5000)
        assertNotNull("Expanded candidate Enter must be accessible", enter)
        val bounds = enter!!.visibleBounds
        assertTrue("Expanded candidate Enter must receive its tap", device.click(bounds.centerX(), bounds.centerY()))
    }
    private fun waitForDescriptionPrefix(prefix: String, timeoutMs: Long = 5000): String? {
        val deadline = android.os.SystemClock.uptimeMillis() + timeoutMs
        while (android.os.SystemClock.uptimeMillis() < deadline) {
            val description = runCatching {
                device.findObject(By.descStartsWith(prefix))?.contentDescription?.toString()
            }.getOrNull()
            if (description != null) return description
            android.os.SystemClock.sleep(50)
        }
        return null
    }
    private fun clickDescription(description: String) {
        val deadline = android.os.SystemClock.uptimeMillis() + 5000
        while (android.os.SystemClock.uptimeMillis() < deadline) {
            val clicked = runCatching {
                val item = device.findObject(By.desc(description)) ?: return@runCatching false
                item.click()
                true
            }.getOrDefault(false)
            if (clicked) return
            android.os.SystemClock.sleep(50)
        }
        error("Accessibility item '$description' did not remain available for a tap")
    }
    private fun tapCandidatePageAction(description: String) {
        val button = device.wait(Until.findObject(By.desc(description)), 5000)
        assertNotNull("Candidate page action $description must be accessible", button)
        assertTrue("Candidate page action $description must be enabled before tapping", button!!.isEnabled)
        val bounds = button.visibleBounds
        assertTrue("Candidate page action $description must receive its tap", device.click(bounds.centerX(), bounds.centerY()))
    }
    private data class CandidateViewport(val first: Int, val last: Int, val count: Int, val bounds: Rect,
        val firstTop: Int) {
        fun isAfter(other: CandidateViewport) = first > other.first || (first == other.first && firstTop < other.firstTop)
    }

    private fun awaitCandidatePageSettled(expanded: Boolean) {
        val deadline = android.os.SystemClock.uptimeMillis() + 5000
        var settled = false
        while (android.os.SystemClock.uptimeMillis() < deadline) {
            instrumentation.runOnMainSync {
                val area = WindowInspector.getGlobalWindowViews().firstNotNullOfOrNull { root ->
                    findView(root) { it is InputAreaView && it.isShown }
                } as? InputAreaView ?: return@runOnMainSync
                settled = area.isCandidatePageExpanded == expanded && !area.isCandidatePageAnimating
            }
            if (settled) return
            android.os.SystemClock.sleep(25)
        }
        error("Candidate page did not settle; expanded=$expanded")
    }

    /** Trigger the real top-bar control and verify the drawer moves in the requested direction. */
    private fun tapCandidateDrawer(expanding: Boolean) {
        val label = if (expanding) "展开候选页" else "收起候选页"
        var startY = 0f
        var drawerHeight = 0f
        var startArrowRotation = 0f
        var endArrowRotation = 0f
        val translations = mutableListOf<Float>()
        instrumentation.runOnMainSync {
            val area = WindowInspector.getGlobalWindowViews().firstNotNullOfOrNull { root ->
                findView(root) { it is InputAreaView && it.isShown }
            } as? InputAreaView ?: error("IME input area is missing")
            area.onCandidateDrawerTranslation = { translations.add(it) }
            val control = findView(area.headerArea) { it.contentDescription == label && it.isClickable }
                ?: error("Candidate drawer control $label is missing")
            startArrowRotation = control.rotation
            assertTrue("Candidate drawer control $label must handle the action", control.performClick())
            val page = findView(area.keyboardArea) { it is ExpandedCandidateView } as? ExpandedCandidateView
                ?: error("Expanded candidate page is missing")
            startY = page.translationY
            drawerHeight = area.keyboardArea.height.toFloat()
            assertTrue("Candidate drawer animation must start", area.isCandidatePageAnimating)
            if (expanding) assertEquals("Expansion starts above the keyboard area", -drawerHeight, startY, 1f)
            else assertEquals("Collapse starts at its expanded position", 0f, startY, 1f)
        }
        awaitCandidatePageSettled(expanding)
        instrumentation.runOnMainSync {
            val area = WindowInspector.getGlobalWindowViews().firstNotNullOfOrNull { root ->
                findView(root) { it is InputAreaView && it.isShown }
            } as? InputAreaView ?: error("IME input area is missing after drawer transition")
            val finalLabel = if (expanding) "收起候选页" else "展开候选页"
            val control = findView(area.headerArea) { it.contentDescription == finalLabel && it.isClickable }
                ?: error("Candidate drawer control $finalLabel is missing after transition")
            endArrowRotation = control.rotation
            area.onCandidateDrawerTranslation = null
        }
        assertTrue("Drawer must emit animated positions", translations.size > 2)
        assertTrue(if (expanding) "Candidate drawer must move down into the keyboard area"
            else "Candidate drawer must move up out of the keyboard area",
            translations.zipWithNext().any { (before, after) -> if (expanding) after > before else after < before })
        val expectedEnd = if (expanding) 0f else -drawerHeight
        assertEquals("Drawer must reach its requested edge", expectedEnd, translations.last(), 1f)
        val expectedArrowStart = if (expanding) 0f else -180f
        val expectedArrowEnd = if (expanding) -180f else 0f
        assertEquals("Candidate arrow must start from the current direction", expectedArrowStart, startArrowRotation, 1f)
        assertEquals("Candidate arrow must finish in the requested direction", expectedArrowEnd, endArrowRotation, 1f)
        val dir = File(instrumentation.targetContext.getExternalFilesDir(null), "aeix-tests").apply { mkdirs() }
        File(dir, "candidate-drawer-animation.txt").appendText("expanding=$expanding height=$drawerHeight positions=$translations\n")
    }

    private fun candidateViewport(): CandidateViewport? {
        var result: CandidateViewport? = null
        instrumentation.runOnMainSync {
            val page = WindowInspector.getGlobalWindowViews().firstNotNullOfOrNull { root ->
                findView(root) { it is ExpandedCandidateView && it.isShown }
            } as? ExpandedCandidateView ?: return@runOnMainSync
            val list = page.list
            if (list.isLayoutRequested || list.isComputingLayout || list.childCount == 0) return@runOnMainSync
            val positions = (0 until list.childCount).map { list.getChildAdapterPosition(list.getChildAt(it)) }.filter { it >= 0 }
            if (positions.isEmpty()) return@runOnMainSync
            val location = IntArray(2)
            list.getLocationOnScreen(location)
            val first = positions.minOrNull()!!
            val firstView = list.layoutManager!!.findViewByPosition(first) ?: return@runOnMainSync
            result = CandidateViewport(first, positions.maxOrNull()!!, list.adapter!!.itemCount,
                Rect(location[0], location[1], location[0] + list.width, location[1] + list.height),
                list.layoutManager!!.getDecoratedTop(firstView))
        }
        return result
    }

    private fun awaitCandidateViewport(message: String, predicate: (CandidateViewport) -> Boolean): CandidateViewport {
        val deadline = android.os.SystemClock.uptimeMillis() + 5000
        var last: CandidateViewport? = null
        while (android.os.SystemClock.uptimeMillis() < deadline) {
            val current = candidateViewport()
            if (current != null && predicate(current) && current == last) return current
            last = current
            android.os.SystemClock.sleep(100)
        }
        error("$message; actual=$last")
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
        tapCandidateDrawer(expanding = true)
        assertTrue("An initial consonant with Rime candidates must open its candidate page",
            device.wait(Until.hasObject(By.desc("Aeix candidate page")), 5000))
        val initialChoice = device.wait(Until.findObject(By.desc("选择拼音 ni")), 5000)
        assertNotNull("The candidate rail must offer ni while only n is typed", initialChoice)
        val rail = device.wait(Until.findObject(By.desc("候选拼音选项")), 5000)
        assertNotNull("The pinyin rail must remain accessible", rail)
        val choiceBounds = initialChoice!!.visibleBounds
        val railBounds = rail!!.visibleBounds
        val density = instrumentation.targetContext.resources.displayMetrics.density
        assertTrue("A pinyin choice must fill the rail width", choiceBounds.width() >= railBounds.width() - 2)
        assertTrue("A pinyin choice must provide a comfortable touch height", choiceBounds.height() >= (48 * density).toInt())
        screenshot(if (landscape) "landscape-candidate-page-initial" else "portrait-candidate-page-initial")
        assertTrue("The initial pinyin choice must receive a tap", device.click(choiceBounds.centerX(), choiceBounds.centerY()))
        assertEditor(original + "n")
        tapCandidateDrawer(expanding = false)
        keyboard()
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
        tapCandidateDrawer(expanding = true)
        assertTrue("The expanded candidate page must replace the letter keys", device.wait(Until.hasObject(By.desc("Aeix candidate page")), 5000))
        assertTrue("The compact candidate strip remains available above the expanded list", device.wait(Until.hasObject(By.desc("Aeix candidates")), 5000))
        assertTrue("Expanded candidates must remain individually accessible",
            device.wait(Until.hasObject(By.desc("展开候选 1 你好")), 5000))
        assertTrue("After choosing ni from the initial, the rail must advance to hao",
            device.wait(Until.hasObject(By.desc("选择拼音 hao")), 5000))
        assertSameBarBounds(stable, "Expanded candidate page")
        assertFloatingPreedit(stable)
        screenshot(if (landscape) "landscape-candidate-page" else "portrait-candidate-page")
        device.findObject(By.desc("选择拼音 hao")).click()
        assertEditor(original + "nihao")
        assertTrue("Choosing a pinyin reading must not commit it", device.wait(Until.hasObject(By.text("你好")), 5000))
        tapCandidate(0)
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
        awaitCandidatePageSettled(true)
        clickDescription("选择拼音 ni")
        assertTrue("Choosing ni must advance the rail to hao",
            device.wait(Until.hasObject(By.desc("选择拼音 hao")), 5000))
        clickDescription("选择拼音 hao")
        assertTrue("The hao reading must be selected before testing undo",
            device.wait(Until.hasObject(By.desc("选择拼音 hao").selected(true)), 5000))
        assertEditor(committed + "nihao")
        screenshot(if (landscape) "landscape-pinyin-selected" else "portrait-pinyin-selected")
        tapCandidatePageAction("候选页退格")
        assertTrue("The first Backspace must undo only the hao reading",
            device.wait(Until.hasObject(By.desc("选择拼音 hao").selected(false)), 5000))
        assertEditor(committed + "nihao")
        tapCandidatePageAction("候选页退格")
        assertTrue("The second Backspace must undo only the ni reading",
            device.wait(Until.hasObject(By.desc("选择拼音 ni").selected(false)), 5000))
        assertEditor(committed + "nihao")
        screenshot(if (landscape) "landscape-pinyin-undone" else "portrait-pinyin-undone")
        tapCandidatePageAction("候选页退格")
        assertEditor(committed + "niha")
        val deletedBounds = awaitPreeditBounds("niha")
        assertTrue("Backspace must shrink the encoding popup", deletedBounds.width() < helloBounds.width())
        assertSameBarBounds(stable, "Candidate-page Backspace")
        tapCandidateDrawer(expanding = false)
        assertTrue("Closing the candidate page must restore the keyboard", device.wait(Until.gone(By.desc("Aeix candidate page")), 5000))
        repeat(3) { tap(.925f, 2) }
        assertEditor(committed + "n")
        val remainingLetter = awaitPreeditBounds("n")
        assertEquals("Shrinking to one letter must restore the original width", oneLetter, remainingLetter)
        tap(.925f, 2)
        assertEditor(committed)
        assertToolbar(stable, "Composition deleted")
        assertPreeditVisible(false, "Deleting all pinyin must dismiss the floating encoding")
        typePinyin("n")
        assertEditor(committed + "n")
        tapCandidateDrawer(expanding = true)
        assertTrue("Initial-only input must open the pinyin rail", device.wait(Until.hasObject(By.desc("Aeix candidate page")), 5000))
        awaitCandidatePageSettled(true)
        clickDescription("选择拼音 ni")
        assertTrue("The ni reading must lock before using the letter-key Backspace",
            device.wait(Until.hasObject(By.desc("选择拼音 ni").selected(true)), 5000))
        tapCandidateDrawer(expanding = false)
        tap(.925f, 2)
        tapCandidateDrawer(expanding = true)
        assertTrue("The letter-key Backspace must undo the reading while preserving n",
            device.wait(Until.hasObject(By.desc("选择拼音 ni").selected(false)), 5000))
        tapCandidateDrawer(expanding = false)
        tap(.925f, 2)
        assertEditor(committed)
        assertPreeditVisible(false, "Deleting all pinyin must dismiss the floating encoding")
        tap(.07f, 3)
        assertSymbolCategories(stable, "Chinese symbols")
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
        assertFalse("Candidate strip must not show page buttons",
            device.hasObject(By.desc("下一页候选")) || device.hasObject(By.desc("上一页候选")))
        device.findObject(By.desc("展开候选页")).click()
        val expandedList = device.wait(Until.findObject(By.desc("Aeix expanded candidates")), 5000)
        assertNotNull("Expanded candidates must use an accessible scrolling list", expandedList)
        awaitCandidatePageSettled(true)
        awaitCandidateViewport("A full batch should load") { it.count >= 48 && it.first == 0 }
        assertNotNull("Expanded list must preserve the first candidate", device.findObject(By.desc("展开候选 1 $originalCandidate")))
        assertTrue("The synthetic pinyin rail must be absent",
            device.wait(Until.gone(By.descContains("拼音切分")), 1000))
        val singleCharacterToggle = device.wait(Until.findObject(By.desc("仅显示单字")), 5000)
        assertNotNull("The left rail must provide a single-character filter", singleCharacterToggle)
        singleCharacterToggle!!.click()
        assertTrue("The filter control must expose its active state", device.wait(Until.hasObject(By.desc("显示全部候选")), 5000))
        val singleCandidates = device.findObjects(By.descStartsWith("展开候选 "))
        assertTrue("Single-character mode must show at least one candidate", singleCandidates.isNotEmpty())
        singleCandidates.forEach { candidate ->
            val text = candidate.contentDescription.toString().removePrefix("展开候选 ").substringAfter(' ')
            assertEquals("Single-character mode must filter by Unicode code point", 1,
                text.codePointCount(0, text.length))
        }
        val showAllCandidates = device.wait(Until.findObject(By.desc("显示全部候选")), 5000)
        assertNotNull("The filter control must restore all candidates", showAllCandidates)
        showAllCandidates!!.click()
        val initialViewport = awaitCandidateViewport("Restoring all candidates must preserve global order") {
            it.first == 0 && it.firstTop == 0 && it.count >= 48
        }
        tapCandidatePageAction("候选列表向下翻屏")
        val nextViewport = awaitCandidateViewport("Page down must scroll the expanded list") { it.isAfter(initialViewport) }
        tapCandidatePageAction("候选列表向上翻屏")
        val returnedViewport = awaitCandidateViewport("Page up must return towards the first candidates") { nextViewport.isAfter(it) }
        val listBounds = candidateViewport()!!.bounds
        device.swipe(listBounds.centerX(), listBounds.bottom - 10, listBounds.centerX(), listBounds.top + 10, 25)
        val scrolledViewport = awaitCandidateViewport("Finger swipe must browse additional candidates") {
            it.isAfter(returnedViewport) && it.last > 9
        }
        screenshot(if (landscape) "landscape-candidate-list-scrolled" else "portrait-candidate-list-scrolled")
        val minimumTargetHeight = 30 * instrumentation.targetContext.resources.displayMetrics.density
        val offPageCandidate = device.findObjects(By.descStartsWith("展开候选 ")).firstOrNull { candidate ->
            val index = candidate.contentDescription.toString().removePrefix("展开候选 ").substringBefore(' ').toIntOrNull()
            index != null && index > 9 && candidate.visibleBounds.height() >= minimumTargetHeight
        } ?: error("An off-page Rime candidate must have a visible touch target")
        val globalIndex = offPageCandidate.contentDescription.toString().removePrefix("展开候选 ").substringBefore(' ').toInt() - 1
        val offPageText = offPageCandidate.contentDescription.orEmpty().removePrefix("展开候选 ${globalIndex + 1} ")
        assertCandidateCopyState(stable, scrolledViewport, committed + "ni", "Before candidate menu")
        offPageCandidate.longClick()
        assertNotNull("Long press must open the candidate action menu",
            device.wait(Until.findObject(By.text("复制候选词")), 5000))
        assertCandidateCopyState(stable, scrolledViewport, committed + "ni", "Candidate menu open")
        screenshot(if (landscape) "landscape-candidate-copy-menu" else "portrait-candidate-copy-menu")
        device.pressBack()
        assertTrue("Back must dismiss only the candidate menu",
            device.wait(Until.gone(By.text("复制候选词")), 5000))
        assertCandidateCopyState(stable, scrolledViewport, committed + "ni", "Candidate menu cancelled")
        device.findObject(By.descStartsWith("展开候选 ${globalIndex + 1} ")).longClick()
        assertNotNull(device.wait(Until.findObject(By.text("复制候选词")), 5000))
        device.click(stable.keyboard.left + 2, stable.keyboard.bottom - 2)
        assertTrue("Touching the backdrop must dismiss only the candidate menu",
            device.wait(Until.gone(By.text("复制候选词")), 5000))
        assertCandidateCopyState(stable, scrolledViewport, committed + "ni", "Candidate menu outside tap")
        device.findObject(By.descStartsWith("展开候选 ${globalIndex + 1} ")).longClick()
        val copyAction = device.wait(Until.findObject(By.text("复制候选词")), 5000)
        assertNotNull("Long press must open the candidate action menu", copyAction)
        copyAction!!.click()
        assertTrue("Copy must dismiss the candidate menu",
            device.wait(Until.gone(By.text("复制候选词")), 5000))
        instrumentation.runOnMainSync {
            val clipboard = instrumentation.targetContext.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                as android.content.ClipboardManager
            assertEquals("Copy must put the selected candidate on the clipboard", offPageText,
                clipboard.primaryClip?.getItemAt(0)?.text?.toString())
        }
        assertCandidateCopyState(stable, scrolledViewport, committed + "ni", "Candidate copied")
        screenshot(if (landscape) "landscape-candidate-copied" else "portrait-candidate-copied")
        tapCandidate(globalIndex)
        assertEditor(committed + offPageText)
        repeat(offPageText.codePointCount(0, offPageText.length)) { tap(.925f, 2) }
        assertEditor(committed)

        typePinyin("ni")
        assertEditor(committed + "ni")
        device.findObject(By.desc("展开候选页")).click()
        awaitCandidatePageSettled(true)
        val filter = device.wait(Until.findObject(By.desc("仅显示单字")), 5000)
            ?: error("The left rail must expose single-character mode")
        filter.click()
        val singleDescription = waitForDescriptionPrefix("展开候选 ")
            ?.removePrefix("展开候选 ")
            ?: error("Single-character filtering must retain accessible candidates")
        val singleText = singleDescription.substringAfter(' ')
        assertEquals("Single-character mode must show one Unicode code point", 1,
            singleText.codePointCount(0, singleText.length))
        clickDescription("展开候选 $singleDescription")
        assertEditor(committed + singleText)
        tap(.925f, 2)
        assertEditor(committed)

        typePinyin("nihao")
        device.findObject(By.desc("展开候选页")).click()
        awaitCandidatePageSettled(true)
        tapExpandedEnter() // Expanded-page Enter commits raw pinyin.
        val rawPinyin = if (InputModePrefs.getSchema(instrumentation.targetContext) == InputModePrefs.FLYPY_SCHEMA)
            "ni hao" else "nihao"
        assertEditor(committed + rawPinyin)
        assertTrue("Expanded-page Enter must restore the keyboard", device.wait(Until.gone(By.desc("Aeix candidate page")), 5000))
        assertToolbar(stable, "Raw pinyin committed")
        repeat(rawPinyin.length) { tap(.925f, 2) }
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
        val repeatDeadline = down + android.view.ViewConfiguration.getLongPressTimeout() + 2500
        while (before.length - editorText().length < 4 && android.os.SystemClock.uptimeMillis() < repeatDeadline) {
            android.os.SystemClock.sleep(25)
        }
        injectTouch(MotionEvent.ACTION_UP, x, y, down)
        device.waitForIdle()
        val after = assertDeletionStopped("Rime must not continue queued Backspaces after release")
        assertTrue("Long Backspace must delete at least four pinyin letters within the bounded hold; removed=${before.length - after.length}",
            before.length - after.length >= 4)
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

    private fun assertCandidateCopyState(expected: Geometry, viewport: CandidateViewport, text: String, stage: String) {
        assertEditor(text)
        assertSameBarBounds(expected, stage)
        awaitCandidatePageSettled(true)
        val actual = awaitCandidateViewport("$stage must retain the scrolled candidates") {
            it.first == viewport.first && it.firstTop == viewport.firstTop
        }
        instrumentation.runOnMainSync {
            val editor = testEditor()
            val focused = editor.hasFocus()
            val windowFocused = editor.hasWindowFocus()
            val composingStart = android.view.inputmethod.BaseInputConnection.getComposingSpanStart(editor.text)
            val composingEnd = android.view.inputmethod.BaseInputConnection.getComposingSpanEnd(editor.text)
            val dir = File(instrumentation.targetContext.getExternalFilesDir(null), "aeix-tests").apply { mkdirs() }
            File(dir, "candidate-copy-state.txt").appendText(
                "stage=$stage landscape=${expected.screen.width() > expected.screen.height()} " +
                    "editorFocused=$focused windowFocused=$windowFocused composing=($composingStart,$composingEnd) viewport=$actual\n")
            assertTrue("$stage must keep the actual editor visible", editor.width > 0 && editor.height > 0)
            assertTrue("$stage must keep focus on the editor", focused)
            assertTrue("$stage must keep the composing pinyin active", composingStart >= 0 && composingEnd > composingStart)
        }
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
    private fun assertSymbolCategories(expected: Geometry, stage: String) {
        assertTrue("$stage must show symbol categories", device.wait(Until.hasObject(By.desc("符号分组")), 5000))
        assertTrue("$stage must hide the ordinary toolbar", device.wait(Until.gone(By.desc("Aeix toolbar")), 5000))
        assertTrue("$stage must hide old candidates", device.wait(Until.gone(By.desc("Aeix candidates")), 5000))
        assertTrue("$stage must keep the secondary menu", device.wait(Until.hasObject(By.desc("更多工具")), 5000))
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
        openToolbarSettings()
        assertTrue("Toolbar settings must expose input-mode choices", device.wait(Until.hasObject(By.desc("小鹤双拼输入模式")), 5000))
        val hints = device.wait(Until.findObject(By.desc("小鹤双拼键位映射提示")), 5000)
        assertNotNull("Settings must expose the Xiaohe mapping-hint switch", hints)
        assertTrue("Mapping hints should be enabled for first-time Xiaohe users", hints!!.isChecked)
        assertEditor(text)
        device.findObject(By.desc("小鹤双拼输入模式")).click()
        waitForInputSchema(InputModePrefs.FLYPY_SCHEMA)
        focusEditor()
        keyboard()
        awaitKeyboardSecondaryHint("q", "iu")
        screenshot("flypy-key-mapping-hints-enabled")
        assertToolbar(stable, "Returned from settings")
        openToolbarSettings()
        val enabledHints = device.wait(Until.findObject(By.desc("小鹤双拼键位映射提示")), 5000)
        assertNotNull(enabledHints)
        assertTrue(enabledHints!!.isChecked)
        enabledHints.click()
        assertFalse("Turning hints off must update the switch", enabledHints.isChecked)
        focusEditor()
        keyboard()
        awaitKeyboardSecondaryHint("q", "1")
        screenshot("flypy-symbol-hints-after-toggle-off")
        setEditorText("")
        val chinese = instrumentation.targetContext.getSharedPreferences("input-language", android.content.Context.MODE_PRIVATE)
            .getBoolean("chinese", false)
        if (!chinese) tap(.28f, 3)
        typePinyin("nihc")
        awaitPreeditBounds("nihao")
        assertEditor("nihao")
        val hello = device.wait(Until.findObject(By.desc("候选 1 你好")), 5000)
        assertNotNull("Xiaohe double pinyin must show 你好 as a candidate", hello)
        hello!!.click()
        assertEditor("你好")

        openToolbarSettings()
        assertTrue("Settings must retain the full-pinyin mode", device.wait(Until.hasObject(By.desc("全拼输入模式")), 5000))
        val disabledHints = device.wait(Until.findObject(By.desc("小鹤双拼键位映射提示")), 5000)
        assertNotNull("The mapping-hint preference must remain available", disabledHints)
        assertFalse("The mapping-hint preference must persist when settings reopen", disabledHints!!.isChecked)
        disabledHints.click()
        assertTrue("Turning hints on must update the switch", disabledHints.isChecked)
        device.findObject(By.desc("全拼输入模式")).click()
        waitForInputSchema(InputModePrefs.FULL_PINYIN_SCHEMA)
        focusEditor()
        keyboard()
        awaitKeyboardSecondaryHint("q", "1")
        assertToolbar(assertHeight(false), "Returned to full pinyin")
        setEditorText("")
        typePinyin("nihao")
        assertTrue("Switching back must restore full-pinyin conversion",
            device.wait(Until.hasObject(By.desc("候选 1 你好")), 5000))
        device.findObject(By.desc("候选 1 你好")).click()
        assertEditor("你好")
    }
    private fun waitForInputSchema(schema: String) {
        val deadline = android.os.SystemClock.uptimeMillis() + 5000
        while (android.os.SystemClock.uptimeMillis() < deadline &&
            InputModePrefs.getSchema(instrumentation.targetContext) != schema) {
            android.os.SystemClock.sleep(50)
        }
        assertEquals("Input mode setting should persist and update", schema,
            InputModePrefs.getSchema(instrumentation.targetContext))
    }

    private fun openToolbarSettings() {
        clickDescription("更多工具")
        clickDescription("输入法设置")
        val deadline = android.os.SystemClock.uptimeMillis() + 5000
        var scrolled = false
        while (!scrolled && android.os.SystemClock.uptimeMillis() < deadline) {
            instrumentation.runOnMainSync {
                val settings = WindowInspector.getGlobalWindowViews().firstNotNullOfOrNull { root ->
                    findView(root) { candidate ->
                        candidate is android.widget.ScrollView && candidate.childCount == 1 && candidate.isShown &&
                            findView(candidate) { it.contentDescription == "小鹤双拼键位映射提示" } != null
                    }
                } as? android.widget.ScrollView ?: return@runOnMainSync
                val mode = findView(settings) { it.contentDescription == "小鹤双拼输入模式" }
                val hints = findView(settings) { it.contentDescription == "小鹤双拼键位映射提示" }
                if (mode != null && hints != null) {
                    fun contentBounds(view: View): Rect = Rect(0, 0, view.width, view.height).also {
                        settings.offsetDescendantRectToMyCoords(view, it)
                    }
                    val modeBounds = contentBounds(mode)
                    val hintsBounds = contentBounds(hints)
                    val targetScroll = ((modeBounds.centerY() + hintsBounds.centerY()) / 2f - settings.height / 2f)
                        .toInt().coerceIn(0, (settings.getChildAt(0).height - settings.height).coerceAtLeast(0))
                    settings.scrollTo(0, targetScroll)
                    scrolled = true
                }
            }
            if (!scrolled) android.os.SystemClock.sleep(50)
        }
        assertTrue("Settings should scroll to the input options", scrolled)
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
    private fun captureKeyPreviewEvidence(name: String, landscape: Boolean) {
        val before = editorText()
        val stable = assertHeight(landscape)
        var bounds: Rect? = null
        var localX = 0f
        var localY = 0f
        var canvasKeyboard: AeixKeyboardView? = null
        instrumentation.runOnMainSync {
            val view = WindowInspector.getGlobalWindowViews().firstNotNullOfOrNull { root ->
                findView(root) { it is AeixKeyboardView && it.isShown }
            } as? AeixKeyboardView ?: error("The Canvas keyboard is missing")
            val location = IntArray(2)
            view.getLocationOnScreen(location)
            bounds = Rect(location[0], location[1], location[0] + view.width, location[1] + view.height)
            localX = view.width * .05f
            localY = view.height * .125f
            canvasKeyboard = view
        }
        val keyboardBounds = requireNotNull(bounds)
        val down = android.os.SystemClock.uptimeMillis()
        fun dispatchNow(action: Int, x: Float = localX, y: Float = localY) {
            val event = MotionEvent.obtain(down, android.os.SystemClock.uptimeMillis(), action, x, y, 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            try {
                assertTrue("Synthetic key preview touch must reach the Canvas", canvasKeyboard!!.dispatchTouchEvent(event))
            } finally {
                event.recycle()
            }
        }
        fun dispatch(action: Int, x: Float = localX, y: Float = localY) =
            instrumentation.runOnMainSync { dispatchNow(action, x, y) }
        fun previewThenCancel(x: Float, label: String) = instrumentation.runOnMainSync {
            dispatchNow(MotionEvent.ACTION_DOWN, x)
            assertEquals("The preview must follow the active text key", label, canvasKeyboard!!.keyPreviewLabel)
            dispatchNow(MotionEvent.ACTION_CANCEL, x)
            assertNull("Cancelling a short preview must clear it", canvasKeyboard!!.keyPreviewLabel)
        }
        previewThenCancel(localX, "q")
        assertEditor(before)

        instrumentation.runOnMainSync {
            dispatchNow(MotionEvent.ACTION_DOWN)
            dispatchNow(MotionEvent.ACTION_MOVE, keyboardBounds.width() * .15f)
            assertNull("Sliding off a key should clear its preview", canvasKeyboard!!.keyPreviewLabel)
            dispatchNow(MotionEvent.ACTION_UP, keyboardBounds.width() * .15f)
        }
        assertEditor(before) // Sliding away cancels the original key.

        fun tapShift() {
            val x = keyboardBounds.width() * .075f
            val y = keyboardBounds.height() * .625f
            instrumentation.runOnMainSync {
                dispatchNow(MotionEvent.ACTION_DOWN, x, y)
                assertNull("Function keys do not show character previews", canvasKeyboard!!.keyPreviewLabel)
                dispatchNow(MotionEvent.ACTION_UP, x, y)
            }
        }
        tapShift()
        previewThenCancel(localX, "Q")
        android.os.SystemClock.sleep(android.view.ViewConfiguration.getDoubleTapTimeout().toLong() + 50)
        tapShift()

        val rightX = keyboardBounds.width() * .95f
        previewThenCancel(rightX, "p")
        instrumentation.runOnMainSync {
            dispatchNow(MotionEvent.ACTION_DOWN, rightX)
            dispatchNow(MotionEvent.ACTION_UP, rightX)
        }
        assertEditor(before + "p")
        setEditorText(before)
        assertSameBarBounds(stable, "Pressed-key preview")
        val directory = File(instrumentation.targetContext.getExternalFilesDir(null), "aeix-tests").apply { mkdirs() }
        File(directory, "key-preview-geometry.txt").appendText("$name bounds=$keyboardBounds localTouch=($localX,$localY)\n")
    }

    private fun assertPreviewPopupAboveKeyboard(keyboardBounds: Rect, expectedTipX: Int) {
        instrumentation.runOnMainSync { assertPreviewPopupAboveKeyboardOnMain(keyboardBounds, expectedTipX) }
    }

    /** Observe intermediate reveal frames and make sure long press never moves/resizes its popup. */
    private fun assertChoiceRevealKeepsWindowStill(expectedBounds: Rect, evidenceName: String) {
        val settled = CountDownLatch(1)
        val frames = linkedMapOf<String, RevealFrame>()
        val fractions = mutableListOf<Float>()
        var boundsStayedFixed = true
        lateinit var observer: ViewTreeObserver
        lateinit var listener: ViewTreeObserver.OnPreDrawListener
        instrumentation.runOnMainSync {
            val area = WindowInspector.getGlobalWindowViews().firstNotNullOfOrNull { root ->
                findView(root) { it is InputAreaView && it.isShown }
            } as? InputAreaView ?: error("The IME input area is missing during the reveal")
            val bubble = findPreviewBubble()
            observer = bubble.viewTreeObserver
            listener = ViewTreeObserver.OnPreDrawListener {
                if (area.keyPreviewGeometry?.bounds != expectedBounds) boundsStayedFixed = false
                val fraction = bubble.revealFraction
                fractions.add(fraction)
                val stage = when {
                    fraction == 0f -> "before"
                    fraction > .05f && fraction < .98f -> "reveal"
                    fraction >= .999f -> "open"
                    else -> null
                }
                if (stage != null) frames.getOrPut(stage) { captureRevealFrame(bubble) }
                if (stage == "open") settled.countDown()
                true
            }
            observer.addOnPreDrawListener(listener)
            bubble.invalidate()
        }
        try {
            settled.await(android.view.ViewConfiguration.getLongPressTimeout() + 1000L, TimeUnit.MILLISECONDS)
        } finally {
            instrumentation.runOnMainSync {
                if (observer.isAlive) observer.removeOnPreDrawListener(listener)
            }
        }
        for ((stage, frame) in frames) saveChoiceRevealFrame("$evidenceName-$stage", frame)
        assertTrue("The popup window must stay fixed throughout $evidenceName", boundsStayedFixed)
        assertTrue("Missing initial preview for $evidenceName: $fractions", "before" in frames)
        assertTrue("Missing intermediate reveal frame for $evidenceName: $fractions", "reveal" in frames)
        assertTrue("The reveal must settle for $evidenceName: $fractions", "open" in frames)
    }

    private fun awaitChoiceMenuOpen() {
        val deadline = android.os.SystemClock.uptimeMillis() +
            android.view.ViewConfiguration.getLongPressTimeout() + 1000L
        var fraction = 0f
        while (fraction < .999f && android.os.SystemClock.uptimeMillis() < deadline) {
            instrumentation.runOnMainSync { fraction = findVisiblePreviewBubble()?.revealFraction ?: 0f }
            if (fraction < .999f) android.os.SystemClock.sleep(12)
        }
        assertTrue("The long-press choices should finish expanding", fraction >= .999f)
    }

    /** Save the actual Canvas output, cropped to the visible bubble and its pointer. */
    private data class RevealFrame(val bitmap: Bitmap, val geometry: String)

    private fun captureRevealFrame(bubble: KeyPreviewBubbleView): RevealFrame {
        val body = bubble.paintedBodyBounds
        val padding = (4 * bubble.resources.displayMetrics.density + .5f).toInt()
        val bitmap = Bitmap.createBitmap(
            (body.width() + padding * 2).toInt().coerceAtLeast(1), bubble.height.coerceAtLeast(1),
            Bitmap.Config.ARGB_8888
        )
        val canvas = Canvas(bitmap)
        canvas.translate(padding - body.left, 0f)
        bubble.draw(canvas)
        val tip = bubble.tailTipOnScreen()
        return RevealFrame(bitmap, "fraction=${bubble.revealFraction} body=$body tip=$tip")
    }

    private fun saveChoiceRevealFrame(stage: String, frame: RevealFrame) {
        val directory = File(instrumentation.targetContext.getExternalFilesDir(null), "aeix-tests")
            .apply { mkdirs() }
        File(directory, "$stage.png").outputStream().use {
            frame.bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        File(directory, "key-preview-reveal-frames.txt").appendText("$stage ${frame.geometry}\n")
        frame.bitmap.recycle()
    }

    private fun assertPreviewPopupAboveKeyboardOnMain(keyboardBounds: Rect, expectedTipX: Int) {
        val area = WindowInspector.getGlobalWindowViews().firstNotNullOfOrNull { root ->
            findView(root) { it is InputAreaView && it.isShown }
        } as? InputAreaView ?: error("The IME input area is missing")
        val preview = area.keyPreviewGeometry ?: error("The floating key preview is missing")
        val bubble = WindowInspector.getGlobalWindowViews().firstNotNullOfOrNull { root ->
            findView(root) { it is KeyPreviewBubbleView && it.isShown }
        } as? KeyPreviewBubbleView ?: error("The key preview popup view is not attached")
        assertNotSame("The key preview must use its own popup window", area.rootView, bubble.rootView)
        val position = IntArray(2)
        bubble.getLocationOnScreen(position)
        val actualBounds = Rect(position[0], position[1], position[0] + bubble.width, position[1] + bubble.height)
        assertTrue("The full preview bubble must extend above the keyboard window: $actualBounds vs $keyboardBounds",
            actualBounds.top < keyboardBounds.top)
        assertTrue("The preview should retain its full body and pointer", actualBounds.height() >=
            (52 * instrumentation.targetContext.resources.displayMetrics.density).toInt())
        val actualTip = bubble.tailTipOnScreen()
        assertTrue("The pointer should stay centered over the pressed key",
            kotlin.math.abs(actualTip.first - expectedTipX) <= 1)
        assertTrue("The popup coordinates should match the reported geometry", preview.bounds == actualBounds)
    }

    private fun captureLongPressAlternateEvidence(
        name: String,
        landscape: Boolean,
        captureRevealFrames: Boolean = true,
        stayBeforeFraction: Float = .25f,
        switchAfterFraction: Float = .31f,
        stayBeforeSecondFraction: Float = .86f,
        switchAfterSecondFraction: Float = .90f
    ) {
        val target = instrumentation.targetContext
        val before = editorText()
        val originalContents = KeyboardLayoutPrefs.loadContents(target)
        val qId = "letters:TEXT:q"
        val pId = "letters:TEXT:p"
        var keyboardBounds = Rect()
        var key: AeixKeyboardView? = null
        var area: InputAreaView? = null
        var localX = 0f
        var localY = 0f
        var pX = 0f
        var downTime = android.os.SystemClock.uptimeMillis()
        try {
        KeyboardLayoutPrefs.saveContents(target, originalContents + mapOf(
            qId to (originalContents[qId] ?: KeyContent()).copy(longPressOptions = listOf("1", "q", "Q")),
            pId to (originalContents[pId] ?: KeyContent()).copy(longPressOptions = listOf("0", "p", "P"))
        ))
        val stable = assertHeight(landscape)
        instrumentation.runOnMainSync {
            area = WindowInspector.getGlobalWindowViews().firstNotNullOfOrNull { root ->
                findView(root) { it is InputAreaView && it.isShown }
            } as? InputAreaView ?: error("The IME input area is missing")
            key = findView(area!!) { it is AeixKeyboardView && it.isShown } as? AeixKeyboardView
                ?: error("The Canvas keyboard is missing")
            key!!.reloadCustomLayout()
            val location = IntArray(2)
            key!!.getLocationOnScreen(location)
            keyboardBounds = Rect(location[0], location[1], location[0] + key!!.width, location[1] + key!!.height)
            localX = key!!.width * .05f
            localY = key!!.height * .125f
            pX = key!!.width * .95f
            key!!.setKeyHintMode(InputModePrefs.FLYPY_SCHEMA, true)
            assertEquals("The double-pinyin key hint should differ from its long-press output",
                "iu", key!!.secondaryHintForLetter("q"))
        }
        fun dispatchNow(action: Int, x: Float = localX, y: Float = localY) {
            if (action == MotionEvent.ACTION_DOWN) downTime = android.os.SystemClock.uptimeMillis()
            val event = MotionEvent.obtain(downTime, android.os.SystemClock.uptimeMillis(), action, x, y, 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            try {
                assertTrue("Long-press test touch must reach the keyboard", key!!.dispatchTouchEvent(event))
            } finally {
                event.recycle()
            }
        }
        fun dispatch(action: Int, x: Float = localX, y: Float = localY) =
            instrumentation.runOnMainSync { dispatchNow(action, x, y) }
            instrumentation.runOnMainSync {
                dispatchNow(MotionEvent.ACTION_DOWN)
                dispatchNow(MotionEvent.ACTION_MOVE, key!!.width * .15f, localY)
                assertNull("Sliding off before the long-press threshold cancels the preview", key!!.keyPreviewLabel)
            }
            dispatch(MotionEvent.ACTION_UP, key!!.width * .15f, localY)
            assertEditor(before)

            instrumentation.runOnMainSync {
                dispatchNow(MotionEvent.ACTION_DOWN)
                assertEquals("The regular preview appears before the long-press threshold", "q", key!!.keyPreviewLabel)
            }
            var initialQPopupBounds = Rect()
            instrumentation.runOnMainSync {
                initialQPopupBounds = Rect(area!!.keyPreviewGeometry?.bounds
                    ?: error("The fixed preview popup bounds are missing"))
            }
            if (captureRevealFrames) assertChoiceRevealKeepsWindowStill(initialQPopupBounds, "$name-left")
            else awaitChoiceMenuOpen()
            var selectQUpperX = localX
            var selectQSlowX = localX
            var selectQEarlyX = localX
            var selectQSecondSlowX = localX
            var selectQSecondEarlyX = localX
            var qNextChoice = ""
            var qLastChoice = ""
            instrumentation.runOnMainSync {
                assertEquals("Holding q should show its configured symbol hint", "1", key!!.keyPreviewLabel)
                assertEquals("The floating bubble should show the long-press output", "1", findPreviewBubble().previewLabel)
                val geometry = area!!.keyPreviewGeometry ?: error("The choice bubble geometry is missing")
                val choices = geometry.choiceBounds
                assertEquals("The q key should expose its three configured long-press choices", 3, choices.size)
                val anchorPosition = geometry.choiceIndices.indexOf(key!!.keyPreviewAnchor()!!.anchorIndex)
                val nextPosition = if (anchorPosition < choices.lastIndex) anchorPosition + 1 else anchorPosition - 1
                val anchorCenter = choices[anchorPosition].exactCenterX()
                val step = kotlin.math.abs(choices[nextPosition].exactCenterX() - anchorCenter)
                val direction = if (nextPosition > anchorPosition) 1f else -1f
                selectQSlowX = geometry.tipX + direction * step * stayBeforeFraction - keyboardBounds.left
                selectQEarlyX = geometry.tipX + direction * step * switchAfterFraction - keyboardBounds.left
                selectQSecondSlowX = geometry.tipX + direction * step * stayBeforeSecondFraction - keyboardBounds.left
                selectQSecondEarlyX = geometry.tipX + direction * step * switchAfterSecondFraction - keyboardBounds.left
                qNextChoice = key!!.keyPreviewAnchor()!!.choices[geometry.choiceIndices[nextPosition]]
                qLastChoice = key!!.keyPreviewAnchor()!!.choices[geometry.choiceIndices.last()]
                val sensitivity = LongPressSelectionPrefs.sensitivityMultiplier(target)
                selectQUpperX = geometry.tipX + (choices[2].exactCenterX() - anchorCenter) / sensitivity - keyboardBounds.left
            }
            assertPreviewPopupAboveKeyboard(keyboardBounds, keyboardBounds.left + localX.toInt())
            screenshot(name)
            instrumentation.runOnMainSync {
                dispatchNow(MotionEvent.ACTION_MOVE, selectQSlowX, localY)
                assertEquals("The current choice stays selected before the early threshold", "1", key!!.keyPreviewLabel)
                dispatchNow(MotionEvent.ACTION_MOVE, selectQEarlyX, localY)
                assertEquals("A short swipe switches to the adjacent q choice", qNextChoice, key!!.keyPreviewLabel)
                dispatchNow(MotionEvent.ACTION_MOVE, selectQSecondSlowX, localY)
                assertEquals("The next choice stays selected before its threshold", qNextChoice, key!!.keyPreviewLabel)
                dispatchNow(MotionEvent.ACTION_MOVE, selectQSecondEarlyX, localY)
                assertEquals("Sensitivity scales travel across successive choices", qLastChoice, key!!.keyPreviewLabel)
                dispatchNow(MotionEvent.ACTION_MOVE, selectQUpperX, localY)
                dispatchNow(MotionEvent.ACTION_MOVE, selectQEarlyX, localY)
                assertEquals("Sliding back returns to the adjacent q choice", qNextChoice, key!!.keyPreviewLabel)
                dispatchNow(MotionEvent.ACTION_MOVE, selectQSlowX, localY)
                assertEquals("Sliding back to the anchor restores its q choice", "1", key!!.keyPreviewLabel)
                dispatchNow(MotionEvent.ACTION_MOVE, selectQUpperX, localY)
                assertEquals("The scaled swipe selects Q", "Q", key!!.keyPreviewLabel)
                assertEquals("The displayed highlight follows the selected choice", "Q", findPreviewBubble().previewLabel)
            }
            dispatch(MotionEvent.ACTION_UP, selectQUpperX, localY)
            assertEditor(before + "Q")
            assertSameBarBounds(stable, "Long-press choice selection")

            instrumentation.runOnMainSync { dispatchNow(MotionEvent.ACTION_DOWN, pX, localY) }
            var initialPPopupBounds = Rect()
            instrumentation.runOnMainSync {
                initialPPopupBounds = Rect(area!!.keyPreviewGeometry?.bounds
                    ?: error("The fixed right-side preview popup bounds are missing"))
            }
            if (captureRevealFrames) assertChoiceRevealKeepsWindowStill(initialPPopupBounds, "$name-right")
            else awaitChoiceMenuOpen()
            var selectPUpperX = pX
            var selectPSlowX = pX
            var selectPEarlyX = pX
            var selectPSecondSlowX = pX
            var selectPSecondEarlyX = pX
            instrumentation.runOnMainSync {
                assertEquals("The right edge key starts with its corner-symbol choice", "0", key!!.keyPreviewLabel)
                val geometry = area!!.keyPreviewGeometry ?: error("The right-edge choice bubble is missing")
                assertEquals(3, geometry.choiceBounds.size)
                assertEquals("Right-edge choices should mirror toward the keyboard interior", listOf(1, 2, 0),
                    geometry.choiceIndices)
                val tipX = keyboardBounds.left + pX.toInt()
                assertTrue("The default option should remain aligned with the key pointer",
                    geometry.choiceBounds[2].contains(tipX, geometry.choiceBounds[2].centerY()))
                val anchorPosition = geometry.choiceIndices.indexOf(key!!.keyPreviewAnchor()!!.anchorIndex)
                val nextPosition = anchorPosition - 1
                val anchorCenter = geometry.choiceBounds[anchorPosition].exactCenterX()
                val step = kotlin.math.abs(geometry.choiceBounds[nextPosition].exactCenterX() - anchorCenter)
                selectPSlowX = geometry.tipX - step * stayBeforeFraction - keyboardBounds.left
                selectPEarlyX = geometry.tipX - step * switchAfterFraction - keyboardBounds.left
                selectPSecondSlowX = geometry.tipX - step * stayBeforeSecondFraction - keyboardBounds.left
                selectPSecondEarlyX = geometry.tipX - step * switchAfterSecondFraction - keyboardBounds.left
                selectPUpperX = geometry.tipX - step / LongPressSelectionPrefs.sensitivityMultiplier(target) - keyboardBounds.left
            }
            assertPreviewPopupAboveKeyboard(keyboardBounds, keyboardBounds.left + pX.toInt())
            instrumentation.runOnMainSync {
                dispatchNow(MotionEvent.ACTION_MOVE, selectPSlowX, localY)
                assertEquals("The mirrored choice stays selected before the threshold", "0", key!!.keyPreviewLabel)
                dispatchNow(MotionEvent.ACTION_MOVE, selectPEarlyX, localY)
                assertEquals("A short inward swipe switches the mirrored p choice", "P", key!!.keyPreviewLabel)
                dispatchNow(MotionEvent.ACTION_MOVE, selectPSecondSlowX, localY)
                assertEquals("The next mirrored choice stays selected before its threshold", "P", key!!.keyPreviewLabel)
                dispatchNow(MotionEvent.ACTION_MOVE, selectPSecondEarlyX, localY)
                assertEquals("Sensitivity scales travel across successive mirrored choices", "p", key!!.keyPreviewLabel)
                dispatchNow(MotionEvent.ACTION_MOVE, selectPEarlyX, localY)
                assertEquals("Sliding back returns to the adjacent p choice", "P", key!!.keyPreviewLabel)
                dispatchNow(MotionEvent.ACTION_MOVE, selectPSlowX, localY)
                assertEquals("Sliding back to the anchor restores its p choice", "0", key!!.keyPreviewLabel)
                dispatchNow(MotionEvent.ACTION_MOVE, selectPUpperX, localY)
                assertEquals("The mirrored right-side option remains selectable", "P", key!!.keyPreviewLabel)
            }
            dispatch(MotionEvent.ACTION_UP, selectPUpperX, localY)
            assertEditor(before + "QP")

            instrumentation.runOnMainSync { dispatchNow(MotionEvent.ACTION_DOWN) }
            if (captureRevealFrames) {
                val cancelDeadline = android.os.SystemClock.uptimeMillis() +
                    android.view.ViewConfiguration.getLongPressTimeout() + 500L
                var cancelFrameFraction = 0f
                while ((cancelFrameFraction <= .02f || cancelFrameFraction >= .98f) &&
                    android.os.SystemClock.uptimeMillis() < cancelDeadline) {
                    instrumentation.runOnMainSync {
                        cancelFrameFraction = findPreviewBubble()?.revealFraction ?: 0f
                    }
                    if (cancelFrameFraction <= .02f || cancelFrameFraction >= .98f) android.os.SystemClock.sleep(12)
                }
                assertTrue("The cancellation case should reach an in-progress reveal",
                    cancelFrameFraction > .02f && cancelFrameFraction < .98f)
            } else awaitChoiceMenuOpen()
            instrumentation.runOnMainSync {
                assertEquals("A second hold should show the alternate", "1", key!!.keyPreviewLabel)
                assertEquals("The floating bubble should show the long-press output", "1", findPreviewBubble().previewLabel)
                dispatchNow(MotionEvent.ACTION_CANCEL)
                assertNull("Cancelling mid-reveal clears the active key preview", key!!.keyPreviewLabel)
                assertNull("Cancelling mid-reveal dismisses the popup", area!!.keyPreviewGeometry)
            }
            assertEditor(before + "QP")
            assertSameBarBounds(stable, "Long-press alternate key")
            screenshot("$name-committed")
        } finally {
            instrumentation.runOnMainSync {
                val cancel = MotionEvent.obtain(downTime, android.os.SystemClock.uptimeMillis(),
                    MotionEvent.ACTION_CANCEL, localX, localY, 0)
                cancel.source = InputDevice.SOURCE_TOUCHSCREEN
                try {
                    key?.dispatchTouchEvent(cancel)
                } finally {
                    cancel.recycle()
                }
                key?.setKeyHintMode(InputModePrefs.getSchema(instrumentation.targetContext),
                    InputModePrefs.getFlypyHintsEnabled(instrumentation.targetContext))
                KeyboardLayoutPrefs.saveContents(target, originalContents)
                key?.reloadCustomLayout()
            }
            setEditorText(before)
        }
    }

    private fun findPreviewBubble(): KeyPreviewBubbleView {
        return findVisiblePreviewBubble() ?: error("The key preview popup view is missing")
    }

    private fun findVisiblePreviewBubble(): KeyPreviewBubbleView? {
        return WindowInspector.getGlobalWindowViews().firstNotNullOfOrNull { root ->
            findView(root) { it is KeyPreviewBubbleView && it.isShown }
        } as? KeyPreviewBubbleView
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
        assertEquals("Cancellation before a tap or repeat must preserve text", afterSlideOut, afterCancel)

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
        val deadline = android.os.SystemClock.uptimeMillis() + timeout
        var actual = "<editor missing>"
        while (android.os.SystemClock.uptimeMillis() < deadline) {
            actual = runCatching { editorText() }.getOrDefault("<editor missing>")
            if (actual == expected) return
            android.os.SystemClock.sleep(50)
        }
        assertEquals("Editor contents", expected, actual)
    }
    private fun screenshot(name: String) {
        device.waitForIdle()
        instrumentation.waitForIdleSync()
        android.os.SystemClock.sleep(100) // Allow the Canvas frame to reach the display.
        val dir = File(instrumentation.targetContext.getExternalFilesDir(null), "aeix-tests")
        dir.mkdirs()
        assertTrue(device.takeScreenshot(File(dir, "$name.png")))
    }
    private fun assertHeight(landscape: Boolean, percent: Int = if (landscape)
        KeyboardHeightPrefs.DEFAULT_LANDSCAPE_PERCENT else KeyboardHeightPrefs.DEFAULT_PORTRAIT_PERCENT): Geometry {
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
                assertTrue("Input area must leave space above it for the editor", current!!.area.top > 0)
                assertTrue("The test editor must have a visible height", current.editor.height() > 0)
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

    private fun adjustHeightSlider(landscape: Boolean, percent: Int) {
        instrumentation.runOnMainSync {
            val description = if (landscape) "横屏输入区高度百分比" else "竖屏输入区高度百分比"
            val slider = WindowInspector.getGlobalWindowViews().firstNotNullOfOrNull { root ->
                findView(root) { it.contentDescription == description }
            } ?: error("$description slider is missing")
            assertTrue(slider.performAccessibilityAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id,
                Bundle().apply { putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, (percent - 20).toFloat()) }))
            val stored = if (landscape) KeyboardHeightPrefs.getLandscape(instrumentation.targetContext)
                else KeyboardHeightPrefs.getPortrait(instrumentation.targetContext)
            assertEquals("The $description slider must save its own percentage", percent, stored)
        }
    }

    private fun adjustLongPressSensitivity(value: Int) {
        instrumentation.runOnMainSync {
            val slider = WindowInspector.getGlobalWindowViews().firstNotNullOfOrNull { root ->
                findView(root) { it.contentDescription == "长按字符滑动灵敏度" }
            } ?: error("Long-press sensitivity slider is missing")
            val progress = value - LongPressSelectionPrefs.MIN_SENSITIVITY_TENTHS
            assertTrue("The long-press sensitivity slider must accept a new value",
                slider.performAccessibilityAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.id,
                    Bundle().apply { putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, progress.toFloat()) }))
            assertEquals("The sensitivity setting must be saved", value,
                LongPressSelectionPrefs.getSensitivityTenths(instrumentation.targetContext))
            val label = WindowInspector.getGlobalWindowViews().firstNotNullOfOrNull { root ->
                findView(root) { it is android.widget.TextView && it.text == "长按字符滑动灵敏度：${value / 10f}×" }
            }
            assertNotNull("The sensitivity label must show the saved value", label)
        }
    }

    private fun setLegacyLandscapeHeightPreference() {
        instrumentation.targetContext.getSharedPreferences("keyboard-layout", android.content.Context.MODE_PRIVATE)
            .edit()
            .putInt("height_percent_landscape", 34)
            .remove("landscape_default_49_migrated")
            .commit()
    }

    private fun selectLongPressCharacter(letter: Char, expected: List<String>, selected: String, evidence: String) {
        val bounds = keyboard()
        val before = editorText()
        val row: Int
        val fraction: Float
        when {
            letter in "qwertyuiop" -> { row = 0; fraction = ("qwertyuiop".indexOf(letter) + .5f) / 10 }
            letter in "asdfghjkl" -> { row = 1; fraction = ("asdfghjkl".indexOf(letter) + 1f) / 10 }
            else -> { row = 2; fraction = ("zxcvbnm".indexOf(letter) + 2f) / 10 }
        }
        val localX = bounds.width() * fraction
        val localY = bounds.height() * (row + .5f) / 4
        val downTime = android.os.SystemClock.uptimeMillis()
        var key: AeixKeyboardView? = null
        var area: InputAreaView? = null
        fun dispatch(action: Int, x: Float = localX) = instrumentation.runOnMainSync {
            val event = MotionEvent.obtain(downTime, android.os.SystemClock.uptimeMillis(), action, x, localY, 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            try { assertTrue(key!!.dispatchTouchEvent(event)) } finally { event.recycle() }
        }
        instrumentation.runOnMainSync {
            area = WindowInspector.getGlobalWindowViews().firstNotNullOfOrNull { root ->
                findView(root) { it is InputAreaView && it.isShown }
            } as? InputAreaView ?: error("Missing input area")
            key = findView(area!!) { it is AeixKeyboardView && it.isShown } as? AeixKeyboardView
                ?: error("Missing keyboard")
        }
        try {
            dispatch(MotionEvent.ACTION_DOWN)
            android.os.SystemClock.sleep(android.view.ViewConfiguration.getLongPressTimeout().toLong() + 180)
            var selectedX = localX
            instrumentation.runOnMainSync {
                assertEquals("The real key menu should follow the active language", expected, key!!.keyPreviewAnchor()?.choices)
                assertEquals("The default remains the corner symbol", expected.first(), key!!.keyPreviewLabel)
                val geometry = area!!.keyPreviewGeometry ?: error("Missing choice geometry")
                assertEquals(expected.size, geometry.choiceBounds.size)
                assertTrue("All options should fit on screen", geometry.bounds.left >= 0 &&
                    geometry.bounds.right <= key!!.resources.displayMetrics.widthPixels)
                val position = geometry.choiceIndices.indexOf(expected.indexOf(selected))
                assertTrue("The chosen character needs its own visible cell", position >= 0)
                val anchorPosition = geometry.choiceIndices.indexOf(key!!.keyPreviewAnchor()!!.anchorIndex)
                val anchorCenter = geometry.choiceBounds[anchorPosition].exactCenterX()
                val distance = geometry.choiceBounds[position].exactCenterX() - anchorCenter
                selectedX = geometry.tipX + distance / LongPressSelectionPrefs.sensitivityMultiplier(instrumentation.targetContext) - bounds.left
            }
            val originalGeometry = area!!.keyPreviewGeometry!!
            for (jitter in listOf(0f, 1f, -1f, 2f, -2f, 0f)) {
                dispatch(MotionEvent.ACTION_MOVE, localX + jitter)
                instrumentation.runOnMainSync {
                    assertEquals("Holding $letter with small touch jitter must keep its corner symbol",
                        expected.first(), key!!.keyPreviewLabel)
                    assertEquals("Menu selection must not move the popup window", originalGeometry.bounds,
                        area!!.keyPreviewGeometry!!.bounds)
                }
            }
            assertEditor(before)
            dispatch(MotionEvent.ACTION_MOVE, selectedX)
            instrumentation.runOnMainSync {
                assertEquals(selected, key!!.keyPreviewLabel)
                assertEquals(selected, findPreviewBubble().previewLabel)
            }
            screenshot(evidence)
            dispatch(MotionEvent.ACTION_UP, selectedX)
        } finally {
            dispatch(MotionEvent.ACTION_CANCEL)
        }
    }

    @Test(timeout = 180000) fun longPressChoiceSensitivityBothSides() {
        EmulatorUi.prepare(device)
        val target = instrumentation.targetContext
        val language = target.getSharedPreferences("input-language", android.content.Context.MODE_PRIVATE)
        val originalChinese = language.getBoolean("chinese", false)
        val originalContents = KeyboardLayoutPrefs.loadContents(target)
        val originalSensitivity = LongPressSelectionPrefs.getSensitivityTenths(target)
        try {
            instrumentation.runOnMainSync {
                language.edit().putBoolean("chinese", false).commit()
                PredictionPrefs.setEnabled(target, false)
                KeyboardLayoutPrefs.resetContents(target)
                KeyboardHeightPrefs.setPortrait(target, 34)
                KeyboardHeightPrefs.setLandscape(target, 59)
                LongPressSelectionPrefs.setSensitivityTenths(target, LongPressSelectionPrefs.DEFAULT_SENSITIVITY_TENTHS)
            }
            device.setOrientationNatural()
            device.executeShellCommand("ime enable org.aeix.ime/.AeixInputMethodService")
            device.executeShellCommand("ime set org.aeix.ime/.AeixInputMethodService")
            instrumentation.runOnMainSync {
                target.startActivity(android.content.Intent(target, KeyboardPreviewActivity::class.java)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK))
            }
            assertNotNull("The selection test editor must open",
                device.wait(Until.findObject(By.desc("Aeix test editor")), 15000))
            for (landscape in listOf(false, true)) {
                if (landscape) {
                    device.pressBack()
                    assertTrue("The keyboard should close before changing orientation",
                        device.wait(Until.gone(By.desc("Aeix keyboard")), 5000))
                    device.setOrientationLeft()
                    val editor = device.wait(Until.findObject(By.desc("Aeix test editor")), 10000)
                    assertNotNull("The test editor should remain visible after rotating", editor)
                    editor!!.click()
                }
                focusEditor()
                keyboard()
                setEditorText("")
                val name = if (landscape) "landscape-selection" else "portrait-selection"
                assertEquals("Sensitivity must survive Activity recreation",
                    LongPressSelectionPrefs.DEFAULT_SENSITIVITY_TENTHS,
                    LongPressSelectionPrefs.getSensitivityTenths(target))
                instrumentation.runOnMainSync {
                    val slider = WindowInspector.getGlobalWindowViews().firstNotNullOfOrNull { root ->
                        findView(root) { it.contentDescription == "长按字符滑动灵敏度" }
                    } as? android.widget.SeekBar ?: error("Recreated sensitivity slider is missing")
                    assertEquals("The recreated settings page must display the saved sensitivity", 7, slider.progress)
                }
                data class SensitivityCase(val value: Int, val before: Float, val after: Float, val beforeSecond: Float, val afterSecond: Float)
                for (case in listOf(
                    SensitivityCase(10, .48f, .52f, 1.48f, 1.52f),
                    SensitivityCase(25, .18f, .22f, .58f, .62f),
                    SensitivityCase(17, .27f, .32f, .86f, .90f)
                )) {
                    adjustLongPressSensitivity(case.value)
                    captureLongPressAlternateEvidence("$name-${case.value}", landscape,
                        captureRevealFrames = false, stayBeforeFraction = case.before,
                        switchAfterFraction = case.after, stayBeforeSecondFraction = case.beforeSecond,
                        switchAfterSecondFraction = case.afterSecond)
                }
            }
        } finally {
            instrumentation.runOnMainSync {
                language.edit().putBoolean("chinese", originalChinese).commit()
                KeyboardLayoutPrefs.saveContents(target, originalContents)
                LongPressSelectionPrefs.setSensitivityTenths(target, originalSensitivity)
            }
            device.setOrientationNatural()
            device.unfreezeRotation()
        }
    }

    @Test(timeout = 180000) fun longPressRevealBothSides() {
        EmulatorUi.prepare(device)
        val target = instrumentation.targetContext
        val language = target.getSharedPreferences("input-language", android.content.Context.MODE_PRIVATE)
        val originalChinese = language.getBoolean("chinese", false)
        val originalContents = KeyboardLayoutPrefs.loadContents(target)
        try {
            instrumentation.runOnMainSync {
                language.edit().putBoolean("chinese", false).commit()
                PredictionPrefs.setEnabled(target, false)
                KeyboardLayoutPrefs.resetContents(target)
                KeyboardHeightPrefs.setPortrait(target, 34)
                KeyboardHeightPrefs.setLandscape(target, 59)
            }
            device.setOrientationNatural()
            device.executeShellCommand("ime enable org.aeix.ime/.AeixInputMethodService")
            device.executeShellCommand("ime set org.aeix.ime/.AeixInputMethodService")
            instrumentation.runOnMainSync {
                target.startActivity(android.content.Intent(target, KeyboardPreviewActivity::class.java)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK))
            }
            assertNotNull("The animation test editor must open",
                device.wait(Until.findObject(By.desc("Aeix test editor")), 15000))
            for (landscape in listOf(false, true)) {
                if (landscape) device.setOrientationLeft()
                focusEditor()
                keyboard()
                setEditorText("")
                val name = if (landscape) "landscape-reveal" else "portrait-reveal"
                captureLongPressAlternateEvidence(name, landscape)
            }
        } finally {
            instrumentation.runOnMainSync {
                language.edit().putBoolean("chinese", originalChinese).commit()
                KeyboardLayoutPrefs.saveContents(target, originalContents)
            }
            device.setOrientationNatural()
            device.unfreezeRotation()
        }
    }

    @Test fun longPressMenusRespectLanguageAndContinuePinyin() {
        EmulatorUi.prepare(device)
        val target = instrumentation.targetContext
        val language = target.getSharedPreferences("input-language", android.content.Context.MODE_PRIVATE)
        val originalChinese = language.getBoolean("chinese", false)
        val originalSchema = InputModePrefs.getSchema(target)
        val originalHints = InputModePrefs.getFlypyHintsEnabled(target)
        val originalContents = KeyboardLayoutPrefs.loadContents(target)
        val originalSensitivity = LongPressSelectionPrefs.getSensitivityTenths(target)
        try {
            instrumentation.runOnMainSync {
                language.edit().putBoolean("chinese", false).commit()
                InputModePrefs.setSchema(target, InputModePrefs.FULL_PINYIN_SCHEMA)
                InputModePrefs.setFlypyHintsEnabled(target, true)
                PredictionPrefs.setEnabled(target, false)
                KeyboardLayoutPrefs.resetContents(target)
                KeyboardHeightPrefs.setPortrait(target, 34)
                KeyboardHeightPrefs.setLandscape(target, 59)
            }
            device.setOrientationNatural()
            device.executeShellCommand("ime enable org.aeix.ime/.AeixInputMethodService")
            device.executeShellCommand("ime set org.aeix.ime/.AeixInputMethodService")
            instrumentation.runOnMainSync {
                target.startActivity(android.content.Intent(target, KeyboardPreviewActivity::class.java)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK))
            }
            assertNotNull("The long-press test editor must open",
                device.wait(Until.findObject(By.desc("Aeix test editor")), 15000))
            focusEditor()
            keyboard()
            for (landscape in listOf(false, true)) {
                if (landscape) { device.setOrientationLeft(); focusEditor(); keyboard() }
                val stable = assertHeight(landscape)
                val orientation = if (landscape) "landscape" else "portrait"
                setEditorText("")
                selectLongPressCharacter('a', listOf("@", "a", "A", "à", "á", "â", "ã", "ä", "å", "æ"),
                    "ä", "$orientation-long-press-english-accents")
                assertEditor("ä")
                setEditorText("")
                tap(.075f, 2)
                selectLongPressCharacter('n', listOf("~", "n", "N", "ñ"), "ñ",
                    "$orientation-long-press-one-shot-shift")
                typePinyin("q")
                assertEditor("ñq")
                setEditorText("")
                tap(.28f, 3)
                typePinyin("n")
                assertEditor("n", timeout = 90000)
                selectLongPressCharacter('i', listOf("8", "i", "I", "ī", "í", "ǐ", "ì"),
                    "i", "$orientation-long-press-letter-composing")
                assertEditor("ni")
                awaitPreeditBounds("ni")
                typePinyin("hao")
                assertEditor("nihao")
                tap(.545f, 3)
                assertEditor("你好")

                data class LiteralCase(val letter: Char, val choices: List<String>, val chosen: String, val output: String)
                for (case in listOf(
                    LiteralCase('a', listOf("@", "a", "A", "ā", "á", "ǎ", "à"), "ā", "你ā"),
                    LiteralCase('m', listOf("\\", "m", "M"), "\\", "你\\"),
                    LiteralCase('q', listOf("1", "q", "Q"), "Q", "你Q")
                )) {
                    setEditorText("")
                    typePinyin("ni")
                    assertEditor("ni")
                    selectLongPressCharacter(case.letter, case.choices, case.chosen,
                        "$orientation-long-press-literal-${case.letter}")
                    assertEditor(case.output)
                    assertTrue("Literal alternates finish composition", device.wait(Until.gone(By.desc("Aeix candidates")), 5000))
                }

                for (sensitivity in listOf(10, 17, 25)) {
                    instrumentation.runOnMainSync { LongPressSelectionPrefs.setSensitivityTenths(target, sensitivity) }
                    for (case in listOf(
                        LiteralCase('u', listOf("7", "u", "U", "ū", "ú", "ǔ", "ù", "ü"), "7", "7"),
                        LiteralCase('v', listOf("?", "v", "V", "ü", "ǖ", "ǘ", "ǚ", "ǜ"), "?", "?")
                    )) {
                        setEditorText("")
                        selectLongPressCharacter(case.letter, case.choices, case.chosen,
                            "$orientation-long-press-stationary-${case.letter}-$sensitivity")
                        assertEditor(case.output)
                    }
                }
                instrumentation.runOnMainSync { LongPressSelectionPrefs.setSensitivityTenths(target, originalSensitivity) }

                setEditorText("")
                instrumentation.runOnMainSync { InputModePrefs.setSchema(target, InputModePrefs.FLYPY_SCHEMA) }
                awaitKeyboardSecondaryHint("q", "iu")
                typePinyin("nih")
                selectLongPressCharacter('c', listOf("\"", "c", "C"), "c", "$orientation-long-press-xiaohe")
                assertEditor("nihao", timeout = 90000)
                tap(.545f, 3)
                assertEditor("你好")
                instrumentation.runOnMainSync { InputModePrefs.setSchema(target, InputModePrefs.FULL_PINYIN_SCHEMA) }
                awaitKeyboardSecondaryHint("q", "1")
                tap(.28f, 3)
                assertSameBarBounds(stable, "Language-specific long-press menus")
            }
        } catch (failure: Throwable) {
            screenshot("long-press-language-failure")
            throw failure
        } finally {
            instrumentation.runOnMainSync {
                KeyboardLayoutPrefs.saveContents(target, originalContents)
                language.edit().putBoolean("chinese", originalChinese).commit()
                InputModePrefs.setSchema(target, originalSchema)
                InputModePrefs.setFlypyHintsEnabled(target, originalHints)
                LongPressSelectionPrefs.setSensitivityTenths(target, originalSensitivity)
            }
            device.setOrientationNatural()
            device.unfreezeRotation()
        }
    }

    @Test(timeout = 120000) fun addressAndTerminalEditorsAllowPinyin() {
        EmulatorUi.prepare(device)
        val target = instrumentation.targetContext
        val language = target.getSharedPreferences(InputLanguagePrefs.FILE, android.content.Context.MODE_PRIVATE)
        val originalChinese = language.getBoolean(InputLanguagePrefs.CHINESE_KEY, false)
        val originalAutoEnglish = InputLanguagePrefs.autoEnglishForAddressFields(target)
        val originalSchema = InputModePrefs.getSchema(target)
        val originalPrediction = PredictionPrefs.isEnabled(target)
        val originalContents = KeyboardLayoutPrefs.loadContents(target)
        val originalPortraitHeight = KeyboardHeightPrefs.getPortrait(target)
        val originalLandscapeHeight = KeyboardHeightPrefs.getLandscape(target)
        try {
            instrumentation.runOnMainSync {
                InputLanguagePrefs.setChinese(target, false)
                InputLanguagePrefs.setAutoEnglishForAddressFields(target, true)
                InputModePrefs.setSchema(target, InputModePrefs.FULL_PINYIN_SCHEMA)
                PredictionPrefs.setEnabled(target, false)
                KeyboardLayoutPrefs.resetContents(target)
                KeyboardHeightPrefs.setPortrait(target, 34)
                KeyboardHeightPrefs.setLandscape(target, 59)
            }
            device.setOrientationNatural()
            device.executeShellCommand("ime enable org.aeix.ime/.AeixInputMethodService")
            device.executeShellCommand("ime set org.aeix.ime/.AeixInputMethodService")
            instrumentation.runOnMainSync {
                target.startActivity(android.content.Intent(target, KeyboardPreviewActivity::class.java)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK))
            }
            assertNotNull("The input-policy test editor must open",
                device.wait(Until.findObject(By.desc("Aeix test editor")), 15000))

            fun setEditorType(inputType: Int, action: Int) {
                instrumentation.runOnMainSync {
                    val editor = testEditor()
                    editor.setText("")
                    editor.setRawInputType(inputType)
                    editor.imeOptions = action
                    editor.setSelection(0)
                    (editor.context.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as InputMethodManager)
                        .restartInput(editor)
                }
                focusEditor()
                keyboard()
            }

            fun awaitChineseMode() {
                val deadline = android.os.SystemClock.uptimeMillis() + 5000
                while (!InputLanguagePrefs.isChinese(target) && android.os.SystemClock.uptimeMillis() < deadline) {
                    android.os.SystemClock.sleep(50)
                }
                assertTrue("Choosing pinyin must update the active language", InputLanguagePrefs.isChinese(target))
            }

            fun awaitEditorText(expected: String) {
                val deadline = android.os.SystemClock.uptimeMillis() + 5000
                while (editorText() != expected && android.os.SystemClock.uptimeMillis() < deadline) {
                    android.os.SystemClock.sleep(50)
                }
                assertEquals(expected, editorText())
            }

            setEditorType(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI,
                android.view.inputmethod.EditorInfo.IME_ACTION_GO)
            clickDescription("更多工具")
            clickDescription("输入方式")
            assertTrue("Dedicated URL fields should begin in English by default",
                device.wait(Until.hasObject(By.text("✓ 英文")), 5000))
            assertTrue("Address fields must retain the Chinese input choices",
                device.wait(Until.hasObject(By.desc("全拼")), 5000))
            assertTrue("Address fields must retain the Xiaohe input choice",
                device.wait(Until.hasObject(By.desc("小鹤双拼")), 5000))
            clickDescription("全拼")
            awaitChineseMode()
            instrumentation.runOnMainSync {
                (testEditor().context.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as InputMethodManager)
                    .restartInput(testEditor())
            }
            focusEditor()
            keyboard()
            typePinyin("nihao")
            assertTrue("Pinyin must compose in a URL editor",
                device.wait(Until.hasObject(By.desc("候选 1 你好")), 90000))
            device.findObject(By.desc("候选 1 你好")).click()
            awaitEditorText("你好")

            instrumentation.runOnMainSync {
                val original = testEditor()
                val parent = original.parent as ViewGroup
                val index = parent.indexOfChild(original)
                val params = original.layoutParams
                parent.removeView(original)
                parent.addView(TerminalTestEditText(original.context), index, params)
                val terminalEditor = testEditor()
                terminalEditor.requestFocus()
                (terminalEditor.context.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as InputMethodManager)
                    .restartInput(terminalEditor)
            }
            focusEditor()
            keyboard()
            clickDescription("更多工具")
            clickDescription("输入方式")
            assertTrue("TYPE_NULL terminal editors must retain the Chinese input choices",
                device.wait(Until.hasObject(By.desc("全拼")), 5000))
            assertTrue("Terminal editors must inherit the language selected in the previous field",
                device.wait(Until.hasObject(By.text("✓ 全拼")), 5000))
            clickDescription("全拼")
            awaitChineseMode()
            typePinyin("nihao")
            assertEquals("Terminal preedit must not depend on editable composing text", "", editorText())
            assertTrue("Pinyin must compose while the editor reports TYPE_NULL",
                device.wait(Until.hasObject(By.desc("候选 1 你好")), 90000))
            device.findObject(By.desc("候选 1 你好")).click()
            awaitEditorText("你好")
        } finally {
            instrumentation.runOnMainSync {
                InputLanguagePrefs.setChinese(target, originalChinese)
                InputLanguagePrefs.setAutoEnglishForAddressFields(target, originalAutoEnglish)
                InputModePrefs.setSchema(target, originalSchema)
                PredictionPrefs.setEnabled(target, originalPrediction)
                KeyboardLayoutPrefs.saveContents(target, originalContents)
                KeyboardHeightPrefs.setPortrait(target, originalPortraitHeight)
                KeyboardHeightPrefs.setLandscape(target, originalLandscapeHeight)
            }
            device.setOrientationNatural()
            device.unfreezeRotation()
        }
    }

    @Test(timeout = 180000) fun manualLanguageSurvivesAsciiEditorRecreation() {
        EmulatorUi.prepare(device)
        val target = instrumentation.targetContext
        val choices = target.getSharedPreferences(EditorLanguagePrefs.FILE, Context.MODE_PRIVATE)
        val originalChoices = choices.all.mapValues { it.value as Boolean }
        val originalChinese = InputLanguagePrefs.isChinese(target)
        val originalSchema = InputModePrefs.getSchema(target)
        val originalPrediction = PredictionPrefs.isEnabled(target)
        val originalContents = KeyboardLayoutPrefs.loadContents(target)
        val asciiOptions = EditorInfo.IME_ACTION_SEND or EditorInfo.IME_FLAG_FORCE_ASCII
        val editorId = 0x00ae1951
        try {
            instrumentation.runOnMainSync {
                choices.edit().clear().commit()
                InputLanguagePrefs.setChinese(target, true)
                InputModePrefs.setSchema(target, InputModePrefs.FULL_PINYIN_SCHEMA)
                PredictionPrefs.setEnabled(target, false)
                KeyboardLayoutPrefs.resetContents(target)
                target.startActivity(android.content.Intent(target, KeyboardPreviewActivity::class.java)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK))
            }
            device.setOrientationNatural()
            device.executeShellCommand("ime enable org.aeix.ime/.AeixInputMethodService")
            device.executeShellCommand("ime set org.aeix.ime/.AeixInputMethodService")
            assertNotNull("The editor-language fixture must open",
                device.wait(Until.findObject(By.desc("Aeix test editor")), 15000))
            focusEditor()
            keyboard()

            fun recreateEditor(inputType: Int = InputType.TYPE_CLASS_TEXT,
                options: Int = asciiOptions, fieldId: Int = editorId) {
                instrumentation.runOnMainSync {
                    val editor = testEditor()
                    (editor.context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
                        .hideSoftInputFromWindow(editor.windowToken, 0)
                }
                assertTrue("The keyboard must close before recreating the input field",
                    device.wait(Until.gone(By.desc("Aeix keyboard")), 8000))
                instrumentation.runOnMainSync {
                    val original = testEditor()
                    val parent = original.parent as ViewGroup
                    val index = parent.indexOfChild(original)
                    val params = original.layoutParams
                    parent.removeView(original)
                    val replacement = EditText(original.context).apply {
                        id = fieldId
                        contentDescription = "Aeix test editor"
                        setTextSize(20f)
                        setRawInputType(inputType)
                        imeOptions = options or EditorInfo.IME_FLAG_NO_EXTRACT_UI
                    }
                    parent.addView(replacement, index, params)
                    replacement.requestFocus()
                    (replacement.context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
                        .restartInput(replacement)
                }
                focusEditor()
                keyboard()
            }

            fun awaitToolsClosed() {
                val deadline = android.os.SystemClock.uptimeMillis() + 8000
                while (android.os.SystemClock.uptimeMillis() < deadline) {
                    var closed = false
                    instrumentation.runOnMainSync {
                        val area = WindowInspector.getGlobalWindowViews().firstNotNullOfOrNull { root ->
                            findView(root) { it is InputAreaView && it.isShown }
                        } as? InputAreaView
                        closed = area != null && !area.isToolPanelShown && !area.isToolPanelAnimating
                    }
                    if (closed) return
                    android.os.SystemClock.sleep(50)
                }
                fail("The input-mode drawer must finish closing before typing")
            }

            fun assertMode(expected: String) {
                clickDescription("更多工具")
                clickDescription("输入方式")
                assertTrue("The recreated editor must select $expected",
                    device.wait(Until.hasObject(By.text("✓ $expected")), 5000))
                clickDescription("输入方式")
                awaitToolsClosed()
            }

            recreateEditor()
            assertMode("英文")
            clickDescription("更多工具")
            clickDescription("输入方式")
            clickDescription("全拼")
            awaitToolsClosed()
            val key = EditorInputPolicy.classify(InputType.TYPE_CLASS_TEXT, asciiOptions)
                .languagePreferenceKey(target.packageName, editorId, null, InputType.TYPE_CLASS_TEXT, asciiOptions)
            assertTrue("Manual Chinese selection must be saved", InputLanguagePrefs.isChinese(target))
            assertEquals(true, EditorLanguagePrefs.get(target, key))
            repeat(2) {
                recreateEditor()
                assertMode("全拼")
            }
            typePinyin("nihao")
            assertTrue("Chinese must still compose after full editor recreation",
                device.wait(Until.hasObject(By.desc("候选 1 你好")), 90000))
            clickDescription("候选 1 你好")
            assertEditor("你好")

            recreateEditor(fieldId = editorId + 1)
            assertMode("英文")
            recreateEditor()
            assertMode("全拼")
            recreateEditor(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,
                EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_FORCE_ASCII)
            assertMode("英文")
            recreateEditor()
            assertMode("全拼")

            tap(.28f, 3)
            val languageDeadline = android.os.SystemClock.uptimeMillis() + 5000
            while (InputLanguagePrefs.isChinese(target) && android.os.SystemClock.uptimeMillis() < languageDeadline) {
                android.os.SystemClock.sleep(50)
            }
            assertFalse("The language key must save an explicit English selection", InputLanguagePrefs.isChinese(target))
            assertEquals(false, EditorLanguagePrefs.get(target, key))
            instrumentation.runOnMainSync { InputLanguagePrefs.setChinese(target, true) }
            recreateEditor()
            assertMode("英文")
            assertFalse("Editor language choices must not be included in portable settings backups",
                SettingsBackupPolicy.fields.any { it.file == EditorLanguagePrefs.FILE })
            val directory = File(target.getExternalFilesDir(null), "aeix-tests").apply { mkdirs() }
            File(directory, "editor-language-reopen.txt").writeText(
                "asciiDefault=true recreatedChinese=true pinyinCommit=true separateField=true " +
                    "separatePassword=true explicitEnglish=true backupExcluded=true\n")
        } catch (failure: Throwable) {
            screenshot("editor-language-reopen-failure")
            throw failure
        } finally {
            instrumentation.runOnMainSync {
                val restore = choices.edit().clear()
                originalChoices.forEach { (key, value) -> restore.putBoolean(key, value) }
                restore.commit()
                InputLanguagePrefs.setChinese(target, originalChinese)
                InputModePrefs.setSchema(target, originalSchema)
                PredictionPrefs.setEnabled(target, originalPrediction)
                KeyboardLayoutPrefs.saveContents(target, originalContents)
            }
            device.setOrientationNatural()
            device.unfreezeRotation()
        }
    }

    @Test(timeout = 180000) fun pinyinPreeditVisibilitySwitchControlsEditorComposition() {
        EmulatorUi.prepare(device)
        val target = instrumentation.targetContext
        val oldChinese = InputLanguagePrefs.isChinese(target)
        val oldVisible = InputLanguagePrefs.showPinyinInEditor(target)
        val oldPrediction = PredictionPrefs.isEnabled(target)
        try {
            InputLanguagePrefs.setChinese(target, true)
            InputLanguagePrefs.setShowPinyinInEditor(target, false)
            PredictionPrefs.setEnabled(target, false)
            device.setOrientationNatural()
            device.executeShellCommand("ime enable org.aeix.ime/.AeixInputMethodService")
            device.executeShellCommand("ime set org.aeix.ime/.AeixInputMethodService")
            instrumentation.runOnMainSync {
                target.startActivity(android.content.Intent(target, KeyboardPreviewActivity::class.java)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK))
            }
            assertNotNull(device.wait(Until.findObject(By.desc("Aeix test editor")), 15000))
            focusEditor()
            keyboard()
            assertFalse("The switch should reflect the saved disabled state", pinyinSwitchForTest().isChecked)
            typePinyin("nihao")
            assertTrue("Candidates should remain available", device.wait(Until.hasObject(By.desc("候选 1 你好")), 90000))
            assertEquals("Hidden pinyin must not appear in the editor", "", editorText())
            device.findObject(By.desc("候选 1 你好")).click()
            awaitEditorTextForTest("你好")
            instrumentation.runOnMainSync { pinyinSwitchForTest().isChecked = true }
            val settingDeadline = android.os.SystemClock.uptimeMillis() + 5000
            while (!InputLanguagePrefs.showPinyinInEditor(target) && android.os.SystemClock.uptimeMillis() < settingDeadline) {
                android.os.SystemClock.sleep(50)
            }
            assertTrue(InputLanguagePrefs.showPinyinInEditor(target))
            setEditorText("")
            typePinyin("nihao")
            awaitEditorTextForTest("nihao")
        } finally {
            InputLanguagePrefs.setChinese(target, oldChinese)
            InputLanguagePrefs.setShowPinyinInEditor(target, oldVisible)
            PredictionPrefs.setEnabled(target, oldPrediction)
            device.setOrientationNatural()
            device.unfreezeRotation()
        }
    }

    private fun pinyinSwitchForTest(): android.widget.Switch {
        val view = WindowInspector.getGlobalWindowViews().firstNotNullOfOrNull { root ->
            findView(root) { it.contentDescription == "输入框显示拼音" }
        }
        return view as? android.widget.Switch ?: error("Pinyin visibility switch is missing")
    }

    private fun awaitEditorTextForTest(expected: String) {
        val deadline = android.os.SystemClock.uptimeMillis() + 5000
        while (editorText() != expected && android.os.SystemClock.uptimeMillis() < deadline) android.os.SystemClock.sleep(50)
        assertEquals(expected, editorText())
    }

    @Test fun numericAndPhoneFieldsUseTheirOwnKeypads() {
        EmulatorUi.prepare(device)
        val target = instrumentation.targetContext
        val oldChinese = InputLanguagePrefs.isChinese(target)
        val pagePrefs = target.getSharedPreferences("keyboard-pages", Context.MODE_PRIVATE)
        val oldPageState = pagePrefs.all
        try {
            pagePrefs.edit().clear()
                .putInt("symbol_category", 1)
                .putString("symbol_category_name", "数字")
                .putString("symbol_page_数字", "2")
                .commit()
            val migratedSequenceCategory = KeyboardLayout.symbolCategories.indexOf("序号")
            assertEquals(migratedSequenceCategory, KeyboardPagePrefs.category(target))
            assertEquals(2f, KeyboardPagePrefs.symbolOffset(target, migratedSequenceCategory), .01f)
            pagePrefs.edit().clear().putInt("symbol_category", 2).commit()
            assertEquals(KeyboardLayout.symbolCategories.indexOf("英文"), KeyboardPagePrefs.category(target))
            pagePrefs.edit().clear().putInt("symbol_category", 0).commit()
            InputLanguagePrefs.setChinese(target, false)
            device.setOrientationNatural()
            device.executeShellCommand("ime enable org.aeix.ime/.AeixInputMethodService")
            device.executeShellCommand("ime set org.aeix.ime/.AeixInputMethodService")
            device.executeShellCommand("am start -W -n org.aeix.ime/.KeyboardPreviewActivity")
            assertNotNull(device.wait(Until.findObject(By.desc("Aeix test editor")), 15000))
            focusEditor()

            val numberType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED or
                InputType.TYPE_NUMBER_FLAG_DECIMAL
            setEditorInputType(numberType)
            awaitKeyboardPage(KeyboardPage.NUMERIC)
            screenshot("numeric-keypad")
            setEditorText("")
            tap(.26f, 0)
            tap(.5f, 1)
            tap(.74f, 2)
            tap(.5f, 3)
            tap(5.5f / 7, 3)
            assertEditor("1590.")
            tap(.5f / 7, 3)
            awaitKeyboardPage(KeyboardPage.LETTERS)
            tap(.075f, 3)
            awaitKeyboardPage(KeyboardPage.NUMERIC)

            setEditorText("")
            setEditorInputType(InputType.TYPE_CLASS_PHONE)
            awaitKeyboardPage(KeyboardPage.PHONE)
            screenshot("phone-keypad")
            tap(.5f, 0)
            tap(.5f, 3)
            tapFraction(.07f, .28f)
            assertEditor("20#")
            tap(.5f / 7, 3)
            awaitKeyboardPage(KeyboardPage.LETTERS)
            tap(.075f, 3)
            awaitKeyboardPage(KeyboardPage.PHONE)
            tap(.5f / 7, 3)
            awaitKeyboardPage(KeyboardPage.LETTERS)
            setEditorInputType(InputType.TYPE_CLASS_TEXT)
            awaitKeyboardPage(KeyboardPage.LETTERS)
            setEditorText("20#")
            tap(.05f, 0)
            awaitEditorTextForTest("20#q")
            repeat(3) {
                setEditorText("20#")
                setEditorInputType(InputType.TYPE_CLASS_PHONE)
                awaitKeyboardPage(KeyboardPage.PHONE)
                tap(.5f / 7, 3)
                awaitKeyboardPage(KeyboardPage.LETTERS)
                setEditorInputType(InputType.TYPE_CLASS_TEXT)
                awaitKeyboardPage(KeyboardPage.LETTERS)
                setEditorText("20#")
                tap(.05f, 0)
                awaitEditorTextForTest("20#q")
            }
        } finally {
            runCatching {
                instrumentation.runOnMainSync {
                    val editor = testEditor()
                    editor.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
                    editor.imeOptions = EditorInfo.IME_ACTION_NONE
                    editor.setText("")
                    val manager = editor.context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                    manager.restartInput(editor)
                }
            }
            InputLanguagePrefs.setChinese(target, oldChinese)
            pagePrefs.edit().clear().apply()
            oldPageState.forEach { (key, value) ->
                when (value) {
                    is String -> pagePrefs.edit().putString(key, value).apply()
                    is Int -> pagePrefs.edit().putInt(key, value).apply()
                    is Boolean -> pagePrefs.edit().putBoolean(key, value).apply()
                }
            }
            device.setOrientationNatural()
            device.unfreezeRotation()
        }
    }

    @Test fun symbolGroupsPageHorizontallyAndSwitchByTapAndSwipe() {
        EmulatorUi.prepare(device)
        val target = instrumentation.targetContext
        val oldChinese = InputLanguagePrefs.isChinese(target)
        val pagePrefs = target.getSharedPreferences("keyboard-pages", Context.MODE_PRIVATE)
        val layoutPrefs = target.getSharedPreferences(KeyboardLayoutPrefs.FILE, Context.MODE_PRIVATE)
        val oldCustomContents = layoutPrefs.getString(KeyboardLayoutPrefs.CONTENT_KEY, null)
        val oldPageState = pagePrefs.all
        try {
            layoutPrefs.edit().putString(KeyboardLayoutPrefs.CONTENT_KEY,
                """{"symbols:0:TEXT:，":{"text":"，旧"},"symbols:3:TEXT:㊀":{"text":"㊀旧"},"symbols:24:TEXT:☢":{"text":"☢旧"},"symbols:分数:TEXT:½":{"text":"½自定义"},"symbols:星形:TEXT:★":{"text":"★自定义"}}""").commit()
            val migratedContents = KeyboardLayoutPrefs.loadContents(target)
            assertEquals("，旧", migratedContents["symbols:中文:TEXT:，"]?.text)
            assertEquals("㊀旧", migratedContents["symbols:序号:TEXT:㊀"]?.text)
            assertEquals("☢旧", migratedContents["symbols:杂项:TEXT:☢"]?.text)
            assertEquals("½自定义", migratedContents["symbols:数学:TEXT:½"]?.text)
            assertEquals("★自定义", migratedContents["symbols:图案:TEXT:★"]?.text)
            assertEquals("The current category name is part of each stable layout ID",
                "symbols:常用:TEXT:，",
                KeyboardLayout.cells(360f, 240f, KeyboardPage.SYMBOLS).first { it.key.label == "，" }.key.id)
            pagePrefs.edit().clear().commit()
            pagePrefs.edit().putInt("symbol_category", 24)
                .putString("symbol_category_name", "常用")
                .putString("symbol_page_常用", "2").commit()
            val miscellaneousCategory = KeyboardLayout.symbolCategories.indexOf("杂项")
            assertEquals(miscellaneousCategory, KeyboardPagePrefs.category(target))
            assertEquals(2f, KeyboardPagePrefs.symbolOffset(target, miscellaneousCategory), .01f)

            pagePrefs.edit().clear().commit()
            pagePrefs.edit().putInt("symbol_category", 1)
                .putString("symbol_category_name", "数字")
                .putString("symbol_page_数字", "2").commit()
            val migratedSequenceCategory = KeyboardLayout.symbolCategories.indexOf("序号")
            assertEquals(migratedSequenceCategory, KeyboardPagePrefs.category(target))
            assertEquals(2f, KeyboardPagePrefs.symbolOffset(target, migratedSequenceCategory), .01f)
            pagePrefs.edit().clear().putInt("symbol_categories_version", 1)
                .putString("symbol_category_name", "星形")
                .putString("symbol_page_星形", "2").commit()
            val patternCategory = KeyboardLayout.symbolCategories.indexOf("图案")
            assertEquals(patternCategory, KeyboardPagePrefs.category(target))
            assertEquals(2f, KeyboardPagePrefs.symbolOffset(target, patternCategory), .01f)
            pagePrefs.edit().clear().putInt("symbol_categories_version", 1)
                .putString("symbol_category_name", "分数")
                .putString("symbol_page_分数", "1").commit()
            val mathematicsCategory = KeyboardLayout.symbolCategories.indexOf("数学")
            assertEquals(mathematicsCategory, KeyboardPagePrefs.category(target))
            assertEquals(1f, KeyboardPagePrefs.symbolOffset(target, mathematicsCategory), .01f)
            pagePrefs.edit().clear().putInt("symbol_categories_version", 1)
                .putString("symbol_category_name", "常用")
                .putString("symbol_page_常用", "2").commit()
            val commonCategory = KeyboardLayout.symbolCategories.indexOf("常用")
            assertEquals(commonCategory, KeyboardPagePrefs.category(target))
            assertEquals(2f, KeyboardPagePrefs.symbolOffset(target, commonCategory), .01f)
            pagePrefs.edit().clear().putInt("symbol_category", 2).commit()
            assertEquals(KeyboardLayout.symbolCategories.indexOf("英文"), KeyboardPagePrefs.category(target))
            pagePrefs.edit().clear().commit()
            InputLanguagePrefs.setChinese(target, false)
            val chineseCategory = KeyboardLayout.symbolCategories.indexOf("中文")
            val englishCategory = KeyboardLayout.symbolCategories.indexOf("英文")
            val bracketCategory = KeyboardLayout.symbolCategories.indexOf("括号")
            val sequenceCategory = KeyboardLayout.symbolCategories.indexOf("序号")
            KeyboardPagePrefs.rememberCategory(target, chineseCategory)
            device.setOrientationNatural()
            device.executeShellCommand("ime enable org.aeix.ime/.AeixInputMethodService")
            device.executeShellCommand("ime set org.aeix.ime/.AeixInputMethodService")
            device.executeShellCommand("am start -W -n org.aeix.ime/.KeyboardPreviewActivity")
            assertNotNull(device.wait(Until.findObject(By.desc("Aeix test editor")), 15000))
            focusEditor()
            setEditorText("")
            tap(.075f, 3)
            awaitKeyboardPage(KeyboardPage.SYMBOLS)

            val finalChinesePage = KeyboardLayout.maxSymbolPage(chineseCategory).toInt()
            repeat(finalChinesePage) { expectedPage ->
                swipeKeyboard(.75f, .33f, .25f, .33f, steps = 5)
                android.os.SystemClock.sleep(220)
                assertEquals("A left swipe advances within the current group", expectedPage + 1, keyboardSymbolPage())
            }
            assertEditor("")
            screenshot("symbol-group-last-page")

            swipeKeyboard(.35f, .33f, .05f, .33f, steps = 5)
            android.os.SystemClock.sleep(220)
            assertEquals("A left swipe after Chinese punctuation enters English punctuation", englishCategory,
                keyboardSymbolCategory())
            assertEquals(KeyboardPage.SYMBOLS, keyboardPage())
            tapFraction(.05f, .2f)
            assertEditor(",")
            assertEquals(listOf(","), KeyboardPagePrefs.recentSymbols(target).take(1))
            tapFraction(.95f, .685f)
            assertEditor("")
            selectSymbolCategory("最近")
            assertEquals(SymbolCatalog.RECENT_CATEGORY_INDEX, keyboardSymbolCategory())
            tapFraction(.05f, .2f)
            assertEditor(",")
            selectSymbolCategory("英文")
            assertEquals(englishCategory, keyboardSymbolCategory())
            tapFraction(.95f, .685f)

            repeat(KeyboardLayout.maxSymbolPage(englishCategory).toInt()) {
                swipeKeyboard(.75f, .33f, .25f, .33f, steps = 5)
                android.os.SystemClock.sleep(220)
            }
            swipeKeyboard(.35f, .33f, .05f, .33f, steps = 5)
            android.os.SystemClock.sleep(220)
            assertEquals("A left swipe after English punctuation enters brackets", bracketCategory,
                keyboardSymbolCategory())
            tapFraction(.05f, .2f)
            assertEditor("(")
            tapFraction(.95f, .685f)

            selectSymbolCategory("序号")
            assertEquals(sequenceCategory, keyboardSymbolCategory())
            tapFraction(.05f, .2f)
            assertEditor("⓪")
            screenshot("symbol-group-special-numerals")
            tapFraction(.27f, .875f)
            awaitKeyboardPage(KeyboardPage.NUMERIC)
            tapFraction(.317f, .875f)
            awaitKeyboardPage(KeyboardPage.SYMBOLS)
            assertEquals("The numeric page returns to the last symbol group", sequenceCategory, keyboardSymbolCategory())
            tapFraction(.075f, .875f)
            awaitKeyboardPage(KeyboardPage.LETTERS)
            tap(.075f, 3)
            awaitKeyboardPage(KeyboardPage.SYMBOLS)
            assertEquals("The symbol page restores the last group", sequenceCategory, keyboardSymbolCategory())
        } finally {
            runCatching {
                instrumentation.runOnMainSync {
                    val editor = testEditor()
                    editor.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
                    editor.imeOptions = EditorInfo.IME_ACTION_NONE
                    editor.setText("")
                    val manager = editor.context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                    manager.restartInput(editor)
                }
            }
            InputLanguagePrefs.setChinese(target, oldChinese)
            if (oldCustomContents == null) layoutPrefs.edit().remove(KeyboardLayoutPrefs.CONTENT_KEY).commit()
            else layoutPrefs.edit().putString(KeyboardLayoutPrefs.CONTENT_KEY, oldCustomContents).commit()
            pagePrefs.edit().clear().apply()
            oldPageState.forEach { (key, value) ->
                when (value) {
                    is String -> pagePrefs.edit().putString(key, value).apply()
                    is Int -> pagePrefs.edit().putInt(key, value).apply()
                    is Boolean -> pagePrefs.edit().putBoolean(key, value).apply()
                }
            }
            device.setOrientationNatural()
            device.unfreezeRotation()
        }
    }

    @Test fun realImePortraitAndLandscape() {
        EmulatorUi.prepare(device)
        // App data is cleared between navigation modes, but the system clipboard is not.
        // A copied candidate from the previous run would replace the idle toolbar with quick paste.
        instrumentation.runOnMainSync {
            val clipboard = instrumentation.targetContext.getSystemService(Context.CLIPBOARD_SERVICE)
                as android.content.ClipboardManager
            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("", ""))
        }
        val pagePrefs = instrumentation.targetContext.getSharedPreferences("keyboard-pages", Context.MODE_PRIVATE)
        val oldPageState = pagePrefs.all
        KeyboardPagePrefs.rememberCategory(instrumentation.targetContext,
            KeyboardLayout.symbolCategories.indexOf("英文"))
        try {
            // The baseline UI suite retains its idle toolbar expectations.
            PredictionPrefs.setEnabled(instrumentation.targetContext, false)
            InputModePrefs.setSchema(instrumentation.targetContext, InputModePrefs.FULL_PINYIN_SCHEMA)
            InputModePrefs.setFlypyHintsEnabled(instrumentation.targetContext, true)
            device.setOrientationNatural()
            setSpacing(0)
            device.executeShellCommand("ime enable org.aeix.ime/.AeixInputMethodService")
            device.executeShellCommand("ime set org.aeix.ime/.AeixInputMethodService")
            device.executeShellCommand("am start -W -n org.aeix.ime/.KeyboardPreviewActivity")
            val editor = device.wait(Until.findObject(By.desc("Aeix test editor")), 15000)
            assertNotNull("Test editor did not open", editor)
            focusEditor()
            keyboard()
            captureKeyPreviewEvidence("portrait-key-preview", landscape = false)
            captureLongPressAlternateEvidence("portrait-long-press-alternate", landscape = false)
            device.waitForIdle()
            android.os.SystemClock.sleep(300)
            assertHeight(false)
            screenshot("portrait-height-34-percent")
            assertToolbar(assertHeight(false), "Initial English keyboard")
            awaitKeyboardSecondaryHint("q", "1")
            instrumentation.runOnMainSync {
                val settings = WindowInspector.getGlobalWindowViews().firstNotNullOfOrNull { root ->
                    findView(root) { it is android.widget.ScrollView && it.childCount == 1 }
                } as? android.widget.ScrollView ?: error("Scrollable settings are missing")
                settings.fullScroll(View.FOCUS_DOWN)
            }
            assertNotNull("A separate landscape height slider must be visible in portrait",
                device.wait(Until.findObject(By.desc("横屏输入区高度百分比")), 5000))
            adjustHeightSlider(landscape = true, percent = 42)
            adjustHeightSlider(landscape = true, percent = 70)
            assertEquals(70, KeyboardHeightPrefs.getLandscape(instrumentation.targetContext))
            adjustHeightSlider(landscape = true, percent = 49)
            assertEquals(34, KeyboardHeightPrefs.getPortrait(instrumentation.targetContext))
            assertHeight(false, 34)
            for (percent in listOf(20, 35, 50, 34)) {
                adjustHeightSlider(landscape = false, percent = percent)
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
            assertSymbolCategories(assertHeight(false), "English symbols")
            screenshot("portrait-symbols")
            selectSymbolCategory("英文")
            assertEquals(KeyboardPage.SYMBOLS, keyboardPage())
            assertEquals(KeyboardLayout.symbolCategories.indexOf("英文"), keyboardSymbolCategory())
            tapFraction(.05f, .2f) // comma
            tapFraction(.95f, .685f) // Fixed Backspace
            tapFraction(.27f, .875f) // Open the nine-key page.
            assertEquals(KeyboardPage.NUMERIC, keyboardPage())
            screenshot("portrait-numeric")
            tap(.26f, 0) // 1
            tap(.5f, 3) // 0
            tap(.317f, 3) // Return to the categorized symbol page.
            assertEquals(KeyboardPage.SYMBOLS, keyboardPage())
            selectSymbolCategory("英文")
            assertEquals(KeyboardLayout.symbolCategories.indexOf("英文"), keyboardSymbolCategory())
            screenshot("portrait-symbols-english")
            tapFraction(.05f, .2f) // comma
            tapFraction(.95f, .685f) // Fixed Backspace
            tapFraction(.075f, .875f) // Return to letters
            assertEquals(KeyboardPage.LETTERS, keyboardPage())
            assertEditor(alphabet + "QwQW10")
            tap(.07f, 3)
            assertEquals(KeyboardPage.SYMBOLS, keyboardPage())
            assertEquals(KeyboardLayout.symbolCategories.indexOf("英文"), keyboardSymbolCategory())
            tapFraction(.075f, .875f)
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
            setLegacyLandscapeHeightPreference()
            device.setOrientationLeft()
            device.waitForIdle()
            val restoredLandscapeKeyboard = device.wait(Until.findObject(By.desc("Aeix keyboard")), 1000)
            if (restoredLandscapeKeyboard != null) {
                device.pressBack()
                assertTrue("Landscape keyboard must hide before focusing the editor",
                    device.wait(Until.gone(By.desc("Aeix keyboard")), 5000))
            }
            val landscapeEditor = device.wait(Until.findObject(By.desc("Aeix test editor")), 5000)
            assertNotNull("Editor must remain available after hiding the landscape keyboard", landscapeEditor)
            landscapeEditor!!.click()
            device.waitForIdle()
            focusEditor()
            keyboard()
            captureKeyPreviewEvidence("landscape-key-preview", landscape = true)
            captureLongPressAlternateEvidence("landscape-long-press-alternate", landscape = true)
            assertEquals("A legacy landscape default must migrate to 59%", 59,
                KeyboardHeightPrefs.get(instrumentation.targetContext))
            assertEquals(59, KeyboardHeightPrefs.getLandscape(instrumentation.targetContext))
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
            adjustHeightSlider(landscape = true, percent = 70)
            assertHeight(true, 70)
            screenshot("landscape-height-70-percent")
            assertEquals("A 70% landscape preference must leave portrait height independent", 34,
                KeyboardHeightPrefs.getPortrait(instrumentation.targetContext))
            adjustHeightSlider(landscape = true, percent = 40)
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
            val editor = pagePrefs.edit().clear()
            oldPageState.forEach { (key, value) ->
                when (value) {
                    is String -> editor.putString(key, value)
                    is Int -> editor.putInt(key, value)
                    is Boolean -> editor.putBoolean(key, value)
                }
            }
            editor.apply()
        }
    }
}

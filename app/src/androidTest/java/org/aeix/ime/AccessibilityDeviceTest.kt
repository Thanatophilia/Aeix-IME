package org.aeix.ime

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import android.text.InputType
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.InputMethodManager
import android.view.inspector.WindowInspector
import android.widget.EditText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import java.io.File
import kotlin.math.ceil
import kotlin.math.floor
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AccessibilityDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext
    private val device = UiDevice.getInstance(instrumentation)
    private val automation = instrumentation.uiAutomation
    private var originalFlags = -1
    private var preferences: Map<String, Map<String, *>> = emptyMap()
    private var passed = false
    @Rule @JvmField val testName = TestName()

    private fun find(root: View, predicate: (View) -> Boolean): View? {
        if (predicate(root)) return root
        if (root is ViewGroup) for (index in 0 until root.childCount) {
            find(root.getChildAt(index), predicate)?.let { return it }
        }
        return null
    }

    private fun visible(predicate: (View) -> Boolean): View? =
        WindowInspector.getGlobalWindowViews().firstNotNullOfOrNull { root ->
            find(root) { it.isShown && predicate(it) }
        }

    private fun editor() = checkNotNull(visible { it is EditText && it.id == android.R.id.edit } as? EditText)
    private fun keyboard() = checkNotNull(visible { it is AeixKeyboardView } as? AeixKeyboardView)

    private fun awaitMain(message: String, predicate: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 30000
        do {
            var ready = false
            instrumentation.runOnMainSync { ready = predicate() }
            if (ready) return
            SystemClock.sleep(50)
        } while (SystemClock.uptimeMillis() < deadline)
        fail(message)
    }

    @Suppress("DEPRECATION")
    private fun findNode(description: String): AccessibilityNodeInfo? {
        val pending = ArrayDeque<AccessibilityNodeInfo>()
        automation.windows.mapNotNull { it.root }.forEach(pending::addLast)
        while (pending.isNotEmpty()) {
            val current = pending.removeFirst()
            if (current.contentDescription?.toString() == description && current.isVisibleToUser) {
                pending.forEach { it.recycle() }
                return current
            }
            for (index in 0 until current.childCount) current.getChild(index)?.let(pending::addLast)
            current.recycle()
        }
        return null
    }

    private fun node(description: String): AccessibilityNodeInfo {
        val deadline = SystemClock.uptimeMillis() + 15000
        do {
            findNode(description)?.let { return it }
            SystemClock.sleep(50)
        } while (SystemClock.uptimeMillis() < deadline)
        error("Missing accessible node: " + description)
    }

    private fun click(description: String) {
        assertTrue("Accessible click failed: " + description, node(description).performAction(AccessibilityNodeInfo.ACTION_CLICK))
    }

    private fun type(code: String) {
        for (letter in code) click("字母 " + letter)
    }

    private fun expectText(expected: String) = awaitMain("Accessible input did not match the synthetic fixture") {
        editor().text.toString() == expected && editor().hasFocus()
    }

    private fun focus(chinese: Boolean = false, schema: String = InputModePrefs.FULL_PINYIN_SCHEMA,
                      inputType: Int = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE) {
        instrumentation.runOnMainSync {
            InputLanguagePrefs.setChinese(app, chinese)
            InputModePrefs.setSchema(app, schema)
            editor().apply { this.inputType = inputType; setText(""); requestFocus() }
            val manager = app.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            manager.restartInput(editor())
            manager.showSoftInput(editor(), InputMethodManager.SHOW_IMPLICIT)
        }
        awaitMain("The IME must be visible with editor focus") {
            visible { it is AeixKeyboardView } != null && editor().hasFocus()
        }
        instrumentation.waitForIdleSync()
        device.waitForIdle()
    }

    @Before fun startIsolatedEditor() {
        preferences = listOf("input-language", "input-settings", "prediction-settings", "keyboard-layout", "keyboard-pages")
            .associateWith { app.getSharedPreferences(it, Context.MODE_PRIVATE).all.toMap() }
        originalFlags = automation.serviceInfo.flags
        automation.serviceInfo = automation.serviceInfo.apply {
            flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or
                AccessibilityServiceInfo.FLAG_REQUEST_TOUCH_EXPLORATION_MODE
        }
        awaitMain("UiAutomation must actually enable touch exploration") {
            (app.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager).isTouchExplorationEnabled
        }
        device.setOrientationNatural()
        instrumentation.runOnMainSync {
            InputLanguagePrefs.setChinese(app, false)
            PredictionPrefs.setEnabled(app, false)
            KeyboardLayoutPrefs.save(app, false, emptyMap())
            KeyboardLayoutPrefs.save(app, true, emptyMap())
            KeyboardLayoutPrefs.saveContents(app, emptyMap())
        }
        device.executeShellCommand("ime enable org.aeix.ime/.AeixInputMethodService")
        device.executeShellCommand("ime set org.aeix.ime/.AeixInputMethodService")
        instrumentation.startActivitySync(Intent(app, KeyboardPreviewActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        awaitMain("Test editor must appear") { visible { it is EditText && it.id == android.R.id.edit } != null }
        focus()
    }

    @After fun restoreEnvironmentAndRecordOutcome() {
        try {
            val directory = File(app.getExternalFilesDir(null), "aeix-tests").apply { mkdirs() }
            File(directory, "accessibility-" + testName.methodName + ".json").writeText(JSONObject()
                .put("case", testName.methodName).put("sdk", Build.VERSION.SDK_INT)
                .put("passed", passed).put("realTalkBackSpeechVerified", false).toString(2))
        } finally {
            if (originalFlags >= 0) automation.serviceInfo = automation.serviceInfo.apply { flags = originalFlags }
            device.setOrientationNatural()
            device.unfreezeRotation()
            instrumentation.runOnMainSync {
                for ((name, values) in preferences) {
                    app.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().apply {
                        for ((key, value) in values) when (value) {
                            is Boolean -> putBoolean(key, value)
                            is Int -> putInt(key, value)
                            is Long -> putLong(key, value)
                            is Float -> putFloat(key, value)
                            is String -> putString(key, value)
                            is Set<*> -> putStringSet(key, value.filterIsInstance<String>().toSet())
                        }
                    }.apply()
                }
                (visible { it is AeixKeyboardView } as? AeixKeyboardView)?.apply {
                    setInputEnabled(true)
                    onCancelPendingInputEvents()
                    reloadCustomLayout()
                }
            }
        }
    }

    private fun hover(action: Int, label: String) {
        instrumentation.runOnMainSync {
            val view = keyboard()
            val cell = view.visibleKeyCells().single { it.key.action == KeyAction.TEXT && it.key.label == label }
            val now = SystemClock.uptimeMillis()
            val event = MotionEvent.obtain(now, now, action, (cell.left + cell.right) / 2,
                (cell.top + cell.bottom) / 2, 0).apply { source = InputDevice.SOURCE_TOUCHSCREEN }
            try { assertTrue(view.dispatchGenericMotionEvent(event)) } finally { event.recycle() }
        }
    }

    @Test fun touchExplorationDoesNotTypeUntilTheFocusedKeyIsActivated() {
        for ((action, letter) in listOf(MotionEvent.ACTION_HOVER_ENTER to "a", MotionEvent.ACTION_HOVER_MOVE to "b")) {
            automation.executeAndWaitForEvent({ hover(action, letter) }, { event ->
                event.eventType == AccessibilityEvent.TYPE_VIEW_HOVER_ENTER &&
                    event.contentDescription?.toString() == "字母 " + letter
            }, 5000)
        }
        hover(MotionEvent.ACTION_HOVER_EXIT, "b")
        expectText("")
        assertTrue(node("字母 b").performAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS))
        assertTrue(node("字母 b").isAccessibilityFocused)
        click("字母 b")
        expectText("b")
        val alternate = node("字母 q").actionList.single { it.label?.toString() == "输入数字 1" }
        assertTrue(node("字母 q").performAction(alternate.id))
        expectText("b1")
        instrumentation.runOnMainSync { assertFalse(keyboard().isFocusable) }
        passed = true
    }

    @Test fun accessibleKeysAndCandidatesCommitExactlyOnceInBothOrientations() {
        click("切换为大写")
        click("大写字母 A")
        expectText("A")
        assertTrue(node("切换为大写").performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK))
        click("大写字母 A")
        click("大写字母 B")
        expectText("AAB")
        click("关闭大写锁定")
        click("退格")
        click("空格，英文")
        click("换行")
        expectText("AA \n")
        for (rotated in listOf(false, true)) {
            if (rotated) device.setOrientationLeft() else device.setOrientationNatural()
            awaitMain("IME orientation must settle") {
                visible { it is AeixKeyboardView } != null &&
                    (app.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) == rotated
            }
            for ((schema, code) in listOf(InputModePrefs.FULL_PINYIN_SCHEMA to "nihao", InputModePrefs.FLYPY_SCHEMA to "nihc")) {
                focus(chinese = true, schema = schema)
                type(code)
                if (schema == InputModePrefs.FULL_PINYIN_SCHEMA) click("候选 1 你好") else {
                    click("展开候选页")
                    awaitMain("Candidate drawer must finish opening before activation") {
                        (visible { it is ExpandedCandidateView } as? ExpandedCandidateView)?.isEnabled == true
                    }
                    click("展开候选 1 你好")
                }
                expectText("你好")
                click("退格")
                expectText("你")
            }
        }
        passed = true
    }

    @Test fun nodeBoundsAndActionsFollowRemappingScrollingAndEditorResets() {
        val obsolete = node("字母 q")
        instrumentation.runOnMainSync {
            KeyboardLayoutPrefs.save(app, false, mapOf("letters:TEXT:q" to KeyPlacement(.02f, .02f, .06f, .2f)))
            KeyboardLayoutPrefs.saveContents(app, mapOf("letters:TEXT:q" to KeyContent("xy")))
            keyboard().reloadCustomLayout()
        }
        val remapped = node("xy")
        val actualBounds = Rect().also(remapped::getBoundsInScreen)
        instrumentation.runOnMainSync {
            val cell = keyboard().visibleKeyCells().single { it.key.label == "xy" }
            val position = IntArray(2).also(keyboard()::getLocationOnScreen)
            assertEquals(Rect(position[0] + floor(cell.visibleLeft.toDouble()).toInt(),
                position[1] + floor(cell.visibleTop.toDouble()).toInt(),
                position[0] + ceil(cell.visibleRight.toDouble()).toInt(),
                position[1] + ceil(cell.visibleBottom.toDouble()).toInt()), actualBounds)
        }
        assertFalse("A remapped key must reject its old semantic node", obsolete.performAction(AccessibilityNodeInfo.ACTION_CLICK))
        instrumentation.runOnMainSync { keyboard().setInputEnabled(false) }
        assertFalse(remapped.performAction(AccessibilityNodeInfo.ACTION_CLICK))
        expectText("")
        instrumentation.runOnMainSync { keyboard().setInputEnabled(true) }
        click("xy")
        expectText("xy")
        val beforeRestart = node("xy")
        focus()
        val afterRestart = node("xy")
        assertNotEquals("Editor restarts must not reuse old action targets", beforeRestart, afterRestart)
        assertFalse(beforeRestart.performAction(AccessibilityNodeInfo.ACTION_CLICK))
        focus(inputType = InputType.TYPE_CLASS_NUMBER)
        click("数字 1")
        expectText("1")
        val previousSymbol = node("减号")
        assertTrue(node("Aeix keyboard").performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD))
        assertNotNull(node("井号"))
        assertFalse(previousSymbol.performAction(AccessibilityNodeInfo.ACTION_CLICK))
        expectText("1")
        assertTrue(node("Aeix keyboard").performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD))
        click("切换到符号键盘")
        var previousPage: Pair<Int, Int>? = null
        instrumentation.runOnMainSync { previousPage = keyboard().currentSymbolCategory() to keyboard().currentSymbolPage() }
        assertTrue(node("Aeix keyboard").performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD))
        instrumentation.runOnMainSync {
            assertNotEquals(previousPage, keyboard().currentSymbolCategory() to keyboard().currentSymbolPage())
        }
        click("返回字母键盘")
        assertNotNull(node("xy"))
        passed = true
    }

    @Test fun disabledCandidateActionsCannotBypassTheTouchGuard() {
        focus(chinese = true)
        type("ceshi")
        click("展开候选页")
        awaitMain("Candidate actions must be checked on the attached, enabled IME page") {
            val candidates = visible { it is ExpandedCandidateView } as? ExpandedCandidateView
            candidates?.isEnabled == true && find(candidates) {
                it.contentDescription?.toString()?.startsWith("展开候选 1 ") == true
            } != null
        }
        instrumentation.runOnMainSync {
            val selected = mutableListOf<Int>()
            val keys = mutableListOf<KeyAction>()
            var actionMenus = 0
            val candidates = checkNotNull(visible { it is ExpandedCandidateView } as? ExpandedCandidateView)
            val originalSelect = candidates.onSelect
            val originalKey = candidates.onKey
            val originalActions = candidates.onShowCandidateActions
            candidates.apply {
                onSelect = { _, index -> selected += index }
                onKey = { action, _ -> keys += action }
                onShowCandidateActions = { _, _, _ -> actionMenus++ }
            }
            try {
                val candidate = checkNotNull(find(candidates) {
                    it.contentDescription?.toString()?.startsWith("展开候选 1 ") == true
                })
                candidate.performClick()
                assertEquals(listOf(0), selected)
                candidates.setInputEnabled(false)
                candidate.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null)
                candidate.performLongClick()
                checkNotNull(find(candidates) { it.contentDescription == "候选页退格" }).performClick()
                checkNotNull(find(candidates) { it.contentDescription == "候选页回车" }).performClick()
                assertEquals(listOf(0), selected)
                assertTrue(keys.isEmpty())
                assertEquals(0, actionMenus)
                candidates.setInputEnabled(true)
                candidate.performClick()
                assertEquals(listOf(0, 0), selected)
            } finally {
                candidates.setInputEnabled(true)
                candidates.onSelect = originalSelect
                candidates.onKey = originalKey
                candidates.onShowCandidateActions = originalActions
                candidates.onCancelPendingInputEvents()
            }
        }
        passed = true
    }
}

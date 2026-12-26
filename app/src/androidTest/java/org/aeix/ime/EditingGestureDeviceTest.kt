package org.aeix.ime

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.view.inspector.WindowInspector
import android.widget.EditText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EditingGestureDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val target = instrumentation.targetContext
    private val device = UiDevice.getInstance(instrumentation)
    private var downTime = 0L

    private fun find(root: View, matches: (View) -> Boolean): View? {
        if (matches(root)) return root
        if (root is ViewGroup) for (index in 0 until root.childCount) {
            find(root.getChildAt(index), matches)?.let { return it }
        }
        return null
    }

    private fun editor() = WindowInspector.getGlobalWindowViews().firstNotNullOfOrNull {
        find(it) { view -> view is EditText && view.contentDescription == "Aeix test editor" }
    } as? EditText ?: error("Missing editor")

    private fun keyboard() = WindowInspector.getGlobalWindowViews().firstNotNullOfOrNull {
        find(it) { view -> view is AeixKeyboardView && view.isShown }
    } as? AeixKeyboardView ?: error("Missing keyboard")

    private fun await(message: String, matches: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 15000
        var success = false
        while (!success && SystemClock.uptimeMillis() < deadline) {
            instrumentation.runOnMainSync { success = matches() }
            if (!success) SystemClock.sleep(40)
        }
        assertTrue(message, success)
    }

    private fun seed(text: String, start: Int = text.length, end: Int = start) {
        instrumentation.runOnMainSync {
            editor().setText(text)
            editor().setSelection(start, end)
            val manager = target.getSystemService(InputMethodManager::class.java)
            manager.restartInput(editor())
            manager.showSoftInput(editor(), InputMethodManager.SHOW_IMPLICIT)
        }
        device.waitForIdle()
        assertNotNull(device.wait(Until.findObject(By.desc("Aeix keyboard")), 10000))
    }

    private fun send(action: Int, characters: Float = 0f, rows: Float = 0f) {
        instrumentation.runOnMainSync {
            val view = keyboard()
            val key = view.visibleKeyCells().first { it.key.action == KeyAction.DELETE }
            val step = maxOf(14f * target.resources.displayMetrics.density, ViewConfiguration.get(target).scaledTouchSlop * 1.25f)
            if (action == MotionEvent.ACTION_DOWN) downTime = SystemClock.uptimeMillis()
            val event = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action,
                (key.left + key.right) / 2f - characters * step, (key.top + key.bottom) / 2f + rows * step, 0)
            try { view.onTouchEvent(event) } finally { event.recycle() }
        }
        instrumentation.waitForIdleSync()
    }

    private fun literal(text: String) {
        instrumentation.runOnMainSync { keyboard().onKey(KeyAction.LITERAL, text) }
    }

    @Test fun deletePreviewCancellationUnicodeAndPairedPunctuationUseTheRealEditor() {
        EmulatorUi.prepare(device)
        val chinese = InputLanguagePrefs.isChinese(target)
        val paired = PairedPunctuationPrefs(target).enabled
        val showPinyin = InputLanguagePrefs.showPinyinInEditor(target)
        try {
            InputLanguagePrefs.setChinese(target, false)
            PairedPunctuationPrefs(target).enabled = false
            InputLanguagePrefs.setShowPinyinInEditor(target, true)
            device.executeShellCommand("ime enable org.aeix.ime/.AeixInputMethodService")
            device.executeShellCommand("ime set org.aeix.ime/.AeixInputMethodService")
            target.startActivity(Intent(target, KeyboardPreviewActivity::class.java).addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            assertNotNull(device.wait(Until.findObject(By.desc("Aeix test editor")), 15000))
            seed("abcdef")
            send(MotionEvent.ACTION_DOWN)
            send(MotionEvent.ACTION_MOVE, 2.2f)
            await("A drag must preview without deleting") { editor().text.toString() == "abcdef" && editor().selectionStart == 4 && editor().selectionEnd == 6 }
            send(MotionEvent.ACTION_UP, 2.2f)
            await("Release deletes the selected range") { editor().text.toString() == "abcd" }

            seed("abcdef", 2, 5)
            send(MotionEvent.ACTION_DOWN)
            send(MotionEvent.ACTION_MOVE, 1.2f)
            await("Existing selection extends left") { editor().selectionStart == 1 && editor().selectionEnd == 5 }
            send(MotionEvent.ACTION_CANCEL, 1.2f)
            await("Cancel restores the original selection") { editor().text.toString() == "abcdef" && editor().selectionStart == 2 && editor().selectionEnd == 5 }

            seed("abc")
            send(MotionEvent.ACTION_DOWN)
            send(MotionEvent.ACTION_MOVE, 2.2f)
            send(MotionEvent.ACTION_MOVE)
            send(MotionEvent.ACTION_UP)
            await("Returning cancels deletion") { editor().text.toString() == "abc" && editor().selectionStart == 3 && editor().selectionEnd == 3 }
            send(MotionEvent.ACTION_DOWN)
            send(MotionEvent.ACTION_MOVE, 2.2f)
            send(MotionEvent.ACTION_MOVE, 2.2f, 3f)
            send(MotionEvent.ACTION_UP, 2.2f, 3f)
            await("Vertical departure cancels deletion") { editor().text.toString() == "abc" && editor().selectionStart == 3 && editor().selectionEnd == 3 }

            for (cluster in listOf("👍🏽", "👨‍👩‍👧‍👦", "🇨🇳", "1️⃣", "e\u0301")) {
                seed("a" + cluster)
                send(MotionEvent.ACTION_DOWN)
                send(MotionEvent.ACTION_MOVE, 1.2f)
                await("Select the entire cluster") { editor().selectionStart == 1 && editor().selectionEnd == editor().length() }
                send(MotionEvent.ACTION_UP, 1.2f)
                await("Delete the entire cluster") { editor().text.toString() == "a" }
            }

            seed("abc")
            send(MotionEvent.ACTION_DOWN)
            send(MotionEvent.ACTION_MOVE, 1.2f)
            instrumentation.runOnMainSync { editor().setText("external"); editor().setSelection(8) }
            send(MotionEvent.ACTION_UP, 1.2f)
            await("External changes invalidate the gesture") { editor().text.toString() == "external" }

            instrumentation.runOnMainSync { editor().inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD }
            seed("secret")
            send(MotionEvent.ACTION_DOWN)
            send(MotionEvent.ACTION_MOVE, 1.2f)
            send(MotionEvent.ACTION_UP, 1.2f)
            await("A password swipe must not delete text") { editor().text.toString() == "secret" }
            instrumentation.runOnMainSync { editor().inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE }
            seed("")
            instrumentation.runOnMainSync { keyboard().onKey(KeyAction.LANGUAGE, "toggle") }
            await("Switch to Chinese") { InputLanguagePrefs.isChinese(target) }
            instrumentation.runOnMainSync { keyboard().onKey(KeyAction.TEXT, "n") }
            await("Start composing pinyin") { editor().text.toString() == "n" }
            send(MotionEvent.ACTION_DOWN)
            send(MotionEvent.ACTION_MOVE, 1.2f)
            send(MotionEvent.ACTION_UP, 1.2f)
            await("A swipe must leave unfinished pinyin unchanged") { editor().text.toString() == "n" }
            instrumentation.runOnMainSync { keyboard().onKey(KeyAction.LANGUAGE, "toggle") }
            await("Switch back to English") { !InputLanguagePrefs.isChinese(target) }

            PairedPunctuationPrefs(target).enabled = true
            seed("")
            literal("(")
            await("Insert pair with caret inside") { editor().text.toString() == "()" && editor().selectionStart == 1 }
            send(MotionEvent.ACTION_DOWN)
            send(MotionEvent.ACTION_UP)
            await("Delete an empty pair") { editor().text.isEmpty() }
            seed("abc", 0, 3)
            literal("“")
            await("Wrap the selected text") { editor().text.toString() == "“abc”" && editor().selectionStart == 4 }
            literal("”")
            await("Skip the existing closing quote") { editor().text.toString() == "“abc”" && editor().selectionStart == 5 }
            for (pair in listOf("［］", "｛｝", "<>", "〈〉", "〔〕", "〖〗", "〘〙", "〚〛",
                "〝〞", "﹙﹚", "﹛﹜", "﹝﹞", "〈〉", "⦅⦆", "⟨⟩", "⟦⟧")) {
                seed("")
                literal(pair.take(1))
                await("Insert $pair with the caret inside") { editor().text.toString() == pair && editor().selectionStart == 1 }
                send(MotionEvent.ACTION_DOWN)
                send(MotionEvent.ACTION_UP)
                await("Delete the empty $pair") { editor().text.isEmpty() }
                literal(pair.take(1))
                await("Insert $pair before skipping the closer") { editor().text.toString() == pair && editor().selectionStart == 1 }
                literal(pair.takeLast(1))
                await("Skip the existing closer in $pair") { editor().text.toString() == pair && editor().selectionStart == 2 }
            }
        } finally {
            InputLanguagePrefs.setChinese(target, chinese)
            PairedPunctuationPrefs(target).enabled = paired
            InputLanguagePrefs.setShowPinyinInEditor(target, showPinyin)
        }
    }
}

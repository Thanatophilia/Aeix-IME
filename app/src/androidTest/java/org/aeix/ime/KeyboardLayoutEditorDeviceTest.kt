package org.aeix.ime

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import android.widget.EditText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import java.io.File
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class KeyboardLayoutEditorDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)
    private val target = instrumentation.targetContext

    private fun findView(root: View, description: String): View? {
        if (root.contentDescription == description) return root
        if (root is ViewGroup) for (index in 0 until root.childCount) {
            findView(root.getChildAt(index), description)?.let { return it }
        }
        return null
    }

    private fun view(description: String): View = WindowInspector.getGlobalWindowViews()
        .firstNotNullOfOrNull { findView(it, description) } ?: error("Missing " + description)

    private fun changeContent(text: String, hint: String, options: String? = null) {
        instrumentation.runOnMainSync {
            (view("键帽主字符") as EditText).setText(text)
            (view("键帽角标") as EditText).setText(hint)
            if (options != null) (view("长按选项") as EditText).setText(options)
            val selected = (view("自定义键盘布局预览") as KeyboardLayoutEditorView).selectedKey()
            assertEquals("The key content draft should reflect the main-text field", text, selected?.label)
            assertEquals("The key content draft should reflect the hint field", hint, selected?.symbolHint)
            assertEquals("The long-press options draft should reflect its editor field",
                options?.lineSequence()?.map(String::trim)?.filter(String::isNotEmpty)?.distinct()?.toList()
                    ?.takeIf { it.isNotEmpty() } ?: selected?.longPressOptions,
                selected?.longPressOptions)
        }
        device.waitForIdle()
    }

    private fun saveContents() {
        instrumentation.runOnMainSync {
            val button = view("保存键盘布局")
            assertTrue("Save button should be enabled for valid key contents", button.isEnabled)
            assertTrue("Save button should handle the action", button.performClick())
        }
        device.waitForIdle()
    }

    private fun assertOnlyDuplicateGlyphsAreRed() {
        instrumentation.runOnMainSync {
            val preview = view("自定义键盘布局预览")
            val bitmap = Bitmap.createBitmap(preview.width, preview.height, Bitmap.Config.ARGB_8888)
            preview.draw(Canvas(bitmap))
            try {
                val cells = KeyboardLayout.cells(preview.width.toFloat(), preview.height.toFloat(), false)
                fun redPixels(label: String, hint: Boolean): Int {
                    val cell = cells.single { it.key.label == label && it.key.action == KeyAction.TEXT }
                    val top = (cell.top + (cell.bottom - cell.top) * (if (hint) 0f else .35f)).toInt()
                    val bottom = (cell.top + (cell.bottom - cell.top) * (if (hint) .33f else 1f)).toInt()
                    var red = 0
                    for (y in top until bottom) for (x in cell.left.toInt() until cell.right.toInt()) {
                        val pixel = bitmap.getPixel(x.coerceIn(0, bitmap.width - 1), y.coerceIn(0, bitmap.height - 1))
                        if (Color.red(pixel) > 120 && Color.green(pixel) < Color.red(pixel) * .6f &&
                            Color.blue(pixel) < Color.red(pixel) * .6f) red++
                    }
                    return red
                }
                assertTrue("Original A's main glyph must be red", redPixels("a", false) > 0)
                assertEquals("Original A's corner hint must keep its normal color", 0, redPixels("a", true))
                assertTrue("W's duplicate 2 hint must be red", redPixels("w", true) > 0)
                assertEquals("W's main glyph must keep its normal color", 0, redPixels("w", false))
                assertEquals("Other keys must keep their normal color", 0, redPixels("e", false))
            } finally { bitmap.recycle() }
        }
    }

    private fun screenshot(name: String) {
        val output = File(target.getExternalFilesDir(null), "aeix-tests/layout-" + name + ".png")
        output.parentFile!!.mkdirs()
        assertTrue(device.takeScreenshot(output))
    }

    private fun await(message: String, timeout: Long = 8000, predicate: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + timeout
        while (SystemClock.uptimeMillis() < deadline) {
            if (predicate()) return
            SystemClock.sleep(75)
        }
        assertTrue(message, predicate())
    }

    @Test fun portraitAndLandscapeLayoutsPersistSeparately() {
        val defaults = KeyboardLayout.defaultPlacements()
        val qId = "letters:TEXT:q"
        val original = defaults.getValue(qId)
        try {
            KeyboardLayoutPrefs.save(target, false, defaults + (qId to original.copy(x = .05f)))
            KeyboardLayoutPrefs.save(target, true, defaults + (qId to original.copy(y = .125f)))
            val portrait = KeyboardLayoutPrefs.load(target, false).getValue(qId)
            val landscape = KeyboardLayoutPrefs.load(target, true).getValue(qId)
            assertEquals(.05f, portrait.x, .001f)
            assertEquals(original.y, portrait.y, .001f)
            assertEquals(original.x, landscape.x, .001f)
            assertEquals(.125f, landscape.y, .001f)
            val snappedMinimum = KeyPlacement(.85f, .75f, .9f - .85f, .125f)
            KeyboardLayoutPrefs.save(target, false, defaults + (qId to snappedMinimum))
            assertEquals(snappedMinimum, KeyboardLayoutPrefs.load(target, false)[qId])
        } finally {
            KeyboardLayoutPrefs.reset(target, false)
            KeyboardLayoutPrefs.reset(target, true)
        }
    }

    @Test fun dragAndResizeSaveTheRealLayoutWithoutTouchOverlap() {
        EmulatorUi.prepare(device)
        device.setOrientationNatural()
        KeyboardLayoutPrefs.reset(target, false)
        KeyboardLayoutPrefs.reset(target, true)
        val languagePreferences = target.getSharedPreferences("input-language", Context.MODE_PRIVATE)
        val originalChineseMode = languagePreferences.getBoolean("chinese", false)
        val originalSchema = InputModePrefs.getSchema(target)
        val originalPredictionSetting = PredictionPrefs.isEnabled(target)
        PredictionPrefs.setEnabled(target, false)
        InputModePrefs.setSchema(target, InputModePrefs.FULL_PINYIN_SCHEMA)
        languagePreferences.edit()
            .putBoolean("chinese", false).commit()
        device.executeShellCommand("ime enable org.aeix.ime/.AeixInputMethodService")
        device.executeShellCommand("ime set org.aeix.ime/.AeixInputMethodService")

        try {
            instrumentation.runOnMainSync {
                target.startActivity(Intent(target, KeyboardLayoutEditorActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            val previewObject = device.wait(Until.findObject(By.desc("自定义键盘布局预览")), 10000)
            assertNotNull("Layout editor preview did not open", previewObject)
            val preview = previewObject!!.visibleBounds
            screenshot("editor-default")

            // Drag Q onto A; the editor swaps their positions rather than allowing an overlap.
            device.swipe(
                (preview.left + preview.width() * .05f).toInt(),
                (preview.top + preview.height() * .125f).toInt(),
                (preview.left + preview.width() * .1f).toInt(),
                (preview.top + preview.height() * .375f).toInt(),
                16
            )
            await("Q should be selected after the drag") {
                device.findObject(By.desc("当前选中按键"))?.text?.contains("q") == true
            }
            saveContents()
            await("Q's saved position should match A's original position") {
                val layout = KeyboardLayoutPrefs.load(target, false)
                val q = layout["letters:TEXT:q"]
                val a = KeyboardLayout.defaultPlacements()["letters:TEXT:a"]
                q != null && a != null && kotlin.math.abs(q.x - a.x) < .002f &&
                    kotlin.math.abs(q.y - a.y) < .002f
            }

            // Drag the selected key's lower-right handle inward to reduce both dimensions.
            val movedPreview = device.findObject(By.desc("自定义键盘布局预览")).visibleBounds
            device.swipe(
                (movedPreview.left + movedPreview.width() * .15f - 2).toInt(),
                (movedPreview.top + movedPreview.height() * .5f - 2).toInt(),
                (movedPreview.left + movedPreview.width() * .1f).toInt(),
                (movedPreview.top + movedPreview.height() * .375f).toInt(),
                16
            )
            saveContents()
            await("The resized key bounds should persist") {
                val q = KeyboardLayoutPrefs.load(target, false)["letters:TEXT:q"]
                q != null && q.width < .1f && q.height < .25f
            }

            // Swap the smaller Q with A again; each key must keep its own size.
            val resizedPreview = device.findObject(By.desc("自定义键盘布局预览")).visibleBounds
            device.swipe(
                (resizedPreview.left + resizedPreview.width() * .075f).toInt(),
                (resizedPreview.top + resizedPreview.height() * .3125f).toInt(),
                (resizedPreview.left + resizedPreview.width() * .05f).toInt(),
                (resizedPreview.top + resizedPreview.height() * .125f).toInt(),
                16
            )
            saveContents()
            await("Swapping positions must preserve the custom size of each key") {
                val layout = KeyboardLayoutPrefs.load(target, false)
                val q = layout["letters:TEXT:q"]
                val a = layout["letters:TEXT:a"]
                val default = KeyboardLayout.defaultPlacements()
                q != null && a != null &&
                    kotlin.math.abs(q.x - default.getValue("letters:TEXT:q").x) < .002f &&
                    kotlin.math.abs(q.y - default.getValue("letters:TEXT:q").y) < .002f &&
                    kotlin.math.abs(q.width - .05f) < .002f &&
                    kotlin.math.abs(q.height - .125f) < .002f &&
                    kotlin.math.abs(a.x - default.getValue("letters:TEXT:a").x) < .002f &&
                    kotlin.math.abs(a.y - default.getValue("letters:TEXT:a").y) < .002f
            }

            val editorQuery = By.desc("自定义布局测试输入框")
            screenshot("editor-custom")
            val editor = device.wait(Until.findObject(editorQuery), 5000)
            assertNotNull("The editor needs a real text field for trying the layout", editor)
            editor!!.click()
            assertNotNull(device.wait(Until.findObject(By.desc("Aeix keyboard")), 8000))
            val keyboard = device.findObject(By.desc("Aeix keyboard")).visibleBounds
            val q = KeyboardLayoutPrefs.load(target, false).getValue("letters:TEXT:q")
            device.click(
                (keyboard.left + keyboard.width() * (q.x + q.width / 2)).toInt(),
                (keyboard.top + keyboard.height() * (q.y + q.height / 2)).toInt()
            )
            await("The real keyboard should accept Q at its edited position") {
                device.findObject(editorQuery)?.text == "q"
            }
            screenshot("real-keyboard-custom")
        } finally {
            KeyboardLayoutPrefs.reset(target, false)
            KeyboardLayoutPrefs.reset(target, true)
            KeyboardLayoutPrefs.resetContents(target)
            PredictionPrefs.setEnabled(target, originalPredictionSetting)
            InputModePrefs.setSchema(target, originalSchema)
            languagePreferences.edit().putBoolean("chinese", originalChineseMode).commit()
            device.setOrientationNatural()
        }
    }

    @Test fun editContentsHighlightsOnlyRepeatedFieldsAndChangesRealInput() {
        EmulatorUi.prepare(device)
        device.setOrientationNatural()
        KeyboardLayoutPrefs.reset(target, false)
        KeyboardLayoutPrefs.resetContents(target)
        val language = target.getSharedPreferences("input-language", Context.MODE_PRIVATE)
        val originalChinese = language.getBoolean("chinese", false)
        language.edit().putBoolean("chinese", false).commit()
        device.executeShellCommand("ime enable org.aeix.ime/.AeixInputMethodService")
        device.executeShellCommand("ime set org.aeix.ime/.AeixInputMethodService")
        try {
            instrumentation.runOnMainSync {
                target.startActivity(Intent(target, KeyboardLayoutEditorActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            }
            val preview = device.wait(Until.findObject(By.desc("自定义键盘布局预览")), 10000)!!.visibleBounds
            device.click((preview.left + preview.width() * .05f).toInt(),
                (preview.top + preview.height() * .125f).toInt())
            changeContent("a", "2", "1\nq\nQ")
            assertOnlyDuplicateGlyphsAreRed()
            screenshot("editor-duplicate-content")
            assertTrue(device.findObject(By.desc("保存键盘布局")).isEnabled)
            saveContents()
            await("Duplicate contents must still save") {
                KeyboardLayoutPrefs.loadContents(target)["letters:TEXT:q"] == KeyContent("a", "2", listOf("1", "q", "Q"))
            }

            // Selecting a different field value removes only the matching warnings.
            changeContent("☀", "★")
            instrumentation.runOnMainSync {
                assertEquals(KeyConflicts(), (view("自定义键盘布局预览") as KeyboardLayoutEditorView).conflicts())
            }
            changeContent("", "2")
            assertFalse("An empty primary character cannot be saved", device.findObject(By.desc("保存键盘布局")).isEnabled)
            changeContent("a", "2")
            device.findObject(By.desc("保存键盘布局")).click()

            device.findObject(By.desc("自定义布局测试输入框")).click()
            val keyboard = device.wait(Until.findObject(By.desc("Aeix keyboard")), 10000)!!.visibleBounds
            device.click((keyboard.left + keyboard.width() * .05f).toInt(),
                (keyboard.top + keyboard.height() * .125f).toInt())
            await("The old Q position must commit the customized a") {
                device.findObject(By.desc("自定义布局测试输入框"))?.text == "a"
            }
            screenshot("real-keyboard-content")
            device.pressBack()
            device.findObject(By.text("完成")).click()
            assertTrue(device.wait(Until.gone(By.desc("自定义键盘布局预览")), 5000))
            instrumentation.runOnMainSync {
                target.startActivity(Intent(target, KeyboardLayoutEditorActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            }
            val reopened = device.wait(Until.findObject(By.desc("自定义键盘布局预览")), 10000)!!.visibleBounds
            device.click((reopened.left + reopened.width() * .05f).toInt(),
                (reopened.top + reopened.height() * .125f).toInt())
            assertEquals("a", device.findObject(By.desc("键帽主字符")).text)
            assertEquals("2", device.findObject(By.desc("键帽角标")).text)
            assertEquals("1\nq\nQ", device.findObject(By.desc("长按选项")).text)
            changeContent("a", "", "")
            device.findObject(By.desc("保存键盘布局")).click()
            await("Clearing a hint must persist after the Save click is handled") {
                KeyboardLayoutPrefs.loadContents(target)["letters:TEXT:q"] ==
                    KeyContent("a", "", listOf("1", "q", "Q"))
            }
            instrumentation.runOnMainSync {
                (view("自定义键盘布局预览") as KeyboardLayoutEditorView).restoreSelectedContent()
            }
            device.findObject(By.desc("保存键盘布局")).click()
            await("Restoring key contents must persist after the Save click is handled") {
                KeyboardLayoutPrefs.loadContents(target).isEmpty()
            }
        } finally {
            KeyboardLayoutPrefs.reset(target, false)
            KeyboardLayoutPrefs.resetContents(target)
            language.edit().putBoolean("chinese", originalChinese).commit()
            device.setOrientationNatural()
        }
    }
}

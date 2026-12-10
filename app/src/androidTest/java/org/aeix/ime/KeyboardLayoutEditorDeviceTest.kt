package org.aeix.ime

import android.content.Context
import android.content.Intent
import android.os.SystemClock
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
            device.findObject(By.desc("保存键盘布局")).click()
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
            device.findObject(By.desc("保存键盘布局")).click()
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
            device.findObject(By.desc("保存键盘布局")).click()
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
            PredictionPrefs.setEnabled(target, originalPredictionSetting)
            InputModePrefs.setSchema(target, originalSchema)
            languagePreferences.edit().putBoolean("chinese", originalChineseMode).commit()
            device.setOrientationNatural()
        }
    }
}

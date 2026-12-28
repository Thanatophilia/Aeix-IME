package org.aeix.ime

import android.content.Context
import android.content.res.Configuration
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.view.inspector.WindowInspector
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ThemeDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val target = instrumentation.targetContext
    private val device = UiDevice.getInstance(instrumentation)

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

    private fun editor() = visible { it is EditText && it.contentDescription == "Aeix test editor" } as? EditText

    private fun await(message: String, timeout: Long = 15000, predicate: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + timeout
        while (SystemClock.uptimeMillis() < deadline) {
            var ready = false
            instrumentation.runOnMainSync { ready = predicate() }
            if (ready) return
            SystemClock.sleep(100)
        }
        var ready = false
        instrumentation.runOnMainSync { ready = predicate() }
        assertTrue(message, ready)
    }

    private fun focusEditor() {
        instrumentation.runOnMainSync {
            val view = checkNotNull(editor())
            view.requestFocus()
            val manager = view.context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            manager.restartInput(view)
            view.post { manager.showSoftInput(view, InputMethodManager.SHOW_IMPLICIT) }
        }
        assertNotNull(device.wait(Until.findObject(By.desc("Aeix keyboard")), 15000))
        device.waitForIdle()
    }

    private fun setText(text: String) {
        instrumentation.runOnMainSync {
            checkNotNull(editor()).apply { setText(text); setSelection(text.length) }
        }
        device.waitForIdle()
    }

    private fun selectMode(mode: ThemeMode) {
        instrumentation.runOnMainSync {
            val button = visible { it is Button && it.contentDescription == "选择界面主题" }
                as? Button ?: error("Missing appearance setting")
            button.performClick()
        }
        checkNotNull(device.wait(Until.findObject(By.text(mode.label)), 10000)).click()
        await("Appearance mode must persist") { ThemePrefs.getMode(target) == mode && editor() != null }
        device.waitForIdle()
    }

    private fun checkPalette(dark: Boolean) {
        await("IME and editor must use the selected palette") {
            val keyboard = visible { it is AeixKeyboardView }
            val background = (keyboard?.background as? ColorDrawable)?.color
            val palette = if (dark) ThemePalette.DARK else ThemePalette.LIGHT
            AeixUi.isDark == dark && background == palette.color(0xFFE5E7EB.toInt()) &&
                editor()?.currentTextColor == palette.color(0xFF1C1C1E.toInt())
        }
        instrumentation.runOnMainSync {
            val flags = android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            val keyboard = checkNotNull(visible { it is AeixKeyboardView })
            val bitmap = android.graphics.Bitmap.createBitmap(keyboard.width, keyboard.height,
                android.graphics.Bitmap.Config.ARGB_8888)
            keyboard.draw(android.graphics.Canvas(bitmap))
            val ink = (if (dark) ThemePalette.DARK else ThemePalette.LIGHT).color(0xFF20242A.toInt())
            fun visibleIcon(left: Float, top: Float, right: Float, bottom: Float): Boolean {
                var pixels = 0
                for (row in (bitmap.height * top).toInt() until (bitmap.height * bottom).toInt()) {
                    for (column in (bitmap.width * left).toInt() until (bitmap.width * right).toInt()) {
                        if (bitmap.getPixel(column, row) == ink) pixels++
                    }
                }
                return pixels >= 8
            }
            assertTrue("Shift icon must remain visible", visibleIcon(.03f, .52f, .14f, .73f))
            assertTrue("Language icon must remain visible", visibleIcon(.24f, .78f, .34f, .98f))
            bitmap.recycle()
            org.junit.Assert.assertFalse(checkNotNull(editor()).rootView.isForceDarkAllowed)
            org.junit.Assert.assertFalse(checkNotNull(visible { it is AeixKeyboardView }).rootView.isForceDarkAllowed)
            val controller = checkNotNull(editor()).windowInsetsController
            assertNotNull(controller)
            assertEquals(if (dark) 0 else flags, controller!!.systemBarsAppearance and flags)
        }
    }

    private fun type(text: String) {
        for (letter in text) {
            val bounds = checkNotNull(device.wait(Until.findObject(By.desc("Aeix keyboard")), 10000)).visibleBounds
            val row: Int
            val fraction: Float
            when {
                letter in "qwertyuiop" -> { row = 0; fraction = ("qwertyuiop".indexOf(letter) + .5f) / 10 }
                letter in "asdfghjkl" -> { row = 1; fraction = ("asdfghjkl".indexOf(letter) + 1f) / 10 }
                else -> { row = 2; fraction = ("zxcvbnm".indexOf(letter) + 2f) / 10 }
            }
            device.click((bounds.left + bounds.width() * fraction).toInt(),
                (bounds.top + bounds.height() * (row + .5f) / 4).toInt())
        }
    }

    private fun screenshot(name: String) {
        val folder = File(target.getExternalFilesDir(null), "aeix-tests").apply { mkdirs() }
        assertTrue(device.takeScreenshot(File(folder, "theme-$name.png")))
    }

    @Test fun appearanceModesPreserveGeometryTextAndPredictionSelection() {
        EmulatorUi.prepare(device)
        val preferences = target.getSharedPreferences(ThemePrefs.FILE, Context.MODE_PRIVATE)
        val previousMode = preferences.all[ThemePrefs.MODE_KEY] as? Int
        val previousSchema = InputModePrefs.getSchema(target)
        val previousEnabled = PredictionPrefs.isEnabled(target)
        val previousPersonal = PredictionPrefs.isPersonalEnabled(target)
        val previousModel = PredictionPrefs.getActiveModelId(target)
        val language = target.getSharedPreferences("input-language", Context.MODE_PRIVATE)
        val previousChinese = language.all["chinese"] as? Boolean
        val originalNight = Regex("\\b(yes|no|auto|custom)\\b")
            .find(device.executeShellCommand("cmd uimode night"))?.value
            ?: if (target.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
                Configuration.UI_MODE_NIGHT_YES) "yes" else "no"
        try {
            device.setOrientationNatural()
            device.executeShellCommand("cmd uimode night no")
            instrumentation.runOnMainSync {
                ThemePrefs.setMode(target, ThemeMode.LIGHT)
                InputModePrefs.setSchema(target, InputModePrefs.FULL_PINYIN_SCHEMA)
                PredictionPrefs.setEnabled(target, true)
                PredictionPrefs.setPersonalEnabled(target, false)
                PredictionPrefs.setActiveModelId(target, PredictionPrefs.BUILTIN_MODEL_ID)
                language.edit().putBoolean("chinese", true).commit()
            }
            device.executeShellCommand("ime enable org.aeix.ime/.AeixInputMethodService")
            device.executeShellCommand("ime set org.aeix.ime/.AeixInputMethodService")
            device.executeShellCommand("am start -W -n org.aeix.ime/.KeyboardPreviewActivity")
            assertNotNull(device.wait(Until.findObject(By.desc("Aeix test editor")), 15000))
            focusEditor()
            val bounds = Rect(device.findObject(By.desc("Aeix keyboard")).visibleBounds)
            for (mode in listOf(ThemeMode.LIGHT, ThemeMode.DARK, ThemeMode.SYSTEM)) {
                setText("主题测试")
                selectMode(mode)
                await("Changing appearance must retain committed editor text") {
                    editor()?.text?.toString() == "主题测试"
                }
                focusEditor()
                checkPalette(mode == ThemeMode.DARK)
                assertEquals(bounds, device.findObject(By.desc("Aeix keyboard")).visibleBounds)
                setText("")
                type("wo")
                assertNotNull(device.wait(Until.findObject(By.desc("候选 1 我")), 90000))
                device.findObject(By.desc("候选 1 我")).click()
                await("Pinyin must commit in every theme") { editor()?.text?.toString() == "我" }
                assertNotNull(device.wait(Until.findObject(By.desc("联想候选 1 们")), 15000))
                screenshot("${mode.name.lowercase()}-keyboard")
                checkNotNull(device.wait(Until.findObject(By.desc("展开候选页")), 10000)).click()
                assertNotNull(device.wait(Until.findObject(By.desc("展开联想候选 1 们")), 10000))
                instrumentation.runOnMainSync {
                    val candidate = visible { it is TextView && it.contentDescription == "展开联想候选 1 们" }
                        as? TextView ?: error("Missing expanded prediction")
                    assertEquals(AeixUi.ACCENT, candidate.currentTextColor)
                    val page = visible { it is ExpandedCandidateView } as ExpandedCandidateView
                    val count = PredictionModelStore.openIndex(target).nextCandidates("我").size
                    assertEquals(minOf(MAX_PREDICTION_CANDIDATES, count), page.list.adapter!!.itemCount)
                }
                screenshot("${mode.name.lowercase()}-expanded")
                device.findObject(By.desc("展开联想候选 1 们")).click()
                await("Expanded predictions must commit in every theme") { editor()?.text?.toString() == "我们" }
                assertNotNull(device.wait(Until.findObject(By.desc("Aeix keyboard")), 10000))
                assertEquals(bounds, device.findObject(By.desc("Aeix keyboard")).visibleBounds)
            }
            device.executeShellCommand("cmd uimode night yes")
            focusEditor()
            checkPalette(true)
            assertEquals(bounds, device.findObject(By.desc("Aeix keyboard")).visibleBounds)
            screenshot("system-night")
            device.executeShellCommand("cmd uimode night no")
            focusEditor()
            checkPalette(false)
            assertEquals(bounds, device.findObject(By.desc("Aeix keyboard")).visibleBounds)
            selectMode(ThemeMode.LIGHT)
            device.executeShellCommand("cmd uimode night yes")
            focusEditor()
            checkPalette(false)
            assertEquals(bounds, device.findObject(By.desc("Aeix keyboard")).visibleBounds)
            device.setOrientationLeft()
            assertNotNull(device.wait(Until.findObject(By.desc("Aeix test editor")), 15000))
            focusEditor()
            checkPalette(false)
            instrumentation.runOnMainSync {
                val area = checkNotNull(visible { it is InputAreaView })
                val location = IntArray(2)
                area.getLocationOnScreen(location)
                assertTrue("Native IME window must leave space for the landscape editor", location[1] > 0)
                assertTrue("Landscape editor must retain focus", checkNotNull(editor()).hasFocus())
                val bounds = Rect()
                assertTrue("Landscape editor must remain visible", checkNotNull(editor()).getGlobalVisibleRect(bounds))
                assertTrue(bounds.height() > 0)
            }
            screenshot("light-landscape")
            device.setOrientationNatural()
            focusEditor()
            checkPalette(false)
            var expectedPaste = ""
            instrumentation.runOnMainSync {
                val view = checkNotNull(editor())
                view.setSelection(view.text.length)
                expectedPaste = view.text.toString() + "临时粘贴测试"
                val bar = checkNotNull(visible { it is KeyboardTopBar }) as KeyboardTopBar
                bar.onTemporaryPaste("临时粘贴测试")
            }
            await("Temporary private paste must work through a themed IME context") {
                editor()?.text?.toString() == expectedPaste
            }
            File(target.getExternalFilesDir(null), "aeix-tests/theme-check.json").writeText(
                "{\"modes\":[\"light\",\"dark\",\"system\"],\"predictionSelections\":3," +
                    "\"geometryUnchanged\":true,\"followSystemChecked\":true,\"explicitLightChecked\":true}")
        } finally {
            instrumentation.runOnMainSync { (editor()?.context as? android.app.Activity)?.finish() }
            device.waitForIdle()
            device.executeShellCommand("cmd uimode night $originalNight")
            instrumentation.runOnMainSync {
                val edit = preferences.edit()
                if (previousMode == null) edit.remove(ThemePrefs.MODE_KEY) else edit.putInt(ThemePrefs.MODE_KEY, previousMode)
                edit.commit()
                InputModePrefs.setSchema(target, previousSchema)
                PredictionPrefs.setEnabled(target, previousEnabled)
                PredictionPrefs.setPersonalEnabled(target, previousPersonal)
                PredictionPrefs.setActiveModelId(target, previousModel)
                val restore = language.edit()
                if (previousChinese == null) restore.remove("chinese") else restore.putBoolean("chinese", previousChinese)
                restore.commit()
            }
            device.unfreezeRotation()
        }
    }
}

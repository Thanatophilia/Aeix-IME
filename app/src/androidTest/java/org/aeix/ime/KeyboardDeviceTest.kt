package org.aeix.ime

import android.graphics.Rect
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
    private fun assertHeight(landscape: Boolean) {
        val rect = keyboard()
        val density = instrumentation.targetContext.resources.displayMetrics.density
        val heightDp = rect.height() / density
        assertTrue("Keyboard height is $heightDp dp", heightDp in (if (landscape) 120f..185f else 200f..257f))
        assertTrue("Editor should remain visible", rect.top > device.displayHeight / 3)
        assertTrue("Keyboard should use available width", rect.width() > device.displayWidth * .85f)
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
            // The editor can shrink while the IME opens; its stale centre may
            // land on a letter. Use its top edge, which stays above the IME.
            val editorBounds = editor!!.visibleBounds
            device.click(editorBounds.left + 20, editorBounds.top + 20)
            keyboard()
            device.waitForIdle()
            android.os.SystemClock.sleep(300)
            assertHeight(false)
            val originalKeyboard = keyboard()
            setSpacing(24)
            val spacing = device.wait(Until.findObject(By.desc("Keyboard bottom spacing")), 5000)
            assertNotNull("Adjustable bottom spacer is missing", spacing)
            assertEquals(24f, spacing!!.visibleBounds.height() / instrumentation.targetContext.resources.displayMetrics.density, 1f)
            val raisedKeyboard = keyboard()
            assertTrue("Bottom spacer should raise the keys", raisedKeyboard.top < originalKeyboard.top - 15)
            assertEquals("User spacing must not change key area height", originalKeyboard.height(), raisedKeyboard.height())
            screenshot("portrait-bottom-spacing-24dp")
            setSpacing(0)
            val restored = device.wait(Until.findObject(By.desc("Aeix keyboard")), 5000)
            assertNotNull(restored)
            val restoreDeadline = android.os.SystemClock.uptimeMillis() + 5000
            var restoredBounds = keyboard()
            while (restoredBounds.top != originalKeyboard.top && android.os.SystemClock.uptimeMillis() < restoreDeadline) {
                device.waitForIdle()
                android.os.SystemClock.sleep(100)
                restoredBounds = keyboard()
            }
            assertEquals("Zero spacing should restore key position", originalKeyboard.top, restoredBounds.top)
            screenshot("portrait-letters")
            typeLetters()
            val alphabet = "qwertyuiopasdfghjklzxcvbnm"
            assertEditor(alphabet)
            tap(.075f, 2) // Shift once
            tap(.05f, 0)
            tap(.15f, 0)
            assertEditor(alphabet + "Qw")
            // Double tap without UiAutomator's implicit idle wait between taps.
            val rect = keyboard()
            val sx = (rect.left + rect.width() * .075f).toInt()
            val sy = (rect.top + rect.height() * 2.5f / 4).toInt()
            device.click(sx, sy)
            device.click(sx, sy)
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
            device.executeShellCommand("ime set org.aeix.ime/.AeixInputMethodService")
            device.click(returnEditor!!.visibleBounds.left + 20, returnEditor.visibleBounds.top + 20)
            device.setOrientationLeft()
            keyboard()
            device.waitForIdle()
            assertHeight(true)
            assertEditor(typed) // Rotation must preserve the demo editor contents.
            screenshot("landscape-letters")
            typeLetters()
            assertEditor(typed + alphabet)
        } catch (failure: Throwable) {
            screenshot("failure")
            throw failure
        } finally {
            device.setOrientationNatural()
            device.unfreezeRotation()
        }
    }
}

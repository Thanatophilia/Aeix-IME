package org.aeix.ime

import android.content.Context
import android.media.AudioManager
import android.os.Build
import android.os.SystemClock
import android.os.Vibrator
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.widget.Switch
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class KeyboardTouchOrderDeviceTest {
    @Test fun firstLetterSurvivesOnlyAnUnchangedEditorRestart() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val keyboard = AeixKeyboardView(instrumentation.targetContext)
            keyboard.layout(0, 0, 1000, 400)
            val output = mutableListOf<String>()
            keyboard.onKey = { _, text -> output.add(text) }
            val text = android.text.InputType.TYPE_CLASS_TEXT
            val phone = android.text.InputType.TYPE_CLASS_PHONE
            fun press(restart: Boolean, type: Int, cancel: Boolean = false) {
                keyboard.resetForEditor("↵", text)
                val q = keyboard.visibleKeyCells().first { it.key.label == "q" }
                val down = SystemClock.uptimeMillis()
                fun send(action: Int) {
                    val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action,
                        (q.left + q.right) / 2f, (q.top + q.bottom) / 2f, 0)
                    try { keyboard.onTouchEvent(event) } finally { event.recycle() }
                }
                send(MotionEvent.ACTION_DOWN)
                keyboard.setEditorInputType(type, resetPage = !restart, keepLetter = restart)
                keyboard.resetForEditor("↵", type, keepLetter = restart)
                if (cancel) send(MotionEvent.ACTION_CANCEL)
                send(MotionEvent.ACTION_UP)
            }
            press(true, text)
            assertEquals(listOf("q"), output)
            press(false, text)
            press(true, phone)
            press(true, text or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD)
            press(true, text, cancel = true)
            keyboard.setChineseMode(true)
            press(true, text)
            assertEquals("A changed editor, cancellation or Chinese composition must cancel the touch",
                listOf("q"), output)
        }
    }

    @Test fun anotherPointerStopsDeleteSelectionBeforeAndAfterTheDragStarts() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val keyboard = AeixKeyboardView(instrumentation.targetContext)
            keyboard.layout(0, 0, 1000, 400)
            val delete = keyboard.visibleKeyCells().first { it.key.action == KeyAction.DELETE }
            val letter = keyboard.visibleKeyCells().first { it.key.label == "n" }
            val counts = mutableListOf<Int>()
            keyboard.onDeleteDrag = { counts.add(it) }
            var downTime = 0L
            fun send(action: Int, offset: Float, second: Boolean = false) {
                if (action == MotionEvent.ACTION_DOWN) downTime = SystemClock.uptimeMillis()
                val pointers = if (second) 2 else 1
                val properties = Array(pointers) { index -> MotionEvent.PointerProperties().apply { id = index; toolType = MotionEvent.TOOL_TYPE_FINGER } }
                val positions = Array(pointers) { index -> MotionEvent.PointerCoords().apply {
                    val key = if (index == 0) delete else letter
                    x = (key.left + key.right) / 2f + if (index == 0) offset else 0f
                    y = (key.top + key.bottom) / 2f
                } }
                val event = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, pointers, properties,
                    positions, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
                try { keyboard.onTouchEvent(event) } finally { event.recycle() }
            }
            val pointerDown = MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
            send(MotionEvent.ACTION_DOWN, 0f)
            send(pointerDown, 0f, true)
            send(MotionEvent.ACTION_MOVE, -200f, true)
            send(MotionEvent.ACTION_CANCEL, -200f, true)
            assertEquals(emptyList<Int>(), counts)
            send(MotionEvent.ACTION_DOWN, 0f)
            send(MotionEvent.ACTION_MOVE, -200f)
            assertEquals(1, counts.size)
            send(pointerDown, -200f, true)
            send(MotionEvent.ACTION_MOVE, -250f, true)
            assertEquals(1, counts.size)
            send(MotionEvent.ACTION_CANCEL, -250f, true)
        }
    }

    @Suppress("DEPRECATION")
    @Test fun systemFeedbackUsesNativeVibrationAndDefaultVolumeEvenWhenTheViewDisablesHaptics() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val context = instrumentation.targetContext
            val calls = mutableListOf<Pair<Int, Int>>()
            val effects = mutableListOf<Pair<Int, Float>>()
            val view = object : View(context) {
                override fun performHapticFeedback(feedbackConstant: Int, flags: Int): Boolean {
                    calls.add(feedbackConstant to flags)
                    return false
                }
            }.apply { isHapticFeedbackEnabled = false }
            val feedback = KeyFeedback.forView(view) { effect, volume -> effects.add(effect to volume) }
            val nativeVibration = Build.VERSION.SDK_INT >= 26 && context.getSystemService(Vibrator::class.java)?.hasVibrator() == true
            assertEquals(android.content.pm.PackageManager.PERMISSION_GRANTED,
                context.checkCallingOrSelfPermission(android.Manifest.permission.VIBRATE))
            val space = KeySpec("␣", KeyAction.SPACE)
            feedback.press(space, true, true, false)
            assertEquals(if (nativeVibration) emptyList() else listOf(HapticFeedbackConstants.KEYBOARD_TAP to
                (HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING or HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING)), calls)
            assertEquals(listOf(AudioManager.FX_KEYPRESS_SPACEBAR to -1f), effects)
            calls.clear()
            effects.clear()
            feedback.press(space, true, true, true)
            val hapticsEnabled = Settings.System.getInt(context.contentResolver, Settings.System.HAPTIC_FEEDBACK_ENABLED, 0) == 1
            val soundsEnabled = Settings.System.getInt(context.contentResolver, Settings.System.SOUND_EFFECTS_ENABLED, 0) == 1
            assertEquals(if (hapticsEnabled && !nativeVibration) listOf(HapticFeedbackConstants.KEYBOARD_TAP to
                HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING) else emptyList(), calls)
            assertEquals(if (soundsEnabled) listOf(AudioManager.FX_KEYPRESS_SPACEBAR to -1f) else emptyList(), effects)
        }
    }

    @Test fun feedbackSwitchesPersistAndAffectAnExistingKeyboardImmediately() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val context = instrumentation.targetContext
            val preferences = context.getSharedPreferences("input-settings", Context.MODE_PRIVATE)
            val names = listOf("key_haptics", "key_sounds", "key_follow_system")
            val previous = preferences.all
            val edit = preferences.edit()
            names.forEach { edit.remove(it) }
            edit.apply()
            try {
                val keyboard = AeixKeyboardView(context)
                keyboard.layout(0, 0, 1000, 400)
                var systemSounds = true
                var pulses = 0
                val sounds = mutableListOf<Int>()
                val volumes = mutableListOf<Float>()
                keyboard.keyFeedback = KeyFeedback({ true }, { systemSounds }, { pulses++ },
                    { effect, volume -> sounds.add(effect); volumes.add(volume) })
                fun tap(action: KeyAction) {
                    val cell = keyboard.visibleKeyCells().first { it.key.action == action }
                    val start = SystemClock.uptimeMillis()
                    for (eventType in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                        val event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), eventType,
                            (cell.left + cell.right) / 2f, (cell.top + cell.bottom) / 2f, 0)
                        try { keyboard.onTouchEvent(event) } finally { event.recycle() }
                    }
                }
                fun switches() = KeyFeedbackSettings(context).run {
                    (0 until childCount).map { getChildAt(it) }.filterIsInstance<Switch>()
                        .associateBy { it.text.toString() }
                }
                val controls = switches()
                assertEquals(true, controls.getValue("按键振动").isChecked)
                assertEquals(false, controls.getValue("按键音效").isChecked)
                assertEquals(true, controls.getValue("跟随系统设置").isChecked)
                tap(KeyAction.TEXT)
                assertEquals(1, pulses)
                assertEquals(emptyList<Int>(), sounds)
                controls.getValue("按键振动").toggle()
                controls.getValue("按键音效").toggle()
                tap(KeyAction.DELETE)
                systemSounds = false
                tap(KeyAction.ENTER)
                assertEquals(listOf(AudioManager.FX_KEYPRESS_DELETE), sounds)
                controls.getValue("跟随系统设置").toggle()
                tap(KeyAction.ENTER)
                keyboard.setInputEnabled(false)
                tap(KeyAction.TEXT)
                assertEquals(1, pulses)
                assertEquals(listOf(AudioManager.FX_KEYPRESS_DELETE, AudioManager.FX_KEYPRESS_RETURN), sounds)
                assertEquals(listOf(-1f, -1f), volumes)
                assertEquals(controls.mapValues { it.value.isChecked }, switches().mapValues { it.value.isChecked })
            } finally {
                val restore = preferences.edit()
                for (name in names) {
                    val value = previous[name] as? Boolean
                    if (value == null) restore.remove(name) else restore.putBoolean(name, value)
                }
                restore.apply()
            }
        }
    }

    @Test fun spaceDragConsumesReleaseAndHapticsFollowLiveSettings() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val context = instrumentation.targetContext
            val feedback = KeyFeedbackPrefs(context)
            val previous = feedback.haptics
            val previousSounds = feedback.sounds
            val keyboard = AeixKeyboardView(context)
            keyboard.layout(0, 0, 1000, 400)
            val space = keyboard.visibleKeyCells().single { it.key.action == KeyAction.SPACE }
            val center = (space.left + space.right) / 2f
            val row = (space.top + space.bottom) / 2f
            val distance = context.resources.displayMetrics.density * 34f
            val keys = mutableListOf<KeyAction>()
            val moves = mutableListOf<Int>()
            var pulses = 0
            keyboard.onKey = { action, _ -> keys.add(action) }
            keyboard.onSpaceDrag = { moves.add(it) }
            val sounds = mutableListOf<Int>()
            keyboard.keyFeedback = KeyFeedback({ true }, { true }, { pulses++ }, { effect, _ -> sounds.add(effect) })
            val start = SystemClock.uptimeMillis()
            fun send(action: Int, offset: Float = 0f) {
                val event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, center + offset, row, 0)
                try { keyboard.onTouchEvent(event) } finally { event.recycle() }
            }
            try {
                feedback.haptics = false
                feedback.sounds = false
                send(MotionEvent.ACTION_DOWN)
                send(MotionEvent.ACTION_UP, 2f)
                assertEquals(listOf(KeyAction.SPACE), keys)
                assertEquals(0, pulses)
                feedback.haptics = true
                feedback.sounds = true
                send(MotionEvent.ACTION_DOWN)
                send(MotionEvent.ACTION_MOVE, -distance)
                send(MotionEvent.ACTION_MOVE, -distance)
                send(MotionEvent.ACTION_UP)
                assertEquals(listOf(-2, 2), moves)
                assertEquals(1, pulses)
                assertEquals(listOf(AudioManager.FX_KEYPRESS_SPACEBAR), sounds)
                feedback.haptics = false
                feedback.sounds = false
                send(MotionEvent.ACTION_DOWN)
                send(MotionEvent.ACTION_UP, distance)
                send(MotionEvent.ACTION_DOWN)
                send(MotionEvent.ACTION_CANCEL)
                send(MotionEvent.ACTION_UP, distance)
                send(MotionEvent.ACTION_DOWN)
                keyboard.resetForEditor("完成")
                send(MotionEvent.ACTION_UP, distance)
                assertEquals(listOf(-2, 2, 2), moves)
                assertEquals(listOf(KeyAction.SPACE), keys)
                assertEquals(1, pulses)
            } finally {
                feedback.haptics = previous
                feedback.sounds = previousSounds
            }
        }
    }

    @Test fun overlappingLettersFollowPressOrderAndRespectCancellation() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val keyboard = AeixKeyboardView(instrumentation.targetContext)
            keyboard.layout(0, 0, 1000, 400)
            val output = mutableListOf<String>()
            keyboard.onKey = { action, text -> output.add(if (action == KeyAction.DELETE) "delete" else text) }
            val first = keyboard.visibleKeyCells().first { it.key.label == "n" }
            val second = keyboard.visibleKeyCells().first { it.key.label == "i" }
            val delete = keyboard.visibleKeyCells().first { it.key.action == KeyAction.DELETE }
            var downTime = 0L
            var eventTime = SystemClock.uptimeMillis()
            fun send(action: Int, vararg pointers: Pair<Int, KeyCell?>) {
                eventTime += 5
                if (action == MotionEvent.ACTION_DOWN) downTime = eventTime
                val properties = Array(pointers.size) { index ->
                    MotionEvent.PointerProperties().apply {
                        id = pointers[index].first
                        toolType = MotionEvent.TOOL_TYPE_FINGER
                    }
                }
                val coordinates = Array(pointers.size) { index ->
                    val cell = pointers[index].second
                    MotionEvent.PointerCoords().apply {
                        x = if (cell == null) -10f else (cell.left + cell.right) / 2f
                        y = if (cell == null) -10f else (cell.top + cell.bottom) / 2f
                        pressure = 1f
                        size = 1f
                    }
                }
                val event = MotionEvent.obtain(downTime, eventTime, action, pointers.size, properties,
                    coordinates, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
                try {
                    keyboard.onTouchEvent(event)
                } finally {
                    event.recycle()
                }
            }
            val secondPointer = 1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT
            fun overlap() {
                output.clear()
                send(MotionEvent.ACTION_DOWN, 2 to first)
                send(MotionEvent.ACTION_POINTER_DOWN or secondPointer, 2 to first, 5 to second)
            }
            fun releaseSecond() = send(MotionEvent.ACTION_POINTER_UP or secondPointer, 2 to first, 5 to second)
            for (chinese in listOf(false, true)) {
                keyboard.setChineseMode(chinese)
                repeat(100) {
                    overlap()
                    releaseSecond()
                    assertEquals(emptyList<String>(), output)
                    send(MotionEvent.ACTION_UP, 2 to first)
                    assertEquals(listOf("n", "i"), output)
                    overlap()
                    send(MotionEvent.ACTION_POINTER_UP, 2 to first, 5 to second)
                    assertEquals(listOf("n"), output)
                    send(MotionEvent.ACTION_UP, 5 to second)
                    assertEquals(listOf("n", "i"), output)
                }
            }
            overlap()
            releaseSecond()
            send(MotionEvent.ACTION_MOVE, 2 to null)
            assertEquals(listOf("i"), output)
            send(MotionEvent.ACTION_UP, 2 to first)
            assertEquals(listOf("i"), output)
            overlap()
            releaseSecond()
            send(MotionEvent.ACTION_CANCEL, 2 to first)
            assertEquals(emptyList<String>(), output)
            overlap()
            releaseSecond()
            keyboard.setEditorInputType(android.text.InputType.TYPE_CLASS_TEXT)
            send(MotionEvent.ACTION_UP, 2 to first)
            assertEquals(emptyList<String>(), output)
            send(MotionEvent.ACTION_DOWN, 2 to first)
            send(MotionEvent.ACTION_UP, 2 to first)
            assertEquals(listOf("n"), output)
            send(MotionEvent.ACTION_DOWN, 2 to delete)
            assertEquals(listOf("n"), output)
            send(MotionEvent.ACTION_UP, 2 to delete)
            assertEquals(listOf("n", "delete"), output)
        }
    }
}

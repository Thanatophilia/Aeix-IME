package org.aeix.ime

import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class KeyboardTouchOrderDeviceTest {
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
            assertEquals(listOf("n", "delete"), output)
            send(MotionEvent.ACTION_UP, 2 to delete)
            assertEquals(listOf("n", "delete"), output)
        }
    }
}

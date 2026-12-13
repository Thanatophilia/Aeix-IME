package org.aeix.ime

import android.content.Context
import android.text.InputType
import android.view.MotionEvent
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test

/** Checks displacement while the pointer is still down, before any fling or page snap. */
class KeyboardScrollDeviceTest {
    @Test fun contentRailsTrackTheFingerAndKeepActionsOutsideTheirClip() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val preferences = context.getSharedPreferences("keyboard-pages", Context.MODE_PRIVATE)
        val previous = preferences.all
        try {
            preferences.edit().clear().putInt("symbol_category", 4).commit()
            assertEquals("The former math group keeps its meaning after category reordering", 6,
                KeyboardPagePrefs.category(context))
            assertEquals(0f, KeyboardPagePrefs.symbolOffset(context, 6), .001f)
            instrumentation.runOnMainSync {
                val view = AeixKeyboardView(context)
                val output = mutableListOf<String>()
                view.onKey = { action, text -> if (action == KeyAction.LITERAL) output += text }
                view.layout(0, 0, 600, 800)
                view.resetForEditor("发送")
                var stamp = android.os.SystemClock.uptimeMillis()
                fun event(action: Int, x: Float, y: Float) {
                    val motion = MotionEvent.obtain(stamp, stamp + 16, action, x, y, 0)
                    view.onTouchEvent(motion)
                    motion.recycle()
                    stamp += 16
                }
                fun tap(x: Float, y: Float) {
                    event(MotionEvent.ACTION_DOWN, x, y)
                    event(MotionEvent.ACTION_UP, x, y)
                }
                tap(45f, 700f)
                assertEquals(KeyboardPage.SYMBOLS, view.currentPage())
                val delete = view.visibleKeyCells().single { it.key.action == KeyAction.DELETE }
                val footer = view.visibleKeyCells().filter { it.viewport == null && it.top >= 600f }
                event(MotionEvent.ACTION_DOWN, 150f, 400f)
                event(MotionEvent.ACTION_MOVE, 150f, 350f)
                val first = view.currentSymbolOffset()
                assertEquals(50f, first * KeyboardLayout.symbolRowHeight(800f), .02f)
                event(MotionEvent.ACTION_MOVE, 150f, 300f)
                assertEquals(100f, view.currentSymbolOffset() * KeyboardLayout.symbolRowHeight(800f), .02f)
                assertEquals(delete, view.visibleKeyCells().single { it.key.action == KeyAction.DELETE })
                assertEquals(footer, view.visibleKeyCells().filter { it.viewport == null && it.top >= 600f })
                event(MotionEvent.ACTION_CANCEL, 150f, 300f)
                assertTrue(output.isEmpty())
                val category = view.currentSymbolCategory()
                event(MotionEvent.ACTION_DOWN, 400f, 40f)
                event(MotionEvent.ACTION_MOVE, 200f, 40f)
                assertTrue(view.currentCategoryScrollOffset() > 1f)
                assertEquals(category, view.currentSymbolCategory())
                event(MotionEvent.ACTION_CANCEL, 200f, 40f)
                view.resetForEditor("发送", InputType.TYPE_CLASS_NUMBER)
                val before = view.visibleKeyCells().filter { it.key.action == KeyAction.NUMBER_SYMBOL }
                assertEquals(4, before.size)
                event(MotionEvent.ACTION_DOWN, 35f, 400f)
                event(MotionEvent.ACTION_MOVE, 35f, 350f)
                assertEquals(50f, view.currentNumberSymbolOffset() * KeyboardLayout.numberSymbolRowHeight(800f), .02f)
                event(MotionEvent.ACTION_MOVE, 35f, 300f)
                assertEquals(100f, view.currentNumberSymbolOffset() * KeyboardLayout.numberSymbolRowHeight(800f), .02f)
                event(MotionEvent.ACTION_CANCEL, 35f, 300f)
                assertTrue(output.isEmpty())
                val target = view.visibleKeyCells().first { it.key.action == KeyAction.NUMBER_SYMBOL && it.visibleHeight > 100f }
                tap((target.left + target.right) / 2f, (target.visibleTop + target.visibleBottom) / 2f)
                assertEquals(listOf(target.key.label), output)
                val zero = view.visibleKeyCells().single { it.key.label == "0" }
                val two = view.visibleKeyCells().single { it.key.label == "2" }
                assertEquals(two.left, zero.left, .01f)
                assertEquals(two.right, zero.right, .01f)
                assertEquals(300f, (zero.left + zero.right) / 2f, .01f)
                view.onCancelPendingInputEvents()
            }
        } finally {
            val editor = preferences.edit().clear()
            previous.forEach { (key, value) ->
                when (value) {
                    is String -> editor.putString(key, value)
                    is Int -> editor.putInt(key, value)
                    is Boolean -> editor.putBoolean(key, value)
                }
            }
            editor.commit()
        }
    }
}

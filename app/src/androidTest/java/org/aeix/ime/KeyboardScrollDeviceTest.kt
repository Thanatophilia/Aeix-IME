package org.aeix.ime

import android.content.Context
import android.text.InputType
import android.view.MotionEvent
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test

/** Verifies horizontal symbol pages, category handoff, and the independent numeric rail. */
class KeyboardScrollDeviceTest {
    @Test fun symbolPagesSwipeHorizontallyAndContinueIntoTheNextCategory() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val preferences = context.getSharedPreferences("keyboard-pages", Context.MODE_PRIVATE)
        val previous = preferences.all
        try {
            preferences.edit().clear().putInt("symbol_category", 0).commit()
            val chineseCategory = KeyboardLayout.symbolCategories.indexOf("中文")
            val englishCategory = KeyboardLayout.symbolCategories.indexOf("英文")
            assertEquals(chineseCategory, KeyboardPagePrefs.category(context))
            instrumentation.runOnMainSync {
                val view = AeixKeyboardView(context)
                val output = mutableListOf<String>()
                view.onKey = { action, text ->
                    if (action == KeyAction.LITERAL || action == KeyAction.SYMBOL_TEXT) output += text
                }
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
                fun swipe(x1: Float, y1: Float, x2: Float, y2: Float) {
                    event(MotionEvent.ACTION_DOWN, x1, y1)
                    event(MotionEvent.ACTION_MOVE, x2, y2)
                    event(MotionEvent.ACTION_UP, x2, y2)
                    // Finish the short page animation deterministically inside this test.
                    view.onCancelPendingInputEvents()
                }

                tap(45f, 700f)
                assertEquals(KeyboardPage.SYMBOLS, view.currentPage())
                assertEquals(chineseCategory, view.currentSymbolCategory())
                assertEquals(0, view.currentSymbolPage())
                val group = KeyboardLayout.symbolGroups[chineseCategory]
                val lastPage = KeyboardLayout.maxSymbolPage(chineseCategory).toInt()
                assertTrue("The Chinese punctuation group spans multiple horizontal pages", lastPage > 0)
                repeat(lastPage) { page ->
                    swipe(500f, 400f, 250f, 400f)
                    assertEquals(page + 1, view.currentSymbolPage())
                    assertEquals(chineseCategory, view.currentSymbolCategory())
                }
                val finalPageSymbols = view.visibleKeyCells()
                    .filter { it.key.action == KeyAction.TEXT && it.viewport != null }
                    .map { it.key.label }
                assertEquals(group.drop(lastPage * KeyboardLayout.SYMBOL_PAGE_SLOTS), finalPageSymbols)

                swipe(500f, 400f, 250f, 400f)
                assertEquals("Swiping past a group's final page enters the next group", englishCategory, view.currentSymbolCategory())
                assertEquals(0, view.currentSymbolPage())
                swipe(250f, 400f, 500f, 400f)
                assertEquals("Swiping back from a group start returns to the previous group's final page", chineseCategory,
                    view.currentSymbolCategory())
                assertEquals(lastPage, view.currentSymbolPage())

                val category = view.currentSymbolCategory()
                val page = view.currentSymbolPage()
                swipe(350f, 400f, 350f, 300f)
                assertEquals("Vertical drags do not move the symbol page", category, view.currentSymbolCategory())
                assertEquals(page, view.currentSymbolPage())
                val categoryBeforeHeaderDrag = view.currentSymbolCategory()
                event(MotionEvent.ACTION_DOWN, 400f, 40f)
                event(MotionEvent.ACTION_MOVE, 200f, 40f)
                assertTrue(view.currentCategoryScrollOffset() > 1f)
                assertEquals(categoryBeforeHeaderDrag, view.currentSymbolCategory())
                view.onCancelPendingInputEvents()

                view.resetForEditor("发送", InputType.TYPE_CLASS_NUMBER)
                val before = view.visibleKeyCells().filter { it.key.action == KeyAction.NUMBER_SYMBOL }
                assertEquals(4, before.size)
                event(MotionEvent.ACTION_DOWN, 35f, 400f)
                event(MotionEvent.ACTION_MOVE, 35f, 350f)
                assertEquals(50f, view.currentNumberSymbolOffset() * KeyboardLayout.numberSymbolRowHeight(800f), .02f)
                event(MotionEvent.ACTION_CANCEL, 35f, 350f)
                assertTrue(output.isEmpty())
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

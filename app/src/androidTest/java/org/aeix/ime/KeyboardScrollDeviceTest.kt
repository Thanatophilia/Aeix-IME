package org.aeix.ime

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.text.InputType
import android.view.MotionEvent
import android.view.View
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test

/** Verifies horizontal symbol pages, category handoff, and the independent numeric rail. */
class KeyboardScrollDeviceTest {
    @Test fun clipboardQuickPasteShowsAndCommitsTheCopiedText() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        lateinit var bar: KeyboardTopBar
        var inserted: String? = null
        instrumentation.runOnMainSync {
            bar = KeyboardTopBar(context)
            val height = (40 * context.resources.displayMetrics.density + .5f).toInt()
            bar.measure(
                View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
            bar.layout(0, 0, 600, height)
            bar.onQuickPaste = { inserted = it }
            bar.setClipboardQuickPaste("从剪贴板复制的内容")
        }
        instrumentation.runOnMainSync {
            assertTrue(bar.isQuickPasteRowShown())
            assertTrue(bar.quickPasteButton().performClick())
            assertEquals("从剪贴板复制的内容", inserted)
            bar.setClipboardQuickPaste(null)
            assertFalse(bar.isQuickPasteRowShown())
        }
    }

    @Test fun symbolCategoriesMoveIntoTheTopBarAndKeepTheMoreMenu() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val lastCategory = KeyboardLayout.symbolCategories.lastIndex
        var selectedCategory = -1
        lateinit var bar: KeyboardTopBar
        instrumentation.runOnMainSync {
            bar = KeyboardTopBar(context)
            val width = 600
            val height = (40 * context.resources.displayMetrics.density + .5f).toInt()
            bar.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
            bar.layout(0, 0, width, height)
            bar.onSymbolCategory = { category ->
                selectedCategory = category
                bar.setSymbolPage(true, category)
            }
            bar.setSymbolPage(true, lastCategory)
        }
        instrumentation.waitForIdleSync()
        instrumentation.runOnMainSync {
            assertTrue(bar.isSymbolCategoryRowShown())
            assertFalse("The ordinary toolbar is replaced on the symbol page", bar.isToolbarRowShown())
            assertTrue("The secondary menu remains available", bar.isSymbolMoreShown())
            assertTrue(bar.symbolCategoryTab(lastCategory)!!.performClick())
            assertEquals(lastCategory, selectedCategory)
            bar.setSymbolPage(false, lastCategory)
            assertFalse(bar.isSymbolCategoryRowShown())
            assertTrue("The toolbar returns on the letter page", bar.isToolbarRowShown())
        }
    }

    @Test fun numericSymbolsStayInsideTheInsetRailWhileScrolling() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        instrumentation.runOnMainSync {
            val view = AeixKeyboardView(context)
            val density = context.resources.displayMetrics.density
            val types = listOf(InputType.TYPE_CLASS_NUMBER, InputType.TYPE_CLASS_PHONE,
                InputType.TYPE_CLASS_DATETIME or InputType.TYPE_DATETIME_VARIATION_DATE)
            for ((width, height) in listOf(600 to 800, 1000 to 360)) {
                view.layout(0, 0, width, height)
                val rail = KeyboardLayout.numberViewport(width.toFloat(), height.toFloat())
                val gap = 2.5f * density
                val radius = 7f * density
                val left = gap
                val right = rail.right - gap
                val top = gap
                val bottom = rail.bottom - gap
                fun drawAndCheck() {
                    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                    view.draw(Canvas(bitmap))
                    try {
                        var glyphPixels = 0
                        for (y in 0 until rail.bottom.toInt()) for (x in 0 until rail.right.toInt()) {
                            val pixel = bitmap.getPixel(x, y)
                            if (Color.red(pixel) >= 180 || Color.green(pixel) >= 180 || Color.blue(pixel) >= 180) continue
                            glyphPixels++
                            val px = x + .5f
                            val py = y + .5f
                            val nearX = px.coerceIn(left + radius, right - radius)
                            val nearY = py.coerceIn(top + radius, bottom - radius)
                            val distance = (px - nearX) * (px - nearX) + (py - nearY) * (py - nearY)
                            val withinBounds = px >= left - .75f && px <= right + .75f &&
                                py >= top - .75f && py <= bottom + .75f
                            assertTrue("Scrolled symbol pixel at ($x,$y) escaped the white rail",
                                withinBounds && distance <= (radius + .75f) * (radius + .75f))
                        }
                        assertTrue("The scrolling rail still renders symbols", glyphPixels > 0)
                    } finally {
                        bitmap.recycle()
                    }
                }
                var stamp = android.os.SystemClock.uptimeMillis()
                fun event(action: Int, x: Float, y: Float) {
                    val motion = MotionEvent.obtain(stamp, stamp + 16, action, x, y, 0)
                    view.onTouchEvent(motion)
                    motion.recycle()
                    stamp += 16
                }
                for (inputType in types) for (fraction in listOf(.4f, .48f, .56f, .64f)) {
                    view.resetForEditor("发送", inputType)
                    val x = rail.right / 2f
                    val y = rail.bottom / 2f
                    event(MotionEvent.ACTION_DOWN, x, y)
                    val scrollDistance = maxOf(KeyboardLayout.numberSymbolRowHeight(height.toFloat()) * fraction,
                        2f * android.view.ViewConfiguration.get(context).scaledTouchSlop)
                    event(MotionEvent.ACTION_MOVE, x, y - scrollDistance)
                    drawAndCheck()
                    event(MotionEvent.ACTION_CANCEL, x, y)
                    drawAndCheck()
                }
                view.onCancelPendingInputEvents()
            }
        }
    }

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

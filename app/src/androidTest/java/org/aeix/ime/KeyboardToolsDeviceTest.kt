package org.aeix.ime

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Rect
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.view.inspector.WindowInspector
import android.widget.EditText
import android.widget.ImageButton
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.recyclerview.widget.RecyclerView
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class KeyboardToolsDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val target = instrumentation.targetContext
    private val device = UiDevice.getInstance(instrumentation)

    private fun find(root: View, predicate: (View) -> Boolean): View? {
        if (predicate(root)) return root
        if (root is ViewGroup) for (i in 0 until root.childCount) find(root.getChildAt(i), predicate)?.let { return it }
        return null
    }

    private fun editor(): EditText = WindowInspector.getGlobalWindowViews().firstNotNullOfOrNull {
        find(it) { view -> view is EditText && view.contentDescription == "Aeix test editor" }
    } as? EditText ?: error("Missing tools test editor")

    private fun assertActiveToolbarTool(expected: String?) {
        val labels = listOf("更多工具", "表情", "剪贴板", "输入方式", "文本编辑")
        val deadline = SystemClock.uptimeMillis() + 5000
        var matched = false
        while (!matched && SystemClock.uptimeMillis() < deadline) {
            instrumentation.runOnMainSync {
                val toolbar = WindowInspector.getGlobalWindowViews().firstNotNullOfOrNull {
                    find(it) { view -> view.contentDescription == "Aeix toolbar" }
                } ?: error("Missing toolbar")
                val buttons = labels.associateWith { label ->
                    find(toolbar) { it is ImageButton && it.contentDescription == label } as? ImageButton
                        ?: error("Missing toolbar button: $label")
                }
                matched = buttons.all { (label, button) -> button.isSelected == (label == expected) }
                if (matched && expected != null) {
                    val button = buttons.getValue(expected)
                    assertEquals("Unexpected icon tint: $expected", 0xFF24578C.toInt(),
                        button.imageTintList?.defaultColor)
                    assertTrue("Active toolbar icon needs a visible background",
                        button.background is android.graphics.drawable.RippleDrawable)
                }
            }
            if (!matched) SystemClock.sleep(50)
        }
        assertTrue("Toolbar did not update active icon to $expected", matched)
    }

    private fun text(): String {
        var value = ""
        instrumentation.runOnMainSync { value = editor().text.toString() }
        return value
    }

    private fun selection(): Pair<Int, Int> {
        var value = -1 to -1
        instrumentation.runOnMainSync { value = editor().selectionStart to editor().selectionEnd }
        return value
    }

    private fun await(message: String, timeout: Long = 10000, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + timeout
        while (SystemClock.uptimeMillis() < deadline) {
            if (condition()) return
            SystemClock.sleep(75)
        }
        assertTrue(message + "; text=" + text(), condition())
    }

    private fun tap(description: String) {
        val view = device.wait(Until.findObject(By.desc(description)), 10000)
        assertNotNull("Missing action " + description, view)
        view!!.click()
    }

    private fun setText(value: String) {
        instrumentation.runOnMainSync {
            editor().setText(value)
            editor().setSelection(value.length)
        }
        device.waitForIdle()
    }

    private fun focus() {
        instrumentation.runOnMainSync {
            val editor = editor()
            editor.requestFocus()
            val manager = editor.context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            manager.restartInput(editor)
            editor.post { manager.showSoftInput(editor, InputMethodManager.SHOW_IMPLICIT) }
        }
        assertNotNull(device.wait(Until.findObject(By.desc("Aeix keyboard")), 10000))
    }

    private fun type(value: String) {
        for (letter in value) {
            val keyboard = device.wait(Until.findObject(By.desc("Aeix keyboard")), 10000)!!.visibleBounds
            val row: Int
            val x: Float
            when {
                letter in "qwertyuiop" -> { row = 0; x = ("qwertyuiop".indexOf(letter) + .5f) / 10 }
                letter in "asdfghjkl" -> { row = 1; x = ("asdfghjkl".indexOf(letter) + 1f) / 10 }
                else -> { row = 2; x = ("zxcvbnm".indexOf(letter) + 2f) / 10 }
            }
            device.click((keyboard.left + keyboard.width() * x).toInt(),
                (keyboard.top + keyboard.height() * (row + .5f) / 4).toInt())
        }
    }

    private fun bounds(view: View): Rect {
        val point = IntArray(2)
        view.getLocationOnScreen(point)
        return Rect(point[0], point[1], point[0] + view.width, point[1] + view.height)
    }

    private fun geometry(): List<Rect> {
        var result = emptyList<Rect>()
        instrumentation.runOnMainSync {
            val area = WindowInspector.getGlobalWindowViews().firstNotNullOfOrNull {
                find(it) { view -> view is InputAreaView && view.isShown }
            } as? InputAreaView ?: error("Missing input area")
            result = listOf(bounds(area), bounds(area.headerArea), bounds(area.keyboardArea), bounds(editor()))
        }
        return result
    }

    private fun hasPanelAction(description: String): Boolean {
        var found = false
        instrumentation.runOnMainSync {
            val panel = WindowInspector.getGlobalWindowViews().firstNotNullOfOrNull {
                find(it) { view -> view is KeyboardToolsPanel && view.isShown }
            } as? KeyboardToolsPanel ?: error("Missing tools panel")
            found = find(panel) { it.contentDescription == description } != null
        }
        return found
    }

    private fun clipboardGridSpanCount(): Int {
        var spanCount = 0
        instrumentation.runOnMainSync {
            val panel = WindowInspector.getGlobalWindowViews().firstNotNullOfOrNull {
                find(it) { view -> view is KeyboardToolsPanel && view.isShown }
            } as? KeyboardToolsPanel ?: error("Missing tools panel")
            val grid = find(panel) { it is RecyclerView && it.contentDescription == "Clipboard grid" }
                as? RecyclerView ?: error("Missing clipboard grid")
            spanCount = (grid.layoutManager as? androidx.recyclerview.widget.GridLayoutManager)?.spanCount ?: 0
        }
        return spanCount
    }

    private fun clipboardCategoryHeightDp(): Int {
        var height = 0
        instrumentation.runOnMainSync {
            val panel = WindowInspector.getGlobalWindowViews().firstNotNullOfOrNull {
                find(it) { view -> view is KeyboardToolsPanel && view.isShown }
            } as? KeyboardToolsPanel ?: error("Missing tools panel")
            val rail = find(panel) { it.contentDescription == "剪贴板分组" }
                ?: error("Missing clipboard category rail")
            height = (rail.height / target.resources.displayMetrics.density).toInt()
        }
        return height
    }

    private fun clipboardGridCanScrollDown(): Boolean {
        var canScroll = false
        instrumentation.runOnMainSync {
            val panel = WindowInspector.getGlobalWindowViews().firstNotNullOfOrNull {
                find(it) { view -> view is KeyboardToolsPanel && view.isShown }
            } as? KeyboardToolsPanel ?: error("Missing tools panel")
            val grid = find(panel) { it is RecyclerView && it.contentDescription == "Clipboard grid" }
                as? RecyclerView ?: error("Missing clipboard grid")
            canScroll = grid.canScrollVertically(1)
        }
        return canScroll
    }

    private fun clipboardGridState(category: String): Pair<Int, Boolean> {
        var state = 0 to false
        instrumentation.runOnMainSync {
            val panel = WindowInspector.getGlobalWindowViews().firstNotNullOfOrNull {
                find(it) { view -> view is KeyboardToolsPanel && view.isShown }
            } as? KeyboardToolsPanel ?: error("Missing tools panel")
            val grid = find(panel) { it is RecyclerView && it.contentDescription == "Clipboard grid" }
                as? RecyclerView ?: error("Missing clipboard grid")
            val tab = find(panel) { it.contentDescription == "剪贴板分类 $category" }
                ?: error("Missing clipboard category: $category")
            state = (grid.adapter?.itemCount ?: 0) to tab.isSelected
        }
        return state
    }

    private fun clipboardGridVisibleTexts(): List<String> {
        var texts = emptyList<String>()
        instrumentation.runOnMainSync {
            val panel = WindowInspector.getGlobalWindowViews().firstNotNullOfOrNull {
                find(it) { view -> view is KeyboardToolsPanel && view.isShown }
            } as? KeyboardToolsPanel ?: error("Missing tools panel")
            val grid = find(panel) { it is RecyclerView && it.contentDescription == "Clipboard grid" }
                as? RecyclerView ?: error("Missing clipboard grid")
            texts = (0 until grid.childCount).mapNotNull { index ->
                (find(grid.getChildAt(index)) { it is TextView } as? TextView)?.text?.toString()
            }
        }
        return texts
    }

    private fun setSystemClipboard(value: String) {
        val clipboard = target.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        instrumentation.runOnMainSync { clipboard.setPrimaryClip(ClipData.newPlainText("tools-test", value)) }
    }

    private fun assertGeometry(expected: List<Rect>) {
        device.waitForIdle()
        assertEquals("Tools must retain key area, top bar and app geometry", expected, geometry())
        instrumentation.runOnMainSync { assertTrue("Tools must retain editor focus", editor().hasFocus()) }
    }

    private fun assertTextEditorLayout() {
        fun control(description: String) = device.wait(Until.findObject(By.desc(description)), 5000)
            ?: error("Missing editor control: $description")
        val left = control("光标向左").visibleBounds
        val right = control("光标向右").visibleBounds
        val up = control("光标向上").visibleBounds
        val down = control("光标向下").visibleBounds
        val select = control("选择模式").visibleBounds
        val all = control("全选").visibleBounds
        val copy = control("复制").visibleBounds
        val paste = control("粘贴").visibleBounds
        val delete = control("退格").visibleBounds
        val home = control("移到全文开头").visibleBounds
        val end = control("移到全文末尾").visibleBounds
        assertEquals("Left fills the direction area's height", up.top, left.top)
        assertEquals("Left fills the direction area's height", down.bottom, left.bottom)
        assertEquals("Right fills the direction area's height", left.height(), right.height())
        assertTrue("Up, Select and Down form the middle column",
            up.bottom <= select.top && select.bottom <= down.top && up.left == select.left && select.left == down.left)
        assertTrue("Selection, copy and paste form a right column",
            all.left == copy.left && copy.left == paste.left && all.bottom <= copy.top && copy.bottom <= paste.top)
        assertTrue("Document controls form the bottom row", home.top >= left.bottom && end.top == home.top)
        assertTrue("Backspace sits below the right action column", kotlin.math.abs(paste.left - delete.left) <= 1)
        assertFalse("Copy is disabled without a selection", control("复制").isEnabled)
        assertFalse("Cut replaces Select All only when there is a selection", device.hasObject(By.desc("剪切")))
    }

    private fun screenshot(name: String) {
        val dir = File(target.getExternalFilesDir(null), "aeix-tests").apply { mkdirs() }
        device.takeScreenshot(File(dir, "tools-" + name + ".png"))
    }

    private fun chooseMode(label: String) {
        if (device.hasObject(By.desc("输入方式"))) tap("输入方式")
        else tap("更多工具")
        if (!device.hasObject(By.desc(label))) tap("输入方式")
        tap(label)
        assertTrue(device.wait(Until.gone(By.desc("Aeix tools panel")), 10000))
    }

    private fun assertCandidatesOnly() {
        assertNotNull(device.wait(Until.findObject(By.desc("Aeix candidates")), 5000))
        assertFalse("The toolbar must be absent during pinyin composition", device.hasObject(By.desc("Aeix toolbar")))
        for (description in listOf("更多工具", "表情", "剪贴板", "输入方式", "文本编辑", "收起键盘")) {
            assertFalse("Candidates must not contain a toolbar action: " + description, device.hasObject(By.desc(description)))
        }
    }

    private fun inputArea(): InputAreaView = WindowInspector.getGlobalWindowViews().firstNotNullOfOrNull {
        find(it) { view -> view is InputAreaView && view.isShown }
    } as? InputAreaView ?: error("Missing input area")

    private fun awaitToolDrawer(open: Boolean) {
        await("Tool drawer should settle with open=$open") {
            var finished = false
            instrumentation.runOnMainSync {
                finished = inputArea().let { !it.isToolPanelAnimating && it.isToolPanelShown == open }
            }
            finished
        }
    }

    private fun verifyToolDrawer(name: String) {
        val stable = geometry()
        for (opening in listOf(true, false)) {
            val translations = mutableListOf<Float>()
            var height = 0f
            instrumentation.runOnMainSync {
                val area = inputArea()
                height = area.keyboardArea.height.toFloat()
                area.onToolDrawerTranslation = { translations.add(it) }
                val control = find(area.headerArea) { it.contentDescription == "更多工具" && it.isClickable }!!
                assertTrue(control.performClick())
                assertTrue("Tool drawer should animate", area.isToolPanelAnimating)
                assertEquals("Drawer should start at the correct edge", if (opening) -height else 0f, area.toolPanelTranslationY, 1f)
            }
            awaitToolDrawer(opening)
            instrumentation.runOnMainSync { inputArea().onToolDrawerTranslation = null }
            assertTrue("Drawer should emit intermediate positions", translations.size > 2)
            assertTrue("Drawer should move in the requested direction", translations.zipWithNext().any { (from, to) ->
                if (opening) to > from else to < from
            })
            assertEquals(if (opening) 0f else -height, translations.last(), 1f)
            assertGeometry(stable)
            screenshot(name + if (opening) "-drawer-open" else "-drawer-closed")
            File(target.getExternalFilesDir(null), "aeix-tests/tools-drawer-animation.txt")
                .appendText(name + " opening=" + opening + " height=" + height + " positions=" + translations + "\n")
        }
    }

    @Test fun toolsOperateInCurrentEditorWithoutChangingInputGeometry() {
        EmulatorUi.prepare(device)
        PredictionPrefs.setEnabled(target, false)
        InputModePrefs.setSchema(target, InputModePrefs.FULL_PINYIN_SCHEMA)
        target.getSharedPreferences("input-language", Context.MODE_PRIVATE).edit().putBoolean("chinese", false).commit()
        try {
            device.setOrientationNatural()
            device.executeShellCommand("ime enable org.aeix.ime/.AeixInputMethodService")
            device.executeShellCommand("ime set org.aeix.ime/.AeixInputMethodService")
            device.executeShellCommand("am start -W -n org.aeix.ime/.KeyboardPreviewActivity")
            assertNotNull(device.wait(Until.findObject(By.desc("Aeix test editor")), 15000))
            focus()
            setText("")
            device.pressBack()
            assertTrue(device.wait(Until.gone(By.desc("Aeix keyboard")), 5000))
            setSystemClipboard("隐藏键盘后第一次复制")
            await("Hidden IME should retain the first copy") {
                ClipboardHistory.get(target).entries().any { it.text == "隐藏键盘后第一次复制" }
            }
            setSystemClipboard("隐藏键盘后第二次复制")
            await("Hidden IME should retain the second copy") {
                ClipboardHistory.get(target).entries().any { it.text == "隐藏键盘后第二次复制" }
            }
            focus()
            tap("快速上屏 隐藏键盘后第二次复制")
            await("Quick paste should insert the latest hidden copy") { text() == "隐藏键盘后第二次复制" }
            setText("")
            val portrait = geometry()
            verifyToolDrawer("portrait")
            assertFalse("Settings belong in the secondary menu", device.hasObject(By.desc("输入法设置")))
            tap("更多工具")
            assertActiveToolbarTool("更多工具")
            assertNotNull(device.wait(Until.findObject(By.desc("输入法设置")), 5000))
            assertFalse("Tool panels should not add a return-to-keyboard button",
                device.hasObject(By.desc("返回键盘")))
            assertFalse("The secondary menu should not add a redundant More title",
                device.hasObject(By.text("更多")))
            assertGeometry(portrait)
            screenshot("secondary-menu-portrait")
            tap("更多工具")
            assertActiveToolbarTool(null)
            assertNotNull(device.wait(Until.findObject(By.desc("Aeix keyboard")), 5000))

            tap("表情")
            assertActiveToolbarTool("表情")
            assertGeometry(portrait)
            assertNotNull("The active tool toolbar should stay available while a panel is open",
                device.wait(Until.findObject(By.desc("Aeix toolbar")), 5000))
            assertTrue("The candidate row should give way to the tool toolbar", device.wait(Until.gone(By.desc("Aeix candidates")), 5000))
            screenshot("emoji-portrait")
            tap("表情")
            assertActiveToolbarTool(null)
            assertTrue("Tapping the active toolbar icon should close its panel",
                device.wait(Until.gone(By.desc("Aeix tools panel")), 5000))
            tap("表情")
            tap("表情 😀 grinning face")
            await("Emoji must insert into the current editor") { text() == "😀" }
            assertGeometry(portrait)
            tap("表情")
            assertNotNull("Recently used emoji should remain available",
                device.wait(Until.findObject(By.desc("表情 😀 grinning face")), 5000))
            tap("表情")

            tap("剪贴板")
            if (device.hasObject(By.desc("清空剪贴板历史"))) tap("清空剪贴板历史")
            tap("剪贴板")
            setSystemClipboard("剪贴板测试")
            device.waitForIdle()
            tap("剪贴板")
            assertGeometry(portrait)
            assertEquals("Clipboard items should use two scrollable columns", 2, clipboardGridSpanCount())
            assertTrue("Clipboard group bar should stay compact", clipboardCategoryHeightDp() in 38..42)
            for (category in listOf("全部", "文本", "链接", "电话", "邮箱", "地址")) {
                assertTrue("Clipboard group should be available: " + category,
                    hasPanelAction("剪贴板分类 " + category))
            }
            tap("固定剪贴板 1")
            screenshot("clipboard-portrait")
            tap("剪贴板内容 1")
            await("Clipboard insertion must keep current contents") { text() == "😀剪贴板测试" }
            setText("😀")
            screenshot("clipboard-quick-paste-portrait")
            tap("快速上屏 剪贴板测试")
            await("The latest copied text should be available from the toolbar") { text() == "😀剪贴板测试" }
            tap("剪贴板")
            tap("删除剪贴板 1")
            assertNotNull("Deleting the final item should show an empty clipboard",
                device.wait(Until.findObject(By.desc("Clipboard history empty")), 5000))

            val categorizedSamples = listOf(
                "分类普通文本" to "文本",
                "https://example.com/path" to "链接",
                "+1 (415) 555-2671" to "电话",
                "person@example.com" to "邮箱",
                "北京市朝阳区建国路88号" to "地址",
            )
            categorizedSamples.forEach { (value, _) ->
                setSystemClipboard(value)
                await("Copied text should appear in clipboard history: " + value) {
                    device.hasObject(By.text(value))
                }
            }
            assertTrue("Clipboard grid should scroll vertically when history exceeds the viewport",
                clipboardGridCanScrollDown())
            screenshot("clipboard-categories-portrait")
            for ((value, category) in categorizedSamples) {
                tap("剪贴板分类 " + category)
                await("The " + category + " group should render only its matching clipboard card") {
                    clipboardGridState(category) == (1 to true) && clipboardGridVisibleTexts() == listOf(value)
                }
            }
            tap("剪贴板分类 全部")
            await("All should restore the full clipboard history") {
                clipboardGridState("全部") == (categorizedSamples.size to true) &&
                    clipboardGridVisibleTexts().take(2) == categorizedSamples.takeLast(2).asReversed().map { it.first }
            }
            tap("剪贴板分类 地址")
            await("The address group should contain only the address") {
                clipboardGridState("地址") == (1 to true) &&
                    clipboardGridVisibleTexts() == listOf("北京市朝阳区建国路88号")
            }
            device.waitForIdle()
            screenshot("clipboard-address-filter-portrait")
            tap("剪贴板分类 全部")
            tap("剪贴板设置")
            assertNotNull(device.wait(Until.findObject(By.desc("自动保存剪贴板")), 5000))
            assertNotNull(device.wait(Until.findObject(By.desc("剪贴板最大条数")), 5000))
            assertNotNull(device.wait(Until.findObject(By.desc("导出剪贴板数据")), 5000))
            screenshot("clipboard-settings-portrait")
            device.pressBack()
            focus()

            setText("编辑测试")
            tap("文本编辑")
            assertTextEditorLayout()
            tap("全选")
            assertNotNull("Selected text exposes Cut in the top-right slot",
                device.wait(Until.findObject(By.desc("剪切")), 5000))
            assertFalse("Cut replaces Select All without adding a row", device.hasObject(By.desc("全选")))
            screenshot("text-edit-selection-portrait")
            tap("复制")
            tap("剪切")
            await("Cut should remove selected text") { text().isEmpty() }
            tap("粘贴")
            await("Paste should restore copied text") { text() == "编辑测试" }
            setText("编辑测试")
            assertNotNull("The editor pad should show vertical cursor movement",
                device.wait(Until.findObject(By.desc("光标向上")), 5000))
            assertNotNull("The editor pad should offer line and document navigation",
                device.wait(Until.findObject(By.desc("移到全文开头")), 5000))
            tap("选择模式")
            assertNotNull("Selection mode should stay visibly active",
                device.wait(Until.findObject(By.desc("退出选择模式")), 5000))
            tap("光标向左")
            await("Selection mode should extend the current text selection") {
                selection().first != selection().second
            }
            tap("退出选择模式")
            await("Tapping the active selection control should end selection") {
                selection().first == selection().second
            }
            tap("移到全文末尾")
            tap("光标向左")
            tap("退格")
            await("Backward deletion follows the current cursor") { text() == "编辑试" }
            assertGeometry(portrait)
            screenshot("text-edit-portrait")
            setText("abcdef")
            val backwardDelete = device.wait(Until.findObject(By.desc("退格")), 5000)
            assertNotNull("The editing pad should expose a repeatable backward-delete key", backwardDelete)
            backwardDelete!!.longClick()
            await("Holding delete should remove more than one character") { text().length < 5 }
            val afterRepeat = text()
            SystemClock.sleep(250)
            assertEquals("Deleting must stop after the finger releases", afterRepeat, text())
            setText("第一行\n第二行\n第三行")
            tap("移到全文开头")
            await("Document start should reach the beginning") { selection() == (0 to 0) }
            tap("移到全文末尾")
            await("Document end should reach the end") { selection() == (11 to 11) }
            tap("光标向上")
            await("Up should move to the previous text line") { selection().second in 4..7 }
            tap("光标向下")
            await("Down should return to the next text line") { selection().second in 8..11 }
            screenshot("text-edit-multiline-portrait")
            tap("文本编辑")

            chooseMode("小鹤双拼")
            await("Mode panel should update the active schema") { InputModePrefs.getSchema(target) == InputModePrefs.FLYPY_SCHEMA }
            setText("")
            type("nihc")
            assertNotNull(device.wait(Until.findObject(By.desc("候选 1 你好")), 90000))
            assertCandidatesOnly()
            assertGeometry(portrait)
            tap("展开候选页")
            assertCandidatesOnly()
            tap("收起候选页")
            tap("候选 1 你好")
            await("Xiaohe should work after a tool closes") { text() == "你好" }
            chooseMode("全拼")
            await("Full pinyin mode must be restored") { InputModePrefs.getSchema(target) == InputModePrefs.FULL_PINYIN_SCHEMA }
            setText("")
            type("nihao")
            assertNotNull(device.wait(Until.findObject(By.desc("候选 1 你好")), 10000))
            assertCandidatesOnly()
            tap("候选 1 你好")
            assertNotNull("Tools should return after committing the composition",
                device.wait(Until.findObject(By.desc("Aeix toolbar")), 5000))
            tap("表情")
            tap("表情 😀 grinning face")
            await("Emoji should follow the committed Chinese text") { text() == "你好😀" }
            chooseMode("英文")
            setText("")
            type("abc")
            await("English mode should insert letters directly") { text() == "abc" }
            tap("输入方式")
            tap("切换系统输入法…")
            assertTrue("Input-mode tools should reach Android's system picker",
                device.wait(Until.hasObject(By.pkg("android").textContains("Aeix")), 5000))
            device.pressBack()
            assertNotNull(device.wait(Until.findObject(By.desc("Aeix keyboard")), 5000))
            awaitToolDrawer(open = false)
            assertEquals("abc", text())

            instrumentation.runOnMainSync {
                editor().apply {
                    inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
                    (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).restartInput(this)
                }
            }
            await("Password fields should disable clipboard tools") {
                device.findObject(By.desc("剪贴板"))?.isEnabled == false
            }
            tap("更多工具")
            awaitToolDrawer(open = true)
            assertActiveToolbarTool("更多工具")
            assertTrue("Password fields should show the More menu", hasPanelAction("输入法设置"))
            assertFalse("Password fields must hide text editing", hasPanelAction("文本编辑"))
            assertFalse("Password fields must hide clipboard history", hasPanelAction("剪贴板"))
            tap("输入方式")
            assertTrue("Password fields must keep the user's language choices available", device.hasObject(By.desc("小鹤双拼")))
            tap("小鹤双拼")
            await("The user must be able to choose Chinese in a password field") { InputLanguagePrefs.isChinese(target) }
            tap("输入方式")
            tap("英文")
            await("The user must be able to return to English in a password field") { !InputLanguagePrefs.isChinese(target) }
            instrumentation.runOnMainSync {
                editor().apply {
                    inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
                    (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).restartInput(this)
                }
            }
            await("Regular editing tools should return after leaving the password field") {
                device.findObject(By.desc("剪贴板"))?.isEnabled == true
            }

            device.setOrientationLeft()
            device.waitForIdle()
            focus()
            val landscape = geometry()
            verifyToolDrawer("landscape")
            for ((description, name) in listOf("更多工具" to "menu", "表情" to "emoji", "剪贴板" to "clipboard",
                "输入方式" to "input-mode", "文本编辑" to "text-edit")) {
                tap(description)
                assertActiveToolbarTool(description)
                assertGeometry(landscape)
                if (name == "text-edit") assertTextEditorLayout()
                screenshot(name + "-landscape")
                tap(description)
                assertTrue("Tapping the same toolbar icon should close " + name,
                    device.wait(Until.gone(By.desc("Aeix tools panel")), 5000))
                assertActiveToolbarTool(null)
                assertNotNull(device.wait(Until.findObject(By.desc("Aeix keyboard")), 5000))
            }
            assertEquals("abc", text())
        } catch (error: Throwable) {
            screenshot("failure")
            throw error
        } finally {
            device.setOrientationNatural()
            device.unfreezeRotation()
            InputModePrefs.setSchema(target, InputModePrefs.FULL_PINYIN_SCHEMA)
            target.getSharedPreferences("input-language", Context.MODE_PRIVATE).edit().putBoolean("chinese", false).commit()
        }
    }
}

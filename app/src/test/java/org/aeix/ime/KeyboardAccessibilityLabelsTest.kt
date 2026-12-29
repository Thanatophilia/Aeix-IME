package org.aeix.ime

import org.junit.Assert.assertEquals
import org.junit.Test

class KeyboardAccessibilityLabelsTest {
    private fun label(action: KeyAction, text: String = "", page: KeyboardPage = KeyboardPage.LETTERS,
                      caps: Boolean = false, locked: Boolean = false, chinese: Boolean = false,
                      enter: String = "↵"): String = KeyboardAccessibilityLabels.key(
        KeySpec(text, action), page, caps, locked, chinese, enter)

    @Test fun lettersReflectTheActualCaseAndCustomText() {
        assertEquals("字母 a", label(KeyAction.TEXT, "a"))
        assertEquals("大写字母 A", label(KeyAction.TEXT, "a", caps = true))
        assertEquals("测试短语", label(KeyAction.TEXT, "测试短语"))
        assertEquals("数字 7", label(KeyAction.TEXT, "7", KeyboardPage.NUMERIC, caps = true))
    }

    @Test fun shiftDistinguishesUppercaseAndCapsLock() {
        assertEquals("切换为大写", label(KeyAction.SHIFT))
        assertEquals("切换为小写", label(KeyAction.SHIFT, caps = true))
        assertEquals("关闭大写锁定", label(KeyAction.SHIFT, caps = true, locked = true))
    }

    @Test fun languageAndPunctuationUseTheActiveMode() {
        assertEquals("切换到中文输入", label(KeyAction.LANGUAGE))
        assertEquals("切换到英文输入", label(KeyAction.LANGUAGE, chinese = true))
        assertEquals("空格，英文", label(KeyAction.SPACE))
        assertEquals("空格，中文", label(KeyAction.SPACE, chinese = true))
        assertEquals("逗号", label(KeyAction.COMMA))
        assertEquals("中文句号", label(KeyAction.PERIOD, chinese = true))
    }

    @Test fun navigationDescribesItsDestination() {
        assertEquals("符号和数字", label(KeyAction.SYMBOLS))
        assertEquals("切换到数字键盘", label(KeyAction.SYMBOLS, page = KeyboardPage.SYMBOLS))
        assertEquals("切换到符号键盘", label(KeyAction.SYMBOLS, page = KeyboardPage.NUMERIC))
        assertEquals("返回字母键盘", label(KeyAction.ALPHABET))
        assertEquals("退格", label(KeyAction.DELETE))
    }

    @Test fun enterAndLiteralOutputDoNotReadIconGlyphs() {
        assertEquals("换行", label(KeyAction.ENTER))
        assertEquals("搜索", label(KeyAction.ENTER, enter = "搜索"))
        assertEquals("发送", label(KeyAction.ENTER, enter = "发送"))
        assertEquals("空格", KeyboardAccessibilityLabels.key(KeySpec("␣", KeyAction.LITERAL, outputText = " "),
            KeyboardPage.NUMERIC, false, false, false, "↵"))
    }

    @Test fun commonSymbolsHavePronounceableNames() {
        for ((symbol, expected) in listOf("#" to "井号", "*" to "星号", "/" to "斜杠",
            "\\" to "反斜杠", "@" to "艾特符号", "(" to "左圆括号", ")" to "右圆括号")) {
            assertEquals(expected, KeyboardAccessibilityLabels.text(symbol))
        }
    }
}

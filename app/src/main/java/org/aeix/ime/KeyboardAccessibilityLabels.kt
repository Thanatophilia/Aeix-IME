package org.aeix.ime

internal object KeyboardAccessibilityLabels {
    private val punctuation = mapOf(
        " " to "空格", "\n" to "换行", "," to "逗号", "，" to "中文逗号",
        "." to "句号", "。" to "中文句号", "!" to "感叹号", "！" to "中文感叹号",
        "?" to "问号", "？" to "中文问号", ":" to "冒号", "：" to "中文冒号",
        ";" to "分号", "；" to "中文分号", "'" to "单引号", "\"" to "双引号",
        "(" to "左圆括号", ")" to "右圆括号", "（" to "中文左圆括号", "）" to "中文右圆括号",
        "[" to "左方括号", "]" to "右方括号", "{" to "左花括号", "}" to "右花括号",
        "<" to "小于号", ">" to "大于号", "+" to "加号", "-" to "减号", "=" to "等号",
        "*" to "星号", "/" to "斜杠", "\\" to "反斜杠", "#" to "井号", "@" to "艾特符号",
        "%" to "百分号", "&" to "与符号", "_" to "下划线", "~" to "波浪号",
        "×" to "乘号", "÷" to "除号", "±" to "正负号", "|" to "竖线", "^" to "脱字符"
    )

    fun text(value: String): String = punctuation[value] ?: when {
        value.length == 1 && value[0] in 'a'..'z' -> "字母 $value"
        value.length == 1 && value[0] in 'A'..'Z' -> "大写字母 $value"
        value.length == 1 && value[0] in '0'..'9' -> "数字 $value"
        else -> value
    }

    fun key(key: KeySpec, page: KeyboardPage, caps: Boolean, capsLocked: Boolean,
            chinese: Boolean, enterLabel: String): String = when (key.action) {
        KeyAction.TEXT -> text(if (caps && page == KeyboardPage.LETTERS) key.label.uppercase() else key.label)
        KeyAction.SHIFT -> when {
            capsLocked -> "关闭大写锁定"
            caps -> "切换为小写"
            else -> "切换为大写"
        }
        KeyAction.DELETE -> "退格"
        KeyAction.SYMBOLS -> if (page == KeyboardPage.LETTERS) "符号和数字"
            else if (page == KeyboardPage.SYMBOLS || page == KeyboardPage.SYMBOLS_MORE) "切换到数字键盘"
            else "切换到符号键盘"
        KeyAction.ALPHABET -> "返回字母键盘"
        KeyAction.COMMA -> if (chinese) "中文逗号" else "逗号"
        KeyAction.PERIOD -> if (chinese) "中文句号" else "句号"
        KeyAction.LANGUAGE -> if (chinese) "切换到英文输入" else "切换到中文输入"
        KeyAction.SPACE -> if (chinese) "空格，中文" else "空格，英文"
        KeyAction.ENTER -> if (enterLabel == "↵") "换行" else enterLabel
        KeyAction.LITERAL, KeyAction.NUMBER_SYMBOL, KeyAction.SYMBOL_TEXT -> text(key.outputText ?: key.label)
        KeyAction.SYMBOL_CATEGORY -> key.label
    }
}

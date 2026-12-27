package org.aeix.ime

internal enum class SensitiveClipMode {
    IGNORE, TEMPORARY, SAVE;

    fun savesHistory(autoSave: Boolean) = this == SAVE && autoSave
    fun offersPaste(quickPaste: Boolean) = this != IGNORE && quickPaste

    companion object {
        fun fromPreference(value: String?): SensitiveClipMode = entries.firstOrNull { it.name == value } ?: TEMPORARY
    }
}

internal class ClipboardQuickPaste(val text: String, val temporary: Boolean) {
    val preview: String get() = if (temporary) "敏感内容 · 点击粘贴" else "粘贴 · " + text.replace('\n', ' ').replace('\r', ' ')
    val description: String get() = if (temporary) "粘贴敏感内容" else "快速上屏 ${text.take(80)}"
}

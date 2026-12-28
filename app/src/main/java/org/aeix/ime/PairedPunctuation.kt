package org.aeix.ime

internal data class PunctuationEdit(val text: String, val cursor: Int, val skip: Boolean = false)

internal object PairedPunctuation {
    private val pairs = mapOf("(" to ")", "[" to "]", "{" to "}", "（" to "）", "【" to "】",
        "《" to "》", "「" to "」", "『" to "』", "“" to "”", "‘" to "’", "\"" to "\"",
        "［" to "］", "｛" to "｝", "<" to ">", "〈" to "〉", "〔" to "〕", "〖" to "〗",
        "〘" to "〙", "〚" to "〛", "〝" to "〞", "﹙" to "﹚", "﹛" to "﹜", "﹝" to "﹞",
        "〈" to "〉", "⦅" to "⦆", "⟨" to "⟩", "⟦" to "⟧")

    private val pairSymbols = pairs.keys + pairs.values

    fun needsEditorContext(input: String): Boolean = input.length == 1 && input in pairSymbols

    fun plan(input: String, selected: String, after: String): PunctuationEdit? {
        if (selected.isEmpty() && input in pairs.values && after.startsWith(input)) {
            return PunctuationEdit("", input.length, skip = true)
        }
        val closing = pairs[input] ?: return null
        return PunctuationEdit(input + selected + closing, input.length + selected.length)
    }

    fun isEmptyPair(before: String, after: String): Boolean =
        before.isNotEmpty() && after.isNotEmpty() && pairs[before.takeLast(1)] == after.take(1)
}

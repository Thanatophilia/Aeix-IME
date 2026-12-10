package org.aeix.ime

internal data class ClipboardEntry(val text: String, val pinned: Boolean = false)

/** A bounded in-memory history. Text is never written to app storage. */
internal class SessionClipboard {
    private val items = mutableListOf<ClipboardEntry>()
    fun entries(): List<ClipboardEntry> = items.sortedByDescending { it.pinned }
    fun add(text: String) {
        if (text.isBlank() || text.length > 20000) return
        val existing = items.firstOrNull { it.text == text }
        items.removeAll { it.text == text }
        items.add(0, existing ?: ClipboardEntry(text))
        while (items.size > MAX_ENTRIES) {
            val index = items.indexOfLast { !it.pinned }
            items.removeAt(if (index >= 0) index else items.lastIndex)
        }
    }
    fun pin(text: String) {
        val index = items.indexOfFirst { it.text == text }
        if (index >= 0) items[index] = items[index].copy(pinned = !items[index].pinned)
    }
    fun delete(text: String) { items.removeAll { it.text == text } }
    fun clear() { items.clear() }

    private companion object { const val MAX_ENTRIES = 20 }
}

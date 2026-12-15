package org.aeix.ime

internal data class ClipboardEntry(
    val text: String,
    val pinned: Boolean = false,
    val copiedAtMillis: Long = 0L
)

/** Bounded history model; ClipboardHistory owns persistence and notifications. */
internal class SessionClipboard {
    private val items = mutableListOf<ClipboardEntry>()
    private var maxEntries = DEFAULT_MAX_ENTRIES

    fun entries(): List<ClipboardEntry> = items.sortedByDescending { it.pinned }

    fun add(text: String, copiedAtMillis: Long = System.currentTimeMillis()): Boolean {
        if (text.isBlank() || text.length > MAX_TEXT_LENGTH) return false
        val existing = items.firstOrNull { it.text == text }
        items.removeAll { it.text == text }
        items.add(0, (existing ?: ClipboardEntry(text)).copy(copiedAtMillis = copiedAtMillis))
        trim()
        return true
    }

    fun pin(text: String) {
        val index = items.indexOfFirst { it.text == text }
        if (index >= 0) items[index] = items[index].copy(pinned = !items[index].pinned)
    }

    fun delete(text: String) { items.removeAll { it.text == text } }

    fun clear() { items.clear() }

    fun setMaxEntries(value: Int) {
        maxEntries = ClipboardPrefs.normalizeMaxEntries(value)
        trim()
    }

    fun replace(entries: List<ClipboardEntry>, maxEntries: Int = this.maxEntries) {
        this.maxEntries = ClipboardPrefs.normalizeMaxEntries(maxEntries)
        items.clear()
        val unique = LinkedHashMap<String, ClipboardEntry>()
        entries.forEach { entry ->
            if (entry.text.isNotBlank() && entry.text.length <= MAX_TEXT_LENGTH && entry.text !in unique) {
                unique[entry.text] = entry
            }
        }
        items.addAll(unique.values.sortedWith(
            compareByDescending<ClipboardEntry> { it.pinned }.thenByDescending { it.copiedAtMillis }
        ))
        trim()
    }

    /** Merges imported clips, keeping local copies first and combining pin state for duplicates. */
    fun merge(entries: List<ClipboardEntry>): Int {
        val before = items.size
        val byText = LinkedHashMap<String, ClipboardEntry>()
        (items + entries.sortedByDescending { it.copiedAtMillis }).forEach { entry ->
            if (entry.text.isBlank() || entry.text.length > MAX_TEXT_LENGTH) return@forEach
            val existing = byText[entry.text]
            byText[entry.text] = if (existing == null) entry else existing.copy(
                pinned = existing.pinned || entry.pinned,
                copiedAtMillis = maxOf(existing.copiedAtMillis, entry.copiedAtMillis)
            )
        }
        items.clear()
        items.addAll(byText.values.sortedByDescending { it.copiedAtMillis })
        trim()
        return (items.size - before).coerceAtLeast(0)
    }

    private fun trim() {
        while (items.size > maxEntries) {
            val index = items.indexOfLast { !it.pinned }
            items.removeAt(if (index >= 0) index else items.lastIndex)
        }
    }

    internal companion object {
        const val DEFAULT_MAX_ENTRIES = 20
        const val MAX_TEXT_LENGTH = 20000
        const val MAX_IMPORT_ENTRIES = 1000
    }
}

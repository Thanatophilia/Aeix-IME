package org.aeix.ime

import org.junit.Assert.*
import org.junit.Test

class SessionClipboardTest {
    @Test fun historyIsBoundedAndRetainsPinnedTextWhenNewCopiesArrive() {
        val clipboard = SessionClipboard()
        clipboard.add("pinned")
        clipboard.pin("pinned")
        repeat(30) { clipboard.add("copy-$it") }
        assertEquals(20, clipboard.entries().size)
        assertEquals("pinned", clipboard.entries().first().text)
        assertTrue(clipboard.entries().first().pinned)
        assertEquals("copy-29", clipboard.entries()[1].text)
        assertFalse(clipboard.entries().any { it.text == "copy-0" })
        clipboard.add("pinned")
        assertEquals(1, clipboard.entries().count { it.text == "pinned" })
        assertTrue(clipboard.entries().first().pinned)
        clipboard.delete("pinned")
        assertFalse(clipboard.entries().any { it.pinned })
        clipboard.clear()
        assertTrue(clipboard.entries().isEmpty())
    }

    @Test fun capacityCanChangeAndImportedEntriesMergeWithoutDuplicates() {
        val clipboard = SessionClipboard()
        clipboard.setMaxEntries(50)
        clipboard.add("local", 200)
        clipboard.pin("local")
        val added = clipboard.merge(listOf(
            ClipboardEntry("restored", copiedAtMillis = 100),
            ClipboardEntry("local", pinned = false, copiedAtMillis = 150)
        ))
        assertEquals(1, added)
        assertEquals(listOf("local", "restored"), clipboard.entries().map { it.text })
        assertTrue(clipboard.entries().first().pinned)
        assertEquals(200L, clipboard.entries().first().copiedAtMillis)
        clipboard.setMaxEntries(20)
        repeat(25) { clipboard.add("entry-$it", it.toLong() + 300L) }
        assertEquals(20, clipboard.entries().size)
        assertTrue(clipboard.entries().any { it.pinned })
    }

    @Test fun replacingHistoryEnforcesCapacity() {
        val clipboard = SessionClipboard()
        clipboard.add("old")
        clipboard.replace((0..24).map { ClipboardEntry("new-$it", copiedAtMillis = it.toLong()) }, 20)
        assertEquals(20, clipboard.entries().size)
        assertFalse(clipboard.entries().any { it.text == "old" })
        assertEquals("new-24", clipboard.entries().first().text)
    }
}

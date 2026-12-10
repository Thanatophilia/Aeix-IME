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
        assertEquals(ClipboardEntry("pinned", true), clipboard.entries().first())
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
}

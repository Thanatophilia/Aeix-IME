package org.aeix.ime

import org.junit.Assert.*
import org.junit.Test

class DeleteSelectionTest {
    private var snapshot = EditorSelection("abc", 0, 3, 3)
    private var deletions = 0
    private val selection = DeleteSelection({ snapshot }, { start, end ->
        snapshot = snapshot.copy(start = start - snapshot.offset, end = end - snapshot.offset)
        true
    }, { deletions++; true })

    @Test fun previewDoesNotDeleteAndReleaseDeletesOnce() {
        assertTrue(selection.update(2))
        assertEquals(1, snapshot.start)
        assertEquals(3, snapshot.end)
        assertEquals(0, deletions)
        assertTrue(selection.finish(true))
        assertFalse(selection.finish(true))
        assertEquals(1, deletions)
    }

    @Test fun cancellationAndReturningRestoreTheOriginalSelection() {
        snapshot = EditorSelection("abcdef", 100, 3, 5)
        assertTrue(selection.update(2))
        assertEquals(1, snapshot.start)
        assertTrue(selection.update(0))
        assertFalse(selection.finish(true))
        assertEquals(EditorSelection("abcdef", 100, 3, 5), snapshot)
        assertEquals(0, deletions)
    }

    @Test fun editorTextOrSelectionChangesPreventDeletionAndRestoration() {
        assertTrue(selection.update(1))
        snapshot = snapshot.copy(text = "changed", start = 0, end = 0)
        assertFalse(selection.finish(true))
        assertEquals(0, snapshot.start)
        assertEquals(0, deletions)
    }

    @Test fun unsupportedEditorsAndBrokenGraphemeSelectionsRemainUntouched() {
        assertFalse(DeleteSelection({ null }, { _, _ -> error("Unexpected selection") },
            { error("Unexpected deletion") }).update(1))
        snapshot = EditorSelection("👍🏽", 0, 2, 4)
        assertFalse(selection.update(1))
        assertFalse(selection.finish(true))
        assertEquals(0, deletions)
    }

    @Test fun emojiMarksAndFlagsStayWhole() {
        for (cluster in listOf("👍🏽", "👨‍👩‍👧‍👦", "🇨🇳", "1️⃣", "e\u0301", "\r\n")) {
            val text = "a" + cluster
            assertEquals(cluster, text.substring(TextGraphemes.startBefore(text, text.length, 1)))
            assertEquals(0, TextGraphemes.startBefore(text, text.length, 2))
        }
        val flags = "🇨🇳🇯🇵"
        assertEquals("🇯🇵", flags.substring(TextGraphemes.startBefore(flags, flags.length, 1)))
        assertEquals(2, TextGraphemes.startBefore("a\n\u0301", 3, 1))
    }
}

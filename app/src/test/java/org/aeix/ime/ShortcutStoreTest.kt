package org.aeix.ime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ShortcutStoreTest {
    @get:Rule val directory = TemporaryFolder()
    private val original = Shortcut("hello", "你好 👋")

    @Test fun editDeleteAndRestoreAcrossReopen() {
        val store = ShortcutStore(directory.root)
        store.edit(null, original)
        val backup = store.export()
        val changed = Shortcut("bye", "再见")
        store.edit(original, changed)
        assertEquals(listOf(changed), ShortcutStore(directory.root).entries())
        store.edit(changed, null)
        assertTrue(store.entries().isEmpty())
        store.restore(backup.inputStream())
        assertEquals(listOf(original), store.entries())
    }

    @Test fun invalidBackupsLeaveNewerDataUntouched() {
        val store = ShortcutStore(directory.root)
        store.edit(null, original)
        val bytes = store.export()
        val newer = Shortcut("new", "新短语")
        store.edit(original, newer)
        for (bad in listOf(bytes.copyOf(10), bytes + 0.toByte(), bytes.copyOf().apply {
            this[lastIndex] = (last().toInt() xor 1).toByte()
        })) {
            assertTrue(runCatching { store.restore(bad.inputStream()) }.isFailure)
            assertEquals(listOf(newer), store.entries())
        }
    }

    @Test fun rejectDuplicateCodesInvalidInputAndStaleEdits() {
        val store = ShortcutStore(directory.root)
        store.edit(null, original)
        assertTrue(runCatching { store.edit(null, original.copy(text = "重复")) }.isFailure)
        assertTrue(runCatching { store.edit(original.copy(text = "旧值"), null) }.isFailure)
        assertTrue(runCatching { Shortcut("A1", "文本") }.isFailure)
        assertTrue(runCatching { Shortcut("abc", "   ") }.isFailure)
        assertEquals(listOf(original), store.entries())
    }
}

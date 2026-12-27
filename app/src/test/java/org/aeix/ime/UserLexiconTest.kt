package org.aeix.ime

import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UserLexiconTest {
    private fun backup(source: UserLexicon) = ByteArrayOutputStream().also { source.export(it) }.toByteArray()
    private fun parse(rows: String) = UserLexicon.parse(rows.encodeToByteArray())

    @Test fun editsPreserveOtherReadingsAndRejectStaleAndDuplicateRows() {
        val first = UserLexicon.empty().edit(null, "zhong", "重")
        val word = first.visible.single()
        val second = first.edit(null, "chong", "重")
        val edited = second.edit(word, "zhong", "钟")
        assertEquals(listOf("重", "钟"), edited.visible.map { it.text })
        assertEquals(word.stats, edited.visible.last().stats)
        assertTrue(runCatching { edited.edit(null, "zhong", "钟") }.isFailure)
        assertTrue(runCatching { edited.delete(word) }.isFailure)
        assertEquals("zhong \t重\t\nzhong \t钟\tc=1 d=1 t=1\n", edited.changesFrom(second).decodeToString())
        assertEquals(word, second.delete(second.visible.first()).visible.single())
    }

    @Test fun backupsRoundTripRanksAndDeletionMarkers() {
        val source = parse("42\nni hao \t你好\tc=8 d=0.03 t=41\nma \t码\tc=-1 d=0 t=4\nma \t𠮷\tc=0 d=1.23e-05 t=42\n")
        val restored = UserLexicon.restore(backup(source).inputStream())
        assertEquals(42L, restored.tick)
        assertEquals(listOf("𠮷", "你好"), restored.visible.map { it.text })
        assertTrue(restored.changesFrom(source).isEmpty())
        assertTrue(source.changesFrom(restored).isEmpty())
        assertTrue(UserLexicon.restore(backup(UserLexicon.empty()).inputStream()).visible.isEmpty())
    }

    @Test fun rejectCorruptTruncatedOrTrailingBackupData() {
        val bytes = backup(UserLexicon.empty().edit(null, "xing he", "星河"))
        for (invalid in listOf(bytes.copyOf(8), bytes.copyOf(bytes.size - 1), bytes + 1.toByte(),
            bytes.clone().apply { this[lastIndex - 34] = 0 }, bytes.clone().apply { this[2] = 0 })) {
            assertTrue(runCatching { UserLexicon.restore(invalid.inputStream()) }.isFailure)
        }
    }

    @Test fun strictRecordsPreventMetadataWritesAndInvalidRanking() {
        val row = "ni \t你\tc=1 d=1 t=1\n"
        for (invalid in listOf(row + row, row.trimEnd(), row.replace("ni ", "\u0001/tick "),
            row.replace("ni ", "ni"), row.replace("你", "你\t好"), row.replace("你", ""),
            row.replace("d=1", "d=NaN"), row.replace("t=1", "t=2"), row.replace("c=1", "c=2147483647"))) {
            assertTrue(runCatching { parse("1\n" + invalid) }.isFailure)
        }
        assertTrue(runCatching { UserLexicon.parse(byteArrayOf(49, 10, -1, 10)) }.isFailure)
    }
}

package org.aeix.ime

import org.junit.Assert.*
import org.junit.Test

class PairedPunctuationTest {
    @Test fun openersInsertThePairAndPreserveSelectedText() {
        assertEquals(PunctuationEdit("()", 1), PairedPunctuation.plan("(", "", ""))
        assertEquals(PunctuationEdit("“你好”", 3), PairedPunctuation.plan("“", "你好", ""))
        assertEquals(PunctuationEdit("\"word\"", 5), PairedPunctuation.plan("\"", "word", ""))
    }

    @Test fun anExistingCloserIsSkippedWithoutInsertingAnother() {
        assertEquals(PunctuationEdit("", 1, true), PairedPunctuation.plan(")", "", ")tail"))
        assertEquals(PunctuationEdit("", 1, true), PairedPunctuation.plan("\"", "", "\""))
        assertNull(PairedPunctuation.plan(")", "", "tail"))
    }

    @Test fun apostrophesAndOrdinaryTextKeepTheirExistingInputPath() {
        assertNull(PairedPunctuation.plan("'", "", ""))
        assertNull(PairedPunctuation.plan("hello", "", ""))
        assertTrue(PairedPunctuation.isEmptyPair("abc（", "）tail"))
        assertFalse(PairedPunctuation.isEmptyPair("abc（", "]tail"))
    }
}

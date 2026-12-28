package org.aeix.ime

import org.junit.Assert.*
import org.junit.Test

class PairedPunctuationTest {
    @Test fun additionalPairsSupportInsertionWrappingSkippingAndEmptyPairDeletion() {
        val pairs = listOf("［］", "｛｝", "<>", "〈〉", "〔〕", "〖〗", "〘〙", "〚〛",
            "〝〞", "﹙﹚", "﹛﹜", "﹝﹞", "〈〉", "⦅⦆", "⟨⟩", "⟦⟧")
        for (pair in pairs) {
            val opening = pair.take(1)
            val closing = pair.takeLast(1)
            assertTrue(PairedPunctuation.needsEditorContext(opening))
            assertTrue(PairedPunctuation.needsEditorContext(closing))
            assertEquals(pair, PunctuationEdit(pair, 1), PairedPunctuation.plan(opening, "", ""))
            assertEquals(pair, PunctuationEdit(opening + "你好" + closing, 3),
                PairedPunctuation.plan(opening, "你好", ""))
            assertEquals(pair, PunctuationEdit("", 1, true), PairedPunctuation.plan(closing, "", closing + "tail"))
            assertNull(pair, PairedPunctuation.plan(closing, "", "tail"))
            assertTrue(pair, PairedPunctuation.isEmptyPair("prefix" + opening, closing + "suffix"))
            assertFalse(pair, PairedPunctuation.isEmptyPair("prefix" + opening, "x" + closing))
        }
    }

    @Test fun ordinaryTypingDoesNotNeedEditorContext() {
        for (input in listOf("a", "Z", " ", "'", "3", "，", "。", "你好", "()", "🙂")) {
            assertFalse(input, PairedPunctuation.needsEditorContext(input))
        }
        for (input in listOf("(", ")", "“", "”", "\"")) assertTrue(input, PairedPunctuation.needsEditorContext(input))
    }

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

package org.aeix.ime

import org.junit.Assert.assertEquals
import org.junit.Test

class ClipboardClassifierTest {
    @Test fun classifiesCommonContactAndLinkFormatsOffline() {
        assertEquals(ClipboardCategory.EMAIL, ClipboardClassifier.classify("person.name+tag@example.com"))
        assertEquals(ClipboardCategory.LINK, ClipboardClassifier.classify("https://example.com/path?q=1"))
        assertEquals(ClipboardCategory.LINK, ClipboardClassifier.classify("www.example.org"))
        assertEquals(ClipboardCategory.LINK, ClipboardClassifier.classify("example.org/path"))
        assertEquals(ClipboardCategory.PHONE, ClipboardClassifier.classify("+1 (415) 555-2671"))
        assertEquals(ClipboardCategory.PHONE, ClipboardClassifier.classify("+86 138 0013 8000"))
    }

    @Test fun recognizesCommonChineseAndEnglishStreetAddresses() {
        assertEquals(ClipboardCategory.ADDRESS, ClipboardClassifier.classify("北京市朝阳区建国路88号"))
        assertEquals(ClipboardCategory.ADDRESS,
            ClipboardClassifier.classify("1600 Amphitheatre Parkway, Mountain View, CA 94043"))
        assertEquals(ClipboardCategory.ADDRESS, ClipboardClassifier.classify("221B Baker Street"))
    }

    @Test fun leavesOrdinaryAndAmbiguousTextInTheTextGroup() {
        assertEquals(ClipboardCategory.TEXT, ClipboardClassifier.classify("周五下午三点见"))
        assertEquals(ClipboardCategory.TEXT, ClipboardClassifier.classify("123456"))
        assertEquals(ClipboardCategory.TEXT, ClipboardClassifier.classify("Call me at 415 555 2671"))
        assertEquals(ClipboardCategory.TEXT, ClipboardClassifier.classify("  "))
    }
}

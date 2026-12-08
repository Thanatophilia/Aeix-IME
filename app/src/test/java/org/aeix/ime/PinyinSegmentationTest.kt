package org.aeix.ime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PinyinSegmentationTest {
    private val syllables = setOf("xian", "xi", "an", "xia", "n")

    @Test fun offersTheCurrentReadingAndAnAlternateCompleteSyllablePath() {
        val choices = PinyinSegmentationChoices.build("xian", "xian", syllables)

        assertEquals(listOf("xian"), choices.first().syllables)
        assertTrue(choices.first().selected)
        val alternate = choices.first { it.syllables == listOf("xi", "an") }
        assertFalse(alternate.selected)
        assertEquals("xi · an", alternate.label)
        assertEquals("xi'an'", alternate.rimeInput)
    }

    @Test fun recognizesTheSegmentationAlreadyPresentInRimePreedit() {
        val choices = PinyinSegmentationChoices.build("xian", "xi an", syllables)

        assertEquals(listOf("xi", "an"), choices.first().syllables)
        assertTrue(choices.first().selected)
        assertEquals("xian", choices.first().rawInput)
    }

    @Test fun keepsAnExplicitRimeBoundaryEvenIfPreeditDoesNotDisplayIt() {
        val choices = PinyinSegmentationChoices.build("xi'an", "xian", syllables)

        assertEquals(listOf("xi", "an"), choices.first().syllables)
        assertTrue(choices.first().selected)
    }

    @Test fun returnsOnlyCompletePathsAndHonorsTheDisplayLimit() {
        val choices = PinyinSegmentationChoices.build("xian", "", setOf("xi", "an", "xia", "n"), limit = 1)

        assertEquals(1, choices.size)
        assertTrue(choices.all { it.syllables.joinToString("") == "xian" })
        assertTrue(PinyinSegmentationChoices.build("xian", "", setOf("xi", "n")).isEmpty())
    }

    @Test fun deletingAcrossAHiddenSeparatorRemovesOneVisibleLetterAtATime() {
        assertEquals("xi'a", PinyinSegmentationChoices.removeLastTypedLetter("xi'an"))
        assertEquals("xi", PinyinSegmentationChoices.removeLastTypedLetter("xi'a"))
        assertEquals("x", PinyinSegmentationChoices.removeLastTypedLetter("xi"))
        assertEquals("", PinyinSegmentationChoices.removeLastTypedLetter("x"))
    }
}

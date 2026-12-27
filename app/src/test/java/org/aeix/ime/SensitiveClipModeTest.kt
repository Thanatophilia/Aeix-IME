package org.aeix.ime

import org.junit.Assert.*
import org.junit.Test

class SensitiveClipModeTest {
    @Test fun missingOrUnknownPreferencesNeverEnableSaving() {
        assertEquals(SensitiveClipMode.TEMPORARY, SensitiveClipMode.fromPreference(null))
        assertEquals(SensitiveClipMode.TEMPORARY, SensitiveClipMode.fromPreference("unknown"))
        for (mode in SensitiveClipMode.entries) assertEquals(mode, SensitiveClipMode.fromPreference(mode.name))
    }

    @Test fun onlyExplicitSaveCanKeepHistoryAndBothGlobalSwitchesAreRespected() {
        for (mode in SensitiveClipMode.entries) {
            assertFalse(mode.savesHistory(false))
            assertFalse(mode.offersPaste(false))
            assertEquals(mode == SensitiveClipMode.SAVE, mode.savesHistory(true))
            assertEquals(mode != SensitiveClipMode.IGNORE, mode.offersPaste(true))
        }
    }

    @Test fun temporaryPasteHidesTextFromPreviewAndAccessibilityButKeepsPasteValue() {
        val offer = ClipboardQuickPaste("test-secret\n123", temporary = true)
        assertEquals("敏感内容 · 点击粘贴", offer.preview)
        assertEquals("粘贴敏感内容", offer.description)
        assertEquals("test-secret\n123", offer.text)
    }

    @Test fun normalPreviewStillShowsText() {
        val offer = ClipboardQuickPaste("first\nsecond", temporary = false)
        assertEquals("粘贴 · first second", offer.preview)
        assertEquals("快速上屏 first\nsecond", offer.description)
    }
}

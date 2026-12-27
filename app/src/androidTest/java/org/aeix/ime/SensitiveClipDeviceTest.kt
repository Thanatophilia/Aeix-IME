package org.aeix.ime

import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test

class SensitiveClipDeviceTest {
    @Test fun temporaryPasteHidesTextAndBypassesLearningExactlyOnce() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val bar = KeyboardTopBar(instrumentation.targetContext)
            val inserted = mutableListOf<String>()
            bar.onQuickPaste = { fail("Temporary paste used normal insertion") }
            bar.onTemporaryPaste = { inserted.add(it) }
            bar.setClipboardQuickPaste(ClipboardQuickPaste("临时文本123", temporary = true))
            val button = bar.quickPasteButton() as TextView
            assertTrue(bar.isQuickPasteRowShown())
            assertEquals("敏感内容 · 点击粘贴", button.text.toString())
            assertEquals("粘贴敏感内容", button.contentDescription)
            assertTrue(button.performClick())
            assertFalse(bar.isQuickPasteRowShown())
            button.performClick()
            assertEquals(listOf("临时文本123"), inserted)
        }
    }
}

package org.aeix.ime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CrashReportTest {
    @Test fun exceptionMessagesAreExcludedButTypesAndCodeLocationsRemain() {
        val cause = IllegalArgumentException("私人输入：账号和密码")
        cause.stackTrace = arrayOf(StackTraceElement("org.aeix.ime.Reader", "read", "Reader.kt", 9))
        val error = IllegalStateException("剪贴板内容", cause)
        error.stackTrace = arrayOf(StackTraceElement("org.aeix.ime.Page", "render", "Page.kt", 42))
        val report = CrashReport.trace(error)
        assertTrue(report.contains("java.lang.IllegalStateException"))
        assertTrue(report.contains("org.aeix.ime.Page.render(Page.kt:42)"))
        assertTrue(report.contains("Caused by: java.lang.IllegalArgumentException"))
        assertTrue(report.contains("Reader.kt:9"))
        assertFalse(report.contains("私人输入"))
        assertFalse(report.contains("账号"))
        assertFalse(report.contains("剪贴板"))
    }

    @Test fun repeatedCausesAndLargeStacksRemainBounded() {
        val first = IllegalStateException()
        val second = IllegalArgumentException()
        first.initCause(second)
        second.initCause(first)
        first.stackTrace = Array(1000) { StackTraceElement("org.aeix.ime.Page", "render", "Page.kt", it) }
        second.stackTrace = emptyArray()
        val report = CrashReport.trace(first)
        assertEquals(32, report.lineSequence().count { it.startsWith("    at ") })
        assertEquals(1, report.lineSequence().count { it.startsWith("Caused by: ") })
        assertFalse(report.contains("Page.kt:32"))
    }
}

package org.aeix.ime

import android.content.ContextWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CrashDiagnosticsDeviceTest {
    @Test fun reportsSurviveReloadWithoutMessagesAndStorageFailureStillDelegates() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val isolated = object : ContextWrapper(target) {
            override fun getFilesDir() = File(target.cacheDir, "crash-diagnostics-test")
            override fun getSharedPreferences(name: String, mode: Int) =
                target.getSharedPreferences("crash-diagnostics-test-$name", mode)
        }
        val error = IllegalStateException("私人词条不能出现在诊断中")
        error.stackTrace = arrayOf(StackTraceElement("org.aeix.ime.Page", "render", "Page.kt", 42))
        var calls = 0
        val thread = Thread.currentThread()
        val delegate = Thread.UncaughtExceptionHandler { receivedThread, receivedError ->
            assertSame(thread, receivedThread)
            assertSame(error, receivedError)
            calls++
        }
        PredictionPrefs.setCandidateLimit(isolated, 10)
        CrashDiagnostics.mark(CrashStage.RENDER_PREDICTIONS)
        CrashDiagnostics.handler(isolated, delegate).uncaughtException(thread, error)
        val restored = object : ContextWrapper(isolated) {
            override fun getFilesDir() = isolated.filesDir
        }
        val report = CrashDiagnostics.latest(restored)
        assertTrue(report.contains("candidate_limit: 10"))
        assertTrue(report.contains("stage: RENDER_PREDICTIONS"))
        assertTrue(report.contains("Page.kt:42"))
        assertFalse(report.contains("私人词条"))
        assertEquals(1, calls)
        val broken = object : ContextWrapper(isolated) {
            override fun getFilesDir(): File = error("Unavailable storage")
        }
        CrashDiagnostics.handler(broken, delegate).uncaughtException(thread, error)
        assertEquals(2, calls)
        CrashDiagnostics.mark(CrashStage.STARTUP)
    }
}

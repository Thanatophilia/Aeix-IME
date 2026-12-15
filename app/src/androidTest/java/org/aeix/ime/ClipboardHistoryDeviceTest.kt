package org.aeix.ime

import android.content.ContextWrapper
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class ClipboardHistoryDeviceTest {
    @Test fun backupJsonRoundTripsUnicodePinsAndCopyTimes() {
        val entries = listOf(
            ClipboardEntry("中文 😀\nsecond line", pinned = true, copiedAtMillis = 123456L),
            ClipboardEntry("https://example.com/path?q=1", copiedAtMillis = 234567L)
        )
        val restored = ClipboardHistoryCodec.decode(ClipboardHistoryCodec.encode(entries))
        assertEquals(entries, restored.sortedByDescending { it.pinned })
    }

    @Test fun localAtomicFileSurvivesStoreRecreation() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(app.cacheDir, "clipboard-store-test-" + System.nanoTime())
        assertTrue(directory.mkdirs())
        try {
            val isolated = object : ContextWrapper(app) {
                override fun getFilesDir(): File = directory
            }
            val saved = listOf(
                ClipboardEntry("本地内容", pinned = true, copiedAtMillis = 321L),
                ClipboardEntry("second", copiedAtMillis = 123L)
            )
            ClipboardHistoryStore(isolated).save(saved)
            assertEquals(saved, ClipboardHistoryStore(isolated).load())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test fun malformedBackupIsRejectedAndStoredHistoryRemainsReadable() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(app.cacheDir, "clipboard-bad-import-test-" + System.nanoTime())
        assertTrue(directory.mkdirs())
        try {
            val isolated = object : ContextWrapper(app) {
                override fun getFilesDir(): File = directory
            }
            val store = ClipboardHistoryStore(isolated)
            val existing = listOf(ClipboardEntry("保留本机历史", copiedAtMillis = 1L))
            store.save(existing)
            assertThrows(IllegalArgumentException::class.java) {
                ClipboardHistoryCodec.decode("""{"format":"wrong","version":1,"entries":[]}""")
            }
            assertEquals(existing, store.load())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test fun jsonBackupExportsImportsAndRejectsMalformedDataWithoutChangingHistory() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val history = ClipboardHistory.get(app)
        val directory = File(app.cacheDir, "clipboard-transfer-test-" + System.nanoTime())
        assertTrue(directory.mkdirs())
        val backup = File(directory, "backup.json")
        val malformed = File(directory, "malformed.json")
        try {
            history.clear()
            history.add("本机备份内容", 123L)
            awaitHistoryIdle(history)
            assertEquals(1, awaitResult { history.exportTo(Uri.fromFile(backup), it) }.getOrThrow())
            assertTrue(backup.readText().contains("本机备份内容"))

            history.clear()
            awaitHistoryIdle(history)
            assertEquals(1, awaitResult { history.importFrom(Uri.fromFile(backup), it) }.getOrThrow())
            assertEquals(listOf("本机备份内容"), history.entries().map { it.text })

            malformed.writeText("not a clipboard backup")
            assertTrue(awaitResult { history.importFrom(Uri.fromFile(malformed), it) }.isFailure)
            assertEquals("Malformed imports must preserve local history",
                listOf("本机备份内容"), history.entries().map { it.text })
        } finally {
            history.clear()
            awaitHistoryIdle(history)
            directory.deleteRecursively()
        }
    }

    @Test fun captureTokensSeparateTextBoundariesAndRepeatedCopiesByTime() {
        assertFalse(ClipboardCaptureToken.create(listOf("ab", "c"), 7L) ==
            ClipboardCaptureToken.create(listOf("a", "bc"), 7L))
        assertFalse(ClipboardCaptureToken.create(listOf("same"), 7L) ==
            ClipboardCaptureToken.create(listOf("same"), 8L))
        assertTrue(ClipboardCaptureToken.create(listOf("same"), 7L) ==
            ClipboardCaptureToken.create(listOf("same"), 7L))
    }

    private fun awaitHistoryIdle(history: ClipboardHistory) {
        val done = CountDownLatch(1)
        history.whenIdle { done.countDown() }
        assertTrue("Clipboard repository did not finish queued work", done.await(5, TimeUnit.SECONDS))
    }

    private fun <T> awaitResult(start: ((Result<T>) -> Unit) -> Unit): Result<T> {
        val done = CountDownLatch(1)
        var result: Result<T>? = null
        start { value -> result = value; done.countDown() }
        assertTrue("Clipboard file operation timed out", done.await(5, TimeUnit.SECONDS))
        return result ?: error("Clipboard operation returned no result")
    }

}

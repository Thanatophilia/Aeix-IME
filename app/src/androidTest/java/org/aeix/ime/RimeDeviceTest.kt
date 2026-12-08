package org.aeix.ime

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class RimeDeviceTest {
    @Test fun bundledEngineConvertsFullPinyinOffline() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        assertEquals("IME must not request Internet access", android.content.pm.PackageManager.PERMISSION_DENIED,
            instrumentation.targetContext.checkSelfPermission(android.Manifest.permission.INTERNET))
        var engine: RimeEngine? = null
        var ready: Result<String>? = null
        val initialized = CountDownLatch(1)
        instrumentation.runOnMainSync {
            engine = RimeEngine(instrumentation.targetContext) { result -> ready = result; initialized.countDown() }
        }
        assertTrue("Offline dictionary deployment timed out", initialized.await(90, TimeUnit.SECONDS))
        assertEquals("1.18.0", ready!!.getOrThrow())
        fun key(code: Int): RimeState {
            val done = CountDownLatch(1)
            var response: Result<RimeState>? = null
            engine!!.key(code) { result -> response = result; done.countDown() }
            assertTrue("Rime key timed out", done.await(10, TimeUnit.SECONDS))
            return response!!.getOrThrow()
        }
        fun replaceInput(input: String): RimeState {
            val done = CountDownLatch(1)
            var response: Result<RimeState>? = null
            engine!!.replaceInput(input) { result -> response = result; done.countDown() }
            assertTrue("Rime replacement timed out", done.await(10, TimeUnit.SECONDS))
            return response!!.getOrThrow()
        }
        fun finish(convert: Boolean): RimeState {
            val done = CountDownLatch(1)
            var response: Result<RimeState>? = null
            engine!!.finish(convert) { result -> response = result; done.countDown() }
            assertTrue("Rime finish timed out", done.await(10, TimeUnit.SECONDS))
            return response!!.getOrThrow()
        }
        try {
            var state: RimeState? = null
            for (letter in "nihao") state = key(letter.code)
            assertEquals("nihao", state!!.input)
            assertTrue("Full dictionary must offer 你好", state!!.candidates.contains("你好"))
            val selected = key(' '.code)
            assertEquals("你好", selected.commit)
            assertEquals("", selected.input)
            key('n'.code)
            key('i'.code)
            assertEquals("n", key(RimeEngine.BACKSPACE).input)
            assertEquals("", key(RimeEngine.BACKSPACE).input)
            assertFalse(key(RimeEngine.BACKSPACE).consumed)
            key('n'.code)
            key('i'.code)
            val page = key(RimeEngine.PAGE_DOWN)
            assertEquals("Candidate page must advance", 1, page.page)
            assertTrue("More ni candidates must exist", page.candidates.isNotEmpty())
            assertEquals(0, key(RimeEngine.PAGE_UP).page)
            val fullSyllable = replaceInput("xian'")
            assertTrue("The full xian choice must be selected explicitly",
                engine!!.pinyinSegmentations(fullSyllable).first().selected)
            val split = replaceInput("xi'an'")
            assertEquals("xi'an'", split.input)
            assertTrue("Rime must distinguish xian from xi/an", split.preedit != fullSyllable.preedit)
            assertTrue("Rime must preserve the explicit syllable boundary",
                engine!!.pinyinSegmentations(split).first().selected)
            assertTrue("The xi/an reading must offer 西安", split.candidates.contains("西安"))
            assertEquals("xian", finish(convert = false).commit)
        } finally { engine!!.close() }
    }
}

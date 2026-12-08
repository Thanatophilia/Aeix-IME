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
        fun candidates(offset: Int, limit: Int): RimeCandidateBatch {
            val done = CountDownLatch(1)
            var response: Result<RimeCandidateBatch>? = null
            engine!!.candidateBatch(offset, limit) { result -> response = result; done.countDown() }
            assertTrue("Rime candidate fetch timed out", done.await(10, TimeUnit.SECONDS))
            return response!!.getOrThrow()
        }
        fun pinyinChoices(): List<RimePinyinChoice> {
            val done = CountDownLatch(1)
            var response: Result<List<RimePinyinChoice>>? = null
            engine!!.pinyinChoices { result -> response = result; done.countDown() }
            assertTrue("Pinyin choice request timed out", done.await(10, TimeUnit.SECONDS))
            return response!!.getOrThrow()
        }
        fun select(index: Int): RimeState {
            val done = CountDownLatch(1)
            var response: Result<RimeState>? = null
            engine!!.selectCandidate(index) { result -> response = result; done.countDown() }
            assertTrue("Rime selection timed out", done.await(10, TimeUnit.SECONDS))
            return response!!.getOrThrow()
        }
        fun selectPinyin(input: String, choice: RimePinyinChoice): RimeState {
            val done = CountDownLatch(1)
            var response: Result<RimeState>? = null
            engine!!.selectPinyinChoice(input, choice) { result -> response = result; done.countDown() }
            assertTrue("Pinyin selection timed out", done.await(10, TimeUnit.SECONDS))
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
            val first = candidates(0, 12)
            val second = candidates(12, 12)
            assertEquals(12, first.candidates.size)
            assertEquals(12, second.candidates.size)
            assertTrue("Expanded candidates must extend past Rime's small menu page", first.hasMore)
            assertEquals("Fetching separate ranges must preserve global candidate order",
                first.candidates + second.candidates, candidates(0, 24).candidates)
            val offPageCandidate = select(10)
            assertEquals("An absolute index beyond the first page must select the matching candidate",
                first.candidates[10].text, offPageCandidate.commit)
            assertEquals("", offPageCandidate.input)

            key('n'.code)
            val initialChoices = pinyinChoices()
            val ni = initialChoices.firstOrNull { it.text == "ni" }
            assertNotNull("An initial consonant must offer the Rime syllables that extend it", ni)
            assertEquals("The initial rail must put the highest-ranked candidate reading first", "ni",
                initialChoices.first().text)
            val selectedInitial = selectPinyin("n", ni!!)
            assertEquals("Selecting a syllable from an initial keeps the raw code", "n", selectedInitial.input)
            assertTrue("The selected initial reading must leave candidates available", selectedInitial.candidates.isNotEmpty())
            val completedInitial = key('i'.code)
            assertEquals("Typing the rest of the chosen syllable must complete its locked span", "ni", completedInitial.input)
            assertTrue("The continued ni reading must remain decodable", completedInitial.candidates.contains("你"))
            assertEquals("Backspace must return to the initial without a stale reading lock", "n",
                key(RimeEngine.BACKSPACE).input)
            assertEquals("Deleting the initial must clear the reading", "",
                key(RimeEngine.BACKSPACE).input)

            for (letter in "xian") state = key(letter.code)
            val ambiguous = pinyinChoices()
            val xi = ambiguous.firstOrNull { it.text == "xi" }
            assertNotNull("The full-pinyin prism must expose the xi + an reading of xian", xi)
            assertTrue("The full-pinyin reading must remain selectable", ambiguous.any { it.text == "xian" })
            val selectedReading = selectPinyin("xian", xi!!)
            assertEquals("Choosing a syllable must not alter or commit the raw code", "xian", selectedReading.input)
            assertTrue("The chosen reading must leave candidates available", selectedReading.candidates.isNotEmpty())
            assertTrue("The chosen reading must offer candidates for the xi syllable",
                candidates(0, 24).candidates.isNotEmpty())
            assertTrue("The next syllable rail must offer an", pinyinChoices().any { it.text == "an" })
            val an = pinyinChoices().first { it.text == "an" }
            val selectedFinal = selectPinyin("xian", an)
            assertEquals("Second-syllable selection keeps the composition raw", "xian", selectedFinal.input)
            assertTrue("The xi + an reading must remain decodable", selectedFinal.candidates.isNotEmpty())
        } finally { engine!!.close() }
    }

    @Test fun expandedCandidateListLoadsBeyondTheVisibleRimePageAndSelectsByAbsoluteIndex() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        var engine: RimeEngine? = null
        val initialized = CountDownLatch(1)
        var ready: Result<String>? = null
        instrumentation.runOnMainSync {
            engine = RimeEngine(instrumentation.targetContext) { result -> ready = result; initialized.countDown() }
        }
        assertTrue("Offline dictionary deployment timed out", initialized.await(90, TimeUnit.SECONDS))
        ready!!.getOrThrow()
        fun awaitState(action: ( (Result<RimeState>) -> Unit) -> Unit): RimeState {
            val done = CountDownLatch(1)
            var result: Result<RimeState>? = null
            action { result = it; done.countDown() }
            assertTrue("Rime state operation timed out", done.await(10, TimeUnit.SECONDS))
            return result!!.getOrThrow()
        }
        fun awaitBatch(offset: Int, count: Int): RimeCandidateBatch {
            val done = CountDownLatch(1)
            var result: Result<RimeCandidateBatch>? = null
            engine!!.candidateBatch(offset, count) { result = it; done.countDown() }
            assertTrue("Candidate list request timed out", done.await(10, TimeUnit.SECONDS))
            return result!!.getOrThrow()
        }
        try {
            var state: RimeState? = null
            for (letter in "ni") state = awaitState { engine!!.key(letter.code, it) }
            assertEquals("ni", state!!.input)
            val batch = awaitBatch(0, 48)
            assertEquals("Rime's visible menu remains a small page", 9, state!!.candidates.size)
            assertEquals(48, batch.candidates.size)
            assertTrue("Expanded list should tell the UI when more candidates remain", batch.hasMore)
            assertTrue("Expanded list must preserve the first Rime candidate", batch.candidates.any { it.text == state!!.candidates.first() })
            val offPage = batch.candidates[12]
            val selected = awaitState { engine!!.selectCandidate(12, it) }
            assertEquals("Absolute selection must commit a candidate outside the first page", offPage.text, selected.commit)
            assertEquals("", selected.input)
        } finally { engine!!.close() }
    }
}

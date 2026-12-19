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
        // INTERNET is declared only for explicit model-pack downloads; this suite runs in airplane mode,
        // so the conversion assertions below still prove the bundled engine works offline.
        assertEquals("Model-pack downloads declare Internet access", android.content.pm.PackageManager.PERMISSION_GRANTED,
            instrumentation.targetContext.checkSelfPermission(android.Manifest.permission.INTERNET))
        var engine: RimeEngine? = null
        var ready: Result<String>? = null
        val initialized = CountDownLatch(1)
        instrumentation.runOnMainSync {
            engine = RimeEngine(instrumentation.targetContext, InputModePrefs.FULL_PINYIN_SCHEMA) { result -> ready = result; initialized.countDown() }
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
            assertTrue("The ni reading must be selected before undo", pinyinChoices().any { it.text == "ni" && it.selected })
            val undoInitial = key(RimeEngine.BACKSPACE)
            assertEquals("Backspace first undoes an initial reading choice", "n", undoInitial.input)
            assertTrue("Undoing a reading must remain a consumed Backspace", undoInitial.consumed)
            assertEquals("Undoing the reading restores all initial options and clears selection",
                initialChoices, pinyinChoices())
            assertEquals("The next Backspace deletes the initial", "",
                key(RimeEngine.BACKSPACE).input)

            key('n'.code)
            val lockedNi = pinyinChoices().first { it.text == "ni" }
            selectPinyin("n", lockedNi)
            val completedInitial = key('i'.code)
            assertEquals("Typing the rest of the chosen syllable must complete its locked span", "ni", completedInitial.input)
            assertTrue("The continued ni reading must remain decodable", completedInitial.candidates.contains("你"))
            assertEquals("Backspace first undoes the continued reading", "ni",
                key(RimeEngine.BACKSPACE).input)
            val continuedChoices = pinyinChoices()
            assertTrue("Undoing the continued reading restores the full syllable option",
                continuedChoices.any { it.text == "ni" })
            assertFalse("Undoing the continued reading must remove the selection",
                continuedChoices.any { it.selected })
            assertEquals("The next Backspace removes the last typed letter", "n",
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
            assertTrue("The an reading must be selected before undo", pinyinChoices().any { it.text == "an" && it.selected })
            assertEquals("Backspace undoes the most recent syllable choice", "xian",
                key(RimeEngine.BACKSPACE).input)
            assertTrue("Undoing the final syllable restores that pinyin choice without selection",
                pinyinChoices().any { it.text == "an" && !it.selected })
            assertEquals("The next Backspace undoes the preceding syllable choice", "xian",
                key(RimeEngine.BACKSPACE).input)
            val unsegmented = pinyinChoices()
            assertTrue("Undoing all choices restores the xi reading", unsegmented.any { it.text == "xi" })
            assertTrue("Undoing all choices restores the full xian reading", unsegmented.any { it.text == "xian" })
            assertFalse("Undoing all choices clears every selected pinyin", unsegmented.any { it.selected })
            assertEquals("Only the following Backspace deletes the raw pinyin", "xia",
                key(RimeEngine.BACKSPACE).input)

            var cleared = key(RimeEngine.BACKSPACE)
            cleared = key(RimeEngine.BACKSPACE)
            cleared = key(RimeEngine.BACKSPACE)
            assertEquals("The test composition must clear before hui", "", cleared.input)
            for (letter in "hui") state = key(letter.code)
            val huiChoices = pinyinChoices()
            assertTrue("hui must retain its actual full-pinyin reading", huiChoices.any { it.text == "hui" })
            assertTrue("The pinyin rail must be limited to readings represented by the active candidate page",
                huiChoices.size <= state!!.candidates.size)
            val selectedIndex = huiChoices.lastIndex
            val selectedHui = selectPinyin("hui", huiChoices[selectedIndex])
            assertEquals("Choosing a hui reading must preserve raw pinyin", "hui", selectedHui.input)
            val lockedHuiChoices = pinyinChoices()
            assertEquals("Selecting a reading must not reorder the rail",
                huiChoices.map { it.copy(selected = false) },
                lockedHuiChoices.map { it.copy(selected = false) })
            assertTrue("The selected reading must stay in its original rail position",
                lockedHuiChoices[selectedIndex].selected)
            assertEquals("Backspace first undoes the hui reading", "hui",
                key(RimeEngine.BACKSPACE).input)
            assertEquals("Undo restores the same fixed pinyin order",
                huiChoices.map { it.copy(selected = false) }, pinyinChoices())
            cleared = key(RimeEngine.BACKSPACE)
            cleared = key(RimeEngine.BACKSPACE)
            cleared = key(RimeEngine.BACKSPACE)
            assertEquals("The hui test composition must clear", "", cleared.input)
        } finally { engine!!.close() }
    }

    @Test fun expandedCandidateListLoadsBeyondTheVisibleRimePageAndSelectsByAbsoluteIndex() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        var engine: RimeEngine? = null
        val initialized = CountDownLatch(1)
        var ready: Result<String>? = null
        instrumentation.runOnMainSync {
            engine = RimeEngine(instrumentation.targetContext, InputModePrefs.FULL_PINYIN_SCHEMA) { result -> ready = result; initialized.countDown() }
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

    @Test fun xiaoheDoublePinyinUsesTheBundledDictionaryOfflineAndCanSwitchModes() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        var engine: RimeEngine? = null
        val initialized = CountDownLatch(1)
        var ready: Result<String>? = null
        instrumentation.runOnMainSync {
            engine = RimeEngine(instrumentation.targetContext, InputModePrefs.FLYPY_SCHEMA) {
                ready = it
                initialized.countDown()
            }
        }
        assertTrue("Offline dictionary deployment timed out", initialized.await(90, TimeUnit.SECONDS))
        assertEquals("1.18.0", ready!!.getOrThrow())

        fun awaitState(action: ((Result<RimeState>) -> Unit) -> Unit): RimeState {
            val done = CountDownLatch(1)
            var result: Result<RimeState>? = null
            action { result = it; done.countDown() }
            assertTrue("Rime operation timed out", done.await(10, TimeUnit.SECONDS))
            return result!!.getOrThrow()
        }

        fun key(code: Int) = awaitState { engine!!.key(code, it) }
        fun choices(): List<RimePinyinChoice> {
            val done = CountDownLatch(1)
            var result: Result<List<RimePinyinChoice>>? = null
            engine!!.pinyinChoices { result = it; done.countDown() }
            assertTrue("Double-pinyin reading request timed out", done.await(10, TimeUnit.SECONDS))
            return result!!.getOrThrow()
        }

        try {
            var state: RimeState? = null
            for (letter in "nihc") state = key(letter.code)
            assertEquals("Double-pinyin composition must retain its typed Xiaohe code", "nihc", state!!.input)
            assertEquals("The preedit must show decoded full pinyin", "nihao",
                state!!.preedit.replace(" ", "").replace("'", ""))
            assertEquals("The editor's display spelling must omit Rime syllable delimiters", "nihao",
                state!!.displayInput)
            assertTrue("Xiaohe nihc must convert to 你好 with the existing offline dictionary",
                state!!.candidates.contains("你好"))
            val ni = choices().firstOrNull { it.text == "ni" }
            assertNotNull("Candidate syllable extraction must work with the Xiaohe prism", ni)
            val selectedNi = awaitState { engine!!.selectPinyinChoice("nihc", ni!!, it) }
            assertEquals("Selecting a reading must preserve the double-pinyin code", "nihc", selectedNi.input)
            assertTrue("The reading lock must leave 你好 available", selectedNi.candidates.contains("你好"))
            assertTrue("The next Xiaohe code must expose the hao reading", choices().any { it.text == "hao" })
            assertEquals("Backspace first undoes the reading lock", "nihc", key(RimeEngine.BACKSPACE).input)
            val rawPinyin = awaitState { engine!!.finish(false, it) }
            assertEquals("Raw pinyin commits must use the displayed full spelling, not Xiaohe codes", "nihao", rawPinyin.commit)
            assertEquals("Committing raw pinyin clears the double-pinyin code", "", rawPinyin.input)

            val switched = awaitState { engine!!.selectSchema(InputModePrefs.FULL_PINYIN_SCHEMA, it) }
            assertEquals("Switching to full pinyin clears the old composition", "", switched.input)
            for (letter in "nihao") state = key(letter.code)
            assertEquals("Full pinyin must remain available after switching back", "nihao", state!!.input)
            assertTrue("Full pinyin still converts with the bundled dictionary", state!!.candidates.contains("你好"))

            awaitState { engine!!.selectSchema(InputModePrefs.FLYPY_SCHEMA, it) }
            for (letter in "vsgo") state = key(letter.code)
            assertEquals("Xiaohe initials and finals must map to zhongguo", "zhongguo",
                state!!.preedit.replace(" ", "").replace("'", ""))
            assertTrue("Xiaohe vsgo must offer 中国", state!!.candidates.contains("中国"))
        } finally { engine!!.close() }
    }
}

package org.aeix.ime

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CompatibilityDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext
    private val device = UiDevice.getInstance(instrumentation)
    private val fixture get() = File(app.filesDir, "compatibility-fixture.json")
    private val shortcut = Shortcut("axtest", "星河测试短语")
    private val clipboard = ClipboardEntry("Aeix synthetic upgrade fixture", true, 123456789L)
    private val portrait = mapOf("letters:TEXT:q" to KeyPlacement(0f, 0f, .08f, .25f))
    private val landscape = mapOf("letters:TEXT:q" to KeyPlacement(.01f, 0f, .08f, .25f))
    private val contents = mapOf("letters:TEXT:q" to KeyContent("q", "@", listOf("@", "Q")))

    private data class InputCase(val chinese: Boolean, val schema: String, val code: String, val expected: String)

    private fun <Value> await(action: ((Result<Value>) -> Unit) -> Unit): Value {
        val complete = CountDownLatch(1)
        var response: Result<Value>? = null
        action { response = it; complete.countDown() }
        assertTrue("Engine operation timed out", complete.await(120, TimeUnit.SECONDS))
        return response!!.getOrThrow()
    }

    private fun openEngine(): RimeEngine {
        lateinit var engine: RimeEngine
        assertEquals("1.18.0", await<String> { ready ->
            engine = RimeEngine(app, InputModePrefs.FULL_PINYIN_SCHEMA, { true }, ready)
        })
        return engine
    }

    private fun type(engine: RimeEngine, code: String): RimeState {
        await<RimeState> { engine.clear(it) }
        return code.map { letter -> await<RimeState> { engine.key(letter.code, it) } }.last()
    }

    private fun seed() {
        assertFalse("Seeding must start from clean application data", fixture.exists())
        ThemePrefs.setMode(app, ThemeMode.DARK)
        KeyboardHeightPrefs.setPortrait(app, 38)
        KeyboardHeightPrefs.setLandscape(app, 62)
        KeyboardLayoutPrefs.save(app, false, portrait)
        KeyboardLayoutPrefs.save(app, true, landscape)
        KeyboardLayoutPrefs.saveContents(app, contents)
        InputModePrefs.setSchema(app, InputModePrefs.FLYPY_SCHEMA)
        InputModePrefs.setFlypyHintsEnabled(app, false)
        InputLanguagePrefs.setChinese(app, true)
        InputLanguagePrefs.setAutoEnglishForAddressFields(app, false)
        InputLanguagePrefs.setShowPinyinInEditor(app, false)
        PredictionPrefs.setEnabled(app, true)
        PredictionPrefs.setPersonalEnabled(app, true)
        KeyFeedbackPrefs(app).apply { haptics = false; sounds = true; followSystem = false }
        PairedPunctuationPrefs(app).enabled = true
        ClipboardPrefs.setAutoSaveEnabled(app, false)
        ClipboardPrefs.setQuickPasteEnabled(app, false)
        ClipboardPrefs.setMaxEntries(app, 50)
        ShortcutStore(app.filesDir).edit(null, shortcut)
        ClipboardHistoryStore(app).save(listOf(clipboard))
        PersonalPredictionStore.record(app, "星河", "远航")
        PersonalPredictionStore.flush(app)
        val engine = openEngine()
        try {
            await<UserLexicon> { callback -> engine.dictionary({ it.edit(null, "ma ma", "码玛") }, callback) }
            val candidates = type(engine, "mama").candidates
            assertTrue("Seed word must be selectable", "码玛" in candidates)
            assertEquals("码玛", await<RimeState> { engine.select(candidates.indexOf("码玛"), it) }.commit)
            val word = await<UserLexicon> { engine.dictionary(callback = it) }.visible.single { it.text == "码玛" }
            assertTrue("Seed must exercise learned rankings", word.commits > 1)
            fixture.writeText(JSONObject().put("format", 1).put("commits", word.commits)
                .put("stats", word.stats).put("seed_version", version()).toString())
        } finally {
            engine.close()
        }
        for (name in listOf("appearance-settings", "keyboard-layout", "input-settings",
            "input-language", "prediction-settings", "clipboard-history-settings")) {
            assertTrue(app.getSharedPreferences(name, Context.MODE_PRIVATE).edit().commit())
        }
        verifyStoredData()
    }

    private fun verifyStoredData() {
        assertTrue("Upgrade fixture was lost", fixture.isFile)
        val expected = JSONObject(fixture.readText())
        assertEquals(1, expected.getInt("format"))
        assertEquals("0.9.4", expected.getString("seed_version"))
        assertEquals(ThemeMode.DARK, ThemePrefs.getMode(app))
        assertEquals(38, KeyboardHeightPrefs.getPortrait(app))
        assertEquals(62, KeyboardHeightPrefs.getLandscape(app))
        assertEquals(portrait, KeyboardLayoutPrefs.load(app, false))
        assertEquals(landscape, KeyboardLayoutPrefs.load(app, true))
        assertEquals(contents, KeyboardLayoutPrefs.loadContents(app))
        assertEquals(InputModePrefs.FLYPY_SCHEMA, InputModePrefs.getSchema(app))
        assertFalse(InputModePrefs.getFlypyHintsEnabled(app))
        assertTrue(InputLanguagePrefs.isChinese(app))
        assertFalse(InputLanguagePrefs.autoEnglishForAddressFields(app))
        assertFalse(InputLanguagePrefs.showPinyinInEditor(app))
        assertTrue(PredictionPrefs.isEnabled(app))
        assertTrue(PredictionPrefs.isPersonalEnabled(app))
        KeyFeedbackPrefs(app).also { assertFalse(it.haptics); assertTrue(it.sounds); assertFalse(it.followSystem) }
        assertTrue(PairedPunctuationPrefs(app).enabled)
        assertFalse(ClipboardPrefs.autoSaveEnabled(app))
        assertFalse(ClipboardPrefs.quickPasteEnabled(app))
        assertEquals(50, ClipboardPrefs.maxEntries(app))
        assertEquals(listOf(shortcut), ShortcutStore(app.filesDir).entries())
        assertEquals(listOf(clipboard), ClipboardHistoryStore(app).load())
        assertEquals(listOf("远航"), PersonalPredictionStore.candidates(app, "星河"))
        val engine = openEngine()
        try {
            val word = await<UserLexicon> { engine.dictionary(callback = it) }.visible.single { it.text == "码玛" }
            assertEquals(expected.getInt("commits"), word.commits)
            assertEquals(expected.getString("stats"), word.stats)
            for (schema in listOf(InputModePrefs.FULL_PINYIN_SCHEMA, InputModePrefs.FLYPY_SCHEMA)) {
                await<RimeState> { engine.selectSchema(schema, it) }
                assertTrue("Learned vocabulary must survive in both schemas", "码玛" in type(engine, "mama").candidates)
                assertEquals(shortcut.text, type(engine, shortcut.code).candidates.first())
                assertEquals(shortcut.text, await<RimeState> { engine.key(' '.code, it) }.commit)
            }
        } finally {
            engine.close()
        }
    }

    private fun verifyOfflineEngine() {
        val engine = openEngine()
        try {
            for ((schema, code) in listOf(InputModePrefs.FULL_PINYIN_SCHEMA to "nihao",
                InputModePrefs.FLYPY_SCHEMA to "nihc")) {
                await<RimeState> { engine.selectSchema(schema, it) }
                val candidates = type(engine, code).candidates
                assertTrue("Bundled conversion must work offline", "你好" in candidates)
                assertEquals("你好", await<RimeState> { engine.select(candidates.indexOf("你好"), it) }.commit)
            }
            assertTrue("The built-in prediction index must load offline",
                PredictionModelStore.openIndex(app).nextCandidates("你好").isNotEmpty())
        } finally {
            engine.close()
        }
    }

    private fun awaitMain(message: String, predicate: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 30000
        do {
            var ready = false
            instrumentation.runOnMainSync { ready = predicate() }
            if (ready) return
            SystemClock.sleep(25)
        } while (SystemClock.uptimeMillis() < deadline)
        fail(message)
    }

    private fun currentEditor(): EditText? = ActivityLifecycleMonitorRegistry.getInstance()
        .getActivitiesInStage(Stage.RESUMED).filterIsInstance<KeyboardPreviewActivity>()
        .singleOrNull()?.findViewById(android.R.id.edit)

    private fun editor(): EditText = checkNotNull(currentEditor())

    private fun tap(action: KeyAction, label: String? = null) {
        val keyboard = device.wait(Until.findObject(By.desc("Aeix keyboard")), 30000)
        assertNotNull("Real IME keyboard did not appear", keyboard)
        val bounds = keyboard.visibleBounds
        val cells = KeyboardLayout.cells(bounds.width().toFloat(), bounds.height().toFloat(), KeyboardPage.LETTERS,
            KeyboardLayoutPrefs.current(app), KeyboardLayoutPrefs.loadContents(app))
        val key = cells.single { it.key.action == action && (label == null || it.key.label == label) }
        assertTrue(device.click(bounds.left + ((key.left + key.right) / 2).toInt(),
            bounds.top + ((key.top + key.bottom) / 2).toInt()))
    }

    private fun verifyRealIme() {
        val oldChinese = InputLanguagePrefs.isChinese(app)
        val oldSchema = InputModePrefs.getSchema(app)
        val oldPrediction = PredictionPrefs.isEnabled(app)
        try {
            instrumentation.runOnMainSync {
                InputLanguagePrefs.setChinese(app, false)
                InputModePrefs.setSchema(app, InputModePrefs.FULL_PINYIN_SCHEMA)
                PredictionPrefs.setEnabled(app, false)
            }
            device.executeShellCommand("ime enable org.aeix.ime/.AeixInputMethodService")
            device.executeShellCommand("ime set org.aeix.ime/.AeixInputMethodService")
            instrumentation.startActivitySync(Intent(app, KeyboardPreviewActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            for (rotated in listOf(false, true)) {
                if (rotated) device.setOrientationLeft() else device.setOrientationNatural()
                awaitMain("Editor orientation did not update") {
                    currentEditor() != null &&
                        (app.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) == rotated
                }
                for (sample in listOf(
                    InputCase(false, InputModePrefs.FULL_PINYIN_SCHEMA, "hello", "hello"),
                    InputCase(true, InputModePrefs.FULL_PINYIN_SCHEMA, "nihao", "你好"),
                    InputCase(true, InputModePrefs.FLYPY_SCHEMA, "nihc", "你好")
                )) {
                    instrumentation.runOnMainSync {
                        InputLanguagePrefs.setChinese(app, sample.chinese)
                        InputModePrefs.setSchema(app, sample.schema)
                        editor().apply { setText(""); requestFocus() }
                        val manager = app.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                        manager.restartInput(editor())
                        manager.showSoftInput(editor(), InputMethodManager.SHOW_IMPLICIT)
                    }
                    instrumentation.waitForIdleSync()
                    device.waitForIdle()
                    assertNotNull(device.wait(Until.findObject(By.desc("Aeix keyboard")), 30000))
                    for (letter in sample.code) tap(KeyAction.TEXT, letter.toString())
                    if (sample.chinese) tap(KeyAction.SPACE)
                    awaitMain("Real IME conversion did not commit") { editor().text.toString() == sample.expected }
                    tap(KeyAction.DELETE)
                    awaitMain("Real IME deletion did not reach the editor") {
                        editor().text.toString() == sample.expected.dropLast(1)
                    }
                    instrumentation.runOnMainSync {
                        assertTrue("Landscape IME must leave the editor visible", editor().height > 0 && editor().isShown)
                        assertTrue("Input focus was lost", editor().hasFocus())
                    }
                }
            }
        } finally {
            device.setOrientationNatural()
            device.unfreezeRotation()
            instrumentation.runOnMainSync {
                InputLanguagePrefs.setChinese(app, oldChinese)
                InputModePrefs.setSchema(app, oldSchema)
                PredictionPrefs.setEnabled(app, oldPrediction)
            }
        }
    }

    private fun version(): String = app.packageManager.getPackageInfo(app.packageName, 0).versionName.orEmpty()

    @Test fun signedInstallAndUpgradeRemainUsableOffline() {
        val arguments = InstrumentationRegistry.getArguments()
        val phase = arguments.getString("compatibility_phase")
        assumeTrue("Runs in the isolated signed compatibility workflow", phase != null)
        require(phase in listOf("fresh", "seed", "verify", "restart"))
        assertEquals(arguments.getString("expected_version"), version())
        assertEquals(1, Settings.Global.getInt(app.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0))
        val report = JSONObject().put("phase", phase).put("sdk", Build.VERSION.SDK_INT)
            .put("abis", Build.SUPPORTED_ABIS.joinToString(",")).put("version", version()).put("passed", false)
        try {
            when (phase) {
                "fresh" -> {
                    assertFalse("Fresh install must deploy its own dictionary", File(app.filesDir, "rime/shared-v1").exists())
                    verifyOfflineEngine()
                    verifyRealIme()
                }
                "seed" -> seed()
                "verify", "restart" -> {
                    verifyStoredData()
                    if (phase == "verify") verifyRealIme()
                }
            }
            report.put("passed", true)
        } finally {
            val directory = File(app.getExternalFilesDir(null), "aeix-compatibility").apply { mkdirs() }
            File(directory, "$phase.json").writeText(report.toString(2))
        }
    }
}

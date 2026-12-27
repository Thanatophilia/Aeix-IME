package org.aeix.ime

import android.content.ContextWrapper
import android.content.Intent
import android.os.SystemClock
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class UserDictionaryDeviceTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext
    private var allowed = true
    private lateinit var keyboard: RimeEngine
    private lateinit var manager: RimeEngine

    private fun <Value> await(action: ((Result<Value>) -> Unit) -> Unit): Value {
        val done = CountDownLatch(1)
        var result: Result<Value>? = null
        action { result = it; done.countDown() }
        assertTrue(done.await(90, TimeUnit.SECONDS))
        return result!!.getOrThrow()
    }

    private fun open(): RimeEngine {
        lateinit var engine: RimeEngine
        await<String> { ready -> engine = RimeEngine(app, InputModePrefs.FULL_PINYIN_SCHEMA, { allowed }, ready) }
        return engine
    }

    private fun dictionary(update: (UserLexicon) -> UserLexicon = { it }) =
        await<UserLexicon> { manager.dictionary(update, it) }

    private fun candidates(): List<String> {
        await<RimeState> { keyboard.clear(it) }
        return "mama".map { letter -> await<RimeState> { keyboard.key(letter.code, it) } }.last().candidates
    }

    @Test fun settingsOpensProtectedDictionaryAndLoadsEntries() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val settings = instrumentation.startActivitySync(Intent(app, KeyboardPreviewActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        val monitor = instrumentation.addMonitor(UserDictionaryActivity::class.java.name, null, false)
        var opened: UserDictionaryActivity? = null
        try {
            var clicked = false
            instrumentation.runOnMainSync {
                val matches = arrayListOf<View>()
                settings.window.decorView.findViewsWithText(matches, "用户词库管理", View.FIND_VIEWS_WITH_TEXT)
                clicked = matches.filterIsInstance<Button>().singleOrNull()?.performClick() == true
            }
            assertTrue("Dictionary button not found", clicked)
            val screen = checkNotNull(monitor.waitForActivityWithTimeout(10000) as? UserDictionaryActivity)
            opened = screen
            val deadline = SystemClock.elapsedRealtime() + 90000
            var loaded = false
            var protected = false
            while (!loaded && SystemClock.elapsedRealtime() < deadline) {
                instrumentation.runOnMainSync {
                    protected = (screen.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE) != 0
                    val matches = arrayListOf<View>()
                    screen.window.decorView.findViewsWithText(matches, "共 ", View.FIND_VIEWS_WITH_TEXT)
                    loaded = matches.filterIsInstance<TextView>().any { it.text.startsWith("共 ") && it.text.endsWith(" 条") }
                }
                if (!loaded) SystemClock.sleep(100)
            }
            assertTrue("Dictionary screen did not finish loading", loaded)
            assertTrue("Dictionary window is not protected", protected)
        } finally {
            instrumentation.removeMonitor(monitor)
            instrumentation.runOnMainSync {
                opened?.finish()
                settings.finish()
            }
        }
    }

    @Test fun restoreIsAtomicAndVisibleToBothSchemasWithoutTouchingPersonalPredictions() {
        keyboard = open()
        manager = open()
        val original = dictionary()
        val personal = object : ContextWrapper(app) {
            override fun getFilesDir() = File(app.cacheDir, "lexicon-test")
        }
        PersonalPredictionStore.flush(app)
        PersonalPredictionStore.reloadForTest(personal)
        try {
            PersonalPredictionStore.record(personal, "星", "河")
            val phrase = "码玛"
            dictionary { UserLexicon.empty().edit(null, "ma ma", phrase) }
            assertTrue(phrase in candidates())
            await<RimeState> { keyboard.selectSchema(InputModePrefs.FLYPY_SCHEMA, it) }
            assertTrue(phrase in candidates())
            allowed = false
            assertFalse(phrase in candidates())
            allowed = true
            val selected = candidates().indexOf(phrase)
            assertEquals(phrase, await<RimeState> { keyboard.select(selected, it) }.commit)
            val learned = dictionary()
            assertTrue(learned.visible.single { it.text == phrase }.commits > 1)
            val backup = ByteArrayOutputStream().also { learned.export(it) }.toByteArray()
            val invalid = UserLexicon.empty().edit(null, "zzzzz", "无效")
            assertTrue(runCatching { dictionary { invalid } }.exceptionOrNull() is IllegalArgumentException)
            assertTrue(dictionary().changesFrom(learned).isEmpty())
            assertTrue(phrase in candidates())
            dictionary { UserLexicon.empty() }
            assertFalse(phrase in candidates())
            assertTrue("河" in PersonalPredictionStore.candidates(personal, "星"))
            dictionary { UserLexicon.restore(backup.inputStream()) }
            PersonalPredictionStore.clear(personal)
            assertTrue(PersonalPredictionStore.candidates(personal, "星").isEmpty())
            assertTrue(phrase in candidates())
            val entry = dictionary().visible.first { it.text == phrase }
            dictionary { it.delete(entry) }
            assertFalse(phrase in candidates())
        } finally {
            PersonalPredictionStore.reloadForTest(app)
            try {
                dictionary { original }
            } finally {
                keyboard.close()
                manager.close()
            }
        }
    }
}

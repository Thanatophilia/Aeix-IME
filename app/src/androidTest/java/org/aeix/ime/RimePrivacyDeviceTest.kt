package org.aeix.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class RimePrivacyDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val normal = EditorInputPolicy.classify(InputType.TYPE_CLASS_TEXT, 0)
    private val restricted = listOf(
        EditorInputPolicy.classify(InputType.TYPE_CLASS_TEXT, EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING),
        EditorInputPolicy.classify(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, 0),
        EditorInputPolicy.classify(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD, 0)
    )
    private var policy = normal
    private lateinit var engine: RimeEngine

    private fun <Value> awaitResult(action: ((Result<Value>) -> Unit) -> Unit): Value {
        val done = CountDownLatch(1)
        var result: Result<Value>? = null
        action { result = it; done.countDown() }
        assertTrue("Rime operation timed out", done.await(90, TimeUnit.SECONDS))
        return result!!.getOrThrow()
    }

    private fun open(schema: String) {
        awaitResult<String> { ready ->
            instrumentation.runOnMainSync {
                engine = RimeEngine(instrumentation.targetContext, schema, { policy.allowsRimeUserDictionary }, ready)
            }
        }
    }

    private fun candidates(editor: EditorInputPolicy, code: String): List<String> {
        policy = editor
        awaitResult<RimeState> { engine.clear(it) }
        return code.map { letter -> awaitResult<RimeState> { engine.key(letter.code, it) } }.last().candidates
    }

    private fun train(editor: EditorInputPolicy, code: String, choice: String) {
        repeat(3) {
            val index = candidates(editor, code).indexOf(choice)
            assertTrue("Synthetic choice must be available", index >= 0)
            val state = awaitResult<RimeState> { engine.select(index, it) }
            assertTrue("Synthetic choice must commit", state.commit == choice)
        }
    }

    @Test fun userDictionaryIsIsolatedPerEditorAcrossSchemasAndSessions() {
        open(InputModePrefs.FULL_PINYIN_SCHEMA)
        try {
            for ((schema, codes) in listOf(
                InputModePrefs.FULL_PINYIN_SCHEMA to listOf("ku", "pu", "tu", "lu"),
                InputModePrefs.FLYPY_SCHEMA to listOf("mu", "fu", "du", "gu")
            )) {
                awaitResult<RimeState> { engine.selectSchema(schema, it) }
                val control = codes.first()
                val original = candidates(restricted.first(), control)
                val choice = original.drop(2).first { it.length == 1 }
                train(normal, control, choice)
                assertTrue("Ordinary selection must promote the control",
                    candidates(normal, control).first() == choice)
                val before = codes.drop(1).associateWith { candidates(normal, it) }
                restricted.forEachIndexed { index, editor ->
                    assertTrue("Private lookup must ignore learned ranking", candidates(editor, control) == original)
                    val code = codes[index + 1]
                    val target = before.getValue(code).drop(2).first { it.length == 1 }
                    train(editor, code, target)
                    assertTrue("Private selection must not change ranking", candidates(normal, code) == before.getValue(code))
                }
                engine.close()
                open(schema)
                assertTrue("Ordinary ranking must survive a new session", candidates(normal, control).first() == choice)
                for ((code, ranking) in before) {
                    assertTrue("Private selection must not persist", candidates(normal, code) == ranking)
                }
            }
        } finally {
            engine.close()
        }
    }
}

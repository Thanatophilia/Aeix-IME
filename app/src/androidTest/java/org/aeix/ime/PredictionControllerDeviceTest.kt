package org.aeix.ime

import android.text.InputType
import android.content.ContextWrapper
import android.os.SystemClock
import android.view.inputmethod.EditorInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.io.File

@RunWith(AndroidJUnit4::class)
class PredictionControllerDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val target = instrumentation.targetContext
    private lateinit var queryController: PredictionController

    @Test fun disabledModelStaysUnloadedAndLegacyLimitsCannotTruncateCandidates() {
        val isolated = object : ContextWrapper(target) {
            override fun getApplicationContext() = this
            override fun getFilesDir() = File(target.cacheDir, "prediction-controller-test")
            override fun getSharedPreferences(name: String, mode: Int) =
                target.getSharedPreferences("prediction-controller-test-$name", mode)
        }
        val idle = CountDownLatch(1)
        lateinit var controller: PredictionController
        var created = false
        PersonalPredictionStore.flush(target)
        PersonalPredictionStore.reloadForTest(isolated)
        try {
            for (position in 0 until MAX_PREDICTION_CANDIDATES) {
                PersonalPredictionStore.record(isolated, "我", "测" + ('一'.code + position).toChar())
            }
            PersonalPredictionStore.flush(isolated)
            instrumentation.runOnMainSync {
                PredictionPrefs.setEnabled(isolated, false)
                isolated.getSharedPreferences(PredictionPrefs.FILE, 0).edit()
                    .putInt("candidate_limit", 5).commit()
                PredictionPrefs.setActiveModelId(isolated, PredictionPrefs.BUILTIN_MODEL_ID)
                PredictionPrefs.setPersonalEnabled(isolated, true)
                controller = PredictionController(isolated, { true }, { true }, { controller.request() })
                created = true
                controller.recordCommitted("我")
                controller.load()
                controller.request()
                controller.whenIdle { idle.countDown() }
            }
            assertTrue(idle.await(20, TimeUnit.SECONDS))
            instrumentation.runOnMainSync {
                assertFalse(controller.isModelLoaded)
                assertTrue(controller.candidates.isEmpty())
                PredictionPrefs.setEnabled(isolated, true)
            }
            val expected = PersonalPredictionStore.candidates(isolated, "我")
            assertEquals(MAX_PREDICTION_CANDIDATES, expected.size)
            for (legacyLimit in listOf(5, 10, 20)) {
                instrumentation.runOnMainSync {
                    isolated.getSharedPreferences(PredictionPrefs.FILE, 0).edit()
                        .putInt("candidate_limit", legacyLimit).commit()
                }
                val deadline = SystemClock.elapsedRealtime() + 20000
                var complete = false
                while (!complete && SystemClock.elapsedRealtime() < deadline) {
                    instrumentation.runOnMainSync {
                        complete = controller.resultFor == "我"
                        if (complete) assertEquals(expected, controller.candidates)
                    }
                    if (!complete) SystemClock.sleep(20)
                }
                assertTrue("Legacy limit $legacyLimit must not truncate predictions", complete)
            }
            val disabled = CountDownLatch(1)
            instrumentation.runOnMainSync {
                PredictionPrefs.setEnabled(isolated, false)
                assertFalse(controller.isModelLoaded)
                assertTrue(controller.candidates.isEmpty())
                PredictionPrefs.setEnabled(isolated, true)
                PredictionPrefs.setEnabled(isolated, false)
                controller.whenIdle { disabled.countDown() }
            }
            assertTrue(disabled.await(20, TimeUnit.SECONDS))
            instrumentation.runOnMainSync {
                assertFalse(controller.isModelLoaded)
                assertTrue(controller.candidates.isEmpty())
            }
        } finally {
            PersonalPredictionStore.flush(isolated)
            instrumentation.runOnMainSync { if (created) controller.close() }
            PersonalPredictionStore.reloadForTest(target)
        }
    }

    @Test fun editorPolicyControlsPersonalWritesAndPreservesOfflineContext() {
        val enabled = PredictionPrefs.isEnabled(target)
        val personalEnabled = PredictionPrefs.isPersonalEnabled(target)
        val controllers = mutableListOf<PredictionController>()
        try {
            PersonalPredictionStore.clear(target)
            PredictionPrefs.setEnabled(target, true)
            PredictionPrefs.setPersonalEnabled(target, true)
            val normal = EditorInputPolicy.classify(InputType.TYPE_CLASS_TEXT, EditorInfo.IME_ACTION_DONE)
            val editors = listOf(
                EditorInputPolicy.classify(InputType.TYPE_CLASS_TEXT, EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING),
                EditorInputPolicy.classify(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, 0),
                EditorInputPolicy.classify(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD, 0),
                normal
            )
            for (policy in editors) {
                val idle = CountDownLatch(1)
                lateinit var controller: PredictionController
                instrumentation.runOnMainSync {
                    controller = PredictionController(target, { false }, { policy.supportsPersonalPredictions }, {})
                    controllers += controller
                    controller.recordCommitted("今天")
                    controller.recordCommitted("天气")
                    assertEquals("今天天气", controller.context)
                    controller.whenIdle { idle.countDown() }
                }
                assertTrue("Personal writes must finish", idle.await(10, TimeUnit.SECONDS))
                if (policy != normal) assertEquals(0, PersonalPredictionStore.stats(target).entries)
                else assertEquals(listOf("天气"), PersonalPredictionStore.candidates(target, "今天"))
                instrumentation.runOnMainSync { controller.close() }
            }
        } finally {
            instrumentation.runOnMainSync { controllers.forEach { it.close() } }
            PersonalPredictionStore.clear(target)
            PredictionPrefs.setEnabled(target, enabled)
            PredictionPrefs.setPersonalEnabled(target, personalEnabled)
        }
    }

    @Test fun replacingQueriesKeepsTheLastResultAndAllLearningWrites() {
        val isolated = object : ContextWrapper(target) {
            override fun getApplicationContext() = this
            override fun getFilesDir() = File(target.cacheDir, "prediction-query-burst")
            override fun getSharedPreferences(name: String, mode: Int) =
                target.getSharedPreferences("prediction-query-burst-$name", mode)
        }
        PersonalPredictionStore.flush(target)
        PersonalPredictionStore.clear(isolated)
        val loaded = CountDownLatch(1)
        val complete = CountDownLatch(1)
        val results = mutableListOf<String>()
        try {
            instrumentation.runOnMainSync {
                PredictionPrefs.setEnabled(isolated, true)
                PredictionPrefs.setPersonalEnabled(isolated, true)
                queryController = PredictionController(isolated, { true }, { true }, {
                    if (queryController.isModelLoaded) loaded.countDown()
                    if (queryController.resultFor.isNotEmpty()) {
                        results += queryController.resultFor
                        complete.countDown()
                    }
                })
                queryController.load()
            }
            assertTrue(loaded.await(30, TimeUnit.SECONDS))
            instrumentation.runOnMainSync {
                repeat(40) {
                    queryController.reset()
                    queryController.recordCommitted("今天")
                    queryController.request()
                    queryController.recordCommitted("天气")
                    queryController.request()
                }
                queryController.reset()
                queryController.recordCommitted("我")
                queryController.request()
            }
            assertTrue(complete.await(20, TimeUnit.SECONDS))
            instrumentation.runOnMainSync {
                assertEquals(listOf("我"), results)
                assertTrue(queryController.candidates.isNotEmpty())
            }
            assertTrue("天气" in PersonalPredictionStore.candidates(isolated, "今天"))
            PersonalPredictionStore.flush(isolated)
            val saved = File(isolated.filesDir, "prediction-personal/personal.json").readText()
            val counts = org.json.JSONObject(saved).getJSONObject("counts")
            assertEquals(40, counts.getJSONObject("2").getJSONObject("今天").getInt("天气"))
        } finally {
            instrumentation.runOnMainSync {
                if (::queryController.isInitialized) queryController.close()
            }
            PersonalPredictionStore.clear(isolated)
            PersonalPredictionStore.reloadForTest(target)
        }
    }

    @Test fun noLearningEditorQueriesOnlyTheOfflineModel() {
        val enabled = PredictionPrefs.isEnabled(target)
        val personalEnabled = PredictionPrefs.isPersonalEnabled(target)
        val modelId = PredictionPrefs.getActiveModelId(target)
        try {
            PersonalPredictionStore.clear(target)
            PredictionPrefs.setEnabled(target, true)
            PredictionPrefs.setPersonalEnabled(target, true)
            PredictionPrefs.setActiveModelId(target, PredictionPrefs.BUILTIN_MODEL_ID)
            val base = PredictionModelStore.openIndex(target).nextCandidates("今天")
            assertFalse(base.contains("龘龘"))
            PersonalPredictionStore.record(target, "今天", "龘龘")
            val result = CountDownLatch(1)
            val policy = EditorInputPolicy.classify(InputType.TYPE_CLASS_TEXT,
                EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING)
            instrumentation.runOnMainSync {
                queryController = PredictionController(target, { true }, { policy.supportsPersonalPredictions }, {
                    queryController.request()
                    if (queryController.resultFor == "今天") result.countDown()
                })
                queryController.recordCommitted("今天")
                queryController.load()
            }
            assertTrue("Offline predictions must arrive", result.await(20, TimeUnit.SECONDS))
            instrumentation.runOnMainSync {
                assertEquals(mergePredictionCandidates(emptyList(), base), queryController.candidates)
                queryController.close()
            }
        } finally {
            instrumentation.runOnMainSync { if (::queryController.isInitialized) queryController.close() }
            PersonalPredictionStore.clear(target)
            PredictionPrefs.setEnabled(target, enabled)
            PredictionPrefs.setPersonalEnabled(target, personalEnabled)
            PredictionPrefs.setActiveModelId(target, modelId)
        }
    }
}

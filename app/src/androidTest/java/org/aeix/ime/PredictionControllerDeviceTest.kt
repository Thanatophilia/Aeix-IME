package org.aeix.ime

import android.text.InputType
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

@RunWith(AndroidJUnit4::class)
class PredictionControllerDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val target = instrumentation.targetContext
    private lateinit var queryController: PredictionController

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

package org.aeix.ime

import android.content.ContextWrapper
import android.os.Build
import android.os.Debug
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.ceil
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PredictionExperienceDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val target = instrumentation.targetContext
    private val isolated = object : ContextWrapper(target) {
        override fun getApplicationContext() = this
        override fun getSharedPreferences(name: String, mode: Int) =
            target.getSharedPreferences("prediction-experience-test-$name", mode)
    }
    private var resultReady: CountDownLatch? = null
    private var modelReady: CountDownLatch? = null
    private var completedAt = 0L
    private lateinit var controller: PredictionController

    @Test fun compareDisabledPredictionModelsAndCandidateLimits() {
        assertTrue("Built-in model is required", PredictionPrefs.hasBuiltinIndex(isolated))
        val configurations = JSONArray()
        configurations.put(measure(false, PredictionPrefs.BUILTIN_MODEL_ID, MAX_PREDICTION_CANDIDATES))
        val models = listOfNotNull(PredictionModelStore.builtinModel(isolated)) +
            PredictionModelStore.installedModels(target)
        for (model in models) {
            for (limit in PredictionPrefs.CANDIDATE_LIMITS) {
                configurations.put(measure(true, model.id, limit))
            }
        }
        val report = JSONObject().apply {
            put("format", 1)
            put("app_version", target.packageManager.getPackageInfo(target.packageName, 0).versionName)
            put("device", Build.MODEL)
            put("sdk", Build.VERSION.SDK_INT)
            put("tasks", TASKS.size)
            put("configurations", configurations)
            put("scope", "Authored continuation tasks, not a held-out dialogue corpus. Controller response includes worker queue and main-thread delivery, not keyboard rendering. Sampled process PSS includes instrumentation and retained pages; model loading is not an OS cold-cache measurement. Estimated full-pinyin savings assume one tap for a top-five continuation. No ten-minute soak or physical-device measurement is included.")
        }
        File(target.getExternalFilesDir(null), "aeix-tests/prediction-experience.json").apply {
            parentFile?.mkdirs()
            writeText(report.toString(2))
        }
        assertEquals(1 + models.size * PredictionPrefs.CANDIDATE_LIMITS.size, configurations.length())
    }

    private fun measure(enabled: Boolean, modelId: String, limit: Int): JSONObject {
        val baselinePss = pssKb()
        var peakPss = baselinePss
        val ready = CountDownLatch(1)
        val began = SystemClock.elapsedRealtimeNanos()
        try {
            instrumentation.runOnMainSync {
                PredictionPrefs.setEnabled(isolated, enabled)
                PredictionPrefs.setPersonalEnabled(isolated, false)
                PredictionPrefs.setCandidateLimit(isolated, limit)
                PredictionPrefs.setActiveModelId(isolated, modelId)
                modelReady = if (enabled) ready else null
                controller = PredictionController(isolated, { true }, { false }, {
                    if (controller.isModelLoaded) modelReady?.countDown()
                    if (controller.resultFor == controller.context && controller.context.isNotEmpty()) {
                        completedAt = SystemClock.elapsedRealtimeNanos()
                        resultReady?.countDown()
                    }
                })
                controller.load()
                if (!enabled) controller.whenIdle { ready.countDown() }
            }
            assertTrue("Model did not finish loading", ready.await(30, TimeUnit.SECONDS))
            val loadNanos = SystemClock.elapsedRealtimeNanos() - began
            val loadedPss = pssKb()
            peakPss = maxOf(peakPss, loadedPss)
            instrumentation.runOnMainSync { assertEquals(enabled, controller.isModelLoaded) }
            val samples = JSONArray()
            var topFiveHits = 0
            var totalHits = 0
            var estimatedSavedKeys = 0
            val response = LongArray(TASKS.size * PASSES)
            for (pass in 0 until PASSES) {
                for ((position, task) in TASKS.withIndex()) {
                    val done = CountDownLatch(1)
                    var startedAt = 0L
                    instrumentation.runOnMainSync {
                        controller.reset()
                        controller.recordCommitted(task.context)
                        resultReady = done
                        startedAt = SystemClock.elapsedRealtimeNanos()
                        controller.request()
                        if (!enabled) {
                            assertTrue(controller.candidates.isEmpty())
                            assertFalse(controller.isModelLoaded)
                            completedAt = SystemClock.elapsedRealtimeNanos()
                            done.countDown()
                        }
                    }
                    assertTrue("Prediction request timed out", done.await(20, TimeUnit.SECONDS))
                    response[pass * TASKS.size + position] = completedAt - startedAt
                    if (pass == 0) {
                        instrumentation.runOnMainSync {
                            val candidates = controller.candidates
                            assertTrue(candidates.size <= limit)
                            val rank = candidates.indexOf(task.expected)
                            if (rank >= 0) totalHits++
                            if (rank in 0..4) {
                                topFiveHits++
                                estimatedSavedKeys += task.pinyin.length
                            }
                            samples.put(JSONObject().apply {
                                put("context", task.context)
                                put("expected", task.expected)
                                put("rank", if (rank < 0) JSONObject.NULL else rank + 1)
                                put("candidates", JSONArray(candidates))
                            })
                        }
                    }
                }
                peakPss = maxOf(peakPss, pssKb())
            }
            val model = if (enabled) PredictionModelStore.activeModel(isolated) else null
            val query = LongArray(TASKS.size * PASSES)
            if (model != null) {
                val index = PredictionModelStore.openIndex(isolated, model)
                for (pass in 0 until PASSES) {
                    for ((position, task) in TASKS.withIndex()) {
                        val expected = index.nextCandidates(task.context)
                        val started = SystemClock.elapsedRealtimeNanos()
                        val candidates = index.nextCandidates(task.context, limit)
                        query[pass * TASKS.size + position] = SystemClock.elapsedRealtimeNanos() - started
                        assertEquals(expected.take(limit), candidates)
                        assertTrue(index.nextCandidates(task.context, 0).isEmpty())
                        assertTrue(index.nextCandidates(task.context, -1).isEmpty())
                    }
                }
            }
            return JSONObject().apply {
                put("enabled", enabled)
                put("model_id", model?.id ?: JSONObject.NULL)
                put("model_bytes", model?.sizeBytes ?: 0L)
                put("candidate_limit", limit)
                put("controller_setup_ms", loadNanos / 1_000_000.0)
                put("model_load_ms", if (enabled) loadNanos / 1_000_000.0 else JSONObject.NULL)
                put("controller_response_us", timings(response))
                put("index_query_us", if (enabled) timings(query) else JSONObject.NULL)
                put("baseline_pss_kb", baselinePss)
                put("loaded_pss_kb", loadedPss)
                put("peak_pss_kb", peakPss)
                put("pss_change_kb", loadedPss - baselinePss)
                put("samples", samples)
                put("top5_hits", topFiveHits)
                put("all_candidate_hits", totalHits)
                put("estimated_full_pinyin_keys_saved", estimatedSavedKeys)
            }
        } finally {
            instrumentation.runOnMainSync {
                resultReady = null
                modelReady = null
                if (::controller.isInitialized) controller.close()
            }
        }
    }

    private fun pssKb(): Int = Debug.MemoryInfo().let { Debug.getMemoryInfo(it); it.totalPss }

    private fun timings(values: LongArray): JSONObject {
        val ordered = values.sortedArray()
        fun percentile(fraction: Double) = ordered[ceil(ordered.size * fraction).toInt() - 1] / 1000.0
        return JSONObject().apply {
            put("median", percentile(0.5))
            put("p95", percentile(0.95))
            put("max", ordered.last() / 1000.0)
            put("samples", ordered.size)
        }
    }

    private data class Task(val context: String, val expected: String, val pinyin: String)

    private companion object {
        const val PASSES = 5
        val TASKS = listOf(
            Task("今天", "天气", "tianqi"), Task("明天", "见", "jian"),
            Task("谢谢", "你", "ni"), Task("你好", "吗", "ma"),
            Task("我", "觉得", "juede"), Task("你", "知道", "zhidao"),
            Task("我们", "一起", "yiqi"), Task("天气", "不错", "bucuo"),
            Task("晚上", "好", "hao"), Task("早上", "好", "hao"),
            Task("可以", "吗", "ma"), Task("没", "关系", "guanxi"),
            Task("怎么", "办", "ban"), Task("什么", "时候", "shihou"),
            Task("吃饭", "了吗", "lema"), Task("下班", "了", "le"),
            Task("回家", "了", "le"), Task("但是", "我", "wo"),
            Task("因为", "我", "wo"), Task("如果", "你", "ni"),
            Task("真的", "吗", "ma"), Task("没有", "问题", "wenti"),
            Task("下次", "再见", "zaijian"), Task("有点", "累", "lei"),
            Task("这件", "事情", "shiqing"), Task("现在", "开始", "kaishi"),
            Task("最近", "怎么样", "zenmeyang"), Task("非常", "感谢", "ganxie"),
            Task("再", "见", "jian"), Task("好", "的", "de"),
            Task("需要", "帮助", "bangzhu"), Task("注意", "安全", "anquan")
        )
    }
}

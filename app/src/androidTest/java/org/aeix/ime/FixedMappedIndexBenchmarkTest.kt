package org.aeix.ime

import android.os.Debug
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.InputStreamReader
import kotlin.math.ceil

@RunWith(AndroidJUnit4::class)
class FixedMappedIndexBenchmarkTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test fun memoryMapAndQueryTheFixedUnicodeIndex() {
        val assets = instrumentation.context.assets
        val hasFixtures = "fixed-query-fixtures.json" in assets.list("prediction").orEmpty()
        if (InstrumentationRegistry.getArguments().getString("prediction_benchmark") == "true") {
            assertTrue("Fixed index test assets missing", hasFixtures)
        } else assumeTrue("Run with the fixed prediction index", hasFixtures)

        val json = JSONArray(InputStreamReader(
            assets.open("prediction/fixed-query-fixtures.json"), Charsets.UTF_8).use { it.readText() })
        val fixtures = ArrayList<Fixture>(json.length())
        for (i in 0 until json.length()) {
            val item = json.getJSONObject(i)
            val candidates = item.getJSONArray("candidates")
            fixtures.add(Fixture(item.getString("index"), item.getString("context"),
                List(candidates.length()) { candidates.getString(it) }))
        }
        assertEquals(8192, fixtures.size)
        assertEquals(4096, fixtures.count { it.index == "bigram" })
        assertEquals(4096, fixtures.count { it.index == "trigram" })

        val runtime = Runtime.getRuntime()
        fun javaBytes() = runtime.totalMemory() - runtime.freeMemory()
        val baselinePss = pssKb()
        val baselineHeap = javaBytes()
        val start = SystemClock.elapsedRealtimeNanos()
        val index = CharacterPredictionIndex.openForTest(
            assets, "merged-bigram-top5.aixp", "merged-trigram-top5.aixp")
        val mappingMs = (SystemClock.elapsedRealtimeNanos() - start) / 1_000_000.0
        val mappedPss = pssKb()
        val mappedHeap = javaBytes()
        assertEquals(8801, index.bigramContextCount)
        assertEquals(1281660, index.trigramContextCount)

        val mismatch = ArrayList<String>()
        for (fixture in fixtures) {
            val actual = index.nextCharacters(fixture.context)
            if (actual != fixture.candidates && mismatch.size < 4) {
                mismatch.add(fixture.index + "/" + fixture.context + ":" +
                    fixture.candidates + "!=" + actual)
            }
        }
        assertTrue("Binary conversion changed model candidates: " + mismatch, mismatch.isEmpty())
        assertEquals(listOf("们", "的", "是", "不", "爱"), index.nextCharacters("我"))
        assertEquals(listOf("吗", "好", "嘢", "运", "售"), index.nextCharacters("你好"))
        assertEquals(index.nextCharacters("我"), index.nextCharacters("𠀀我"))
        assertTrue(index.nextCharacters("我!").isEmpty())
        assertTrue(index.nextCharacters("").isEmpty())

        val first = LongArray(fixtures.size)
        val warm = LongArray(fixtures.size)
        for (pass in listOf(first, warm)) for (i in pass.indices) {
            val context = fixtures[i].context
            val queryStart = SystemClock.elapsedRealtimeNanos()
            val candidates = index.nextCharacters(context)
            pass[i] = SystemClock.elapsedRealtimeNanos() - queryStart
            assertTrue(candidates.isNotEmpty())
        }
        val queriedPss = pssKb()
        val queriedHeap = javaBytes()
        val metadata = JSONObject(InputStreamReader(
            assets.open("prediction/FIXED-INDEX-REPORT.json"), Charsets.UTF_8).use { it.readText() })
        val report = JSONObject().apply {
            put("format", "AIXPRED1 production reader; read-only mmap binary search")
            put("device", android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL)
            put("sdk", android.os.Build.VERSION.SDK_INT)
            put("abi", android.os.Build.SUPPORTED_ABIS.joinToString())
            put("contexts", index.bigramContextCount + index.trigramContextCount)
            put("index_bytes", index.mappedBytes)
            put("mapping_ms", mappingMs)
            put("pss_baseline_kb", baselinePss)
            put("pss_after_map_kb", mappedPss)
            put("pss_after_queries_kb", queriedPss)
            put("pss_delta_after_map_kb", (mappedPss - baselinePss).coerceAtLeast(0))
            put("pss_delta_after_queries_kb", (queriedPss - baselinePss).coerceAtLeast(0))
            put("java_baseline_bytes", baselineHeap)
            put("java_after_map_bytes", mappedHeap)
            put("java_after_queries_bytes", queriedHeap)
            put("random_queries_per_pass", fixtures.size)
            put("first_pass", timings(first))
            put("warm_pass", timings(warm))
            put("model_source_report", metadata)
            put("limits", "Android 35 x86_64 emulator; debug instrumentation and test heap included in PSS. Queries span both full files. No cold boot or realme GT Neo6 claim.")
        }
        val output = File(instrumentation.targetContext.getExternalFilesDir(null),
            "aeix-tests/prediction-fixed-binary-benchmark.json")
        output.parentFile?.mkdirs()
        output.writeText(report.toString(2))
    }

    private fun pssKb() = Debug.MemoryInfo().let { Debug.getMemoryInfo(it); it.totalPss.toLong() }

    private fun timings(values: LongArray): JSONObject {
        val sorted = values.sortedArray()
        fun value(percent: Double) = sorted[ceil(sorted.lastIndex * percent).toInt()] / 1000.0
        return JSONObject().apply {
            put("median_us", value(0.5))
            put("p95_us", value(0.95))
            put("max_us", sorted.last() / 1000.0)
        }
    }

    private data class Fixture(val index: String, val context: String, val candidates: List<String>)
}

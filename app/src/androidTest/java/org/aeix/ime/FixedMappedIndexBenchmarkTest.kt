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
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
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
        val queries = HashMap<String, MutableList<Fixture>>()
        for (i in 0 until json.length()) {
            val item = json.getJSONObject(i)
            val candidates = item.getJSONArray("candidates")
            queries.getOrPut(item.getString("index")) { ArrayList() }.add(
                Fixture(item.getString("context"), List(candidates.length()) { candidates.getString(it) }))
        }
        assertEquals(4096, queries["bigram"]?.size)
        assertEquals(4096, queries["trigram"]?.size)

        val runtime = Runtime.getRuntime()
        fun javaBytes() = runtime.totalMemory() - runtime.freeMemory()
        val baselinePss = pssKb()
        val baselineHeap = javaBytes()
        val start = SystemClock.elapsedRealtimeNanos()
        val bigram = mapAsset("merged-bigram-top5.aixp")
        val trigram = mapAsset("merged-trigram-top5.aixp")
        val mappingMs = (SystemClock.elapsedRealtimeNanos() - start) / 1_000_000.0
        val mappedPss = pssKb()
        val mappedHeap = javaBytes()
        assertEquals(8801, bigram.contextCount)
        assertEquals(1281660, trigram.contextCount)

        val mismatch = ArrayList<String>()
        for ((name, index) in listOf("bigram" to bigram, "trigram" to trigram)) {
            for (fixture in queries.getValue(name)) {
                val actual = index.lookup(fixture.context)
                if (actual != fixture.candidates && mismatch.size < 4) {
                    mismatch.add(name + "/" + fixture.context + ":" + fixture.candidates + "!=" + actual)
                }
            }
        }
        assertTrue("Binary conversion changed model candidates: " + mismatch, mismatch.isEmpty())

        val work = queries.flatMap { (kind, values) ->
            val index = if (kind == "bigram") bigram else trigram
            values.map { index to it.context }
        }
        val first = LongArray(work.size)
        val warm = LongArray(work.size)
        for (pass in listOf(first, warm)) for (i in pass.indices) {
            val (index, key) = work[i]
            val queryStart = SystemClock.elapsedRealtimeNanos()
            assertTrue(index.lookup(key).isNotEmpty())
            pass[i] = SystemClock.elapsedRealtimeNanos() - queryStart
        }
        val queriedPss = pssKb()
        val queriedHeap = javaBytes()
        val metadata = JSONObject(InputStreamReader(
            assets.open("prediction/FIXED-INDEX-REPORT.json"), Charsets.UTF_8).use { it.readText() })
        val report = JSONObject().apply {
            put("format", "AIXPRED1, mmap read-only binary search")
            put("device", android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL)
            put("sdk", android.os.Build.VERSION.SDK_INT)
            put("abi", android.os.Build.SUPPORTED_ABIS.joinToString())
            put("contexts", bigram.contextCount + trigram.contextCount)
            put("index_bytes", metadata.getLong("total_bytes"))
            put("mapping_ms", mappingMs)
            put("pss_baseline_kb", baselinePss)
            put("pss_after_map_kb", mappedPss)
            put("pss_after_queries_kb", queriedPss)
            put("pss_delta_after_map_kb", (mappedPss - baselinePss).coerceAtLeast(0))
            put("pss_delta_after_queries_kb", (queriedPss - baselinePss).coerceAtLeast(0))
            put("java_baseline_bytes", baselineHeap)
            put("java_after_map_bytes", mappedHeap)
            put("java_after_queries_bytes", queriedHeap)
            put("random_queries_per_pass", work.size)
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

    private fun mapAsset(name: String): MappedIndex {
        val asset = instrumentation.context.assets.openFd("prediction/" + name)
        val buffer = asset.use { descriptor ->
            java.io.FileInputStream(descriptor.fileDescriptor).channel.use { channel ->
                channel.map(FileChannel.MapMode.READ_ONLY, descriptor.startOffset, descriptor.length)
            }
        }
        return MappedIndex(buffer)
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

    private data class Fixture(val context: String, val candidates: List<String>)

    private class MappedIndex(private val bytes: ByteBuffer) {
        val contextCount: Int
        private val contextLength: Int
        private val scalarCount: Int
        private val recordSize: Int
        private val recordsOffset: Int

        init {
            bytes.order(ByteOrder.BIG_ENDIAN)
            val magic = ByteArray(8) { bytes.get(it) }
            check(magic.contentEquals("AIXPRED1".toByteArray(Charsets.US_ASCII)))
            check((bytes.get(8).toInt() and 0xff) == 1)
            contextLength = bytes.get(9).toInt() and 0xff
            val idWidth = bytes.get(10).toInt() and 0xff
            val maxCandidates = bytes.get(11).toInt() and 0xff
            scalarCount = bytes.getInt(12)
            contextCount = bytes.getInt(16)
            check(contextLength in 1..2 && idWidth == 2 && maxCandidates == 5 && scalarCount in 1..65535)
            recordSize = contextLength * 2 + 1 + maxCandidates * 2
            recordsOffset = 20 + scalarCount * 3
            check(recordsOffset.toLong() + contextCount.toLong() * recordSize == bytes.limit().toLong())
        }

        fun lookup(context: String): List<String> {
            val points = context.codePoints().toArray()
            if (points.size != contextLength) return emptyList()
            val ids = IntArray(contextLength) { scalarId(points[it]) }
            if (ids.any { it == 0 }) return emptyList()
            var low = 0
            var high = contextCount
            while (low < high) {
                val middle = (low + high) ushr 1
                val start = recordsOffset + middle * recordSize
                var compare = 0
                for (i in ids.indices) {
                    val found = bytes.getShort(start + i * 2).toInt() and 0xffff
                    compare = found.compareTo(ids[i])
                    if (compare != 0) break
                }
                if (compare < 0) low = middle + 1
                else if (compare > 0) high = middle
                else {
                    val count = bytes.get(start + contextLength * 2).toInt() and 0xff
                    check(count in 1..5)
                    return List(count) { i ->
                        val id = bytes.getShort(start + contextLength * 2 + 1 + i * 2).toInt() and 0xffff
                        String(Character.toChars(scalar(id)))
                    }
                }
            }
            return emptyList()
        }

        private fun scalarId(codepoint: Int): Int {
            var low = 0
            var high = scalarCount
            while (low < high) {
                val middle = (low + high) ushr 1
                val found = scalar(middle + 1)
                if (found < codepoint) low = middle + 1
                else if (found > codepoint) high = middle
                else return middle + 1
            }
            return 0
        }

        private fun scalar(id: Int): Int {
            check(id in 1..scalarCount)
            val offset = 20 + (id - 1) * 3
            return ((bytes.get(offset).toInt() and 0xff) shl 16) or
                ((bytes.get(offset + 1).toInt() and 0xff) shl 8) or
                (bytes.get(offset + 2).toInt() and 0xff)
        }
    }
}

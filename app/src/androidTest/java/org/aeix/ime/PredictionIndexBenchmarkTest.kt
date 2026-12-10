package org.aeix.ime

import android.database.sqlite.SQLiteDatabase
import android.os.Debug
import android.os.SystemClock
import android.util.JsonReader
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.InputStreamReader
import java.util.Random
import java.util.zip.GZIPInputStream
import kotlin.math.ceil

/** Optional research input in the test APK; the application APK contains no prediction model. */
@RunWith(AndroidJUnit4::class)
class PredictionIndexBenchmarkTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test fun streamCompressedIndexesIntoSqliteAndMeasureLookup() {
        val assets = instrumentation.context.assets
        val names = listOf("merged-bigram-top5.json.bin", "merged-trigram-top5.json.bin")
        val available = names.all { it in assets.list("prediction").orEmpty() }
        val required = InstrumentationRegistry.getArguments().getString("prediction_benchmark") == "true"
        if (required) {
            assertTrue(
                "Pinned model assets are absent; root=${assets.list("").orEmpty().toList()}, " +
                    "prediction=${assets.list("prediction").orEmpty().toList()}",
                available
            )
        } else {
            assumeTrue("Run the optional Wikimedia benchmark with its pinned evaluation artifact", available)
        }
        val context = instrumentation.targetContext
        val databaseFile = context.getDatabasePath("prediction-benchmark.db")
        SQLiteDatabase.deleteDatabase(databaseFile)
        databaseFile.parentFile?.mkdirs()
        val runtime = Runtime.getRuntime()
        fun javaBytes() = runtime.totalMemory() - runtime.freeMemory()
        val baselinePss = pssKb()
        val baselineJava = javaBytes()
        var peakPss = baselinePss
        var peakJava = baselineJava
        var rows = 0
        val sampledContexts = ArrayList<String>()
        val random = Random(239)
        val start = SystemClock.elapsedRealtimeNanos()
        SQLiteDatabase.openOrCreateDatabase(databaseFile, null).use { database ->
            // Disposable benchmark database. Production installation would use an atomic rename.
            database.rawQuery("PRAGMA journal_mode=OFF", null).use { it.moveToFirst() }
            database.execSQL("PRAGMA synchronous=OFF")
            database.execSQL("CREATE TABLE prediction (context TEXT NOT NULL PRIMARY KEY, candidates TEXT NOT NULL) WITHOUT ROWID")
            database.beginTransaction()
            try {
                database.compileStatement("INSERT INTO prediction(context, candidates) VALUES (?, ?)").use { insert ->
                    for (name in names) {
                        assets.open("prediction/$name").use { raw ->
                            GZIPInputStream(raw.buffered()).use { zipped ->
                                JsonReader(InputStreamReader(zipped, Charsets.UTF_8).buffered()).use { reader ->
                                    reader.beginObject()
                                    while (reader.hasNext()) {
                                        val key = reader.nextName()
                                        val candidates = ArrayList<String>(5)
                                        reader.beginArray()
                                        while (reader.hasNext()) candidates.add(reader.nextString())
                                        reader.endArray()
                                        insert.clearBindings()
                                        insert.bindString(1, key)
                                        insert.bindString(2, candidates.joinToString(SEPARATOR))
                                        insert.executeInsert()
                                        rows++
                                        // Reservoir sampling covers the entire index, rather than eight hot keys.
                                        if (sampledContexts.size < QUERY_COUNT) sampledContexts.add(key)
                                        else random.nextInt(rows).let { if (it < QUERY_COUNT) sampledContexts[it] = key }
                                        if (rows % 20_000 == 0) {
                                            peakPss = maxOf(peakPss, pssKb())
                                            peakJava = maxOf(peakJava, javaBytes())
                                        }
                                    }
                                    reader.endObject()
                                }
                            }
                        }
                    }
                }
                database.setTransactionSuccessful()
            } finally { database.endTransaction() }
        }
        val buildMs = (SystemClock.elapsedRealtimeNanos() - start) / 1_000_000.0
        peakPss = maxOf(peakPss, pssKb())
        peakJava = maxOf(peakJava, javaBytes())
        val afterBuildPss = pssKb()
        val openStart = SystemClock.elapsedRealtimeNanos()
        val database = SQLiteDatabase.openDatabase(databaseFile.path, null, SQLiteDatabase.OPEN_READONLY)
        val openMs = (SystemClock.elapsedRealtimeNanos() - openStart) / 1_000_000.0
        val fixtures = if ("fixed-query-fixtures.json" in assets.list("prediction").orEmpty()) {
            JSONArray(assets.open("prediction/fixed-query-fixtures.json").bufferedReader().use { it.readText() })
        } else null
        if (fixtures != null) {
            sampledContexts.clear()
            for (index in 0 until fixtures.length()) sampledContexts.add(fixtures.getJSONObject(index).getString("context"))
        }
        val firstPass = LongArray(sampledContexts.size)
        val warmPass = LongArray(sampledContexts.size)
        val misses = LongArray(sampledContexts.size)
        var afterQueriesPss = 0L
        try {
            // Exact data round trips, including order; not just timing empty lookups.
            assertEquals(listOf("们", "的", "是", "不", "爱"), query(database, "我"))
            assertEquals(listOf("吗", "好", "嘢", "运", "售"), query(database, "你好"))
            assertTrue(query(database, "no-such-context").isEmpty())
            // Match the evaluated policy: use the last two Han characters, then one on a miss.
            assertEquals(query(database, "我"), lookup(database, "𠀀我"))
            assertEquals(query(database, "你好"), lookup(database, "我你好"))
            assertTrue(lookup(database, "我!").isEmpty())
            assertTrue(lookup(database, "").isEmpty())
            for (pass in listOf(firstPass, warmPass)) {
                for (index in pass.indices) {
                    val started = SystemClock.elapsedRealtimeNanos()
                    val result = lookup(database, sampledContexts[index])
                    pass[index] = SystemClock.elapsedRealtimeNanos() - started
                    assertTrue("Missing reservoir-sampled context", result.isNotEmpty())
                }
            }
            for (index in misses.indices) {
                val started = SystemClock.elapsedRealtimeNanos()
                val result = query(database, "missing-$index")
                misses[index] = SystemClock.elapsedRealtimeNanos() - started
                assertTrue(result.isEmpty())
            }
            afterQueriesPss = pssKb()
            if (fixtures != null) {
                for (index in 0 until fixtures.length()) {
                    val fixture = fixtures.getJSONObject(index)
                    val candidates = fixture.getJSONArray("candidates")
                    val expected = List(candidates.length()) { candidates.getString(it) }
                    assertEquals(expected, query(database, fixture.getString("context")))
                }
            }
        } finally { database.close() }
        val report = JSONObject().apply {
            put("format", "SQLite WITHOUT ROWID, streamed from gzipped JSON")
            put("contexts", rows)
            put("sqlite_bytes", databaseFile.length())
            put("initial_build_ms", buildMs)
            put("reopen_ms", openMs)
            put("pss_baseline_kb", baselinePss)
            put("pss_after_build_kb", afterBuildPss)
            put("pss_after_queries_kb", afterQueriesPss)
            put("pss_peak_sampled_kb", peakPss)
            put("pss_peak_delta_kb", (peakPss - baselinePss).coerceAtLeast(0))
            put("java_baseline_bytes", baselineJava)
            put("java_peak_sampled_bytes", peakJava)
            put("queries_per_pass", sampledContexts.size)
            put("first_pass", timings(firstPass))
            put("warm_pass", timings(warmPass))
            put("missing_key", timings(misses))
            put("model", android.os.Build.MODEL)
            put("sdk", android.os.Build.VERSION.SDK_INT)
            put("abi", android.os.Build.SUPPORTED_ABIS.joinToString())
            put("memory_sample_interval_rows", 20_000)
            put("limits", "Emulator, debug instrumentation, sampled process PSS includes test overhead; first pass is not an OS cold-cache measurement. Not UI latency or realme GT Neo6 measurements.")
        }
        val output = File(context.getExternalFilesDir(null), "aeix-tests/prediction-index-benchmark.json")
        output.parentFile?.mkdirs()
        output.writeText(report.toString(2))
        assertEquals(1_290_461, rows)
        assertTrue(databaseFile.length() > 0)
    }

    private fun lookup(database: SQLiteDatabase, text: String): List<String> {
        val points = text.codePoints().toArray()
        if (points.isEmpty() || !isHan(points.last())) return emptyList()
        val last = String(Character.toChars(points.last()))
        if (points.size >= 2 && isHan(points[points.lastIndex - 1])) {
            val pair = String(Character.toChars(points[points.lastIndex - 1])) + last
            query(database, pair).takeIf { it.isNotEmpty() }?.let { return it }
        }
        return query(database, last)
    }

    private fun isHan(code: Int) = code in 0x3400..0x9fff || code in 0x20000..0x2fa1f

    private fun query(database: SQLiteDatabase, context: String): List<String> =
        database.rawQuery("SELECT candidates FROM prediction WHERE context = ?", arrayOf(context)).use {
            if (it.moveToFirst()) it.getString(0).split(SEPARATOR) else emptyList()
        }

    private fun pssKb(): Long = Debug.MemoryInfo().let { Debug.getMemoryInfo(it); it.totalPss.toLong() }

    private fun timings(values: LongArray): JSONObject {
        val sorted = values.sortedArray()
        fun percentile(fraction: Double) = sorted[ceil(sorted.lastIndex * fraction).toInt()] / 1_000.0
        return JSONObject().apply {
            put("median_us", percentile(0.5))
            put("p95_us", percentile(0.95))
            put("max_us", sorted.last() / 1_000.0)
        }
    }

    private companion object {
        const val SEPARATOR = "\u001f"
        const val QUERY_COUNT = 4096
    }
}

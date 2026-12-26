package org.aeix.ime

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class PinyinQualityDeviceTest {
    @Test fun comparePinnedBaselineAndCurrentSchemasWithoutLearning() {
        assumeTrue("Quality evaluation runs in its own instrumentation process",
            InstrumentationRegistry.getArguments().getString("pinyin_quality") == "true")
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val assets = instrumentation.context.assets
        val dataset = JSONObject(assets.open("pinyin/cases.json").bufferedReader().use { it.readText() })
        val cases = dataset.getJSONArray("cases")
        assertEquals(200, cases.length())
        val root = File(context.filesDir, "pinyin-quality").apply { mkdirs() }
        val shared = File(root, "shared").apply { mkdirs() }
        val user = File(root, "user").apply { mkdirs() }
        for (name in context.assets.list("rime").orEmpty()) {
            context.assets.open("rime/$name").use { input -> File(shared, name).outputStream().use { input.copyTo(it) } }
        }
        val baseline = assets.open("pinyin/baseline.schema.yaml").bufferedReader().use { it.readText() }
            .replace("schema_id: aeix_pinyin", "schema_id: aeix_pinyin_baseline")
            .replace("dictionary: pinyin_simp", "dictionary: pinyin_simp\n  prism: aeix_pinyin_baseline")
        File(shared, "aeix_pinyin_baseline.schema.yaml").writeText(baseline)
        File(shared, "default.yaml").writeText("config_version: 'quality-1'\nschema_list:\n  - schema: aeix_pinyin_baseline\n  - schema: aeix_pinyin\n  - schema: aeix_flypy\n")
        val session = NativeRime.open(shared.absolutePath, user.absolutePath, "aeix_pinyin_baseline")
        val records = JSONArray()
        try {
            for (schema in listOf("aeix_pinyin_baseline", "aeix_pinyin", "aeix_flypy")) {
                NativeRime.selectSchema(session, schema)
                NativeRime.setUserDictionary(session, false)
                for (index in 0 until cases.length()) {
                    val sample = cases.getJSONObject(index)
                    NativeRime.clear(session)
                    val input = sample.getString(if (schema == "aeix_flypy") "flypy" else "full")
                    val started = android.os.SystemClock.elapsedRealtimeNanos()
                    var unconsumed = 0
                    for (letter in input) {
                        if (!RimeState.parse(NativeRime.key(session, letter.code)).consumed) unconsumed++
                    }
                    val candidates = RimeCandidateBatch.parse(NativeRime.candidateBatch(session, 0, 9))
                        .candidates.map { it.text.replace(" ", "") }
                    val elapsed = (android.os.SystemClock.elapsedRealtimeNanos() - started) / 1_000_000.0
                    val expected = sample.getString("expected")
                    val firstCommit = RimeState.parse(NativeRime.finish(session, true)).commit.replace(" ", "")
                    val literal = sample.getString("literal")
                    val rank = candidates.indexOf(expected).let { if (it < 0) 0 else it + 1 }
                    records.put(JSONObject().put("id", sample.getString("id")).put("schema", schema)
                        .put("category", sample.getString("category")).put("split", sample.getString("split"))
                        .put("input", input).put("expected", expected).put("candidates", JSONArray(candidates))
                        .put("rank", rank).put("unconsumed_keys", unconsumed).put("elapsed_ms", elapsed)
                        .put("first_commit", firstCommit).put("literal_suffix", literal)
                        .put("mixed_output_matches", literal.isNotEmpty() && firstCommit + literal == expected + literal))
                }
            }
        } finally { NativeRime.close(session) }
        val report = JSONObject().put("format", 1).put("librime", NativeRime.version())
            .put("dataset_sha256", dataset.getString("source_sha256")).put("user_learning", false)
            .put("records", records)
        val output = File(context.getExternalFilesDir(null), "aeix-tests/pinyin-quality.json")
        output.parentFile!!.mkdirs()
        output.writeText(report.toString(2))
        val before = mutableMapOf<String, JSONObject>()
        val after = mutableMapOf<String, JSONObject>()
        for (index in 0 until records.length()) {
            val record = records.getJSONObject(index)
            if (record.getString("schema") == "aeix_pinyin_baseline") before[record.getString("id")] = record
            if (record.getString("schema") == "aeix_pinyin") after[record.getString("id")] = record
        }
        val regressions = mutableListOf<String>()
        var typoImprovements = 0
        for ((id, old) in before) {
            val current = after.getValue(id)
            if (old.getString("split") != "development") continue
            val previousRank = old.getInt("rank")
            val rank = current.getInt("rank")
            if (old.getString("category") == "typo") {
                if (rank > 0 && (previousRank == 0 || rank < previousRank)) typoImprovements++
            } else if (previousRank in 1..3 && rank !in 1..3) regressions.add(id)
        }
        assertEquals("Clean development cases lost a top-three candidate; see pinyin-quality.json", emptyList<String>(), regressions)
        assertTrue("The missing upstream spelling rules must improve a development typo case", typoImprovements > 0)
    }
}

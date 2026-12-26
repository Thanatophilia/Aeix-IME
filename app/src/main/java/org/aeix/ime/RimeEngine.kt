package org.aeix.ime

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.io.File
import java.util.concurrent.Executors

internal object NativeRime {
    init { System.loadLibrary("aeix_rime") }
    @JvmStatic external fun open(shared: String, user: String, schema: String): Long
    @JvmStatic external fun selectSchema(session: Long, schema: String): Array<String>
    @JvmStatic external fun setUserDictionary(session: Long, allowed: Boolean)
    @JvmStatic external fun key(session: Long, key: Int): Array<String>
    @JvmStatic external fun select(session: Long, index: Int): Array<String>
    @JvmStatic external fun selectCandidate(session: Long, index: Int): Array<String>
    @JvmStatic external fun candidateBatch(session: Long, offset: Int, limit: Int): Array<String>
    @JvmStatic external fun pinyinChoices(session: Long): Array<String>
    @JvmStatic external fun selectPinyinChoice(session: Long, input: String, syllable: Int, start: Int, end: Int): Array<String>
    @JvmStatic external fun clear(session: Long): Array<String>
    @JvmStatic external fun finish(session: Long, convert: Boolean): Array<String>
    @JvmStatic external fun close(session: Long)
    @JvmStatic external fun version(): String
}

internal data class RimeState(
    val consumed: Boolean,
    val commit: String,
    val input: String,
    val preedit: String,
    val page: Int,
    val lastPage: Boolean,
    val candidates: List<String>,
    val displayInput: String
) {
    companion object {
        fun parse(values: Array<String>): RimeState {
            check(values.size >= 6) { "Invalid Rime state" }
            return RimeState(values[0] == "1", values[1], values[2], values[3],
                values[4].toInt(), values[5] == "1", values.drop(6), values[2])
        }
    }
}

internal data class RimeCandidate(val text: String, val comment: String = "")

internal data class RimePinyinChoice(
    val syllable: Int,
    val text: String,
    val start: Int,
    val end: Int,
    val selected: Boolean
) {
    companion object {
        fun parse(values: Array<String>): List<RimePinyinChoice> = values.mapNotNull { record ->
            val fields = record.split('\t')
            if (fields.size != 5) return@mapNotNull null
            val syllable = fields[0].toIntOrNull() ?: return@mapNotNull null
            val start = fields[2].toIntOrNull() ?: return@mapNotNull null
            val end = fields[3].toIntOrNull() ?: return@mapNotNull null
            if (syllable < 0 || fields[1].isEmpty() || start < 0 || end <= start || fields[4] !in setOf("0", "1"))
                return@mapNotNull null
            RimePinyinChoice(syllable, fields[1], start, end, fields[4] == "1")
        }.distinctBy { Triple(it.syllable, it.start, it.end) }
    }
}

internal data class RimeCandidateBatch(val candidates: List<RimeCandidate>, val hasMore: Boolean) {
    companion object {
        fun parse(values: Array<String>): RimeCandidateBatch {
            check(values.isNotEmpty() && (values.size - 1) % 2 == 0) { "Invalid candidate batch" }
            return RimeCandidateBatch(values.drop(1).chunked(2).map { RimeCandidate(it[0], it[1]) }, values[0] == "1")
        }
    }
}

/** All librime calls and initial dictionary deployment run on one worker. */
internal class RimeEngine(
    context: Context,
    private val schema: String = InputModePrefs.getSchema(context),
    private val userDictionaryAllowed: () -> Boolean = { false },
    onReady: (Result<String>) -> Unit
) {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private var session = 0L // worker only
    private var currentSchema = schema // worker only
    private var appliedUserDictionary: Boolean? = null
    @Volatile private var closed = false

    init {
        worker.execute {
            val result = runCatching {
                val shared = File(app.filesDir, "rime/shared-v1").apply { mkdirs() }
                val user = File(app.filesDir, "rime/user").apply { mkdirs() }
                val marker = File(shared, ".installed")
                if (!marker.exists()) {
                    for (name in app.assets.list("rime").orEmpty()) {
                        app.assets.open("rime/$name").use { input ->
                            File(shared, name).outputStream().use { output -> input.copyTo(output) }
                        }
                    }
                    marker.writeText("aeix-rime-assets-2")
                } else if (marker.readText() != "aeix-rime-assets-2") {
                    // Existing installs already have the large dictionary. Refresh only the
                    // schema index and the new Xiaohe schema when upgrading this asset set.
                    for (name in listOf("default.yaml", "aeix_flypy.schema.yaml")) {
                        app.assets.open("rime/$name").use { input ->
                            File(shared, name).outputStream().use { output -> input.copyTo(output) }
                        }
                    }
                    marker.writeText("aeix-rime-assets-2")
                }
                session = NativeRime.open(shared.absolutePath, user.absolutePath, schema)
                NativeRime.version()
            }
            main.post { if (!closed) onReady(result) }
        }
    }

    fun key(key: Int, callback: (Result<RimeState>) -> Unit) = submit(callback) { NativeRime.key(session, key) }
    fun selectSchema(schema: String, callback: (Result<RimeState>) -> Unit) =
        submit(callback) {
            appliedUserDictionary = null
            NativeRime.selectSchema(session, schema).also { currentSchema = schema }
        }
    fun select(index: Int, callback: (Result<RimeState>) -> Unit) = submit(callback) { NativeRime.select(session, index) }
    fun selectCandidate(index: Int, callback: (Result<RimeState>) -> Unit) =
        submit(callback) { NativeRime.selectCandidate(session, index) }
    fun selectPinyinChoice(input: String, choice: RimePinyinChoice, callback: (Result<RimeState>) -> Unit) =
        submit(callback) { NativeRime.selectPinyinChoice(session, input, choice.syllable, choice.start, choice.end) }
    fun clear(callback: (Result<RimeState>) -> Unit) = submit(callback) { NativeRime.clear(session) }
    fun finish(convert: Boolean, callback: (Result<RimeState>) -> Unit) = submit(callback) { NativeRime.finish(session, convert) }

    fun pinyinChoices(callback: (Result<List<RimePinyinChoice>>) -> Unit) {
        worker.execute {
            if (closed) return@execute
            val result = runCatching {
                check(session != 0L) { "Rime is not ready" }
                val choices = RimePinyinChoice.parse(NativeRime.pinyinChoices(session))
                choices
            }
            main.post { if (!closed) callback(result) }
        }
    }

    fun candidateBatch(offset: Int, limit: Int, callback: (Result<RimeCandidateBatch>) -> Unit) {
        worker.execute {
            if (closed) return@execute
            val result = runCatching {
                check(session != 0L) { "Rime is not ready" }
                RimeCandidateBatch.parse(NativeRime.candidateBatch(session, offset, limit))
            }
            main.post { if (!closed) callback(result) }
        }
    }

    private fun submit(callback: (Result<RimeState>) -> Unit, operation: () -> Array<String>) {
        val allowed = userDictionaryAllowed()
        worker.execute {
            if (closed) return@execute
            val result = runCatching {
                check(session != 0L) { "Rime is not ready" }
                if (appliedUserDictionary != allowed) {
                    NativeRime.setUserDictionary(session, allowed)
                    appliedUserDictionary = allowed
                }
                val state = RimeState.parse(operation())
                if (currentSchema == InputModePrefs.FLYPY_SCHEMA) {
                    state.copy(commit = state.commit.replace(" ", ""),
                        displayInput = state.preedit.replace(" ", "").replace("'", ""))
                } else state.copy(displayInput = state.input.replace("'", ""))
            }
            main.post { if (!closed) callback(result) }
        }
    }

    fun close() {
        closed = true
        worker.execute { if (session != 0L) { runCatching { NativeRime.close(session) }; session = 0L } }
    }

    companion object {
        private val worker = Executors.newSingleThreadExecutor { task -> Thread(task, "Aeix-Rime") }
        const val BACKSPACE = 0xff08
        const val ENTER = 0xff0d
        const val PAGE_UP = 0xff55
        const val PAGE_DOWN = 0xff56
    }
}

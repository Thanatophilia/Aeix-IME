package org.aeix.ime

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.io.File
import java.util.concurrent.Executors

internal object NativeRime {
    init { System.loadLibrary("aeix_rime") }
    @JvmStatic external fun open(shared: String, user: String, schema: String): Long
    @JvmStatic external fun selectSchema(session: Long, schema: String): Array<String>
    @JvmStatic external fun setUserDictionary(session: Long, allowed: Boolean)
    @JvmStatic external fun readDictionary(session: Long): ByteArray
    @JvmStatic external fun writeDictionary(session: Long, tick: Long, changes: ByteArray)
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
    private val shortcuts = ShortcutStore(app.filesDir)
    private var shortcut: String? = null
    private var shortcutCommit: String? = null
    private var session = 0L // worker only
    private var currentSchema = schema // worker only
    private var appliedUserDictionary: Boolean? = null
    @Volatile private var closed = false

    init {
        worker.execute {
            val result = runCatching {
                val shared = File(app.filesDir, "rime/shared-v1").apply { mkdirs() }
                val user = File(app.filesDir, "rime/user").apply { mkdirs() }
                RimeAssets.install(shared, app.assets.list("rime").orEmpty().toList()) { app.assets.open("rime/$it") }
                session = NativeRime.open(shared.absolutePath, user.absolutePath, schema)
                NativeRime.version()
            }
            main.post { if (!closed) onReady(result) }
        }
    }

    private fun commitShortcut(): Array<String> {
        shortcutCommit = checkNotNull(shortcut)
        return NativeRime.clear(session)
    }

    fun key(key: Int, callback: (Result<RimeState>) -> Unit) = timedKey(key, null, callback)

    fun timedKey(key: Int, timing: InputTimingObserver?, callback: (Result<RimeState>) -> Unit) = submit(callback, timing) {
        if (key == ' '.code && shortcut != null) commitShortcut() else NativeRime.key(session, key)
    }
    fun selectSchema(schema: String, callback: (Result<RimeState>) -> Unit) =
        submit(callback) {
            appliedUserDictionary = null
            NativeRime.selectSchema(session, schema).also { currentSchema = schema }
        }
    fun select(index: Int, callback: (Result<RimeState>) -> Unit) = submit(callback) {
        when {
            shortcut == null -> NativeRime.select(session, index)
            index == 0 -> commitShortcut()
            else -> NativeRime.select(session, index - 1)
        }
    }
    fun selectCandidate(index: Int, callback: (Result<RimeState>) -> Unit) =
        submit(callback) {
            when {
                shortcut == null -> NativeRime.selectCandidate(session, index)
                index == 0 -> commitShortcut()
                else -> NativeRime.selectCandidate(session, index - 1)
            }
        }
    fun selectPinyinChoice(input: String, choice: RimePinyinChoice, callback: (Result<RimeState>) -> Unit) =
        submit(callback) { NativeRime.selectPinyinChoice(session, input, choice.syllable, choice.start, choice.end) }
    fun clear(callback: (Result<RimeState>) -> Unit) = submit(callback) { NativeRime.clear(session) }
    fun finish(convert: Boolean, callback: (Result<RimeState>) -> Unit) = submit(callback) {
        if (convert && shortcut != null) commitShortcut() else NativeRime.finish(session, convert)
    }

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
        val allowed = userDictionaryAllowed()
        worker.execute {
            if (closed) return@execute
            val result = runCatching {
                check(session != 0L) { "Rime is not ready" }
                val prefix = shortcut.takeIf { allowed }
                val start = if (prefix == null) offset else (offset - 1).coerceAtLeast(0)
                val batch = RimeCandidateBatch.parse(NativeRime.candidateBatch(session, start, limit))
                if (prefix == null || offset != 0) batch else {
                    val combined = listOf(RimeCandidate(prefix, "短语")) + batch.candidates
                    RimeCandidateBatch(combined.take(limit), batch.hasMore || combined.size > limit)
                }
            }
            main.post { if (!closed) callback(result) }
        }
    }

    private fun submit(callback: (Result<RimeState>) -> Unit, timing: InputTimingObserver? = null,
                       operation: () -> Array<String>) {
        val allowed = userDictionaryAllowed()
        val queued = if (timing != null) SystemClock.elapsedRealtimeNanos() else 0L
        worker.execute {
            if (closed) return@execute
            val started = if (timing != null) SystemClock.elapsedRealtimeNanos() else 0L
            val result = runCatching {
                check(session != 0L) { "Rime is not ready" }
                if (appliedUserDictionary != allowed) {
                    shortcut = null
                    NativeRime.setUserDictionary(session, allowed)
                    appliedUserDictionary = allowed
                }
                shortcutCommit = null
                val state = RimeState.parse(operation())
                val formatted = if (currentSchema == InputModePrefs.FLYPY_SCHEMA) {
                    state.copy(commit = state.commit.replace(" ", ""),
                        displayInput = state.preedit.replace(" ", "").replace("'", ""))
                } else state.copy(displayInput = state.input.replace("'", ""))
                val match = if (allowed && state.page == 0 && state.input.isNotEmpty()) {
                    runCatching { shortcuts.lookup(state.input) }.getOrNull()
                } else null
                shortcut = match
                formatted.copy(commit = shortcutCommit ?: formatted.commit,
                    candidates = if (match == null) formatted.candidates else listOf(match) + formatted.candidates)
            }
            val finished = if (timing != null) SystemClock.elapsedRealtimeNanos() else 0L
            main.post {
                if (closed) return@post
                timing?.engine(started - queued, finished - started, SystemClock.elapsedRealtimeNanos() - finished)
                callback(result)
            }
        }
    }

    fun dictionary(update: (UserLexicon) -> UserLexicon = { it }, callback: (Result<UserLexicon>) -> Unit) {
        worker.execute {
            if (closed) return@execute
            val result = runCatching {
                check(session != 0L)
                val current = UserLexicon.parse(NativeRime.readDictionary(session))
                val next = update(current)
                if (next !== current) {
                    NativeRime.writeDictionary(session, next.tick, next.changesFrom(current))
                }
                next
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

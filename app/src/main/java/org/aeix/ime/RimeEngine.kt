package org.aeix.ime

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.io.File
import java.util.concurrent.Executors

internal object NativeRime {
    init { System.loadLibrary("aeix_rime") }
    @JvmStatic external fun open(shared: String, user: String): Long
    @JvmStatic external fun key(session: Long, key: Int): Array<String>
    @JvmStatic external fun replaceInput(session: Long, input: String): Array<String>
    @JvmStatic external fun select(session: Long, index: Int): Array<String>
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
    val candidates: List<String>
) {
    companion object {
        fun parse(values: Array<String>): RimeState {
            check(values.size >= 6) { "Invalid Rime state" }
            return RimeState(values[0] == "1", values[1], values[2], values[3],
                values[4].toInt(), values[5] == "1", values.drop(6))
        }
    }
}

/** All librime calls and initial dictionary deployment run on one worker. */
internal class RimeEngine(context: Context, onReady: (Result<String>) -> Unit) {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private var session = 0L // worker only
    @Volatile private var pinyinSyllables: Set<String> = emptySet()
    @Volatile private var closed = false

    init {
        worker.execute {
            val result = runCatching {
                pinyinSyllables = app.assets.open("pinyin-syllables.txt").bufferedReader().useLines { lines ->
                    lines.map(String::trim).filter { it.isNotEmpty() }.toSet()
                }
                val shared = File(app.filesDir, "rime/shared-v1").apply { mkdirs() }
                val user = File(app.filesDir, "rime/user").apply { mkdirs() }
                val marker = File(shared, ".installed")
                if (!marker.exists()) {
                    for (name in app.assets.list("rime").orEmpty()) {
                        app.assets.open("rime/$name").use { input ->
                            File(shared, name).outputStream().use { output -> input.copyTo(output) }
                        }
                    }
                    marker.writeText("aeix-pinyin-1")
                }
                session = NativeRime.open(shared.absolutePath, user.absolutePath)
                NativeRime.version()
            }
            main.post { if (!closed) onReady(result) }
        }
    }

    fun key(key: Int, callback: (Result<RimeState>) -> Unit) = submit(callback) { NativeRime.key(session, key) }
    fun replaceInput(input: String, callback: (Result<RimeState>) -> Unit) =
        submit(callback) { NativeRime.replaceInput(session, input) }
    fun select(index: Int, callback: (Result<RimeState>) -> Unit) = submit(callback) { NativeRime.select(session, index) }
    fun clear(callback: (Result<RimeState>) -> Unit) = submit(callback) { NativeRime.clear(session) }
    fun finish(convert: Boolean, callback: (Result<RimeState>) -> Unit) = submit(callback) { NativeRime.finish(session, convert) }

    fun pinyinSegmentations(state: RimeState?): List<PinyinSegmentation> = state?.let {
        PinyinSegmentationChoices.build(it.input, it.preedit, pinyinSyllables)
    }.orEmpty()

    private fun submit(callback: (Result<RimeState>) -> Unit, operation: () -> Array<String>) {
        worker.execute {
            if (closed) return@execute
            val result = runCatching { check(session != 0L) { "Rime is not ready" }; RimeState.parse(operation()) }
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

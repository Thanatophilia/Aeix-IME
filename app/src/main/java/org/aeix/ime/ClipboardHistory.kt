package org.aeix.ime

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.Executors

/** One repository for the IME and settings; all disk operations use the same serial queue. */
internal class ClipboardHistory private constructor(context: Context) {
    private val app = context.applicationContext
    private val store = ClipboardHistoryStore(app)
    private val model = SessionClipboard()
    private val worker = Executors.newSingleThreadExecutor { task -> Thread(task, "Aeix-Clipboard") }
    private val main = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArraySet<() -> Unit>()
    private val preferences = app.getSharedPreferences(ClipboardPrefs.FILE, Context.MODE_PRIVATE)
    @Volatile private var snapshot: List<ClipboardEntry> = emptyList()
    @Volatile var storageError: String? = null
        private set
    private var loadedSuccessfully = false
    private val preferenceListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == ClipboardPrefs.MAX_ENTRIES_KEY) mutate { setMaxEntries(ClipboardPrefs.maxEntries(app)) }
    }

    init {
        worker.execute {
            runCatching {
                model.replace(store.load(), ClipboardPrefs.maxEntries(app))
                loadedSuccessfully = true
            }.onFailure { recordFailure(it) }
            publish()
        }
        preferences.registerOnSharedPreferenceChangeListener(preferenceListener)
    }

    fun entries(): List<ClipboardEntry> = snapshot
    fun addListener(listener: () -> Unit) { listeners.add(listener) }
    fun removeListener(listener: () -> Unit) { listeners.remove(listener) }
    fun add(text: String, timestamp: Long = System.currentTimeMillis()) = mutate { add(text, timestamp) }
    fun pin(text: String) = mutate { pin(text) }
    fun delete(text: String) = mutate { delete(text) }
    fun clear() = mutate { clear() }

    private fun mutate(change: SessionClipboard.() -> Unit) {
        worker.execute {
            model.change()
            persist()
            publish()
        }
    }

    private fun persist() {
        // A damaged file must not be silently replaced by an empty startup snapshot.
        if (!loadedSuccessfully) return
        runCatching { store.save(model.entries()); storageError = null }.onFailure { recordFailure(it) }
    }

    private fun publish() {
        snapshot = model.entries()
        main.post { listeners.forEach { it() } }
    }

    private fun recordFailure(error: Throwable) {
        storageError = "无法保存或读取本地剪贴板"
        Log.e("Aeix-Clipboard", "Clipboard storage failed: " + error.javaClass.simpleName)
    }

    fun exportTo(uri: Uri, onResult: (Result<Int>) -> Unit) {
        worker.execute {
            val result = runCatching {
                val entries = model.entries()
                val encoded = ClipboardHistoryCodec.encode(entries)
                val stream = app.contentResolver.openOutputStream(uri, "wt") ?: error("无法写入所选文件")
                stream.bufferedWriter(Charsets.UTF_8).use { it.write(encoded) }
                entries.size
            }
            main.post { onResult(result) }
        }
    }

    fun importFrom(uri: Uri, onResult: (Result<Int>) -> Unit) {
        worker.execute {
            val result = runCatching {
                val stream = app.contentResolver.openInputStream(uri) ?: error("无法读取所选文件")
                val bytes = stream.use { input ->
                    val output = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        require(output.size().toLong() + count <= ClipboardHistoryStore.MAX_IMPORT_BYTES) { "剪贴板数据文件过大" }
                        output.write(buffer, 0, count)
                    }
                    output.toByteArray()
                }
                val imported = ClipboardHistoryCodec.decode(bytes.toString(Charsets.UTF_8))
                val merged = SessionClipboard().apply {
                    replace(model.entries(), ClipboardPrefs.maxEntries(app))
                    merge(imported)
                }
                // Commit to disk first. Failed parsing or writing leaves the current history intact.
                store.save(merged.entries())
                model.replace(merged.entries(), ClipboardPrefs.maxEntries(app))
                loadedSuccessfully = true
                storageError = null
                publish()
                model.entries().size
            }
            main.post { onResult(result) }
        }
    }

    internal fun whenIdle(callback: () -> Unit) { worker.execute { main.post(callback) } }

    companion object {
        @Volatile private var instance: ClipboardHistory? = null
        fun get(context: Context): ClipboardHistory = instance ?: synchronized(this) {
            instance ?: ClipboardHistory(context).also { instance = it }
        }
    }
}

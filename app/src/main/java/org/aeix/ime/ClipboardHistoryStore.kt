package org.aeix.ime

import android.content.Context
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

internal object ClipboardPrefs {
    const val FILE = "clipboard-history-settings"
    const val MAX_ENTRIES_KEY = "max_entries"
    const val AUTO_SAVE_KEY = "auto_save_copied_text"
    const val QUICK_PASTE_KEY = "quick_paste"
    const val SENSITIVE_MODE_KEY = "sensitive_clip_mode"
    const val LAST_SAVED_CLIP_KEY = "last_saved_clip"
    const val DISMISSED_CLIP_KEY = "dismissed_clip"
    val maxEntryOptions = listOf(20, 50, 100, 200)
    const val DEFAULT_MAX_ENTRIES = SessionClipboard.DEFAULT_MAX_ENTRIES

    fun maxEntries(context: Context): Int = normalizeMaxEntries(
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .getInt(MAX_ENTRIES_KEY, SessionClipboard.DEFAULT_MAX_ENTRIES)
    )

    fun setMaxEntries(context: Context, value: Int) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putInt(MAX_ENTRIES_KEY, normalizeMaxEntries(value)).apply()
    }

    fun autoSaveEnabled(context: Context): Boolean = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        .getBoolean(AUTO_SAVE_KEY, true)

    fun setAutoSaveEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putBoolean(AUTO_SAVE_KEY, enabled).apply()
    }

    fun quickPasteEnabled(context: Context): Boolean = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        .getBoolean(QUICK_PASTE_KEY, true)

    fun setQuickPasteEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putBoolean(QUICK_PASTE_KEY, enabled).apply()
    }

    fun sensitiveMode(context: Context): SensitiveClipMode = SensitiveClipMode.fromPreference(
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(SENSITIVE_MODE_KEY, null)
    )

    fun setSensitiveMode(context: Context, mode: SensitiveClipMode) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString(SENSITIVE_MODE_KEY, mode.name).apply()
    }

    fun normalizeMaxEntries(value: Int): Int = maxEntryOptions.firstOrNull { it == value }
        ?: SessionClipboard.DEFAULT_MAX_ENTRIES
}

internal class ClipboardHistoryStore(context: Context) {
    private val file = AtomicFile(File(context.filesDir, FILE_NAME))

    fun load(): List<ClipboardEntry> {
        val input = try { file.openRead() } catch (error: java.io.FileNotFoundException) {
            if (file.baseFile.exists()) throw error else return emptyList()
        }
        val bytes = input.use { stream ->
            val output = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val count = stream.read(buffer)
                if (count < 0) break
                require(output.size().toLong() + count <= MAX_IMPORT_BYTES) { "剪贴板数据文件过大" }
                output.write(buffer, 0, count)
            }
            output.toByteArray()
        }
        return ClipboardHistoryCodec.decode(bytes.toString(Charsets.UTF_8))
    }

    fun save(entries: List<ClipboardEntry>) {
        val stream = file.startWrite()
        try {
            stream.write(ClipboardHistoryCodec.encode(entries).toByteArray(Charsets.UTF_8))
            stream.fd.sync()
            file.finishWrite(stream)
        } catch (error: Throwable) {
            file.failWrite(stream)
            throw error
        }
    }

    companion object {
        const val FILE_NAME = "clipboard-history.json"
        const val MAX_IMPORT_BYTES = 32 * 1024 * 1024
    }
}

internal object ClipboardHistoryCodec {
    private const val FORMAT = "aeix-clipboard-history"
    private const val VERSION = 1

    fun encode(entries: List<ClipboardEntry>): String = JSONObject().apply {
        put("format", FORMAT)
        put("version", VERSION)
        put("entries", JSONArray().apply {
            entries.take(SessionClipboard.MAX_IMPORT_ENTRIES).forEach { entry ->
                put(JSONObject().apply {
                    put("text", entry.text)
                    put("pinned", entry.pinned)
                    put("copied_at", entry.copiedAtMillis)
                })
            }
        })
    }.toString(2)

    fun decode(contents: String): List<ClipboardEntry> {
        require(contents.toByteArray(Charsets.UTF_8).size <= ClipboardHistoryStore.MAX_IMPORT_BYTES) {
            "剪贴板数据文件过大"
        }
        val root = JSONObject(contents)
        require(root.optString("format") == FORMAT && root.optInt("version") == VERSION) {
            "不支持此剪贴板数据格式"
        }
        val source = root.optJSONArray("entries") ?: error("剪贴板数据缺少条目")
        require(source.length() <= SessionClipboard.MAX_IMPORT_ENTRIES) { "剪贴板条目过多" }
        val unique = LinkedHashMap<String, ClipboardEntry>()
        for (index in 0 until source.length()) {
            val item = source.optJSONObject(index) ?: error("剪贴板条目格式有误")
            val text = item.opt("text") as? String ?: error("剪贴板条目缺少文本")
            if (text.isBlank() || text.length > SessionClipboard.MAX_TEXT_LENGTH) continue
            val entry = ClipboardEntry(
                text = text,
                pinned = item.optBoolean("pinned", false),
                copiedAtMillis = item.optLong("copied_at", 0L).coerceAtLeast(0L)
            )
            val existing = unique[text]
            unique[text] = if (existing == null) entry else existing.copy(
                pinned = existing.pinned || entry.pinned,
                copiedAtMillis = maxOf(existing.copiedAtMillis, entry.copiedAtMillis)
            )
        }
        return unique.values.sortedByDescending { it.copiedAtMillis }
    }
}

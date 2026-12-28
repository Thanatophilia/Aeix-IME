package org.aeix.ime

import android.content.Context
import org.json.JSONObject
import java.io.File

internal data class PersonalPredictionStats(
    val contexts: Int,
    val entries: Int,
    val tokens: Int
)

/**
 * On-device personal prediction counts. Nothing leaves app-private storage; password and other
 * non-prediction editors never call record. Cleared by the model manager screen.
 */
internal object PersonalPredictionStore {
    private const val FILE_FORMAT = 1
    private const val DIRECTORY = "prediction-personal"
    private const val FILE_NAME = "personal.json"
    private const val MAX_CONTEXT_LENGTH = 4
    private const val MAX_TOKEN_CHARS = 4
    private const val MAX_CANDIDATES = 49
    private const val MAX_ENTRIES = 30_000
    private const val SAVE_DEBOUNCE_MS = 3_000L

    private data class Record(val length: Int, val context: String, val token: String, val count: Int)

    private var counts: Array<MutableMap<String, MutableMap<String, Int>>> = newMaps()
    private var entryCount = 0
    private var loaded = false
    private var dirty = false
    private var lastSavedAt = 0L

    private fun newMaps(): Array<MutableMap<String, MutableMap<String, Int>>> =
        Array(MAX_CONTEXT_LENGTH + 1) { HashMap() }

    private fun isBasicHan(character: Char): Boolean = character in '\u3400'..'\u9fff'

    private fun resetMaps() {
        counts = newMaps()
        entryCount = 0
    }

    private fun storeFile(context: Context): File = File(File(context.filesDir, DIRECTORY), FILE_NAME)

    private fun ensureLoaded(context: Context) {
        if (loaded) return
        resetMaps()
        val file = storeFile(context)
        if (file.isFile) {
            runCatching {
                val root = JSONObject(file.readText(Charsets.UTF_8))
                if (root.optInt("format", -1) != FILE_FORMAT) return@runCatching
                val sections = root.optJSONObject("counts") ?: return@runCatching
                for (length in 1..MAX_CONTEXT_LENGTH) {
                    val section = sections.optJSONObject(length.toString()) ?: continue
                    val table = counts[length]
                    val contextKeys = section.keys()
                    while (contextKeys.hasNext()) {
                        val context = contextKeys.next()
                        if (context.length != length || !context.all { isBasicHan(it) }) continue
                        val tokensObject = section.optJSONObject(context) ?: continue
                        val tokens = HashMap<String, Int>()
                        val tokenKeys = tokensObject.keys()
                        while (tokenKeys.hasNext()) {
                            val token = tokenKeys.next()
                            val count = tokensObject.optInt(token, 0)
                            if (count <= 0 || token.isEmpty() || token.length > MAX_TOKEN_CHARS ||
                                !token.all { isBasicHan(it) }) continue
                            tokens[token] = count
                        }
                        if (tokens.isNotEmpty()) table[context] = tokens
                        entryCount += tokens.size
                    }
                }
            }.onFailure {
                resetMaps()
            }
        }
        loaded = true
    }

    @Synchronized
    fun record(context: Context, previousContext: String, committed: CharSequence) {
        ensureLoaded(context)
        val baseContext = PredictionContext.append("", previousContext)
            .filter { isBasicHan(it) }
            .takeLast(MAX_CONTEXT_LENGTH)
        var runningContext = baseContext
        val text = committed.toString()
        var changed = false
        val run = StringBuilder()

        fun flushRun() {
            if (run.length == 0) return
            val token = run.toString()
            if (token.length in 1..MAX_TOKEN_CHARS) {
                for (length in 1..minOf(MAX_CONTEXT_LENGTH, runningContext.length)) {
                    val contextKey = runningContext.takeLast(length)
                    val tokens = counts[length].getOrPut(contextKey) { HashMap() }
                    val old = tokens[token]
                    if (old == null) entryCount++
                    tokens[token] = (old ?: 0) + 1
                    changed = true
                }
            }
            runningContext = PredictionContext.append(runningContext, token)
            run.setLength(0)
        }

        for (character in text) {
            if (isBasicHan(character)) {
                run.append(character)
            } else {
                flushRun()
                runningContext = ""
            }
        }
        flushRun()
        if (!changed) return
        dirty = true
        pruneIfNeeded()
        val now = System.currentTimeMillis()
        if (now - lastSavedAt >= SAVE_DEBOUNCE_MS) {
            saveLocked(context)
        }
    }

    @Synchronized
    fun candidates(context: Context, predictionContext: String, limit: Int = MAX_CANDIDATES): List<String> {
        if (limit <= 0 || predictionContext.isEmpty()) return emptyList()
        ensureLoaded(context)
        val contextText = PredictionContext.append("", predictionContext)
            .filter { isBasicHan(it) }
            .takeLast(MAX_CONTEXT_LENGTH)
        if (contextText.isEmpty()) return emptyList()
        for (length in minOf(MAX_CONTEXT_LENGTH, contextText.length) downTo 1) {
            val tokens = counts[length][contextText.takeLast(length)] ?: continue
            if (tokens.isNotEmpty()) {
                return tokens.entries
                    .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
                    .take(limit)
                    .map { it.key }
            }
        }
        return emptyList()
    }

    @Synchronized
    fun stats(context: Context): PersonalPredictionStats {
        ensureLoaded(context)
        var contexts = 0
        var entries = 0
        val tokens = HashSet<String>()
        for (length in 1..MAX_CONTEXT_LENGTH) {
            for ((_, tokenCounts) in counts[length]) {
                if (tokenCounts.isEmpty()) continue
                contexts++
                entries += tokenCounts.size
                tokens.addAll(tokenCounts.keys)
            }
        }
        return PersonalPredictionStats(contexts, entries, tokens.size)
    }

    @Synchronized
    fun flush(context: Context) {
        ensureLoaded(context)
        if (dirty) saveLocked(context)
    }

    @Synchronized
    fun clear(context: Context) {
        val file = storeFile(context)
        val temporary = File(file.parentFile, "$FILE_NAME.tmp")
        check(!temporary.exists() || temporary.delete())
        check(!file.exists() || file.delete())
        resetMaps()
        loaded = true
        dirty = false
        lastSavedAt = 0L
    }

    @Synchronized
    internal fun reloadForTest(context: Context) {
        resetMaps()
        loaded = false
        dirty = false
        ensureLoaded(context)
    }

    private fun pruneIfNeeded() {
        if (entryCount <= MAX_ENTRIES) return
        val records = ArrayList<Record>(entryCount)
        for (length in 1..MAX_CONTEXT_LENGTH) {
            for ((contextKey, tokens) in counts[length]) {
                for ((token, count) in tokens) records.add(Record(length, contextKey, token, count))
            }
        }
        records.sortWith(compareByDescending<Record> { it.count }.thenBy { it.context }.thenBy { it.token })
        val kept = records.take(MAX_ENTRIES)
        resetMaps()
        entryCount = kept.size
        for (record in kept) {
            counts[record.length].getOrPut(record.context) { HashMap() }[record.token] = record.count
        }
    }

    private fun saveLocked(context: Context) {
        val root = JSONObject()
        root.put("format", FILE_FORMAT)
        val sections = JSONObject()
        for (length in 1..MAX_CONTEXT_LENGTH) {
            val table = counts[length]
            if (table.isEmpty()) continue
            val section = JSONObject()
            for (contextKey in table.keys.sorted()) {
                val tokens = table.getValue(contextKey)
                if (tokens.isEmpty()) continue
                val tokensObject = JSONObject()
                for (token in tokens.keys.sorted()) tokensObject.put(token, tokens.getValue(token))
                section.put(contextKey, tokensObject)
            }
            if (section.length() > 0) sections.put(length.toString(), section)
        }
        root.put("counts", sections)
        val directory = File(context.filesDir, DIRECTORY).apply { mkdirs() }
        val file = File(directory, FILE_NAME)
        val temp = File(directory, "$FILE_NAME.tmp")
        val payload = root.toString()
        temp.writeText(payload, Charsets.UTF_8)
        if (file.exists()) file.delete()
        if (!temp.renameTo(file)) {
            file.writeText(payload, Charsets.UTF_8)
            temp.delete()
        }
        dirty = false
        lastSavedAt = System.currentTimeMillis()
    }
}

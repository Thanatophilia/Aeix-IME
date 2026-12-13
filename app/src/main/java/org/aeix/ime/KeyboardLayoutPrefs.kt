package org.aeix.ime

import android.content.Context
import android.content.res.Configuration
import org.json.JSONArray
import org.json.JSONObject

/** Portrait and landscape layouts are saved independently in the existing keyboard settings. */
internal object KeyboardLayoutPrefs {
    const val FILE = "keyboard-layout"
    const val PORTRAIT_KEY = "custom_layout_portrait"
    const val LANDSCAPE_KEY = "custom_layout_landscape"
    const val CONTENT_KEY = "custom_key_contents"

    private fun migrateKeyId(id: String): String {
        if (id.startsWith("numeric:TEXT:") || id.startsWith("phone:TEXT:")) {
            val label = id.substringAfter(":TEXT:")
            if (label.length == 1 && label[0].isDigit()) return "number:TEXT:$label"
            return id
        }
        var legacyGroup: Int? = null
        val label = when {
            id.startsWith("symbols:TEXT:") -> id.removePrefix("symbols:TEXT:")
            id.startsWith("symbols-more:TEXT:") -> id.removePrefix("symbols-more:TEXT:")
            else -> {
                val match = Regex("""^symbols:(\d+):TEXT:(.+)$""").matchEntire(id) ?: return id
                legacyGroup = match.groupValues[1].toIntOrNull()
                match.groupValues[2]
            }
        }
        val legacyToCurrent = listOf(0, 1, 2, 3, 6)
        val mappedGroup = legacyGroup?.let { legacyToCurrent.getOrNull(it) }
        val group = mappedGroup?.takeIf { label in KeyboardLayout.symbolGroups[it] }
            ?: KeyboardLayout.symbolGroups.indexOfFirst { label in it }.takeIf { it >= 0 } ?: 2
        return "symbols:$group:TEXT:$label"
    }

    fun loadContents(context: Context): Map<String, KeyContent> {
        val encoded = context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(CONTENT_KEY, null)
            ?: return emptyMap()
        return runCatching {
            val json = JSONObject(encoded)
            val allowed = (KeyboardLayout.cells(1f, 1f, KeyboardPage.LETTERS) +
                KeyboardLayout.cells(1f, 1f, KeyboardPage.NUMERIC) +
                KeyboardLayout.symbolGroups.indices.flatMap { category ->
                    KeyboardLayout.cells(1f, 1f, KeyboardPage.SYMBOLS, symbolCategory = category)
                })
                .filter { it.key.action == KeyAction.TEXT }.map { it.key.id }.toSet()
            buildMap {
                val keys = json.keys()
                while (keys.hasNext()) {
                    val id = keys.next()
                    val migratedId = migrateKeyId(id)
                    if (migratedId !in allowed) continue
                    val value = json.optJSONObject(id) ?: continue
                    val label = if (value.has("text")) value.getString("text") else null
                    val hint = if (value.has("hint")) value.getString("hint") else null
                    val options = value.optJSONArray("longPressOptions")?.let { values ->
                        if (values.length() > LongPressCharacters.MAX_OPTIONS) null else {
                            val parsed = (0 until values.length()).mapNotNull { index ->
                                values.optString(index).takeIf { it.isNotBlank() }
                            }
                            parsed.takeIf { parsed.size == values.length() &&
                                parsed.all { it.length <= LongPressCharacters.MAX_OPTION_LENGTH } }
                        }
                    }
                    if (label != null && (label.isBlank() || label.length > 32)) continue
                    if (hint != null && hint.length > 32) continue
                    put(migratedId, KeyContent(label, hint, options))
                }
            }
        }.getOrDefault(emptyMap())
    }

    fun saveContents(context: Context, contents: Map<String, KeyContent>) {
        val json = JSONObject()
        contents.forEach { (id, content) ->
            json.put(id, JSONObject().apply {
                content.text?.let { put("text", it) }
                content.hint?.let { put("hint", it) }
                content.longPressOptions?.let { put("longPressOptions", JSONArray(it)) }
            })
        }
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString(CONTENT_KEY, json.toString()).apply()
    }

    fun resetContents(context: Context) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().remove(CONTENT_KEY).apply()
    }

    fun isLandscape(context: Context): Boolean =
        context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    fun current(context: Context): Map<String, KeyPlacement> = load(context, isLandscape(context))

    fun load(context: Context, landscape: Boolean): Map<String, KeyPlacement> {
        val key = if (landscape) LANDSCAPE_KEY else PORTRAIT_KEY
        val encoded = context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(key, null)
            ?: return emptyMap()
        return runCatching {
            val json = JSONObject(encoded)
            buildMap {
                val keys = json.keys()
                while (keys.hasNext()) {
                    val id = keys.next()
                    val bounds = json.optJSONArray(id) ?: continue
                    if (bounds.length() != 4) continue
                    // Old symbol-row positions used a different keyboard geometry. Keep the
                    // shared letter/bottom-row positions and let new symbol cells use defaults.
                    val placement = KeyPlacement(
                        bounds.getDouble(0).toFloat(), bounds.getDouble(1).toFloat(),
                        bounds.getDouble(2).toFloat(), bounds.getDouble(3).toFloat()
                    )
                    // Subtracting snapped Float coordinates can produce .04999995
                    // for a .05-wide key. The renderer clamps that tiny rounding error.
                    if (placement.x >= 0f && placement.y >= 0f && placement.width >= .0499f &&
                        placement.height >= .1249f && placement.x + placement.width <= 1.001f &&
                        placement.y + placement.height <= 1.001f) {
                        val migratedIds = when (id) {
                            "LANGUAGE:🌐" -> listOf(id, "SYMBOLS:NUMERIC")
                            "SYMBOLS:?123" -> listOf(id, "SYMBOLS:BACK")
                            else -> listOf(id)
                        }
                        migratedIds.forEach { put(it, placement) }
                    }
                }
            }
        }.getOrDefault(emptyMap())
    }

    fun save(context: Context, landscape: Boolean, placements: Map<String, KeyPlacement>) {
        val json = JSONObject()
        placements.forEach { (id, bounds) ->
            json.put(id, JSONArray().put(bounds.x.toDouble()).put(bounds.y.toDouble())
                .put(bounds.width.toDouble()).put(bounds.height.toDouble()))
        }
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putString(if (landscape) LANDSCAPE_KEY else PORTRAIT_KEY, json.toString())
            .apply()
    }

    fun reset(context: Context, landscape: Boolean) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .remove(if (landscape) LANDSCAPE_KEY else PORTRAIT_KEY)
            .apply()
    }

}

/** Remembers the last digit/symbol page and the reader's position in each symbol group. */
internal object KeyboardPagePrefs {
    private const val FILE = "keyboard-pages"
    private const val PAGE = "last_non_letter_page"
    private const val CATEGORY = "symbol_category"

    fun lastPage(context: Context): KeyboardPage = runCatching {
        KeyboardPage.valueOf(context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(PAGE, null)
            ?: KeyboardPage.SYMBOLS.name).takeIf { it != KeyboardPage.LETTERS && it != KeyboardPage.SYMBOLS_MORE }
            ?: KeyboardPage.SYMBOLS
    }.getOrDefault(KeyboardPage.SYMBOLS)

    fun rememberPage(context: Context, page: KeyboardPage) {
        if (page == KeyboardPage.LETTERS || page == KeyboardPage.SYMBOLS_MORE) return
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString(PAGE, page.name).apply()
    }

    private val previousCategories = listOf(0, 1, 2, 3, 6)
    fun category(context: Context): Int {
        val preferences = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        val name = preferences.getString("symbol_category_name", null)
        return if (name != null) KeyboardLayout.symbolCategories.indexOf(name).coerceAtLeast(0)
            else previousCategories.getOrElse(preferences.getInt(CATEGORY, 0)) { 0 }
    }

    fun rememberCategory(context: Context, category: Int) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putInt(CATEGORY, category.coerceIn(KeyboardLayout.symbolCategories.indices))
            .putString("symbol_category_name", KeyboardLayout.symbolCategories[category.coerceIn(KeyboardLayout.symbolCategories.indices)]).apply()
    }

    fun symbolOffset(context: Context, category: Int): Float {
        val key = category.coerceIn(KeyboardLayout.symbolCategories.indices)
        val preferences = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        val name = KeyboardLayout.symbolCategories[key]
        val legacyKey = previousCategories.indexOf(key)
        return preferences.getString("symbol_scroll_rows_$name", null)?.toFloatOrNull()?.takeIf { it.isFinite() }
            ?: if (legacyKey >= 0) preferences.getInt("symbol_offset_$legacyKey", 0).coerceAtLeast(0) / 10f else 0f
    }

    fun rememberSymbolOffset(context: Context, category: Int, offset: Float) {
        val key = category.coerceIn(KeyboardLayout.symbolCategories.indices)
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putString("symbol_scroll_rows_" + KeyboardLayout.symbolCategories[key], offset.coerceAtLeast(0f).toString()).apply()
    }
}

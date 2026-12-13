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

    private fun migrateKeyId(id: String) = when (id) {
        // The question mark moved to the second symbol page; retain existing edits.
        "symbols:TEXT:?" -> "symbols-more:TEXT:?"
        else -> id
    }

    fun loadContents(context: Context): Map<String, KeyContent> {
        val encoded = context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(CONTENT_KEY, null)
            ?: return emptyMap()
        return runCatching {
            val json = JSONObject(encoded)
            val allowed = (KeyboardLayout.cells(1f, 1f, KeyboardPage.LETTERS) +
                KeyboardLayout.cells(1f, 1f, KeyboardPage.SYMBOLS) +
                KeyboardLayout.cells(1f, 1f, KeyboardPage.SYMBOLS_MORE))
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
                    val migratedId = migrateKeyId(id)
                    val placement = KeyPlacement(
                        bounds.getDouble(0).toFloat(), bounds.getDouble(1).toFloat(),
                        bounds.getDouble(2).toFloat(), bounds.getDouble(3).toFloat()
                    )
                    // Subtracting snapped Float coordinates can produce .04999995
                    // for a .05-wide key. The renderer clamps that tiny rounding error.
                    if (placement.x >= 0f && placement.y >= 0f && placement.width >= .0499f &&
                        placement.height >= .1249f && placement.x + placement.width <= 1.001f &&
                        placement.y + placement.height <= 1.001f) put(migratedId, placement)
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

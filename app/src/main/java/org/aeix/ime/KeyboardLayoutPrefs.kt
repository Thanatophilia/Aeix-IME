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
                    val placement = KeyPlacement(
                        bounds.getDouble(0).toFloat(), bounds.getDouble(1).toFloat(),
                        bounds.getDouble(2).toFloat(), bounds.getDouble(3).toFloat()
                    )
                    // Subtracting snapped Float coordinates can produce .04999995
                    // for a .05-wide key. The renderer clamps that tiny rounding error.
                    if (placement.x >= 0f && placement.y >= 0f && placement.width >= .0499f &&
                        placement.height >= .1249f && placement.x + placement.width <= 1.001f &&
                        placement.y + placement.height <= 1.001f) put(id, placement)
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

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

    internal fun migrateKeyId(id: String): String {
        if (id.startsWith("numeric:TEXT:") || id.startsWith("phone:TEXT:")) {
            val label = id.substringAfter(":TEXT:")
            if (label.length == 1 && label[0].isDigit()) return "number:TEXT:$label"
            return id
        }
        var legacyGroup: Int? = null
        var storedCategory: String? = null
        val label = when {
            id.startsWith("symbols:TEXT:") -> id.removePrefix("symbols:TEXT:")
            id.startsWith("symbols-more:TEXT:") -> id.removePrefix("symbols-more:TEXT:")
            else -> {
                if (!id.startsWith("symbols:")) return id
                val separator = id.indexOf(":TEXT:", startIndex = "symbols:".length)
                if (separator < 0) return id
                storedCategory = id.substring("symbols:".length, separator)
                legacyGroup = storedCategory.toIntOrNull()
                if (legacyGroup == null) {
                    val category = KeyboardPagePrefs.migratedCategoryName(storedCategory)
                    return "symbols:$category:TEXT:${id.substring(separator + ":TEXT:".length)}"
                }
                id.substring(separator + ":TEXT:".length)
            }
        }
        val previousCategories = listOf(
            "中文", "英文", "括号", "序号", "数学", "上下标", "分数", "希腊", "单位",
            "货币", "箭头", "几何", "星形", "爱心", "天气", "装饰", "棋牌", "制表",
            "拼音", "注音", "平假", "片假", "韩文", "音乐", "常用"
        )
        val legacyCategoryNames = listOf("中文", "序号", "英文", "片假", "数学")
        val mappedGroup = legacyGroup?.let { index ->
            val previousName = previousCategories.getOrNull(index)
            val candidateNames = if (previousName == "常用") listOf("杂项")
                else listOfNotNull(previousName, legacyCategoryNames.getOrNull(index))
            candidateNames
                .firstNotNullOfOrNull { name ->
                    KeyboardLayout.symbolCategories.indexOf(KeyboardPagePrefs.migratedCategoryName(name)).takeIf { group ->
                        group >= 0 && label in KeyboardLayout.symbolGroups[group]
                    }
                }
        }
        val group = mappedGroup
            ?: KeyboardLayout.symbolGroups.indexOfFirst { label in it }.takeIf { it >= 0 }
            ?: KeyboardLayout.symbolCategories.indexOf("英文").coerceAtLeast(0)
        return "symbols:${KeyboardLayout.symbolCategories[group]}:TEXT:$label"
    }

    fun loadContents(context: Context): Map<String, KeyContent> {
        val encoded = context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(CONTENT_KEY, null)
            ?: return emptyMap()
        return runCatching {
            val json = JSONObject(encoded)
            val allowed = ((KeyboardLayout.cells(1f, 1f, KeyboardPage.LETTERS) +
                KeyboardLayout.cells(1f, 1f, KeyboardPage.NUMERIC))
                .filter { it.key.action == KeyAction.TEXT }.map { it.key.id } +
                KeyboardLayout.symbolGroups.indices.flatMap { category ->
                    KeyboardLayout.symbolGroups[category].map { symbol ->
                        "symbols:${KeyboardLayout.symbolCategories[category]}:TEXT:$symbol"
                    }
                } + KeyboardPagePrefs.recentSymbols(context).map {
                    "symbols:最近:TEXT:$it"
                })
                .toSet()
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

/** Remembers the last digit/symbol page and the horizontal page in each symbol group. */
internal object KeyboardPagePrefs {
    private const val FILE = "keyboard-pages"
    private const val PAGE = "last_non_letter_page"
    private const val CATEGORY = "symbol_category"
    private const val CATEGORY_VERSION = "symbol_categories_version"

    private fun migrateSymbolCategories(context: Context) {
        val preferences = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        if (preferences.getInt(CATEGORY_VERSION, 0) < 1) {
            // In 0.8.19, 常用 was the final miscellaneous group. Its saved page no
            // longer applies after 常用 is replaced with the everyday symbol set.
            val edit = preferences.edit()
            preferences.getString("symbol_page_常用", null)?.let { edit.putString("symbol_page_杂项", it) }
            if (preferences.getString("symbol_category_name", null) == "常用") {
                val miscellaneous = KeyboardLayout.symbolCategories.indexOf("杂项")
                edit.putString("symbol_category_name", "杂项")
                if (miscellaneous >= 0) edit.putInt(CATEGORY, miscellaneous)
            }
            edit.remove("symbol_page_常用").putInt(CATEGORY_VERSION, 1).apply()
        }
        if (preferences.getInt(CATEGORY_VERSION, 0) < 2) {
            val oldName = preferences.getString("symbol_category_name", null)
                ?: previousCategoryNames.getOrNull(preferences.getInt(CATEGORY, -1))
            val migratedName = oldName?.let(::migratedCategoryName)
            val edit = preferences.edit()
            if (oldName != null && migratedName != oldName) {
                val oldOffset = preferences.getString("symbol_page_$oldName", null)
                if (oldOffset != null) edit.putString("symbol_page_$migratedName", oldOffset)
                val migratedCategory = KeyboardLayout.symbolCategories.indexOf(migratedName)
                if (migratedCategory >= 0) {
                    edit.putString("symbol_category_name", migratedName)
                        .putInt(CATEGORY, migratedCategory)
                }
            }
            val fractionOffset = preferences.getString("symbol_page_分数", null)
            if (preferences.getString("symbol_page_数学", null) == null && fractionOffset != null) {
                edit.putString("symbol_page_数学", fractionOffset)
            }
            edit.putInt(CATEGORY_VERSION, 2).apply()
        }
    }

    fun lastPage(context: Context): KeyboardPage = runCatching {
        KeyboardPage.valueOf(context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(PAGE, null)
            ?: KeyboardPage.SYMBOLS.name).takeIf { it != KeyboardPage.LETTERS && it != KeyboardPage.SYMBOLS_MORE }
            ?: KeyboardPage.SYMBOLS
    }.getOrDefault(KeyboardPage.SYMBOLS)

    fun rememberPage(context: Context, page: KeyboardPage) {
        if (page == KeyboardPage.LETTERS || page == KeyboardPage.SYMBOLS_MORE) return
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString(PAGE, page.name).apply()
    }

    private val previousCategoryNames = listOf("中文", "序号", "英文", "片假", "数学")
    internal fun migratedCategoryName(name: String): String = when (name) {
        "数字" -> "序号"
        "图形" -> "几何"
        "其他" -> "杂项"
        "分数" -> "数学"
        "星形", "爱心", "天气", "装饰", "棋牌" -> "图案"
        else -> name
    }
    private fun categoryIndex(name: String): Int {
        val migratedName = migratedCategoryName(name)
        return KeyboardLayout.symbolCategories.indexOf(migratedName)
            .takeIf { it >= 0 } ?: SymbolCatalog.COMMON_CATEGORY_INDEX
    }

    fun category(context: Context): Int {
        migrateSymbolCategories(context)
        val preferences = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        val name = preferences.getString("symbol_category_name", null)
        if (name == null && !preferences.contains(CATEGORY)) return SymbolCatalog.COMMON_CATEGORY_INDEX
        return if (name != null) categoryIndex(name)
            else categoryIndex(previousCategoryNames.getOrElse(preferences.getInt(CATEGORY, 0)) { "中文" })
    }

    fun rememberCategory(context: Context, category: Int) {
        migrateSymbolCategories(context)
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putInt(CATEGORY, category.coerceIn(KeyboardLayout.symbolCategories.indices))
            .putString("symbol_category_name", KeyboardLayout.symbolCategories[category.coerceIn(KeyboardLayout.symbolCategories.indices)]).apply()
    }

    fun symbolOffset(context: Context, category: Int): Float {
        migrateSymbolCategories(context)
        val key = category.coerceIn(KeyboardLayout.symbolCategories.indices)
        val preferences = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        val name = KeyboardLayout.symbolCategories[key]
        val oldName = when (name) {
            "序号" -> "数字"
            "几何" -> "图形"
            "杂项" -> "其他"
            else -> null
        }
        val stored = preferences.getString("symbol_page_$name", null)
            ?: oldName?.let { preferences.getString("symbol_page_$it", null) }
        return stored?.toFloatOrNull()?.takeIf { it.isFinite() }?.toInt()?.coerceAtLeast(0)?.toFloat()
            ?: 0f
    }

    fun recentSymbols(context: Context): List<String> = runCatching {
        val encoded = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .getString("recent_symbols", null) ?: return emptyList()
        val values = JSONArray(encoded)
        RecentSymbols.normalize((0 until values.length()).mapNotNull {
            (values.opt(it) as? String)
        })
    }.getOrDefault(emptyList())

    fun rememberSymbol(context: Context, text: String) {
        val updated = RecentSymbols.afterUsing(recentSymbols(context), text)
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putString("recent_symbols", JSONArray(updated).toString()).apply()
    }

    fun rememberSymbolOffset(context: Context, category: Int, offset: Float) {
        migrateSymbolCategories(context)
        val key = category.coerceIn(KeyboardLayout.symbolCategories.indices)
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putString("symbol_page_" + KeyboardLayout.symbolCategories[key], offset.coerceAtLeast(0f).toInt().toString()).apply()
    }
}

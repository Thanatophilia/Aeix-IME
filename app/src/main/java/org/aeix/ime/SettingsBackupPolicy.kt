package org.aeix.ime

internal data class BackupSetting(
    val name: String,
    val file: String,
    val key: String,
    val default: Any,
    val range: IntRange? = null,
    val choices: Set<String>? = null
) {
    fun accepts(value: Any): Boolean = when (default) {
        is Boolean -> value is Boolean
        is Int -> value is Int && (range == null || value in range)
        is String -> value is String && choices?.contains(value) == true
        else -> false
    }
}

internal data class SettingsBackupSnapshot(
    val settings: Map<String, Any>,
    val portrait: Map<String, KeyPlacement>,
    val landscape: Map<String, KeyPlacement>,
    val contents: Map<String, KeyContent>
)

internal object SettingsBackupPolicy {
    const val MAX_BYTES = 1024 * 1024
    val fields = listOf(
        BackupSetting("theme", "appearance-settings", "theme_mode", 0, 0..2),
        BackupSetting("schema", "input-settings", "schema", "aeix_pinyin",
            choices = setOf("aeix_pinyin", "aeix_flypy")),
        BackupSetting("flypyHints", "input-settings", "show_flypy_key_hints", true),
        BackupSetting("haptics", "input-settings", "key_haptics", true),
        BackupSetting("sounds", "input-settings", "key_sounds", false),
        BackupSetting("followSystem", "input-settings", "key_follow_system", true),
        BackupSetting("pairedPunctuation", "input-settings", "paired_punctuation", false),
        BackupSetting("longPressSensitivity", "input-settings", "long_press_selection_sensitivity_tenths",
            LongPressSelectionPrefs.DEFAULT_SENSITIVITY_TENTHS,
            LongPressSelectionPrefs.MIN_SENSITIVITY_TENTHS..LongPressSelectionPrefs.MAX_SENSITIVITY_TENTHS),
        BackupSetting("chinese", "input-language", "chinese", false),
        BackupSetting("autoEnglishAddress", "input-language", "auto_english_address_fields", true),
        BackupSetting("showPinyinInEditor", "input-language", "show_pinyin_in_editor", true),
        BackupSetting("predictions", "prediction-settings", "next_character_enabled", true),
        BackupSetting("portraitHeight", "keyboard-layout", "height_percent_portrait",
            KeyboardHeightPrefs.DEFAULT_PORTRAIT_PERCENT,
            KeyboardHeightPrefs.MIN_PERCENT..KeyboardHeightPrefs.MAX_PERCENT),
        BackupSetting("landscapeHeight", "keyboard-layout", "height_percent_landscape",
            KeyboardHeightPrefs.DEFAULT_LANDSCAPE_PERCENT,
            KeyboardHeightPrefs.MIN_PERCENT..KeyboardHeightPrefs.MAX_LANDSCAPE_PERCENT),
        BackupSetting("portraitSpacing", "keyboard-layout", "bottom_spacing_portrait_dp", 0, 0..BottomSpacingPrefs.MAX_DP),
        BackupSetting("landscapeSpacing", "keyboard-layout", "bottom_spacing_landscape_dp", 0, 0..BottomSpacingPrefs.MAX_DP)
    )

    fun defaults() = fields.associate { it.name to it.default }

    fun validate(snapshot: SettingsBackupSnapshot) {
        require(snapshot.settings.keys == fields.map { it.name }.toSet()) { "设置字段不完整或包含不支持的字段" }
        fields.forEach { field ->
            require(field.accepts(snapshot.settings.getValue(field.name))) { "设置类型或范围无效：${field.name}" }
        }
        validateLayout(snapshot.portrait)
        validateLayout(snapshot.landscape)
        val allowed = (KeyboardLayout.cells(1f, 1f, KeyboardPage.LETTERS) +
            KeyboardLayout.cells(1f, 1f, KeyboardPage.NUMERIC))
            .filter { it.key.action == KeyAction.TEXT }.map { it.key.id }.toSet() +
            KeyboardLayout.symbolCategories.zip(KeyboardLayout.symbolGroups).flatMap { (category, symbols) ->
                symbols.map { "symbols:$category:TEXT:$it" }
            }
        require(snapshot.contents.size <= 4096) { "自定义键内容过多" }
        snapshot.contents.forEach { (id, content) ->
            val recent = id.removePrefix("symbols:最近:TEXT:")
            require(id in allowed || (id.startsWith("symbols:最近:TEXT:") && recent.isNotBlank() && recent.length <= 32)) {
                "不支持的自定义按键"
            }
            require(content.text == null || (content.text.isNotBlank() && content.text.length <= 32)) { "按键文本无效" }
            require(content.hint == null || content.hint.length <= 32) { "按键提示过长" }
            content.longPressOptions?.let { options ->
                require(options.size <= LongPressCharacters.MAX_OPTIONS && options.all {
                    it.isNotBlank() && it.length <= LongPressCharacters.MAX_OPTION_LENGTH
                }) { "长按备选内容无效" }
            }
        }
    }

    private fun validateLayout(placements: Map<String, KeyPlacement>) {
        val allowed = KeyboardLayout.defaultPlacements().keys
        require(placements.keys.all { it in allowed }) { "布局包含不支持的按键" }
        placements.values.forEach { placement ->
            require(listOf(placement.x, placement.y, placement.width, placement.height).all { it.isFinite() } &&
                placement.x >= 0f && placement.y >= 0f && placement.width >= .0499f && placement.height >= .1249f &&
                placement.x + placement.width <= 1.001f && placement.y + placement.height <= 1.001f) { "按键位置或尺寸无效" }
        }
        val pages = listOf(KeyboardLayout.cells(1f, 1f, KeyboardPage.LETTERS, placements)) +
            KeyboardLayout.symbolGroups.indices.map { category ->
                KeyboardLayout.cells(1f, 1f, KeyboardPage.SYMBOLS, placements, symbolCategory = category)
            }
        for (cells in pages) {
            cells.forEachIndexed { index, cell ->
                require(cells.drop(index + 1).none { other ->
                    minOf(cell.visibleRight, other.visibleRight) - maxOf(cell.visibleLeft, other.visibleLeft) > .001f &&
                        minOf(cell.visibleBottom, other.visibleBottom) - maxOf(cell.visibleTop, other.visibleTop) > .001f
                }) { "布局存在重叠按键" }
            }
        }
    }
}

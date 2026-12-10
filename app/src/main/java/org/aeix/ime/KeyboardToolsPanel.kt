package org.aeix.ime

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.json.JSONArray

internal enum class KeyboardToolPage { MORE, EMOJI, CLIPBOARD, INPUT_MODE, TEXT_EDIT }

internal data class KeyboardEmoji(val category: String, val value: String, val name: String)

/** Tool panels replace the key area while the fixed top bar and focused editor stay in place. */
internal class KeyboardToolsPanel(context: Context) : FrameLayout(context) {
    var onClose: () -> Unit = {}
    var onOpenPage: (KeyboardToolPage) -> Unit = {}
    var onSettings: () -> Unit = {}
    var onLayoutSettings: () -> Unit = {}
    var onInsertText: (String) -> Unit = {}
    var onChooseMode: (Boolean, String) -> Unit = { _, _ -> }
    var onEditorAction: (String) -> Unit = {}
    var onClipboardPin: (String) -> Unit = {}
    var onClipboardDelete: (String) -> Unit = {}
    private val body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private var currentPage = KeyboardToolPage.MORE
    private var clipboardEntries: List<ClipboardEntry> = emptyList()
    private var chineseMode = false
    private var schema = InputModePrefs.FULL_PINYIN_SCHEMA
    private var restrictedEditor = false
    private var directInputOnly = false
    private var emojiCategory = "最近使用"
    private val emoji = loadEmoji(context)
    private val emojiCategories = listOf("最近使用") + emoji.map { it.category }.distinct()

    init {
        contentDescription = "Aeix tools panel"
        isFocusable = false
        setBackgroundColor(0xFFE5E9EF.toInt())
        addView(body, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        visibility = GONE
    }

    fun show(page: KeyboardToolPage, clipboard: List<ClipboardEntry>, chinese: Boolean, currentSchema: String,
        restrictClipboardAndEditing: Boolean, directInputOnly: Boolean) {
        currentPage = page
        clipboardEntries = clipboard
        chineseMode = chinese
        schema = currentSchema
        restrictedEditor = restrictClipboardAndEditing
        this.directInputOnly = directInputOnly
        visibility = VISIBLE
        render()
    }

    fun refreshClipboard(clipboard: List<ClipboardEntry>) {
        clipboardEntries = clipboard
        if (visibility == VISIBLE && currentPage == KeyboardToolPage.CLIPBOARD) render()
    }

    private fun render() {
        emojiGrid = null
        body.removeAllViews()
        body.addView(header(), LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(40)))
        when (currentPage) {
            KeyboardToolPage.MORE -> renderMore()
            KeyboardToolPage.EMOJI -> renderEmoji()
            KeyboardToolPage.CLIPBOARD -> renderClipboard()
            KeyboardToolPage.INPUT_MODE -> renderInputModes()
            KeyboardToolPage.TEXT_EDIT -> renderTextEditing()
        }
    }

    private fun header(): View = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(4), 0, dp(8), 0)
        addView(action("‹", "返回键盘") { onClose() }, LinearLayout.LayoutParams(dp(48), LayoutParams.MATCH_PARENT))
        addView(TextView(context).apply {
            text = when (currentPage) {
                KeyboardToolPage.MORE -> "更多"
                KeyboardToolPage.EMOJI -> "表情"
                KeyboardToolPage.CLIPBOARD -> "剪贴板"
                KeyboardToolPage.INPUT_MODE -> "输入方式"
                KeyboardToolPage.TEXT_EDIT -> "文本编辑"
            }
            textSize = 16f
            setTextColor(0xFF20242A.toInt())
            gravity = Gravity.CENTER_VERTICAL
        }, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        if (currentPage == KeyboardToolPage.CLIPBOARD && clipboardEntries.isNotEmpty()) {
            addView(action("清空", "清空剪贴板历史") {
                clipboardEntries = emptyList()
                onEditorAction("clear_clipboard")
                render()
            }, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
        }
    }

    private fun renderMore() {
        val scroll = ScrollView(context)
        val list = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(4), dp(8), dp(8))
        }
        list.addView(menuAction("输入法设置", "⚙", icon = R.drawable.ic_toolbar_settings) { onSettings() })
        list.addView(menuAction("自定义键盘布局", "▦") { onLayoutSettings() })
        list.addView(TextView(context).apply {
            text = "工具"
            textSize = 12f
            setTextColor(0xFF66707E.toInt())
            setPadding(dp(12), dp(8), 0, dp(2))
        })
        list.addView(menuAction("表情", "☺", icon = R.drawable.ic_toolbar_emoji) { onOpenPage(KeyboardToolPage.EMOJI) })
        list.addView(menuAction("输入方式", "中", icon = R.drawable.ic_toolbar_input_mode) { onOpenPage(KeyboardToolPage.INPUT_MODE) })
        if (!restrictedEditor) {
            list.addView(menuAction("剪贴板", "▤", icon = R.drawable.ic_toolbar_clipboard) { onOpenPage(KeyboardToolPage.CLIPBOARD) })
            list.addView(menuAction("文本编辑", "✎", icon = R.drawable.ic_toolbar_edit) { onOpenPage(KeyboardToolPage.TEXT_EDIT) })
        }
        scroll.addView(list)
        body.addView(scroll, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
    }

    private fun renderInputModes() {
        val scroll = ScrollView(context)
        val list = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(4), dp(8), dp(8))
        }
        list.addView(menuAction(if (!chineseMode) "✓ 英文" else "英文", "A", "英文") {
            onChooseMode(false, schema)
            onClose()
        })
        if (!directInputOnly) {
            list.addView(menuAction(if (chineseMode && schema == InputModePrefs.FULL_PINYIN_SCHEMA) "✓ 全拼" else "全拼", "拼", "全拼") {
                onChooseMode(true, InputModePrefs.FULL_PINYIN_SCHEMA)
                onClose()
            })
            list.addView(menuAction(if (chineseMode && schema == InputModePrefs.FLYPY_SCHEMA) "✓ 小鹤双拼" else "小鹤双拼", "双", "小鹤双拼") {
                onChooseMode(true, InputModePrefs.FLYPY_SCHEMA)
                onClose()
            })
        }
        list.addView(menuAction("切换系统输入法…", "⌨") { onEditorAction("input_method_picker") })
        scroll.addView(list)
        body.addView(scroll, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
    }

    private fun renderTextEditing() {
        val scroll = ScrollView(context)
        val list = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(4), dp(8), dp(8))
        }
        list.addView(actionRow(
            "全选" to "select_all", "复制" to "copy", "剪切" to "cut", "粘贴" to "paste"
        ))
        list.addView(actionRow(
            "←" to "cursor_left", "→" to "cursor_right", "⌫" to "delete_backward", "⌦" to "delete_forward"
        ))
        list.addView(TextView(context).apply {
            text = "编辑操作作用于当前输入框"
            textSize = 12f
            setTextColor(0xFF66707E.toInt())
            setPadding(dp(12), dp(6), 0, 0)
        })
        scroll.addView(list)
        body.addView(scroll, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
    }

    private fun renderClipboard() {
        val scroll = ScrollView(context)
        val list = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(4), dp(8), dp(8))
        }
        if (clipboardEntries.isEmpty()) {
            list.addView(TextView(context).apply {
                text = "复制的文本会显示在这里"
                textSize = 14f
                setTextColor(0xFF66707E.toInt())
                gravity = Gravity.CENTER
                setPadding(0, dp(24), 0, dp(24))
            })
        } else {
            clipboardEntries.forEachIndexed { index, entry ->
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                row.addView(menuAction(entry.text.replace('\n', ' ').take(120), if (entry.pinned) "●" else "▤") {
                    onInsertText(entry.text); onClose()
                }.apply { contentDescription = "剪贴板内容 ${index + 1}" },
                    LinearLayout.LayoutParams(0, dp(56), 1f))
                row.addView(action(if (entry.pinned) "取消固定" else "固定", "固定剪贴板 ${index + 1}") {
                    onClipboardPin(entry.text)
                }, LinearLayout.LayoutParams(dp(60), dp(56)))
                row.addView(action("×", "删除剪贴板 ${index + 1}") {
                    onClipboardDelete(entry.text)
                }, LinearLayout.LayoutParams(dp(44), dp(56)))
                list.addView(row)
            }
        }
        scroll.addView(list)
        body.addView(scroll, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
    }

    private fun renderEmoji() {
        val categories = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
        }
        val tabs = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        emojiCategories.forEach { category ->
            val label = categoryLabel(category)
            tabs.addView(action(label, "表情分类 " + label) {
                emojiCategory = category
                for (i in 0 until tabs.childCount) styleEmojiCategory(tabs.getChildAt(i), emojiCategories[i] == category)
                renderEmojiGrid()
            }.apply {
                setPadding(dp(10), 0, dp(10), 0)
                styleEmojiCategory(this, category == emojiCategory)
            }, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, dp(38)))
        }
        categories.addView(tabs)
        body.addView(categories, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(38)))
        val grid = RecyclerView(context).apply {
            contentDescription = "Emoji grid"
            layoutManager = GridLayoutManager(context,
                ((resources.displayMetrics.widthPixels / resources.displayMetrics.density) / 44f).toInt().coerceIn(6, 14))
            isFocusable = false
            setPadding(dp(3), dp(3), dp(3), dp(3))
        }
        body.addView(grid, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        emojiGrid = grid
        renderEmojiGrid()
    }

    private var emojiGrid: RecyclerView? = null

    private fun renderEmojiGrid() {
        val grid = emojiGrid ?: return
        val recent = loadRecent(context)
        val matches = when {
            emojiCategory == "最近使用" -> recent.mapNotNull { value -> emoji.firstOrNull { it.value == value } }
                .ifEmpty { emoji.filter { it.category == "Smileys & Emotion" }.take(60) }
            else -> emoji.filter { it.category == emojiCategory }
        }
        grid.adapter = object : RecyclerView.Adapter<EmojiHolder>() {
            override fun getItemCount() = matches.size
            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): EmojiHolder =
                EmojiHolder(action("", "") {}.apply {
                    textSize = 25f
                    layoutParams = RecyclerView.LayoutParams(LayoutParams.MATCH_PARENT, dp(46))
                })
            override fun onBindViewHolder(holder: EmojiHolder, position: Int) {
                val item = matches[position]
                holder.label.text = item.value
                holder.label.contentDescription = "表情 ${item.value} ${item.name}"
                holder.label.setOnClickListener {
                    saveRecent(context, item.value)
                    onInsertText(item.value)
                    onClose()
                }
            }
        }
    }

    private class EmojiHolder(val label: TextView) : RecyclerView.ViewHolder(label)

    private fun categoryLabel(category: String): String = when (category) {
        "Smileys & Emotion" -> "笑脸"
        "People & Body" -> "人物"
        "Animals & Nature" -> "自然"
        "Food & Drink" -> "饮食"
        "Travel & Places" -> "旅行"
        "Activities" -> "活动"
        "Objects" -> "物品"
        "Symbols" -> "符号"
        "Flags" -> "旗帜"
        else -> category
    }

    private fun styleEmojiCategory(view: View, selected: Boolean) {
        view.isSelected = selected
        view.setBackgroundColor(if (selected) 0xFFD2E1F1.toInt() else Color.TRANSPARENT)
        (view as? TextView)?.setTextColor(if (selected) 0xFF174F7F.toInt() else 0xFF303741.toInt())
    }

    private fun actionRow(vararg actions: Pair<String, String>) = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        actions.forEach { (label, id) ->
            addView(action(label, label) { onEditorAction(id) },
                LinearLayout.LayoutParams(0, dp(56), 1f).apply { setMargins(dp(2), dp(2), dp(2), dp(2)) })
        }
    }

    private fun menuAction(label: String, glyph: String, description: String = label, icon: Int? = null,
        callback: () -> Unit) = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = selectable()
        isClickable = true
        isFocusable = false
        contentDescription = description
        setPadding(dp(12), 0, dp(12), 0)
        if (icon != null) addView(ImageView(context).apply {
            setImageResource(icon)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(dp(44), dp(52)))
        else addView(TextView(context).apply {
            text = glyph
            gravity = Gravity.CENTER
            textSize = 20f
            setTextColor(0xFF24578C.toInt())
        }, LinearLayout.LayoutParams(dp(44), dp(52)))
        addView(TextView(context).apply {
            text = label
            textSize = 15f
            setTextColor(0xFF20242A.toInt())
            gravity = Gravity.CENTER_VERTICAL
            maxLines = 2
        }, LinearLayout.LayoutParams(0, dp(52), 1f))
        minimumHeight = dp(52)
        setOnClickListener { callback() }
    }

    private fun action(label: String, description: String, callback: () -> Unit) = TextView(context).apply {
        text = label
        textSize = 14f
        gravity = Gravity.CENTER
        setTextColor(0xFF20242A.toInt())
        background = selectable()
        isClickable = true
        isFocusable = false
        contentDescription = description
        setOnClickListener { callback() }
    }

    private fun selectable() = TypedValue().let {
        if (context.theme.resolveAttribute(android.R.attr.selectableItemBackground, it, true) && it.resourceId != 0)
            context.getDrawable(it.resourceId) else ColorDrawable(Color.TRANSPARENT)
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density + .5f).toInt()

    private fun loadEmoji(context: Context): List<KeyboardEmoji> = runCatching {
        context.assets.open("emoji/emoji-15.1.tsv").bufferedReader().useLines { lines ->
            lines.mapNotNull { line ->
                val fields = line.split('\t', limit = 3)
                if (fields.size != 3) null else {
                    val emoji = fields[1].split(' ').map { it.toInt(16) }.fold(StringBuilder()) { out, code ->
                        out.appendCodePoint(code)
                    }.toString()
                    KeyboardEmoji(fields[0], emoji, fields[2])
                }
            }.toList()
        }
    }.getOrDefault(emptyList())

    private fun loadRecent(context: Context): List<String> = runCatching {
        val json = JSONArray(context.getSharedPreferences(EMOJI_PREFS, Context.MODE_PRIVATE).getString(EMOJI_RECENT, "[]"))
        (0 until json.length()).mapNotNull { json.optString(it).takeIf(String::isNotEmpty) }
    }.getOrDefault(emptyList())

    private fun saveRecent(context: Context, value: String) {
        val values = (listOf(value) + loadRecent(context).filter { it != value }).take(MAX_RECENT)
        context.getSharedPreferences(EMOJI_PREFS, Context.MODE_PRIVATE).edit()
            .putString(EMOJI_RECENT, JSONArray(values).toString()).apply()
    }

    private companion object {
        const val EMOJI_PREFS = "keyboard-tools"
        const val EMOJI_RECENT = "recent_emoji"
        const val MAX_RECENT = 40
    }
}

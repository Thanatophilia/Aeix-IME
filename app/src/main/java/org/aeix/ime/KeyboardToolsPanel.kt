package org.aeix.ime

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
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
    var onRepeatEditorAction: (String) -> Unit = {}
    var onEditorRepeatStopped: () -> Unit = {}
    var onTextEditingClosed: () -> Unit = {}
    var onClipboardPin: (String) -> Unit = {}
    var onClipboardDelete: (String) -> Unit = {}
    private val body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private var currentPage = KeyboardToolPage.MORE
    private var inputEnabled = false
    private var clipboardEntries: List<ClipboardEntry> = emptyList()
    private var chineseMode = false
    private var schema = InputModePrefs.FULL_PINYIN_SCHEMA
    private var restrictedEditor = false
    private var emojiCategory = "最近使用"
    private var clipboardCategory = ClipboardCategory.ALL
    private var textEditing: TextEditingPanel? = null
    private var selectionMode = false
    private var selectionActive = false
    private var waitingForEmoji = false
    private val emoji get() = EmojiCatalog.entries

    init {
        contentDescription = "Aeix tools panel"
        isFocusable = false
        setBackgroundColor(AeixUi.KEYBOARD)
        addView(body, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        visibility = GONE
    }

    fun show(page: KeyboardToolPage, clipboard: List<ClipboardEntry>, chinese: Boolean, currentSchema: String,
        restrictClipboardAndEditing: Boolean) {
        if (currentPage == KeyboardToolPage.TEXT_EDIT && page != currentPage) onTextEditingClosed()
        currentPage = page
        clipboardEntries = clipboard
        chineseMode = chinese
        schema = currentSchema
        restrictedEditor = restrictClipboardAndEditing
        visibility = VISIBLE
        render()
    }

    fun refreshClipboard(clipboard: List<ClipboardEntry>) {
        clipboardEntries = clipboard
        if (visibility == VISIBLE && currentPage == KeyboardToolPage.CLIPBOARD) render()
    }

    fun isShowing(page: KeyboardToolPage): Boolean = visibility == VISIBLE && currentPage == page

    fun setInputEnabled(enabled: Boolean) {
        if (!enabled) {
            textEditing?.cancelRepeatingInput()
            onTextEditingClosed()
        }
        if (!enabled && inputEnabled) {
            val now = android.os.SystemClock.uptimeMillis()
            val cancel = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
            try { super.dispatchTouchEvent(cancel) } finally { cancel.recycle() }
        }
        inputEnabled = enabled
        importantForAccessibility = if (enabled) View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
            else View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean =
        if (inputEnabled) super.dispatchTouchEvent(event) else true

    private fun render() {
        emojiGrid = null
        textEditing?.cancelRepeatingInput()
        textEditing = null
        body.removeAllViews()
        when (currentPage) {
            KeyboardToolPage.MORE -> renderMore()
            KeyboardToolPage.EMOJI -> renderEmoji()
            KeyboardToolPage.CLIPBOARD -> renderClipboard()
            KeyboardToolPage.INPUT_MODE -> renderInputModes()
            KeyboardToolPage.TEXT_EDIT -> renderTextEditing()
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
        list.addView(menuAction(if (chineseMode && schema == InputModePrefs.FULL_PINYIN_SCHEMA) "✓ 全拼" else "全拼", "拼", "全拼") {
            onChooseMode(true, InputModePrefs.FULL_PINYIN_SCHEMA)
            onClose()
        })
        list.addView(menuAction(if (chineseMode && schema == InputModePrefs.FLYPY_SCHEMA) "✓ 小鹤双拼" else "小鹤双拼", "双", "小鹤双拼") {
            onChooseMode(true, InputModePrefs.FLYPY_SCHEMA)
            onClose()
        })
        list.addView(menuAction("切换系统输入法…", "⌨") { onEditorAction("input_method_picker") })
        scroll.addView(list)
        body.addView(scroll, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
    }

    private fun renderTextEditing() {
        textEditing = TextEditingPanel(context).also { panel ->
            panel.onAction = { action, repeat ->
                if (repeat) onRepeatEditorAction(action) else onEditorAction(action)
            }
            panel.onRepeatStopped = { onEditorRepeatStopped() }
            panel.setSelectionState(selectionMode, selectionActive)
            body.addView(panel, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        }
    }

    fun setTextSelectionState(mode: Boolean, active: Boolean) {
        selectionMode = mode
        selectionActive = active
        textEditing?.setSelectionState(mode, active)
    }

    private fun renderClipboard() {
        body.removeAllViews()
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), 0, dp(4), 0)
        }
        val categoryScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            isFillViewport = true
            contentDescription = "剪贴板分组"
        }
        val tabs = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        ClipboardCategory.values().forEach { category ->
            tabs.addView(action(category.label, "剪贴板分类 ${category.label}") {
                clipboardCategory = category
                renderClipboard()
            }.apply {
                textSize = 14f
                minWidth = dp(48)
                setPadding(dp(7), 0, dp(7), 0)
                isSelected = category == clipboardCategory
                background = AeixUi.feedback(context,
                    if (isSelected) AeixUi.ACCENT_SURFACE else Color.TRANSPARENT, 18)
                setTextColor(if (isSelected) AeixUi.color(0xFF174F7F.toInt()) else AeixUi.color(0xFF424B57.toInt()))
            }, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT))
        }
        categoryScroll.addView(tabs)
        header.addView(categoryScroll, LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f))
        if (clipboardEntries.isNotEmpty()) {
            header.addView(action("清空", "清空剪贴板历史") {
                clipboardCategory = ClipboardCategory.ALL
                onEditorAction("clear_clipboard")
            }.apply {
                textSize = 14f
                setPadding(dp(6), 0, dp(6), 0)
            }, LinearLayout.LayoutParams(dp(56), LayoutParams.MATCH_PARENT))
        }
        header.addView(action("设置", "剪贴板设置") { onEditorAction("clipboard_settings") }.apply {
            textSize = 14f
            setPadding(dp(6), 0, dp(6), 0)
        }, LinearLayout.LayoutParams(dp(48), LayoutParams.MATCH_PARENT))
        body.addView(header, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(40)))

        val visibleEntries = if (clipboardCategory == ClipboardCategory.ALL) clipboardEntries else {
            clipboardEntries.filter { ClipboardClassifier.classify(it.text) == clipboardCategory }
        }
        if (visibleEntries.isEmpty()) {
            body.addView(TextView(context).apply {
                text = "暂无内容"
                contentDescription = if (clipboardEntries.isEmpty()) "Clipboard history empty" else "Clipboard category empty"
                textSize = 16f
                setTextColor(AeixUi.color(0xFF66707E.toInt()))
                gravity = Gravity.CENTER
                setPadding(dp(12), dp(20), dp(12), dp(20))
            }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
            return
        }

        val grid = RecyclerView(context).apply {
            contentDescription = "Clipboard grid"
            layoutManager = GridLayoutManager(context, 2)
            isFocusable = false
            clipToPadding = false
            setPadding(dp(3), dp(2), dp(3), dp(4))
            adapter = object : RecyclerView.Adapter<ClipboardHolder>() {
                override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ClipboardHolder {
                    return ClipboardHolder(clipboardCard())
                }

                override fun onBindViewHolder(holder: ClipboardHolder, position: Int) {
                    bindClipboardCard(holder.card, visibleEntries[position], position)
                }

                override fun getItemCount(): Int = visibleEntries.size
            }
        }
        body.addView(grid, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
    }

    private fun clipboardCard() = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(7), dp(5), dp(7), dp(4))
        background = clipboardCardBackground()
    }

    private fun bindClipboardCard(card: LinearLayout, entry: ClipboardEntry, index: Int) {
        card.removeAllViews()
        card.contentDescription = "剪贴板内容 ${index + 1}"
        card.isClickable = true
        card.isFocusable = false
        card.background = RippleDrawable(ColorStateList.valueOf(AeixUi.color(0x263F688C)), clipboardCardBackground(), null)
        card.setOnClickListener { onInsertText(entry.text); onClose() }

        val preview = TextView(context).apply {
            text = entry.text.replace('\n', ' ').replace('\r', ' ')
            textSize = 13f
            setTextColor(AeixUi.color(0xFF202832.toInt()))
            gravity = Gravity.TOP or Gravity.START
            maxLines = 3
            ellipsize = android.text.TextUtils.TruncateAt.END
            includeFontPadding = false
            setPadding(dp(2), dp(2), dp(2), dp(4))
            isClickable = false
            isFocusable = false
        }
        card.addView(preview, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        val actions = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        actions.addView(action(if (entry.pinned) "已置顶" else "置顶",
            "固定剪贴板 ${index + 1}") { onClipboardPin(entry.text) },
            LinearLayout.LayoutParams(0, dp(30), 1f))
        actions.addView(action("×", "删除剪贴板 ${index + 1}") {
            onClipboardDelete(entry.text)
        }, LinearLayout.LayoutParams(dp(34), dp(30)))
        card.addView(actions, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(30)))
        card.layoutParams = RecyclerView.LayoutParams(LayoutParams.MATCH_PARENT, dp(112)).apply {
            setMargins(dp(3), dp(3), dp(3), dp(3))
        }
    }

    private class ClipboardHolder(val card: LinearLayout) : RecyclerView.ViewHolder(card)

    private fun clipboardCardBackground() = GradientDrawable().apply {
        setColor(AeixUi.color(Color.WHITE))
        cornerRadius = dp(12).toFloat()
    }

    private fun renderEmoji() {
        if (!EmojiCatalog.ready) {
            body.addView(TextView(context).apply { text = "正在加载表情…"; gravity = Gravity.CENTER })
            if (!waitingForEmoji) {
                waitingForEmoji = true
                EmojiCatalog.load(context.applicationContext) {
                    waitingForEmoji = false
                    if (isAttachedToWindow && isShowing(KeyboardToolPage.EMOJI)) render()
                }
            }
            return
        }
        val emojiCategories = EmojiCatalog.categories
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
            }, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, dp(44)))
        }
        categories.addView(tabs)
        body.addView(categories, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, dp(44)))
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
        view.background = AeixUi.feedback(context,
            if (selected) AeixUi.ACCENT_SURFACE else Color.TRANSPARENT, 18)
        (view as? TextView)?.setTextColor(if (selected) AeixUi.color(0xFF174F7F.toInt()) else AeixUi.color(0xFF303741.toInt()))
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
            AeixUi.tintIcon(this)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(dp(44), dp(52)))
        else addView(TextView(context).apply {
            text = glyph
            gravity = Gravity.CENTER
            textSize = 20f
            setTextColor(AeixUi.color(0xFF24578C.toInt()))
        }, LinearLayout.LayoutParams(dp(44), dp(52)))
        addView(TextView(context).apply {
            text = label
            textSize = 16f
            setTextColor(AeixUi.color(0xFF20242A.toInt()))
            gravity = Gravity.CENTER_VERTICAL
            maxLines = 2
        }, LinearLayout.LayoutParams(0, dp(52), 1f))
        minimumHeight = dp(52)
        setOnClickListener { callback() }
    }

    private fun action(label: String, description: String, callback: () -> Unit) = TextView(context).apply {
        text = label
        textSize = 16f
        gravity = Gravity.CENTER
        setTextColor(AeixUi.color(0xFF20242A.toInt()))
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

/** Process-wide immutable asset data. Keep recent emoji in the existing user preferences. */
private object EmojiCatalog {
    var entries: List<KeyboardEmoji> = emptyList()
        private set
    var categories: List<String> = emptyList()
        private set
    var ready = false
        private set
    private val waiting = mutableListOf<() -> Unit>()

    // Requests, publication and callbacks run on the main thread. Only the first
    // request starts a worker, which exits after decoding the packaged file.
    fun load(app: Context, callback: () -> Unit) {
        if (ready) { callback(); return }
        waiting.add(callback)
        if (waiting.size > 1) return
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        kotlin.concurrent.thread(name = "Aeix-Emoji") {
            val items = loadEmoji(app)
            val groups = listOf("最近使用") + items.map { it.category }.distinct()
            main.post {
                entries = items
                categories = groups
                ready = true
                val callbacks = waiting.toList()
                waiting.clear()
                callbacks.forEach { it() }
            }
        }
    }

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
}

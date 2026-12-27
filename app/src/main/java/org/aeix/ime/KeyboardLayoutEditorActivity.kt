package org.aeix.ime

import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import android.text.Editable
import android.text.TextWatcher
import android.text.InputFilter

/** Edits the current orientation's real keyboard layout in a testable app editor. */
class KeyboardLayoutEditorActivity : AeixActivity() {
    private lateinit var preview: KeyboardLayoutEditorView
    private lateinit var pageButton: Button
    private lateinit var selection: TextView
    private lateinit var keyTextInput: EditText
    private lateinit var keyHintInput: EditText
    private lateinit var longPressOptionsInput: EditText
    private lateinit var duplicateStatus: TextView
    private lateinit var saveButton: Button
    private var bindingKeyContent = false
    private var landscape = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
        landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        // Keep the current orientation's editing draft through Activity recreation.
        val density = resources.displayMetrics.density
        val sidePadding = (12 * density + .5f).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(AeixUi.BACKGROUND)
            setPadding(sidePadding, 0, sidePadding, 0)
        }
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            root.setOnApplyWindowInsetsListener { view, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars())
                val ime = insets.getInsets(WindowInsets.Type.ime())
                view.setPadding(sidePadding + bars.left, bars.top, sidePadding + bars.right, maxOf(bars.bottom, ime.bottom))
                insets
            }
        }

        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, (8 * density + .5f).toInt(), 0, (8 * density + .5f).toInt())
        }
        val scroll = ScrollView(this).apply {
            isFocusable = false
            addView(controls)
        }
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        controls.addView(TextView(this).apply {
            text = if (landscape) "横屏布局" else "竖屏布局"
            AeixUi.title(this)
        })
        preview = KeyboardLayoutEditorView(this)
        savedInstanceState?.takeIf { it.getBoolean("draft_landscape") == landscape }?.let { saved ->
            val keys = saved.getStringArrayList("draft_keys").orEmpty()
            val bounds = saved.getFloatArray("draft_bounds")
            if (bounds != null && bounds.size == keys.size * 4) {
                preview.replaceDraft(keys.mapIndexed { index, id ->
                    id to KeyPlacement(bounds[index * 4], bounds[index * 4 + 1], bounds[index * 4 + 2], bounds[index * 4 + 3])
                }.toMap())
            }
            val savedPage = saved.getString("draft_page")?.let { runCatching { KeyboardPage.valueOf(it) }.getOrNull() }
            preview.setPage(savedPage ?: if (saved.getBoolean("draft_symbols")) KeyboardPage.SYMBOLS else KeyboardPage.LETTERS)
        }
        savedInstanceState?.getBundle("content_draft")?.let { draft ->
            preview.replaceContentDraft(draft.keySet().associateWith { id ->
                val value = requireNotNull(draft.getBundle(id))
                KeyContent(value.getString("text"), value.getString("hint"),
                    value.getString("long_press_options")?.lineSequence()?.filter(String::isNotBlank)?.toList()?.takeIf { it.isNotEmpty() })
            })
        }
        preview.contentDescription = "自定义键盘布局预览"
        controls.addView(preview, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, (220 * density + .5f).toInt()).apply {
            topMargin = (8 * density + .5f).toInt()
            bottomMargin = (6 * density + .5f).toInt()
        })
        selection = TextView(this).apply {
            text = "选择按键"
            contentDescription = "当前选中按键"
            textSize = 16f
            setTextColor(AeixUi.color(0xFF24578C.toInt()))
            gravity = Gravity.CENTER_VERTICAL
            minHeight = (36 * density + .5f).toInt()
        }
        controls.addView(selection)

        keyTextInput = EditText(this).apply {
            hint = "主字符"
            contentDescription = "键帽主字符"
            setSingleLine(true)
            filters = arrayOf(InputFilter.LengthFilter(32))
            textSize = 16f
            isEnabled = false
            AeixUi.field(this)
        }
        keyHintInput = EditText(this).apply {
            hint = "角标"
            contentDescription = "键帽角标"
            setSingleLine(true)
            filters = arrayOf(InputFilter.LengthFilter(32))
            textSize = 16f
            isEnabled = false
            AeixUi.field(this)
        }
        longPressOptionsInput = EditText(this).apply {
            hint = "每行一个选项"
            contentDescription = "长按选项"
            setSingleLine(false)
            minLines = 2
            maxLines = 4
            filters = arrayOf(InputFilter.LengthFilter(
                LongPressCharacters.MAX_OPTIONS * (LongPressCharacters.MAX_OPTION_LENGTH + 1)))
            textSize = 16f
            isEnabled = false
            AeixUi.field(this)
        }
        fun contentField(title: String, input: EditText) = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(this@KeyboardLayoutEditorActivity).apply {
                text = title
                textSize = 16f
                setTextColor(AeixUi.color(0xFF596474.toInt()))
                setPadding(0, (12 * density).toInt(), 0, (8 * density).toInt())
            })
            addView(input)
        }
        val contentFields = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(contentField("主字符", keyTextInput), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 2f).apply {
                rightMargin = (12 * density).toInt()
            })
            addView(contentField("角标", keyHintInput), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        controls.addView(contentFields)
        controls.addView(contentField("长按选项", longPressOptionsInput))
        duplicateStatus = TextView(this).apply {
            text = ""
            contentDescription = "重复内容提示"
            textSize = 16f
            visibility = View.GONE
            setTextColor(AeixUi.color(0xFF596474.toInt()))
        }
        controls.addView(duplicateStatus)
        controls.addView(Button(this).apply {
            text = "还原按键"
            contentDescription = "恢复当前按键内容"
            setOnClickListener { preview.restoreSelectedContent(); bindSelectedKey() }
        })

        preview.onSelectionChanged = { label ->
            selection.text = label ?: "选择按键"
            bindSelectedKey()
        }
        preview.onLayoutChanged = { updateContentStatus() }
        val contentWatcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                if (bindingKeyContent) return
                preview.updateSelectedContent(keyTextInput.text.toString(), keyHintInput.text.toString(),
                    longPressOptionsInput.text.toString())
            }
        }
        keyTextInput.addTextChangedListener(contentWatcher)
        keyHintInput.addTextChangedListener(contentWatcher)
        longPressOptionsInput.addTextChangedListener(contentWatcher)

        val buttons = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        pageButton = Button(this).apply {
            contentDescription = "切换布局预览页"
            setOnClickListener {
                preview.cyclePage()
                updatePageButton()
            }
        }
        buttons.addView(pageButton, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            rightMargin = (6 * density).toInt()
        })
        buttons.addView(Button(this).apply {
            text = "恢复默认"
            contentDescription = "恢复默认键盘布局"
            setOnClickListener { preview.restoreDefaults() }
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            leftMargin = (6 * density).toInt()
        })
        controls.addView(buttons)
        updatePageButton()

        val footer = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        saveButton = Button(this).apply {
            text = "保存"
            contentDescription = "保存键盘布局"
            setOnClickListener {
                KeyboardLayoutPrefs.save(this@KeyboardLayoutEditorActivity, landscape, preview.layoutSnapshot())
                KeyboardLayoutPrefs.saveContents(this@KeyboardLayoutEditorActivity, preview.contentSnapshot())
                Toast.makeText(this@KeyboardLayoutEditorActivity, "布局已保存", Toast.LENGTH_SHORT).show()
            }
        }
        footer.addView(saveButton, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            rightMargin = (6 * density).toInt()
        })
        footer.addView(Button(this).apply {
            text = "完成"
            setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            leftMargin = (6 * density).toInt()
        })
        root.addView(footer, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = (8 * density).toInt()
            bottomMargin = (8 * density).toInt()
        })

        val editor = EditText(this).apply {
            contentDescription = "自定义布局测试输入框"
            hint = "试试输入"
            textSize = 18f
            minHeight = (64 * density + .5f).toInt()
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
            imeOptions = EditorInfo.IME_ACTION_NONE
            AeixUi.field(this)
        }
        root.addView(editor, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        AeixUi.settingsControls(controls)
        AeixUi.settingsControls(footer)
        AeixUi.button(saveButton, primary = true)
        setContentView(root)
        AeixUi.window(window)
        preview.requestFocus()
        bindSelectedKey()
        savedInstanceState?.takeIf { it.getBoolean("draft_landscape") == landscape }?.let {
            preview.selectKey(it.getString("selected_key"))
        }
    }

    private fun updatePageButton() {
        pageButton.text = "切到${preview.nextPageLabel()}"
    }

    private fun bindSelectedKey() {
        val key = preview.selectedKey()?.takeIf { it.action == KeyAction.TEXT }
        bindingKeyContent = true
        keyTextInput.setText(key?.label.orEmpty())
        keyHintInput.setText(key?.symbolHint.orEmpty())
        longPressOptionsInput.setText(key?.longPressOptions.orEmpty().joinToString("\n"))
        keyTextInput.isEnabled = key != null
        keyHintInput.isEnabled = key != null
        longPressOptionsInput.isEnabled = key != null
        bindingKeyContent = false
        updateContentStatus()
    }

    private fun updateContentStatus() {
        val conflicts = preview.conflicts()
        val keys = preview.pageKeys()
        val messages = buildList {
            if (conflicts.text.isNotEmpty()) add("主字符重复：" +
                keys.filter { it.id in conflicts.text }.map { it.label }.distinct().joinToString("、"))
            if (conflicts.hint.isNotEmpty()) add("角标重复：" +
                keys.filter { it.id in conflicts.hint }.mapNotNull { it.symbolHint }.distinct().joinToString("、"))
            if (preview.contentSnapshot().values.any { content ->
                    content.longPressOptions?.let { options -> options.size > LongPressCharacters.MAX_OPTIONS ||
                        options.any { it.isBlank() || it.length > LongPressCharacters.MAX_OPTION_LENGTH } } == true
                }) add("长按选项最多 ${LongPressCharacters.MAX_OPTIONS} 项，每项最多 ${LongPressCharacters.MAX_OPTION_LENGTH} 个字符")
            if (!preview.canSave()) add("主字符不能为空")
        }
        duplicateStatus.text = messages.joinToString("；")
        duplicateStatus.visibility = if (messages.isEmpty()) View.GONE else View.VISIBLE
        duplicateStatus.setTextColor(if (messages.isEmpty()) AeixUi.color(0xFF596474.toInt()) else AeixUi.color(0xFFC62828.toInt()))
        saveButton.isEnabled = preview.canSave()
        saveButton.alpha = if (saveButton.isEnabled) 1f else .45f
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        val draft = preview.layoutSnapshot()
        outState.putBoolean("draft_landscape", landscape)
        outState.putBoolean("draft_symbols", preview.isSymbolPage())
        outState.putString("draft_page", preview.currentPage().name)
        outState.putString("selected_key", preview.selectedKey()?.id)
        outState.putStringArrayList("draft_keys", ArrayList(draft.keys))
        outState.putFloatArray("draft_bounds", draft.values.flatMap { listOf(it.x, it.y, it.width, it.height) }.toFloatArray())
        outState.putBundle("content_draft", Bundle().apply {
            preview.contentSnapshot().forEach { (id, content) ->
                putBundle(id, Bundle().apply {
                    content.text?.let { putString("text", it) }
                    content.hint?.let { putString("hint", it) }
                    content.longPressOptions?.let { putString("long_press_options", it.joinToString("\n")) }
                })
            }
        })
    }
}

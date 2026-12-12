package org.aeix.ime

import android.app.Activity
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.Gravity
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
class KeyboardLayoutEditorActivity : Activity() {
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
            setBackgroundColor(Color.WHITE)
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
            text = "自定义键盘 · " + if (landscape) "横屏布局" else "竖屏布局"
            textSize = 18f
            setTextColor(0xFF20242A.toInt())
        })
        controls.addView(TextView(this).apply {
            text = "点选字母或符号键，分别修改主字符和角标。重复内容仅标红提示，仍可保存。按键内容横竖屏共用，位置与尺寸分别保存。"
            textSize = 13f
            setTextColor(0xFF596474.toInt())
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
            preview.setSymbolPage(saved.getBoolean("draft_symbols"))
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
            text = "点选按键开始调整"
            contentDescription = "当前选中按键"
            textSize = 14f
            setTextColor(0xFF24578C.toInt())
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
        }
        keyHintInput = EditText(this).apply {
            hint = "角标"
            contentDescription = "键帽角标"
            setSingleLine(true)
            filters = arrayOf(InputFilter.LengthFilter(32))
            textSize = 16f
            isEnabled = false
        }
        longPressOptionsInput = EditText(this).apply {
            hint = "每行一个；留空使用当前语言的默认选项"
            contentDescription = "长按选项"
            setSingleLine(false)
            minLines = 2
            maxLines = 4
            filters = arrayOf(InputFilter.LengthFilter(
                LongPressCharacters.MAX_OPTIONS * (LongPressCharacters.MAX_OPTION_LENGTH + 1)))
            textSize = 15f
            isEnabled = false
        }
        fun contentField(title: String, input: EditText) = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(this@KeyboardLayoutEditorActivity).apply {
                text = title
                textSize = 12f
                setTextColor(0xFF596474.toInt())
            })
            addView(input)
        }
        val contentFields = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(contentField("主字符 · 点按输入", keyTextInput), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 2f))
            addView(contentField("角标", keyHintInput), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        controls.addView(contentFields)
        controls.addView(contentField("长按选项", longPressOptionsInput))
        duplicateStatus = TextView(this).apply {
            text = "选择按键后可编辑字符、角标和长按选项；重复主字符或角标仅标红，仍可保存。"
            contentDescription = "重复内容提示"
            textSize = 12f
            setTextColor(0xFF596474.toInt())
        }
        controls.addView(duplicateStatus)
        controls.addView(Button(this).apply {
            text = "恢复当前键帽内容"
            contentDescription = "恢复当前按键内容"
            setOnClickListener { preview.restoreSelectedContent(); bindSelectedKey() }
        })

        preview.onSelectionChanged = { label ->
            selection.text = label?.let { "已选按键：" + it + " · 拖动移动 / 右下角缩放" } ?: "点选按键开始调整"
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
                preview.setSymbolPage(!preview.isSymbolPage())
                updatePageButton()
            }
        }
        buttons.addView(pageButton, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        buttons.addView(Button(this).apply {
            text = "恢复默认"
            contentDescription = "恢复默认键盘布局"
            setOnClickListener { preview.restoreDefaults() }
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        controls.addView(buttons)
        updatePageButton()

        val footer = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        saveButton = Button(this).apply {
            text = "保存布局"
            contentDescription = "保存键盘布局"
            setOnClickListener {
                KeyboardLayoutPrefs.save(this@KeyboardLayoutEditorActivity, landscape, preview.layoutSnapshot())
                KeyboardLayoutPrefs.saveContents(this@KeyboardLayoutEditorActivity, preview.contentSnapshot())
                Toast.makeText(this@KeyboardLayoutEditorActivity, "布局已保存", Toast.LENGTH_SHORT).show()
            }
        }
        footer.addView(saveButton, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        footer.addView(Button(this).apply {
            text = "完成"
            setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(footer, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val editor = EditText(this).apply {
            contentDescription = "自定义布局测试输入框"
            hint = "在这里实际试打按键"
            textSize = 18f
            minHeight = (64 * density + .5f).toInt()
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
            imeOptions = EditorInfo.IME_ACTION_NONE
        }
        root.addView(editor, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        setContentView(root)
        preview.requestFocus()
        bindSelectedKey()
        savedInstanceState?.takeIf { it.getBoolean("draft_landscape") == landscape }?.let {
            preview.selectKey(it.getString("selected_key"))
        }
    }

    private fun updatePageButton() {
        pageButton.text = if (preview.isSymbolPage()) "预览符号页 · 切到字母页" else "预览字母页 · 切到符号页"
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
        duplicateStatus.text = messages.joinToString("；").ifEmpty {
            if (preview.selectedKey()?.action != KeyAction.TEXT) "选择字母或符号键可修改内容；功能键保持原有操作。"
            else "主字符、角标和长按选项分别编辑；重复字符或角标会标红。"
        }
        duplicateStatus.setTextColor(if (messages.isEmpty()) 0xFF596474.toInt() else 0xFFC62828.toInt())
        saveButton.isEnabled = preview.canSave()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        val draft = preview.layoutSnapshot()
        outState.putBoolean("draft_landscape", landscape)
        outState.putBoolean("draft_symbols", preview.isSymbolPage())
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

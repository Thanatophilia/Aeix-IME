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

/** Edits the current orientation's real keyboard layout in a testable app editor. */
class KeyboardLayoutEditorActivity : Activity() {
    private lateinit var preview: KeyboardLayoutEditorView
    private lateinit var pageButton: Button
    private lateinit var selection: TextView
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
            text = "拖动按键可移动，拖到另一按键上可交换；右下角圆点调整宽高。字母页、符号页分别编辑，保存后可在下方试打。"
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
        preview.onSelectionChanged = { label ->
            selection.text = label?.let { "已选按键：" + it + " · 拖动移动 / 右下角缩放" } ?: "点选按键开始调整"
        }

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
        footer.addView(Button(this).apply {
            text = "保存布局"
            contentDescription = "保存键盘布局"
            setOnClickListener {
                KeyboardLayoutPrefs.save(this@KeyboardLayoutEditorActivity, landscape, preview.layoutSnapshot())
                Toast.makeText(this@KeyboardLayoutEditorActivity, "布局已保存", Toast.LENGTH_SHORT).show()
            }
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        footer.addView(Button(this).apply {
            text = "完成"
            setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        controls.addView(footer)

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
    }

    private fun updatePageButton() {
        pageButton.text = if (preview.isSymbolPage()) "预览符号页 · 切到字母页" else "预览字母页 · 切到符号页"
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        val draft = preview.layoutSnapshot()
        outState.putBoolean("draft_landscape", landscape)
        outState.putBoolean("draft_symbols", preview.isSymbolPage())
        outState.putStringArrayList("draft_keys", ArrayList(draft.keys))
        outState.putFloatArray("draft_bounds", draft.values.flatMap { listOf(it.x, it.y, it.width, it.height) }.toFloatArray())
    }
}

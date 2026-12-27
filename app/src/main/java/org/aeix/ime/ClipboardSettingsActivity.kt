package org.aeix.ime

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.WindowInsets
import android.os.Build
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView

/** Local clipboard retention and portable JSON backup settings. */
class ClipboardSettingsActivity : Activity() {
    private lateinit var history: ClipboardHistory
    private lateinit var status: TextView
    private val changed: () -> Unit = { refreshStatus() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        history = ClipboardHistory.get(this)
        val pad = AeixUi.dp(this, 20)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            setBackgroundColor(AeixUi.BACKGROUND)
        }
        column.addView(TextView(this).apply {
            text = "剪贴板设置"
            AeixUi.title(this)
        })
        column.addView(Switch(this).apply {
            text = "保存复制的文本"
            contentDescription = "自动保存剪贴板"
            isChecked = ClipboardPrefs.autoSaveEnabled(this@ClipboardSettingsActivity)
            setOnCheckedChangeListener { _, checked -> ClipboardPrefs.setAutoSaveEnabled(this@ClipboardSettingsActivity, checked) }
        })
        column.addView(description("自动保存的记录存放在本机应用数据中。关闭后仍可使用当前复制内容的快捷上屏。"))
        column.addView(Switch(this).apply {
            text = "显示快捷上屏"
            contentDescription = "显示剪贴板快捷上屏"
            isChecked = ClipboardPrefs.quickPasteEnabled(this@ClipboardSettingsActivity)
            setOnCheckedChangeListener { _, checked -> ClipboardPrefs.setQuickPasteEnabled(this@ClipboardSettingsActivity, checked) }
        })
        column.addView(TextView(this).apply {
            text = "应用标记为敏感的内容"
            textSize = 16f
            setTextColor(AeixUi.TEXT)
            setPadding(0, AeixUi.dp(this@ClipboardSettingsActivity, 18), 0, AeixUi.dp(this@ClipboardSettingsActivity, 6))
        })
        val selectedMode = ClipboardPrefs.sensitiveMode(this)
        column.addView(RadioGroup(this).apply {
            SensitiveClipMode.entries.forEach { mode ->
                val option = RadioButton(this@ClipboardSettingsActivity).apply {
                    id = View.generateViewId()
                    text = when (mode) {
                        SensitiveClipMode.IGNORE -> "忽略：不提示、不保存"
                        SensitiveClipMode.TEMPORARY -> "临时使用：隐藏原文，不保存（默认）"
                        SensitiveClipMode.SAVE -> "正常保存：按普通文本处理"
                    }
                    setTextColor(AeixUi.TEXT)
                    setOnClickListener { ClipboardPrefs.setSensitiveMode(this@ClipboardSettingsActivity, mode) }
                }
                addView(option)
                if (mode == selectedMode) check(option.id)
            }
        })
        column.addView(description("临时使用需要开启快捷上屏。正常保存会按上方开关显示原文、保存历史，已保存的内容可被导出。"))
        column.addView(TextView(this).apply {
            text = "历史记录最多保留"
            textSize = 16f
            setTextColor(AeixUi.TEXT)
            setPadding(0, AeixUi.dp(this@ClipboardSettingsActivity, 18), 0, AeixUi.dp(this@ClipboardSettingsActivity, 6))
        })
        column.addView(Spinner(this).apply {
            contentDescription = "剪贴板最大条数"
            adapter = ArrayAdapter(this@ClipboardSettingsActivity, android.R.layout.simple_spinner_dropdown_item,
                ClipboardPrefs.maxEntryOptions.map { it.toString() + " 条" })
            setSelection(ClipboardPrefs.maxEntryOptions.indexOf(ClipboardPrefs.maxEntries(this@ClipboardSettingsActivity)).coerceAtLeast(0), false)
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                    ClipboardPrefs.setMaxEntries(this@ClipboardSettingsActivity,
                        ClipboardPrefs.maxEntryOptions.getOrElse(position) { ClipboardPrefs.DEFAULT_MAX_ENTRIES })
                }
                override fun onNothingSelected(parent: AdapterView<*>?) = Unit
            }
        })
        status = TextView(this).apply {
            textSize = 14f
            setTextColor(AeixUi.SECONDARY)
            setPadding(0, AeixUi.dp(this@ClipboardSettingsActivity, 12), 0, AeixUi.dp(this@ClipboardSettingsActivity, 16))
        }
        column.addView(status)
        column.addView(Button(this).apply {
            text = "导出剪贴板数据"
            contentDescription = "导出剪贴板数据"
            setOnClickListener { transfer(export = true) }
        })
        column.addView(Button(this).apply {
            text = "导入剪贴板数据"
            contentDescription = "导入剪贴板数据"
            setOnClickListener { transfer(export = false) }
        })
        column.addView(description("数据以 JSON 文件导入或导出。导入会合并到本机记录，并按当前上限整理。"))
        column.addView(Button(this).apply {
            text = "完成"
            setOnClickListener { finish() }
        })
        AeixUi.settingsControls(column)
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(column)
        }
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            scroll.setOnApplyWindowInsetsListener { view, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars())
                val ime = insets.getInsets(WindowInsets.Type.ime())
                view.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime.bottom))
                insets
            }
        }
        setContentView(scroll)
        AeixUi.window(window)
        refreshStatus()
    }

    override fun onStart() {
        super.onStart()
        if (::history.isInitialized) history.addListener(changed)
    }

    override fun onStop() {
        if (::history.isInitialized) history.removeListener(changed)
        super.onStop()
    }

    private fun description(value: String) = TextView(this).apply {
        text = value
        textSize = 14f
        setTextColor(AeixUi.SECONDARY)
        setPadding(AeixUi.dp(this@ClipboardSettingsActivity, 4), AeixUi.dp(this@ClipboardSettingsActivity, 4),
            AeixUi.dp(this@ClipboardSettingsActivity, 4), AeixUi.dp(this@ClipboardSettingsActivity, 12))
    }

    private fun refreshStatus() {
        if (!::status.isInitialized) return
        val error = history.storageError
        status.text = error ?: ("本机保存 " + history.entries().size + " / " + ClipboardPrefs.maxEntries(this) + " 条")
        status.setTextColor(if (error == null) AeixUi.SECONDARY else 0xFFB3261E.toInt())
    }

    private fun transfer(export: Boolean) {
        startActivity(Intent(this, ClipboardTransferActivity::class.java)
            .putExtra(ClipboardTransferActivity.EXTRA_EXPORT, export))
    }
}

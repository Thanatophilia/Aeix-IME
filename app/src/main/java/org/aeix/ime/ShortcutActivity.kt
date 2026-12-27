package org.aeix.ime

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.Executors

class ShortcutActivity : Activity() {
    private val store by lazy { ShortcutStore(filesDir) }
    private lateinit var list: ListView
    private lateinit var status: TextView
    private var items = emptyList<Shortcut>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val inset = AeixUi.dp(context, 16)
            setPadding(inset, inset, inset, inset)
        }
        root.addView(TextView(this).apply {
            text = "自定义短语"
            textSize = 22f
        })
        root.addView(TextView(this).apply {
            text = "中文模式下输入小写编码，空格上屏。全拼和小鹤共用编码。点按词条编辑或删除。备份未加密，请妥善保存。"
        })
        val actions = LinearLayout(this)
        fun action(label: String, run: () -> Unit) {
            actions.addView(Button(this).apply {
                text = label
                setOnClickListener { run() }
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        action("新增") { edit(null) }
        action("导出") { choose(EXPORT) }
        action("恢复") { choose(RESTORE) }
        root.addView(actions)
        status = TextView(this)
        root.addView(status)
        list = ListView(this).apply {
            setOnItemClickListener { _, _, position, _ -> edit(items[position]) }
        }
        root.addView(list, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        refresh()
    }

    private fun refresh(message: String = "", operation: () -> Unit = {}) {
        worker.execute {
            val result = runCatching {
                operation()
                store.entries()
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                result.onSuccess { rows ->
                    items = rows
                    status.text = "共 " + rows.size + " 条"
                    list.adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1,
                        rows.map { it.code + "    " + it.text })
                    if (message.isNotEmpty()) Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
                }.onFailure {
                    status.text = "操作失败，请检查编码是否重复、备份是否完整或存储是否可用。"
                }
            }
        }
    }

    private fun edit(previous: Shortcut?) {
        val fields = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val code = EditText(this).apply {
            hint = "小写字母编码，例如 dz"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            setText(previous?.code)
        }
        val phrase = EditText(this).apply {
            hint = "要上屏的短语"
            isSingleLine = true
            setText(previous?.text)
        }
        fields.addView(code)
        fields.addView(phrase)
        val builder = AlertDialog.Builder(this).setTitle(if (previous == null) "新增短语" else "编辑短语")
            .setView(fields).setPositiveButton("保存", null).setNegativeButton("取消", null)
        if (previous != null) builder.setNeutralButton("删除") { _, _ ->
            AlertDialog.Builder(this).setMessage("确定删除这条短语？").setNegativeButton("取消", null)
                .setPositiveButton("删除") { _, _ -> refresh("已删除") { store.edit(previous, null) } }.show()
        }
        val dialog = builder.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val item = runCatching { Shortcut(code.text.toString(), phrase.text.toString()) }.getOrElse {
                Toast.makeText(this, it.message, Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            if (items.any { it != previous && it.code == item.code }) {
                code.error = "编码已存在"
                return@setOnClickListener
            }
            refresh("已保存") { store.edit(previous, item) }
            dialog.dismiss()
        }
    }

    private fun choose(request: Int) {
        val intent = Intent(if (request == EXPORT) Intent.ACTION_CREATE_DOCUMENT else Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE).setType(if (request == EXPORT) "application/octet-stream" else "*/*")
        if (request == EXPORT) intent.putExtra(Intent.EXTRA_TITLE, "Aeix-Shortcuts.bin")
        runCatching { startActivityForResult(intent, request) }.onFailure { status.text = "无法打开文件选择器" }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        when (requestCode) {
            EXPORT -> refresh("已导出") {
                val bytes = store.export()
                checkNotNull(contentResolver.openOutputStream(uri, "wt")).use { it.write(bytes) }
            }
            RESTORE -> AlertDialog.Builder(this).setMessage("恢复将替换全部自定义短语，不影响个人联想和拼音学习记录。继续？")
                .setNegativeButton("取消", null).setPositiveButton("恢复") { _, _ ->
                    refresh("已恢复") { checkNotNull(contentResolver.openInputStream(uri)).use { store.restore(it) } }
                }.show()
        }
    }

    private companion object {
        const val EXPORT = 1
        const val RESTORE = 2
        val worker = Executors.newSingleThreadExecutor()
    }
}
